package com.mobiinfer.demo

/**
 * Pure UI-state and click policy for the manual model runtime (load/unload) toggle.
 *
 * Deliberately depends on plain Kotlin types only (no Android View, no LlamaEngine
 * classloading) so plain JVM unit tests can cover every branch without Robolectric.
 */
object ModelRuntimeTogglePolicy {

    enum class RuntimeStateKind {
        UNINITIALIZED,
        INITIALIZING,
        INITIALIZED,
        LOADING_MODEL,
        MODEL_READY,
        PROCESSING_SYSTEM_PROMPT,
        PROCESSING_USER_PROMPT,
        PREFILLING_IMAGE,
        GENERATING,
        UNLOADING_MODEL,
        ERROR,
    }

    enum class Operation { NONE, STARTING, STOPPING }

    enum class ToggleUiState { START_IDLE, STARTING, STARTED, STOPPING, RETRY, HIDDEN }

    enum class ClickAction { START, STOP_DIRECT, STOP_CONFIRM, NONE }

    data class Input(
        val engineState: RuntimeStateKind,
        val isModelLoaded: Boolean,
        val isEngineReady: Boolean,
        val selectedIsSpecialModel: Boolean,
        val externalApiRunning: Boolean,
        val operation: Operation,
    )

    private val modelResidentStates = setOf(
        RuntimeStateKind.MODEL_READY,
        RuntimeStateKind.PROCESSING_SYSTEM_PROMPT,
        RuntimeStateKind.PROCESSING_USER_PROMPT,
        RuntimeStateKind.PREFILLING_IMAGE,
        RuntimeStateKind.GENERATING,
    )

    private val generationOrPrefillStates = setOf(
        RuntimeStateKind.PROCESSING_SYSTEM_PROMPT,
        RuntimeStateKind.PROCESSING_USER_PROMPT,
        RuntimeStateKind.PREFILLING_IMAGE,
        RuntimeStateKind.GENERATING,
    )

    private fun isResidentInMemory(input: Input): Boolean =
        input.engineState in modelResidentStates && input.isModelLoaded

    /**
     * Manual Start/Stop is intentionally modal-friendly: while STARTING/STOPPING the button
     * is non-interactive (STARTING/STOPPING), and manual Stop never disables first-prompt
     * lazy auto-start.
     */
    fun uiState(input: Input): ToggleUiState {
        if (input.selectedIsSpecialModel) return ToggleUiState.HIDDEN
        when (input.operation) {
            Operation.STOPPING -> return ToggleUiState.STOPPING
            Operation.STARTING -> return ToggleUiState.STARTING
            Operation.NONE -> Unit
        }
        return when (input.engineState) {
            RuntimeStateKind.UNLOADING_MODEL -> ToggleUiState.STOPPING
            RuntimeStateKind.LOADING_MODEL,
            RuntimeStateKind.INITIALIZING,
            RuntimeStateKind.UNINITIALIZED -> ToggleUiState.STARTING
            RuntimeStateKind.ERROR -> ToggleUiState.RETRY
            else -> if (isResidentInMemory(input)) ToggleUiState.STARTED else ToggleUiState.START_IDLE
        }
    }

    fun stopNeedsConfirmation(input: Input): Boolean =
        input.engineState in generationOrPrefillStates || input.externalApiRunning

    fun clickAction(input: Input): ClickAction =
        when (uiState(input)) {
            ToggleUiState.HIDDEN, ToggleUiState.STARTING, ToggleUiState.STOPPING -> ClickAction.NONE
            ToggleUiState.START_IDLE, ToggleUiState.RETRY -> ClickAction.START
            ToggleUiState.STARTED ->
                if (stopNeedsConfirmation(input)) ClickAction.STOP_CONFIRM else ClickAction.STOP_DIRECT
        }
}
