package com.mobiinfer.demo

import com.mobiinfer.demo.ModelRuntimeTogglePolicy.ClickAction
import com.mobiinfer.demo.ModelRuntimeTogglePolicy.Input
import com.mobiinfer.demo.ModelRuntimeTogglePolicy.Operation
import com.mobiinfer.demo.ModelRuntimeTogglePolicy.RuntimeStateKind
import com.mobiinfer.demo.ModelRuntimeTogglePolicy.ToggleUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRuntimeTogglePolicyTest {

    private fun input(
        state: RuntimeStateKind = RuntimeStateKind.INITIALIZED,
        loaded: Boolean = false,
        ready: Boolean = false,
        specialModel: Boolean = false,
        apiRunning: Boolean = false,
        operation: Operation = Operation.NONE,
    ) = Input(
        engineState = state,
        isModelLoaded = loaded,
        isEngineReady = ready,
        selectedIsSpecialModel = specialModel,
        externalApiRunning = apiRunning,
        operation = operation,
    )

    @Test
    fun idleInitializedOffersStartAndDirectStartAction() {
        val i = input()
        assertEquals(ToggleUiState.START_IDLE, ModelRuntimeTogglePolicy.uiState(i))
        assertEquals(ClickAction.START, ModelRuntimeTogglePolicy.clickAction(i))
    }

    @Test
    fun errorOffersRetryStart() {
        val i = input(state = RuntimeStateKind.ERROR)
        assertEquals(ToggleUiState.RETRY, ModelRuntimeTogglePolicy.uiState(i))
        assertEquals(ClickAction.START, ModelRuntimeTogglePolicy.clickAction(i))
    }

    @Test
    fun startingStatesAreNonInteractive() {
        listOf(
            input(state = RuntimeStateKind.LOADING_MODEL),
            input(state = RuntimeStateKind.INITIALIZING),
            input(state = RuntimeStateKind.UNINITIALIZED),
            input(operation = Operation.STARTING),
        ).forEach { i ->
            assertEquals(ToggleUiState.STARTING, ModelRuntimeTogglePolicy.uiState(i))
            assertEquals(ClickAction.NONE, ModelRuntimeTogglePolicy.clickAction(i))
        }
    }

    @Test
    fun stoppingStatesAreNonInteractive() {
        listOf(
            input(state = RuntimeStateKind.UNLOADING_MODEL, loaded = true),
            input(state = RuntimeStateKind.MODEL_READY, loaded = true, ready = true, operation = Operation.STOPPING),
        ).forEach { i ->
            assertEquals(ToggleUiState.STOPPING, ModelRuntimeTogglePolicy.uiState(i))
            assertEquals(ClickAction.NONE, ModelRuntimeTogglePolicy.clickAction(i))
        }
    }

    @Test
    fun idleReadyModelStopsDirectlyWithoutDialog() {
        val i = input(state = RuntimeStateKind.MODEL_READY, loaded = true, ready = true)
        assertEquals(ToggleUiState.STARTED, ModelRuntimeTogglePolicy.uiState(i))
        assertEquals(ClickAction.STOP_DIRECT, ModelRuntimeTogglePolicy.clickAction(i))
        assertFalse(ModelRuntimeTogglePolicy.stopNeedsConfirmation(i))
    }

    @Test
    fun generatingModelStopRequiresConfirmation() {
        listOf(
            RuntimeStateKind.PROCESSING_SYSTEM_PROMPT,
            RuntimeStateKind.PROCESSING_USER_PROMPT,
            RuntimeStateKind.PREFILLING_IMAGE,
            RuntimeStateKind.GENERATING,
        ).forEach { state ->
            val i = input(state = state, loaded = true, ready = state == RuntimeStateKind.MODEL_READY)
            assertEquals(ToggleUiState.STARTED, ModelRuntimeTogglePolicy.uiState(i))
            assertEquals(ClickAction.STOP_CONFIRM, ModelRuntimeTogglePolicy.clickAction(i))
            assertTrue(ModelRuntimeTogglePolicy.stopNeedsConfirmation(i))
        }
    }

    @Test
    fun externalApiRunningRequiresStopConfirmationEvenWhenIdle() {
        val i = input(
            state = RuntimeStateKind.MODEL_READY,
            loaded = true,
            ready = true,
            apiRunning = true,
        )
        assertTrue(ModelRuntimeTogglePolicy.stopNeedsConfirmation(i))
        assertEquals(ClickAction.STOP_CONFIRM, ModelRuntimeTogglePolicy.clickAction(i))
    }

    @Test
    fun specialModelsHideToggle() {
        val i = input(
            state = RuntimeStateKind.MODEL_READY,
            loaded = true,
            ready = true,
            specialModel = true,
        )
        assertEquals(ToggleUiState.HIDDEN, ModelRuntimeTogglePolicy.uiState(i))
        assertEquals(ClickAction.NONE, ModelRuntimeTogglePolicy.clickAction(i))
    }

    @Test
    fun readyStateFlagWithoutModelReadyStateIsNotStarted() {
        val i = input(state = RuntimeStateKind.LOADING_MODEL, loaded = false, ready = false)
        assertEquals(ToggleUiState.STARTING, ModelRuntimeTogglePolicy.uiState(i))
    }
}
