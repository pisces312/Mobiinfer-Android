package com.mobiinfer.demo

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannedModelRegistryTest {

    @Test
    fun ggufReaderReadsGeneralMetadataAndSkipsArrays() {
        val bytes = GgufBuilder()
            .addUint32("general.file_type", 17u)
            .addStringArray("tokenizer.ggml.tokens", listOf("<unk>", "hello", "world"))
            .addString("general.architecture", "qwen35")
            .addString("general.name", "Qwen3 8B Test")
            .addString("general.basename", "Qwen3-8B")
            .addString("tokenizer.chat_template", "{% if enable_thinking %}...{% endif %}")
            .addInt64("general.size_label", 8L)
            .build()
        val meta = GgufMetadataReader.read(bytes.inputStream())
        assertNotNull(meta)
        assertEquals("qwen35", meta!!.architecture)
        assertEquals("Qwen3 8B Test", meta.name)
        assertEquals("Qwen3-8B", meta.basename)
        assertTrue(meta.supportsThinking)
    }

    @Test
    fun ggufReaderRejectsInvalidMagic() {
        assertNull(GgufMetadataReader.read(byteArrayOf(1, 2, 3, 4, 5).inputStream()))
    }

    @Test
    fun extractQuantTagHandlesCommonNames() {
        assertEquals("Q4_K_M", ScannedModelRegistry.extractQuant("qwen3-5-4B-Q4_K_M.gguf"))
        assertEquals("UD-Q4_K_XL", ScannedModelRegistry.extractQuant("Qwen3.5-9B-UD-Q4_K_XL.gguf"))
        assertEquals("Q4_K_M", ScannedModelRegistry.extractQuant("qwen2.5-1.5b-instruct-q4_k_m.gguf"))
        assertEquals("Q8_0", ScannedModelRegistry.extractQuant("some-model-Q8_0.gguf"))
        assertEquals("", ScannedModelRegistry.extractQuant("plain-model.gguf"))
    }

    @Test
    fun scanRootFindsStandaloneModelsAndSkipsHelpersAndReservedPaths() {
        val root = Files.createTempDirectory("mobiinfer-scan-test").toFile()
        try {
            fun writeGguf(relative: String, arch: String, name: String, withThinking: Boolean = false) {
                val file = File(root, relative)
                file.parentFile?.mkdirs()
                file.writeBytes(
                    GgufBuilder()
                        .addString("general.architecture", arch)
                        .addString("general.name", name)
                        .apply {
                            if (withThinking) {
                                addString("tokenizer.chat_template", "{% if enable_thinking %}think{% endif %}")
                            }
                        }
                        .build()
                )
            }

            // Reserved built-in payload path (should be skipped via reserved set).
            writeGguf("gguf/qwen3-5-4B-Q4_K_M.gguf", "qwen35", "Qwen3.5-4B")
            // Standalone model in same folder as built-in: must be scanned.
            writeGguf("gguf/Qwen3-8B-Q4_K_M.gguf", "qwen35", "Qwen3 8B", withThinking = true)
            // Nested standalone model up to depth 4.
            writeGguf("custom/a/b/c/model-7b-q4_k_m.gguf", "llama", "Custom 7B")
            // Too deep (depth 5 directory).
            writeGguf("custom/a/b/c/d/too-deep.gguf", "llama", "Too Deep")
            // Helper / empty / partial / hidden / reserved directory files.
            writeGguf("custom/mmproj-f16.gguf", "clip", "mmproj")
            File(root, "custom/empty.gguf").writeBytes(ByteArray(0))
            File(root, "custom/download.gguf.tmp").writeText("tmp")
            writeGguf(".hidden/secret.gguf", "llama", "Secret")
            writeGguf("shared/shared-model.gguf", "llama", "Shared")
            writeGguf("cache/cached-model.gguf", "llama", "Cached")

            val reserved = setOf("gguf/qwen3-5-4B-Q4_K_M.gguf")
            val models = ScannedModelRegistry.scanRoot(root, reserved)
            val byPath = models.associateBy { it.localRelativePath }

            assertEquals(
                setOf("gguf/Qwen3-8B-Q4_K_M.gguf", "custom/a/b/c/model-7b-q4_k_m.gguf"),
                byPath.keys
            )
            assertFalse(byPath.values.any { it.ggufFileName.lowercase().startsWith("mmproj") })

            val qwen = byPath.getValue("gguf/Qwen3-8B-Q4_K_M.gguf")
            assertTrue(qwen.id.startsWith("local-"))
            assertEquals("Qwen3-8B-Q4_K_M.gguf", qwen.ggufFileName)
            assertEquals("gguf/Qwen3-8B-Q4_K_M.gguf", qwen.localRelativePath)
            assertEquals("qwen35", qwen.architecture)
            assertEquals("Q4_K_M", qwen.quant)
            assertTrue(qwen.displayName.contains("Qwen3 8B"))
            assertTrue(qwen.displayName.contains("Q4_K_M"))
            assertTrue(qwen.displayName.contains("Local"))
            assertTrue(qwen.supportsThinking)
            assertTrue(qwen.supportsThinkingFromMetadata)
            assertTrue(qwen.isHybridGdn)
            assertTrue(qwen.isTextOnly)
            assertFalse(qwen.hasRemoteSources)
            assertFalse(qwen.hasDirectUrls)
            assertTrue(qwen.ggufBytes!! > 0L)

            val custom = byPath.getValue("custom/a/b/c/model-7b-q4_k_m.gguf")
            assertEquals("llama", custom.architecture)
            assertFalse(custom.isHybridGdn)
            assertFalse(custom.supportsThinking)
            assertEquals("Q4_K_M", custom.quant)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun builtinReservedPathsCoverCatalogPayloadsButNotLocalGgufModels() {
        val reserved = ScannedModelRegistry.builtinManagedRelativePaths()
        assertTrue("qwen4-35b-a3b-q2k/models/qwen4-les-hexagon.gguf" in reserved)
        assertFalse("gguf/qwen3-5-4B-Q4_K_M.gguf" in reserved)
        assertFalse("Qwen3.5-9B-GGUF/Qwen3.5-9B-UD-Q4_K_XL.gguf" in reserved)
    }

    @Test
    fun scanRootFindsLocalQwen35GgufsThroughMetadataDerivedCapabilities() {
        val root = Files.createTempDirectory("mobiinfer-scan-qwen35").toFile()
        try {
            fun writeGguf(relative: String, name: String, withThinking: Boolean) {
                val file = File(root, relative)
                file.parentFile?.mkdirs()
                file.writeBytes(
                    GgufBuilder()
                        .addString("general.architecture", "qwen35")
                        .addString("general.name", name)
                        .apply {
                            if (withThinking) {
                                addString("tokenizer.chat_template", "{% if enable_thinking %}think{% endif %}")
                            }
                        }
                        .build()
                )
            }
            writeGguf("gguf/qwen3-5-4B-Q4_K_M.gguf", "Qwen3.5-4B", withThinking = false)
            writeGguf(
                "Qwen3.5-9B-GGUF/Qwen3.5-9B-UD-Q4_K_XL.gguf",
                "Qwen3.5-9B",
                withThinking = true
            )

            val models = ScannedModelRegistry.scanRoot(
                root,
                ScannedModelRegistry.builtinManagedRelativePaths()
            )
            val byPath = models.associateBy { it.localRelativePath }
            assertEquals(
                setOf(
                    "gguf/qwen3-5-4B-Q4_K_M.gguf",
                    "Qwen3.5-9B-GGUF/Qwen3.5-9B-UD-Q4_K_XL.gguf"
                ),
                byPath.keys
            )
            val q4 = byPath.getValue("gguf/qwen3-5-4B-Q4_K_M.gguf")
            assertEquals("Qwen3.5-4B (Q4_K_M, Local)", q4.displayName)
            assertEquals("Q4_K_M", q4.quant)
            assertTrue(q4.isHybridGdn)
            assertFalse(q4.supportsThinking)
            assertTrue(q4.isTextOnly)
            assertFalse(q4.hasRemoteSources)
            val q9 = byPath.getValue("Qwen3.5-9B-GGUF/Qwen3.5-9B-UD-Q4_K_XL.gguf")
            assertEquals("Qwen3.5-9B (UD-Q4_K_XL, Local)", q9.displayName)
            assertEquals("UD-Q4_K_XL", q9.quant)
            assertTrue(q9.isHybridGdn)
            assertTrue(q9.supportsThinking)
            assertTrue(q9.isTextOnly)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun scannedModelIsAvailableAndResolvableForBackend() {
        val scanned = ModelInfo(
            id = "local-test0001",
            displayName = "Qwen3 8B (Q4_K_M, Local)",
            descriptionResName = "Local GGUF",
            ggufFileName = "Qwen3-8B-Q4_K_M.gguf",
            ggufBytes = 1234L,
            storageDirName = "local-test0001",
            quant = "Q4_K_M",
            architecture = "qwen35",
            supportsThinkingFromMetadata = true,
            localRelativePath = "gguf/Qwen3-8B-Q4_K_M.gguf",
        )
        ScannedModelRegistry.replaceModelsForTesting(listOf(scanned))
        try {
            val available = ModelInfo.availableModelsFor(RuntimeBackend.CPU)
            assertTrue(available.any { it.id == scanned.id })
            assertTrue(available.any { it.id == scanned.id })

            val resolved = ModelInfo.findModelFor(scanned.id, RuntimeBackend.CPU)
            assertNotNull(resolved)
            assertEquals(scanned.id, resolved!!.id)
            assertEquals(scanned.localRelativePath, resolved.localRelativePath)
            assertTrue(resolved.displayName.contains("CPU"))

            val resolvedNpu = ModelInfo.findModelFor(scanned.id, RuntimeBackend.NPU_HEXAGON)
            assertEquals(scanned.id, resolvedNpu!!.id)
        } finally {
            ScannedModelRegistry.replaceModelsForTesting(emptyList())
        }
    }

    @Test
    fun legacyLocalCatalogSelectionResolvesToScannedModelByFileName() {
        val scanned = ModelInfo(
            id = "local-legacy9b",
            displayName = "Qwen3.5-9B (UD-Q4_K_XL, Local)",
            descriptionResName = "Local GGUF",
            ggufFileName = "Qwen3.5-9B-UD-Q4_K_XL.gguf",
            ggufBytes = 1234L,
            storageDirName = "local-legacy9b",
            quant = "UD-Q4_K_XL",
            architecture = "qwen35",
            supportsThinkingFromMetadata = true,
            localRelativePath = "Qwen3.5-9B-GGUF/Qwen3.5-9B-UD-Q4_K_XL.gguf",
        )
        ScannedModelRegistry.replaceModelsForTesting(listOf(scanned))
        try {
            val resolved = ModelInfo.findModelFor("qwen35-9b", RuntimeBackend.NPU_HEXAGON)
            assertNotNull(resolved)
            assertEquals("local-legacy9b", resolved!!.id)
            assertEquals("Qwen3.5-9B-UD-Q4_K_XL.gguf", resolved.ggufFileName)
        } finally {
            ScannedModelRegistry.replaceModelsForTesting(emptyList())
        }
    }

    /** Tiny little-endian GGUF v3 header/metadata writer for unit tests. */
    private class GgufBuilder {
        private val kvs = ArrayList<(ByteArrayOutputStream) -> Unit>()

        fun addString(key: String, value: String) = apply {
            kvs += { out ->
                writeString(out, key)
                writeUInt32(out, 8u)
                writeString(out, value)
            }
        }

        fun addStringArray(key: String, values: List<String>) = apply {
            kvs += { out ->
                writeString(out, key)
                writeUInt32(out, 9u)
                writeUInt32(out, 8u)
                writeUInt64(out, values.size.toLong())
                for (value in values) writeString(out, value)
            }
        }

        fun addUint32(key: String, value: UInt) = apply {
            kvs += { out ->
                writeString(out, key)
                writeUInt32(out, 4u)
                writeUInt32(out, value)
            }
        }

        fun addInt64(key: String, value: Long) = apply {
            kvs += { out ->
                writeString(out, key)
                writeUInt32(out, 11u)
                writeUInt64(out, value)
            }
        }

        fun build(): ByteArray {
            val out = ByteArrayOutputStream()
            out.write("GGUF".toByteArray(Charsets.US_ASCII))
            writeUInt32(out, 3u)
            writeUInt64(out, 0L)
            writeUInt64(out, kvs.size.toLong())
            for (kv in kvs) kv(out)
            return out.toByteArray()
        }

        private fun writeString(out: ByteArrayOutputStream, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            writeUInt64(out, bytes.size.toLong())
            out.write(bytes)
        }

        private fun writeUInt32(out: ByteArrayOutputStream, value: UInt) {
            out.write((value and 0xFFu).toInt())
            out.write(((value shr 8) and 0xFFu).toInt())
            out.write(((value shr 16) and 0xFFu).toInt())
            out.write(((value shr 24) and 0xFFu).toInt())
        }

        private fun writeUInt64(out: ByteArrayOutputStream, value: Long) {
            for (shift in 0 until 8) {
                out.write(((value shr (shift * 8)) and 0xFFL).toInt())
            }
        }
    }
}