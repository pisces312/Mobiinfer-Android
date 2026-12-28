package com.mobiinfer.demo

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Process-wide coordinator for manual model runtime start/stop and chat lazy-load locking.
 *
 * - A single `operationMutex` serializes manual Start/Stop and MainActivity's lazy
 *   (first-prompt) model load so two loads can never overlap on `llamaDispatcher`.
 * - Manual Start loads via `fromApiSettings = true` so `settingsChatSetupPending` is set and
 *   MainActivity's existing `prepareChatAfterSettingsLoad()` installs the chat system prompt
 *   and replays conversation history (no "amnesia" after a manual start).
 * - Manual Stop unloads the model (freeing expert pool, weights, KV and HTP buffers), which
 *   also stops any exposed Local API listener / foreground service, but does NOT disable
 *   first-prompt lazy auto-start. Conversation records stay in ConversationStore and are
 *   replayed on the next lazy load.
 */
class ModelRuntimeController private constructor(private val appContext: Context) {

    enum class StartOutcome { STARTED, ALREADY_READY, FILES_MISSING, BUSY, UNSUPPORTED_MODEL, FAILED }
    enum class StopOutcome { STOPPED, ALREADY_STOPPED, TIMED_OUT, FAILED }

    data class StartResult(
        val outcome: StartOutcome,
        val modelId: String,
        val modelName: String,
        val error: Throwable? = null,
    )

    data class StopResult(val outcome: StopOutcome, val error: Throwable? = null)

    private val engine: LlamaEngine = LlamaEngine.getInstance(appContext)
    private val operationMutex = Mutex()
    private val _operation = MutableStateFlow(ModelRuntimeTogglePolicy.Operation.NONE)

    /** Observable manual operation state (`NONE` when idle). */
    val operationFlow: StateFlow<ModelRuntimeTogglePolicy.Operation> = _operation.asStateFlow()

    val isOperationInProgress: Boolean
        get() = _operation.value != ModelRuntimeTogglePolicy.Operation.NONE

    /**
     * Runs a raw model load/unload section under the same lock used by manual Start/Stop.
     * Never call `ensureModelStarted` or `stopModel` from inside `block` (Mutex is not reentrant).
     */
    suspend fun <T> withExclusiveRuntime(block: suspend () -> T): T = operationMutex.withLock { block() }

    fun mapState(state: LlamaState): ModelRuntimeTogglePolicy.RuntimeStateKind = when (state) {
        LlamaState.Uninitialized -> ModelRuntimeTogglePolicy.RuntimeStateKind.UNINITIALIZED
        LlamaState.Initializing -> ModelRuntimeTogglePolicy.RuntimeStateKind.INITIALIZING
        LlamaState.Initialized -> ModelRuntimeTogglePolicy.RuntimeStateKind.INITIALIZED
        LlamaState.LoadingModel -> ModelRuntimeTogglePolicy.RuntimeStateKind.LOADING_MODEL
        LlamaState.ModelReady -> ModelRuntimeTogglePolicy.RuntimeStateKind.MODEL_READY
        LlamaState.ProcessingSystemPrompt -> ModelRuntimeTogglePolicy.RuntimeStateKind.PROCESSING_SYSTEM_PROMPT
        LlamaState.ProcessingUserPrompt -> ModelRuntimeTogglePolicy.RuntimeStateKind.PROCESSING_USER_PROMPT
        LlamaState.PrefillingImage -> ModelRuntimeTogglePolicy.RuntimeStateKind.PREFILLING_IMAGE
        LlamaState.Generating -> ModelRuntimeTogglePolicy.RuntimeStateKind.GENERATING
        LlamaState.UnloadingModel -> ModelRuntimeTogglePolicy.RuntimeStateKind.UNLOADING_MODEL
        is LlamaState.Error -> ModelRuntimeTogglePolicy.RuntimeStateKind.ERROR
    }

    fun policyInput(
        target: ModelInfo? = LlamaEngine.getSelectedModel(appContext),
    ): ModelRuntimeTogglePolicy.Input =
        ModelRuntimeTogglePolicy.Input(
            engineState = mapState(engine.state.value),
            isModelLoaded = engine.isModelLoaded,
            isEngineReady = engine.isReady,
            selectedIsSpecialModel = target == null || target.isImage || target.isTts,
            externalApiRunning = engine.localApiRunningInfoFlow.value.isRunning,
            operation = _operation.value,
        )

    private fun isRuntimeConfigStale(): Boolean =
        ServerFirstChatBridge.needsRuntimeConfigReload(
            isModelReady = engine.isReady,
            loadedContextSize = engine.getLoadedContextSize(),
            desiredContextSize = LlamaEngine.getContextSize(appContext),
            loadedElasticResize = engine.getLoadedElasticResize(),
            desiredElasticResize = LlamaEngine.isElasticResizeEnabled(appContext),
            loadedMemoryBudgetMb = engine.getLoadedMemoryBudgetMb(),
            desiredMemoryBudgetMb = LlamaEngine.getEffectiveMemoryBudgetMb(appContext),
            loadedRequestedContextSize = engine.getLoadedRequestedContextSize(),
        )

    /**
     * Pre-warms the selected model into RAM (does NOT send any prompt).
     * Idempotent when already resident with up-to-date runtime config; reloads when memory
     * budget / context size / elastic settings changed.
     */
    suspend fun ensureModelStarted(
        target: ModelInfo = LlamaEngine.getSelectedModel(appContext),
    ): StartResult {
        if (target.isImage || target.isTts) {
            return StartResult(StartOutcome.UNSUPPORTED_MODEL, target.id, target.displayName)
        }
        return operationMutex.withLock {
            // Once native load/unload begins, run it to completion even if the hosting Activity
            // is rotated/destroyed (NonCancellable runs finally blocks, keeping native state clean
            // and resetting _operation reliably). Only contends on the Mutex before this point.
            withContext(NonCancellable) {
                _operation.value = ModelRuntimeTogglePolicy.Operation.STARTING
                try {
                    startModelLocked(target)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Manual model start failed", e)
                    runCatchingNonCancellation { engine.unloadModel() }
                    runCatchingNonCancellation { engine.resetToInitialized() }
                    StartResult(StartOutcome.FAILED, target.id, target.displayName, e)
                } finally {
                    _operation.value = ModelRuntimeTogglePolicy.Operation.NONE
                }
            }
        }
    }

    private suspend fun startModelLocked(target: ModelInfo): StartResult {
        LlamaEngine.awaitBackendProbed()

        // If an uncoordinated external load is in flight (e.g. legacy caller), wait for it.
        if (engine.state.value is LlamaState.LoadingModel) {
            withTimeoutOrNull(LOAD_SETTLE_TIMEOUT_MS) {
                engine.state.first { it !is LlamaState.LoadingModel }
            }
        }
        if (engine.state.value is LlamaState.UnloadingModel) {
            withTimeoutOrNull(UNLOAD_SETTLE_TIMEOUT_MS) {
                engine.state.first { it !is LlamaState.UnloadingModel }
            }
        }

        when (engine.state.value) {
            is LlamaState.ProcessingSystemPrompt,
            is LlamaState.ProcessingUserPrompt,
            is LlamaState.PrefillingImage,
            is LlamaState.Generating,
            is LlamaState.LoadingModel,
            is LlamaState.UnloadingModel -> {
                return StartResult(StartOutcome.BUSY, target.id, target.displayName)
            }
            else -> Unit
        }

        val modelReadyInState = engine.isReady &&
            engine.isModelLoaded &&
            engine.state.value is LlamaState.ModelReady
        // Only consume the reload flag when a model is actually resident (fresh load reads prefs anyway).
        val reloadPending = if (engine.isReady) {
            LlamaEngine.consumeRuntimeReloadPending(appContext)
        } else {
            false
        }
        val configStale = if (engine.isReady) isRuntimeConfigStale() else false

        if (modelReadyInState && LlamaEngine.loadedModelId == target.id && !reloadPending && !configStale) {
            return StartResult(StartOutcome.ALREADY_READY, target.id, target.displayName)
        }

        val filesPresent = withContext(Dispatchers.IO) {
            LlamaEngine.modelsExist(appContext, target)
        }
        if (!filesPresent) {
            return StartResult(StartOutcome.FILES_MISSING, target.id, target.displayName)
        }

        if (engine.state.value is LlamaState.ModelReady || engine.state.value is LlamaState.Error) {
            engine.unloadModel()
        }
        if (engine.state.value is LlamaState.Error) {
            engine.resetToInitialized()
        }

        val modelPath = LlamaEngine.modelPath(appContext, target)
        val mmprojArg = LlamaEngine.resolveEffectiveMmprojPath(appContext, target)
            ?.let { File(it) }
            ?.takeIf { it.isFile }
            ?.absolutePath

        engine.loadModel(modelPath, mmprojArg, fromApiSettings = true)
        return if (engine.isModelLoaded) {
            StartResult(StartOutcome.STARTED, target.id, target.displayName)
        } else {
            StartResult(
                StartOutcome.FAILED,
                target.id,
                target.displayName,
                IllegalStateException("Model did not reach ModelReady after load"),
            )
        }
    }

    /**
     * Unloads the resident model to free RAM. Safe to call while generating (caller is
     * expected to have confirmed with the user): cancels generation first and waits for
     * LlamaEngine to return to a state where native unload is permitted (ModelReady/Error).
     */
    suspend fun stopModel(): StopResult {
        return operationMutex.withLock {
            withContext(NonCancellable) {
                _operation.value = ModelRuntimeTogglePolicy.Operation.STOPPING
                try {
                    stopModelLocked()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Manual model stop failed", e)
                    StopResult(StopOutcome.FAILED, e)
                } finally {
                    _operation.value = ModelRuntimeTogglePolicy.Operation.NONE
                }
            }
        }
    }

    private suspend fun stopModelLocked(): StopResult {
        when (engine.state.value) {
            is LlamaState.ProcessingSystemPrompt,
            is LlamaState.ProcessingUserPrompt,
            is LlamaState.PrefillingImage,
            is LlamaState.Generating -> engine.cancelGeneration()
            else -> Unit
        }

        val settled = withTimeoutOrNull(LOAD_SETTLE_TIMEOUT_MS) {
            engine.state.first { st ->
                st is LlamaState.ModelReady || st is LlamaState.Error || st is LlamaState.Initialized
            }
        } ?: return StopResult(StopOutcome.TIMED_OUT)

        if (settled is LlamaState.Initialized) {
            return StopResult(StopOutcome.ALREADY_STOPPED)
        }

        engine.unloadModel()
        return if (engine.state.value is LlamaState.Initialized) {
            StopResult(StopOutcome.STOPPED)
        } else {
            StopResult(
                StopOutcome.FAILED,
                IllegalStateException("Engine did not return to Initialized after unload"),
            )
        }
    }

    companion object {
        private const val TAG = "ModelRuntimeController"
        private const val LOAD_SETTLE_TIMEOUT_MS = 180_000L
        private const val UNLOAD_SETTLE_TIMEOUT_MS = 60_000L

        @Volatile
        private var instance: ModelRuntimeController? = null

        fun getInstance(context: Context): ModelRuntimeController =
            instance ?: synchronized(this) {
                instance ?: ModelRuntimeController(context.applicationContext).also { instance = it }
            }
    }
}
