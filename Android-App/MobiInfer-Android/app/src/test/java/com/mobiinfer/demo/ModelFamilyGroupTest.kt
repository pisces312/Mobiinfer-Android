package com.mobiinfer.demo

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

        // 14 chat models collapse into 7 family cards in catalog order.
        assertEquals(
            listOf(
                "qwen4-35b-a3b",
                "qwen35-35b-a3b",
                "minicpm5-15b-a2.5b",
                "minicpm-v-4.7",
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
            listOf("qwen4-35b-a3b-q2k", "qwen4-35b-a3b", "qwen4-35b-a3b-q40", "qwen4-35b-a3b-gsq-rco-q3k"),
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

        // Single-tier models render without a chip bar or separate backend badge.
        for (single in groups.drop(4)) {
            assertFalse("${single.familyId} should be single-tier", single.isMultiTier)
            assertNull("${single.familyId} should not duplicate backend badge", single.backendBadge)
            assertEquals(single.tiers.single().displayName, single.title)
        }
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

        val gsq = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b-gsq-rco-q3k", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_max_iq", ModelFamilyGroup.tierLabelResNameFor(gsq))

        val q2k = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b-q2k", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_q2k_fast", ModelFamilyGroup.tierLabelResNameFor(q2k))

        val q3k = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_q3k_balanced", ModelFamilyGroup.tierLabelResNameFor(q3k))

        val q40 = requireNotNull(ModelInfo.findModelFor("qwen4-35b-a3b-q40", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_q40_high", ModelFamilyGroup.tierLabelResNameFor(q40))

        val mc5Q3k = requireNotNull(ModelInfo.findModelFor("minicpm5-15b-a2.5b-q3k-compact", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_q3k_fast", ModelFamilyGroup.tierLabelResNameFor(mc5Q3k))

        val mc5Q40 = requireNotNull(ModelInfo.findModelFor("minicpm5-15b-a2.5b-q40", RuntimeBackend.NPU_HEXAGON))
        assertEquals("model_tier_q40_high", ModelFamilyGroup.tierLabelResNameFor(mc5Q40))
    }

    @Test
    fun retiredModelsStayIsolatedAndNeverMergeIntoActiveFamilyChips() {
        val allNpu = ModelInfo.availableModelsFor(
            backend = RuntimeBackend.NPU_HEXAGON,
            includeInstalledRetired = { true },
        ).filter { !it.isImage }
        val groups = ModelFamilyGroup.group(allNpu)

        val qwen4Active = groups.first { it.familyId == "qwen4-35b-a3b" }
        assertFalse(qwen4Active.tiers.any { it.retired })
        assertEquals(4, qwen4Active.tiers.size)

        val qwen4Retired = groups.first { it.familyId == "retired:qwen4-35b-a3b-q4k" }
        assertFalse(qwen4Retired.isMultiTier)
        assertNull(qwen4Retired.backendBadge)
        assertTrue(qwen4Retired.tiers.single().retired)
        assertNull(ModelFamilyGroup.tierLabelResNameFor(qwen4Retired.tiers.single()))
    }

    @Test
    fun resolveActiveTierFollowsStrictPriorityOrder() {
        val qwen4 = ModelFamilyGroup.group(
            ModelInfo.availableModelsFor(RuntimeBackend.NPU_HEXAGON).filter { !it.isImage }
        ).first { it.familyId == "qwen4-35b-a3b" }

        // 6. Default fallback when no pin, no selection, nothing downloaded -> first tier (Q2_K)
        assertEquals(
            "qwen4-35b-a3b-q2k",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", emptyMap()).id
        )

        // 5. Downloaded (READY or UPDATE_AVAILABLE) beats default
        val downloadedStates = mapOf(
            "qwen4-35b-a3b-q40" to ModelRowUi(state = ModelRowState.READY),
        )
        assertEquals(
            "qwen4-35b-a3b-q40",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", downloadedStates).id
        )

        val updateStates = mapOf(
            "qwen4-35b-a3b-gsq-rco-q3k" to ModelRowUi(state = ModelRowState.UPDATE_AVAILABLE),
        )
        assertEquals(
            "qwen4-35b-a3b-gsq-rco-q3k",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", updateStates).id
        )

        // 4. Running tier beats READY tier
        val runningStates = mapOf(
            "qwen4-35b-a3b-q2k" to ModelRowUi(state = ModelRowState.READY),
            "qwen4-35b-a3b-q40" to ModelRowUi(state = ModelRowState.READY, running = true),
        )
        assertEquals(
            "qwen4-35b-a3b-q40",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", runningStates).id
        )

        // 3. DOWNLOADING tier beats running tier
        val downloadingStates = runningStates + (
            "qwen4-35b-a3b-gsq-rco-q3k" to ModelRowUi(state = ModelRowState.DOWNLOADING, fraction = 0.42f)
        )
        assertEquals(
            "qwen4-35b-a3b-gsq-rco-q3k",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "other-model", downloadingStates).id
        )

        // 2. Selected model beats DOWNLOADING tier
        assertEquals(
            "qwen4-35b-a3b",
            ModelFamilyGroup.resolveActiveTier(qwen4, null, "qwen4-35b-a3b", downloadingStates).id
        )

        // 1. Explicit user pin beats selected model
        assertEquals(
            "qwen4-35b-a3b-q2k",
            ModelFamilyGroup.resolveActiveTier(
                qwen4,
                pinnedTierId = "qwen4-35b-a3b-q2k",
                selectedModelId = "qwen4-35b-a3b",
                states = downloadingStates,
            ).id
        )

        // Stale pin (id not in family) cleanly falls through to selected model
        assertEquals(
            "qwen4-35b-a3b",
            ModelFamilyGroup.resolveActiveTier(
                qwen4,
                pinnedTierId = "nonexistent-tier",
                selectedModelId = "qwen4-35b-a3b",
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

        assertEquals("NPU", ModelFamilyGroup.extractBackendBadge("Qwen4-35B-A3B (Q2_K, NPU)"))
        assertEquals("GPU", ModelFamilyGroup.extractBackendBadge("Qwen4-35B-A3B (Q2_K, GPU)"))
        assertEquals("CPU", ModelFamilyGroup.extractBackendBadge("Qwen3-VL-4B (Q4_K_M, CPU)"))
        assertNull(ModelFamilyGroup.extractBackendBadge("Qwen3-VL-4B (Q4_K_M)"))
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
        id = id,
        displayName = id,
        descriptionResName = id,
        ggufFileName = "$id.gguf",
    )
}
