package com.mobiinfer.demo

import com.mobiinfer.demo.model.ExternalMoEPackage
import com.mobiinfer.demo.model.ModelSource
import com.mobiinfer.demo.model.PackageFile
import com.mobiinfer.demo.model.StandardGgufPackage
import com.mobiinfer.demo.model.singleModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelFamilyGroupTest {

    @Test
    fun groupsNpuChatModelsIntoExpectedFamiliesWithoutDroppingOrDuplicating() {
        val chatModels = ModelInfo.availableModelsFor(RuntimeBackend.NPU_HEXAGON)
            .filter { !it.isImage }
        val groups = ModelFamilyGroup.group(chatModels)

        // Every input model appears exactly once across all groups.
        val flattenedIds = groups.flatMap { g -> g.tiers.map { it.id } }
        assertEquals(chatModels.size, flattenedIds.size)
        assertEquals(chatModels.map { it.id }.toSet(), flattenedIds.toSet())

        // 18 chat models collapse into 8 family cards in catalog order.
        assertEquals(
            listOf(
                "qwen4-35b-a3b",
                "qwen35-35b-a3b",
                "minicpm5-15b-a2.5b",
                "minicpm-v-4.7",
                "minicpm-o-5.5",
                "sage-a1.5",
                "qwen3-30b-a3b",
                "qwen3-vl-4b-instruct",
            ),
            groups.map { it.familyId }
        )

        val qwen4 = groups[0]
        assertEquals("Qwen4-35B-A3B", qwen4.title)
        assertEquals("NPU", qwen4.backendBadge)
        assertTrue(qwen4.isMultiTier)
        assertEquals(
            listOf(
                "qwen4-35b-a3b-iq2-nl-g16",
                "qwen4-35b-a3b-mix23",
                "qwen4-35b-a3b-iq3-nl-g16",
                "qwen4-35b-a3b-iq4-nl",
                "qwen4-35b-a3b-iq5-nl-g16",
            ),
            qwen4.tiers.map { it.id }
        )

        val qwen35 = groups[1]
        assertEquals("Qwen3.5-35B-A3B", qwen35.title)
        assertEquals("NPU", qwen35.backendBadge)
        assertTrue(qwen35.isMultiTier)
        assertEquals(
            listOf("qwen35-35b-a3b-q2k", "qwen35-35b-a3b-q3km", "qwen35-35b-a3b"),
            qwen35.tiers.map { it.id }
        )

        val minicpm5 = groups[2]
        assertEquals("MiniCPM5-15B-A2.5B", minicpm5.title)
        assertEquals("NPU", minicpm5.backendBadge)
        assertTrue(minicpm5.isMultiTier)
        assertEquals(
            listOf("minicpm5-15b-a2.5b-q3k-compact", "minicpm5-15b-a2.5b-q40"),
            minicpm5.tiers.map { it.id }
        )

        val minicpmV47 = groups[3]
        assertEquals("MiniCPM-V-4.7 35B-A3B", minicpmV47.title)
        assertEquals("NPU", minicpmV47.backendBadge)
        assertTrue(minicpmV47.isMultiTier)
        assertEquals(listOf("q2k-full", "minicpm-v-4_7"), minicpmV47.tiers.map { it.id })

        val minicpmO55 = groups[4]
        assertEquals("MiniCPM-o 5.5 35B-A3B", minicpmO55.title)
        assertEquals("NPU", minicpmO55.backendBadge)
        assertTrue(minicpmO55.isMultiTier)
        assertEquals(
            listOf("minicpm-o-5_5-iq3-nl-g16", "minicpm-o-5_5-iq4-nl", "minicpm-o-5_5-q3k", "minicpm-o-5_5-q40"),
            minicpmO55.tiers.map { it.id }
        )

        // Single-tier models render without a chip bar or separate backend badge.
        for (single in groups.drop(5)) {
            assertFalse("${single.familyId} should be single-tier", single.isMultiTier)
            assertNull("${single.familyId} should not duplicate backend badge", single.backendBadge)
            assertEquals(single.tiers.single().displayName, single.title)
        }
    }

    @Test
    fun interleavedTiersKeepFirstSeenOrderAndSingleTierTitle() {
        val models = ModelInfo.ALL_KNOWN_MODELS.associateBy { it.id }
        val legacy = models.getValue("qwen4-35b-a3b-q4k")
        val single = models.getValue("qwen35-35b-a3b-q2k")
        val active = models.getValue("qwen4-35b-a3b-mix23")

        val groups = ModelFamilyGroup.group(listOf(legacy, single, active))
        assertEquals(listOf("qwen4-35b-a3b", "qwen35-35b-a3b"), groups.map { it.familyId })
        assertEquals(listOf(legacy, active), groups.first().tiers)
        assertEquals("Qwen4-35B-A3B", groups.first().title)
        assertEquals(single.displayName, groups.last().title)
        assertNull(groups.last().backendBadge)
    }

    @Test
    fun groupsGpuAndCpuBackendsCleanlyWithoutDuplicatesOrRedundantChipBars() {
        for (backend in listOf(RuntimeBackend.GPU_VULKAN, RuntimeBackend.CPU)) {
            val models = ModelInfo.availableModelsFor(backend)
            val groups = ModelFamilyGroup.group(models)
            val flattenedIds = groups.flatMap { g -> g.tiers.map { it.id } }
            assertEquals(models.size, flattenedIds.size)
            assertEquals(models.map { it.id }.toSet(), flattenedIds.toSet())
            assertEquals(groups.size, groups.map { it.familyId }.toSet().size)
            for (group in groups) {
                if (!group.isMultiTier) {
                    assertNull(group.backendBadge)
                    assertEquals(group.tiers.single().displayName, group.title)
                }
            }
        }
    }

    @Test
    fun imageModelsStaySingleTierCards() {
        val imageModels = ModelInfo.availableModelsFor(RuntimeBackend.NPU_HEXAGON)
            .filter { it.isImage }
        val groups = ModelFamilyGroup.group(imageModels)
        assertEquals(imageModels.size, groups.size)
        for (group in groups) {
            assertFalse(group.isMultiTier)
            assertNull(group.backendBadge)
        }
    }

    @Test
    fun gsqRcoMapsToMaxIqChipResourceAndEveryMultiTierEntryHasResourceKey() {
        val npuChat = ModelInfo.availableModelsFor(RuntimeBackend.NPU_HEXAGON).filter { !it.isImage }
        val groups = ModelFamilyGroup.group(npuChat)
        for (group in groups.filter { it.isMultiTier }) {
            for (tier in group.tiers) {
                assertNotNull(
                    "Missing tier chip label resource for ${tier.id}",
                    ModelFamilyGroup.tierLabelResNameFor(tier)
                )
            }
        }

        val iq2 = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b-iq2-nl-g16", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_iq2_pure_npu", ModelFamilyGroup.tierLabelResNameFor(iq2))

        val mix23 = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b-mix23", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_mix23_pure_npu", ModelFamilyGroup.tierLabelResNameFor(mix23))

        val iq3 = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b-iq3-nl-g16", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_iq3_pure_npu", ModelFamilyGroup.tierLabelResNameFor(iq3))

        val iq4 = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b-iq4-nl", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_iq4_pure_npu", ModelFamilyGroup.tierLabelResNameFor(iq4))

        val iq5 = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b-iq5-nl-g16", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_iq5_pure_npu", ModelFamilyGroup.tierLabelResNameFor(iq5))

        val mc5Q3k = requireNotNull(ModelInfo.findModelFor("minicpm5-15b-a2.5b-q3k-compact", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_q3k_fast", ModelFamilyGroup.tierLabelResNameFor(mc5Q3k))

        val mc5Q40 = requireNotNull(ModelInfo.findModelFor("minicpm5-15b-a2.5b-q40", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_q40_high", ModelFamilyGroup.tierLabelResNameFor(mc5Q40))
    }

    @Test
    fun retiredQwen4TiersMergeIntoQwen4CardOnlyWhenInstalledAndUnmappedRetiredStayIsolated() {
        // Without installed retired weights, Qwen4 card only shows the 5 active Pure-NPU tiers.
        val activeOnlyNpu = ModelInfo.availableModelsFor(
            backend = RuntimeBackend.NPU_HEXAGON,
            includeInstalledRetired = { false },
        ).filter { !it.isImage }
        val activeOnlyGroups = ModelFamilyGroup.group(activeOnlyNpu)
        val qwen4Clean = activeOnlyGroups.first { it.familyId == "qwen4-35b-a3b" }
        assertEquals(5, qwen4Clean.tiers.size)
        assertFalse(qwen4Clean.tiers.any { it.retired })

        // When retired Qwen4 weights exist on disk, they fold into the Qwen4 card after the active tiers.
        val allNpu = ModelInfo.availableModelsFor(
            backend = RuntimeBackend.NPU_HEXAGON,
            includeInstalledRetired = { true },
        ).filter { !it.isImage }
        val groups = ModelFamilyGroup.group(allNpu)

        val qwen4Merged = groups.first { it.familyId == "qwen4-35b-a3b" }
        assertEquals("Qwen4-35B-A3B", qwen4Merged.title)
        assertEquals("NPU", qwen4Merged.backendBadge)
        assertEquals(10, qwen4Merged.tiers.size)
        assertTrue(qwen4Merged.tiers.take(5).none { it.retired })
        assertTrue(qwen4Merged.tiers.drop(5).all { it.retired })

        val expectedRetiredRes = mapOf(
            "qwen4-35b-a3b-q2k" to "model_tier_q2k_retired",
            "qwen4-35b-a3b" to "model_tier_q3k_retired",
            "qwen4-35b-a3b-q40" to "model_tier_q40_retired",
            "qwen4-35b-a3b-gsq-rco-q3k" to "model_tier_gsq_rco_retired",
            "qwen4-35b-a3b-q4k" to "model_tier_q4k_retired",
        )
        for ((retiredId, expectedRes) in expectedRetiredRes) {
            assertFalse(
                "Retired Qwen4 tier $retiredId must not create a separate card",
                groups.any { it.familyId == "retired:$retiredId" }
            )
            val tier = qwen4Merged.tiers.first { it.id == retiredId }
            assertTrue(tier.retired)
            assertEquals(expectedRes, ModelFamilyGroup.tierLabelResNameFor(tier))
        }

        // Active READY tier beats retired READY tier when neither is selected/pinned.
        val bothReady = mapOf(
            "qwen4-35b-a3b-iq3-nl-g16" to ModelRowUi(state = ModelRowState.READY),
            "qwen4-35b-a3b" to ModelRowUi(state = ModelRowState.READY),
        )
        assertEquals(
            "qwen4-35b-a3b-iq3-nl-g16",
            ModelFamilyGroup.resolveActiveTier(qwen4Merged, null, "other-model", bothReady).id
        )

        // When ONLY a retired tier is READY (no active tier downloaded/selected/pinned), focus it.
        val retiredOnlyReady = mapOf(
            "qwen4-35b-a3b" to ModelRowUi(state = ModelRowState.READY),
        )
        assertEquals(
            "qwen4-35b-a3b",
            ModelFamilyGroup.resolveActiveTier(qwen4Merged, null, "other-model", retiredOnlyReady).id
        )

        // When the currently selected model is an installed retired tier, focus it inside the Qwen4 card.
        assertEquals(
            "qwen4-35b-a3b",
            ModelFamilyGroup.resolveActiveTier(qwen4Merged, null, "qwen4-35b-a3b", bothReady).id
        )

        // Installed legacy and current Q2_K packages must have distinct chips on CPU and GPU.
        for (backend in listOf(RuntimeBackend.GPU_VULKAN, RuntimeBackend.CPU)) {
            val nonNpuModels = ModelInfo.availableModelsFor(
                backend = backend,
                includeInstalledRetired = { true },
            ).filter { !it.isImage }
            val qwen4Std = ModelFamilyGroup.group(nonNpuModels).first { it.familyId == "qwen4-35b-a3b" }
            assertEquals(2, qwen4Std.tiers.size)
            val activeStd = qwen4Std.tiers[0]
            val retiredStd = qwen4Std.tiers[1]
            assertFalse(activeStd.retired)
            assertTrue(retiredStd.retired)
            assertEquals("model_tier_q2k_fast", ModelFamilyGroup.tierLabelResNameFor(activeStd))
            assertEquals("model_tier_q2k_retired", ModelFamilyGroup.tierLabelResNameFor(retiredStd))
        }

        // Unmapped future retired models still stay isolated under retired:<id>.
        val legacy = ModelInfo.RETIRED_MODELS.first().weights as ExternalMoEPackage
        val unmappedRetired = ModelInfo(
            singleModel("legacy-unmapped-model", "Legacy Unmapped", legacy.copy(tier = null)).copy(retired = true),
            RuntimeBackend.NPU_HEXAGON,
        )
        val withUnmapped = ModelFamilyGroup.group(activeOnlyNpu + unmappedRetired)
        val isolated = withUnmapped.first { it.familyId == "retired:legacy-unmapped-model" }
        assertFalse(isolated.isMultiTier)
        assertNull(isolated.backendBadge)
        assertNull(ModelFamilyGroup.tierLabelResNameFor(isolated.tiers.single()))
    }

    @Test
    fun resolveActiveTierFollowsStrictPriorityOrder() {
        val qwen4 = ModelFamilyGroup.group(
            ModelInfo.availableModelsFor(RuntimeBackend.NPU_HEXAGON).filter { !it.isImage }
        ).first { it.familyId == "qwen4-35b-a3b" }

        // 6. Default fallback when no pin, no selection, nothing downloaded -> first tier (Pure-NPU IQ2)
        assertEquals(
            "qwen4-35b-a3b-iq2-nl-g16",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", emptyMap()).id
        )

        // 5. Downloaded (READY or UPDATE_AVAILABLE) beats default
        val downloadedStates = mapOf(
            "qwen4-35b-a3b-iq4-nl" to ModelRowUi(state = ModelRowState.READY),
        )
        assertEquals(
            "qwen4-35b-a3b-iq4-nl",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", downloadedStates).id
        )

        val updateStates = mapOf(
            "qwen4-35b-a3b-iq5-nl-g16" to ModelRowUi(state = ModelRowState.UPDATE_AVAILABLE),
        )
        assertEquals(
            "qwen4-35b-a3b-iq5-nl-g16",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", updateStates).id
        )

        // 4. Running tier beats READY tier
        val runningStates = mapOf(
            "qwen4-35b-a3b-iq2-nl-g16" to ModelRowUi(state = ModelRowState.READY),
            "qwen4-35b-a3b-iq4-nl" to ModelRowUi(state = ModelRowState.READY, running = true),
        )
        assertEquals(
            "qwen4-35b-a3b-iq4-nl",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", runningStates).id
        )

        // 3. DOWNLOADING tier beats running tier
        val downloadingStates = runningStates + (
            "qwen4-35b-a3b-iq5-nl-g16" to ModelRowUi(state = ModelRowState.DOWNLOADING, fraction = 0.42f)
        )
        assertEquals(
            "qwen4-35b-a3b-iq5-nl-g16",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", downloadingStates).id
        )

        // 2. Selected model beats DOWNLOADING tier
        assertEquals(
            "qwen4-35b-a3b-mix23",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "qwen4-35b-a3b-mix23", downloadingStates).id
        )

        // 1. Explicit user pin beats selected model
        assertEquals(
            "qwen4-35b-a3b-iq2-nl-g16",
            ModelFamilyGroup.resolveActiveTier(
                qwen4,
                pinnedTierId = "qwen4-35b-a3b-iq2-nl-g16",
                selectedModelId = "qwen4-35b-a3b-mix23",
                states = downloadingStates,
            ).id
        )

        // Stale pin (id not in family) cleanly falls through to selected model
        assertEquals(
            "qwen4-35b-a3b-mix23",
            ModelFamilyGroup.resolveActiveTier(
                qwen4,
                pinnedTierId = "nonexistent-tier",
                selectedModelId = "qwen4-35b-a3b-mix23",
                states = downloadingStates,
            ).id
        )
    }

    @Test
    fun chipLabelsAndBackendBadgesFormatCleanly() {
        assertEquals("满血高智", ModelFamilyGroup.formatChipLabel("满血高智", ModelRowState.NOT_DOWNLOADED))
        assertEquals("满血高智 ✓", ModelFamilyGroup.formatChipLabel("满血高智", ModelRowState.READY))
        assertEquals("满血高智 ↑", ModelFamilyGroup.formatChipLabel("满血高智", ModelRowState.UPDATE_AVAILABLE))
        assertEquals("满血高智 ↓", ModelFamilyGroup.formatChipLabel("满血高智", ModelRowState.DOWNLOADING))
        assertEquals("满血高智 ⏸", ModelFamilyGroup.formatChipLabel("满血高智", ModelRowState.PAUSED))

        assertEquals("NPU", ModelInfo.DEFAULT_MODEL.backendBadge)
        assertEquals("GPU", ModelInfo.findModelFor(ModelInfo.DEFAULT_MODEL.id, RuntimeBackend.GPU_VULKAN)?.backendBadge)
        assertEquals("CPU", ModelInfo.defaultModelFor(RuntimeBackend.CPU).backendBadge)
        assertNull(ModelInfo.findModelFor("qwen3-vl-4b-instruct", RuntimeBackend.NPU_HEXAGON)?.backendBadge)
    }

    @Test
    fun isRowLocallyPresentOnlyForUsableLocalWeights() {
        assertTrue(ModelFamilyGroup.isRowLocallyPresent(ModelRowState.READY))
        assertTrue(ModelFamilyGroup.isRowLocallyPresent(ModelRowState.UPDATE_AVAILABLE))
        assertTrue(ModelFamilyGroup.isRowLocallyPresent(ModelRowState.NOT_DOWNLOADED, running = true))
        assertFalse(ModelFamilyGroup.isRowLocallyPresent(ModelRowState.NOT_DOWNLOADED))
        assertFalse(ModelFamilyGroup.isRowLocallyPresent(ModelRowState.PAUSED))
        assertFalse(ModelFamilyGroup.isRowLocallyPresent(ModelRowState.DOWNLOADING))
    }

    @Test
    fun localFirstFamilySortingIsStableAndMatchesDisplayedTier() {
        val groups = listOf(
            ModelFamilyGroup("g-a", "A", null, listOf(testModel("a1"))),
            ModelFamilyGroup("g-b", "B", null, listOf(testModel("b1"), testModel("b2"))),
            ModelFamilyGroup("g-c", "C", null, listOf(testModel("c1"))),
            ModelFamilyGroup("g-d", "D", null, listOf(testModel("d1"))),
        )
        val states = mapOf(
            "b2" to ModelRowUi(state = ModelRowState.READY),
            "c1" to ModelRowUi(state = ModelRowState.UPDATE_AVAILABLE),
            "d1" to ModelRowUi(state = ModelRowState.PAUSED),
        )

        // Without pins/selection: b (via READY b2, index 1) then c (UPDATE_AVAILABLE, index 2)
        // come first, followed by non-local a (index 0) then d (index 3) in stable order.
        val sorted = ModelFamilyGroup.sortFamiliesLocalFirst(
            groups = groups,
            selectedModelId = "",
            states = states,
        )
        assertEquals(listOf("g-b", "g-c", "g-a", "g-d"), sorted.map { it.familyId })

        // Pinning an un-downloaded tier b1 on family b makes displayed tier not local -> moves b down.
        val pinned = ModelFamilyGroup.sortFamiliesLocalFirst(
            groups = groups,
            selectedModelId = "",
            states = states,
            pinnedTierByFamily = mapOf("g-b" to "b1"),
        )
        assertEquals(listOf("g-c", "g-a", "g-b", "g-d"), pinned.map { it.familyId })

        // Loading a local model (running=true) also counts as local-present.
        val runningState = mapOf("a1" to ModelRowUi(state = ModelRowState.NOT_DOWNLOADED, running = true))
        val withRunning = ModelFamilyGroup.sortFamiliesLocalFirst(
            groups = groups,
            selectedModelId = "a1",
            states = runningState,
        )
        assertEquals("g-a", withRunning.first().familyId)
    }

    @Test
    fun flatModelListSortsLocalFirstPreservingRelativeOrder() {
        val models = listOf(
            testModel("catalog-1"),
            testModel("local-1"),
            testModel("catalog-2"),
            testModel("local-2"),
            testModel("catalog-3"),
        )
        val localIds = setOf("local-1", "local-2")
        val sorted = ModelFamilyGroup.sortModelsLocalFirst(models) { it.id in localIds }
        assertEquals(
            listOf("local-1", "local-2", "catalog-1", "catalog-2", "catalog-3"),
            sorted.map { it.id },
        )
        // All non-local: order unchanged.
        assertEquals(models, ModelFamilyGroup.sortModelsLocalFirst(models) { false })
    }

    private fun testModel(id: String) = ModelInfo(
        singleModel(
            id,
            id,
            StandardGgufPackage(
                quant = "Q4_K_M",
                description = ModelDescriptionKey.LOCAL,
                gguf = PackageFile("$id.gguf"),
                source = ModelSource(),
                backends = RuntimeBackend.entries.toSet(),
            ),
        ),
        RuntimeBackend.CPU,
    )

    @Test
    fun tierAndCardSelectionPolicyCommitsNonRetiredAndReadyRetiredModels() {
        val activeModel = ModelInfo.availableModelsFor(RuntimeBackend.NPU_HEXAGON)
            .first { !it.isImage && !it.retired }
        val retiredModel = ModelInfo.availableModelsFor(
            RuntimeBackend.NPU_HEXAGON,
            includeInstalledRetired = { true },
        ).first { !it.isImage && it.retired }

        // Clicking any non-retired tier chip (downloaded or not) commits selection so
        // the card and chip purple border consistently follow the user's tap.
        for (state in ModelRowState.entries) {
            assertTrue(
                "Expected non-retired model in state $state to commit selection",
                ModelAdapter.shouldCommitSelectionOnClick(activeModel, state),
            )
        }

        // Retired tiers can only be selected when already fully present on disk.
        assertTrue(ModelAdapter.shouldCommitSelectionOnClick(retiredModel, ModelRowState.READY))
        assertFalse(ModelAdapter.shouldCommitSelectionOnClick(retiredModel, ModelRowState.NOT_DOWNLOADED))
        assertFalse(ModelAdapter.shouldCommitSelectionOnClick(retiredModel, ModelRowState.PAUSED))
        assertFalse(ModelAdapter.shouldCommitSelectionOnClick(retiredModel, ModelRowState.DOWNLOADING))
        assertFalse(ModelAdapter.shouldCommitSelectionOnClick(retiredModel, ModelRowState.UPDATE_AVAILABLE))
    }
}
