package com.mobiinfer.demo

import android.content.Context
import android.util.Log
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Scans the currently active model directory for user-supplied GGUF files and
 * exposes them as dynamic [ModelInfo] entries.
 *
 * - Built-in model payload paths are skipped so catalog models are never
 *   duplicated by scan results.
 * - mmproj / projector files, hidden directories, and reserved app folders
 *   (`shared`, `tmp`, `cache`) are ignored.
 * - Metadata is cached by (path, size, mtime) and the resulting list is
 *   persisted so a selected scanned model can still be resolved during cold
 *   start before the first asynchronous filesystem scan finishes.
 */
object ScannedModelRegistry {
    private const val TAG = "ScannedModelRegistry"
    private const val PREFS_NAME = "scanned_models"
    private const val KEY_SNAPSHOT_JSON = "snapshot_json"
    private const val KEY_SNAPSHOT_MODE = "snapshot_storage_mode"

    internal const val MAX_SCAN_DEPTH = 4
    private val RESERVED_DIR_NAMES = setOf("shared", "tmp", "cache", ".trash")
    private const val METADATA_CACHE_LIMIT = 512

    private val quantRegex = Regex(
        "(?i)(?:UD[-_])?(?:IQ\\d+_[A-Z0-9_]+|Q\\d+_K(?:_[A-Z0-9]+)?|Q\\d+_\\d+|BF16|F16|F32)"
    )

    /** Friendlier names for well-known local files whose GGUF metadata is sparse. */
    private val preferredDisplayNames = mapOf(
        "qwen3-5-4b-q4_k_m.gguf" to "Qwen3.5-4B",
        "qwen3.5-9b-ud-q4_k_xl.gguf" to "Qwen3.5-9B",
    )

    private data class MetadataCacheEntry(
        val size: Long,
        val lastModified: Long,
        val metadata: GgufMetadataReader.Metadata,
    )

    private val metadataCache = ConcurrentHashMap<String, MetadataCacheEntry>()

    @Volatile
    private var models: List<ModelInfo> = emptyList()

    /** Current scanned snapshot (in-memory, cheap main-thread read). */
    fun models(): List<ModelInfo> = models

    fun findById(modelId: String?): ModelInfo? {
        if (modelId.isNullOrBlank()) return null
        return models.firstOrNull { it.id == modelId }
    }

    fun availableModelsFor(backend: RuntimeBackend): List<ModelInfo> =
        models.filter { it.isSupportedOn(backend) }.map { it.resolvedForBackend(backend) }

    internal fun replaceModelsForTesting(list: List<ModelInfo>) {
        models = list
    }

    internal fun clearMetadataCacheForTesting() {
        metadataCache.clear()
    }

    /**
     * Loads the persisted scan snapshot written by the previous successful
     * [refresh]. Only applies when it matches the currently effective storage
     * mode so switching between internal and public storage never shows stale
     * entries from the other root.
     */
    fun loadCached(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentMode = try {
            ModelStorage.effectiveModelStorageMode(appContext)
        } catch (_: Throwable) {
            ModelPrefsStore.MODEL_STORAGE_MODE_INTERNAL
        }
        val savedMode = prefs.getString(KEY_SNAPSHOT_MODE, null)
        if (savedMode == null || savedMode != currentMode) {
            models = emptyList()
            return
        }
        val json = prefs.getString(KEY_SNAPSHOT_JSON, null) ?: run {
            models = emptyList()
            return
        }
        models = try {
            parseSnapshot(json)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Performs a full filesystem scan of the active model directory. Safe to
     * call from a background/IO dispatcher only.
     */
    @Synchronized
    fun refresh(context: Context): List<ModelInfo> {
        val appContext = context.applicationContext
        val root = ModelStorage.modelDirFile(appContext)
        val scanned = try {
            scanRoot(root, builtinManagedRelativePaths())
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to scan local models under ${root.absolutePath}: ${t.message}")
            emptyList()
        }
        Log.i(TAG, "Scanned ${scanned.size} local GGUF model(s) under ${root.absolutePath}")
        models = scanned
        persistSnapshot(appContext, scanned)
        return scanned
    }

    /**
     * Pure filesystem scan entry point. Returns dynamic [ModelInfo] entries for
     * every standalone `.gguf` file under [root] (up to [MAX_SCAN_DEPTH]),
     * excluding reserved paths and built-in payload paths.
     */
    internal fun scanRoot(
        root: File,
        reservedRelativePaths: Set<String> = emptySet(),
    ): List<ModelInfo> {
        if (!root.isDirectory) return emptyList()
        val rootCanonical = try {
            root.canonicalFile
        } catch (_: Throwable) {
            return emptyList()
        }
        val rootPrefix = rootCanonical.absolutePath.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        val candidates = ArrayList<Pair<File, String>>()

        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(rootCanonical to 0)
        while (queue.isNotEmpty()) {
            val (dir, depth) = queue.removeFirst()
            if (depth > MAX_SCAN_DEPTH) continue
            val children = try {
                dir.listFiles()
            } catch (_: Throwable) {
                null
            } ?: continue
            for (child in children.sortedBy { it.name }) {
                val name = child.name
                if (name.isBlank() || name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (depth >= MAX_SCAN_DEPTH) continue
                    if (name in RESERVED_DIR_NAMES) continue
                    queue.add(child to depth + 1)
                    continue
                }
                if (!child.isFile) continue
                if (!name.endsWith(".gguf", ignoreCase = true)) continue
                if (name.lowercase(Locale.US).startsWith("mmproj")) continue
                if (name.endsWith(".part", ignoreCase = true) || name.endsWith(".tmp", ignoreCase = true)) continue
                if (child.length() <= 0L) continue
                val canonical = try {
                    child.canonicalFile
                } catch (_: Throwable) {
                    continue
                }
                val canonicalPath = canonical.absolutePath
                if (canonicalPath != rootCanonical.absolutePath && !canonicalPath.startsWith(rootPrefix)) continue
                val relative = canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/')
                if (relative.isBlank() || relative in reservedRelativePaths) continue
                candidates.add(canonical to relative)
            }
        }

        candidates.sortBy { it.second }
        return candidates.map { (file, relative) -> buildScannedModel(file, relative) }
    }

    private fun buildScannedModel(file: File, relativePath: String): ModelInfo {
        val size = file.length()
        val modified = file.lastModified()
        val cacheKey = file.absolutePath
        val meta = metadataCache[cacheKey]?.takeIf { it.size == size && it.lastModified == modified }?.metadata
            ?: GgufMetadataReader.read(file).also { parsed ->
                val metadata = parsed ?: GgufMetadataReader.Metadata()
                if (metadataCache.size >= METADATA_CACHE_LIMIT) metadataCache.clear()
                metadataCache[cacheKey] = MetadataCacheEntry(size, modified, metadata)
            }
            ?: GgufMetadataReader.Metadata()

        val architecture = meta.architecture?.lowercase(Locale.US)
        val quant = extractQuant(file.name)
        val baseName = preferredDisplayNames[file.name.lowercase(Locale.US)]
            ?: meta.name
            ?: meta.basename
            ?: file.nameWithoutExtension
        val trimmedBase = baseName.trim()
        val displayName = when {
            quant.isNotEmpty() && !trimmedBase.contains(quant, ignoreCase = true) ->
                "$trimmedBase ($quant, Local)"
            else -> "$trimmedBase (Local)"
        }
        val description = buildString {
            append("Local GGUF")
            append(" · ").append(architecture ?: "unknown")
            if (quant.isNotEmpty()) append(" · ").append(quant)
            append(" · ").append(formatSize(size))
        }
        val id = "local-" + shortHash(relativePath)
        return ModelInfo(
            id = id,
            displayName = displayName,
            descriptionResName = description,
            ggufFileName = file.name,
            ggufBytes = size,
            storageDirName = id,
            quant = quant,
            architecture = architecture,
            supportsThinkingFromMetadata = meta.supportsThinking,
            localRelativePath = relativePath,
        )
    }

    internal fun builtinManagedRelativePaths(): Set<String> {
        val names = LinkedHashSet<String>()
        fun addPayload(dirName: String, fileName: String?) {
            val cleaned = fileName?.trim()?.replace('\\', '/')
            if (cleaned.isNullOrEmpty()) return
            names += "$dirName/$cleaned"
        }
        fun addModel(model: ModelInfo) {
            val dir = model.effectiveDirName
            addPayload(dir, model.ggufFileName)
            addPayload(dir, model.mmprojFileName)
            addPayload(dir, model.draftFileName)
            addPayload(dir, model.acousticFileName)
            model.standardVariant?.let { std ->
                val stdDir = "${model.id}-std"
                addPayload(stdDir, std.ggufFileName)
                addPayload(stdDir, std.mmprojFileName)
            }
        }
        for (model in ModelInfo.ALL_KNOWN_MODELS) addModel(model)
        return names
    }

    internal fun extractQuant(fileName: String): String {
        val base = fileName.substringBeforeLast('.', fileName)
        val match = quantRegex.findAll(base).lastOrNull() ?: return ""
        return match.value.uppercase(Locale.US)
    }

    internal fun formatSize(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> String.format(Locale.US, "%.2f GB", bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
        bytes >= 1_000L -> String.format(Locale.US, "%.1f KB", bytes / 1_000.0)
        else -> "$bytes B"
    }

    private fun shortHash(value: String): String {
        val digest = try {
            MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        } catch (_: Throwable) {
            return value.hashCode().toUInt().toString(16).padStart(8, '0')
        }
        val hex = StringBuilder(10)
        for (i in 0 until 5) {
            val b = digest[i].toInt() and 0xFF
            hex.append("0123456789abcdef"[b ushr 4])
            hex.append("0123456789abcdef"[b and 0x0F])
        }
        return hex.toString()
    }

    private fun persistSnapshot(context: Context, list: List<ModelInfo>) {
        try {
            val array = JSONArray()
            for (model in list) {
                array.put(JSONObject().apply {
                    put("id", model.id)
                    put("displayName", model.displayName)
                    put("descriptionResName", model.descriptionResName)
                    put("ggufFileName", model.ggufFileName)
                    put("localRelativePath", model.localRelativePath ?: "")
                    put("ggufBytes", model.ggufBytes ?: 0L)
                    put("quant", model.quant)
                    put("architecture", model.architecture ?: "")
                    put("supportsThinking", model.supportsThinkingFromMetadata)
                })
            }
            val mode = ModelStorage.effectiveModelStorageMode(context)
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val json = array.toString()
            if (prefs.getString(KEY_SNAPSHOT_JSON, null) == json &&
                prefs.getString(KEY_SNAPSHOT_MODE, null) == mode
            ) {
                return
            }
            prefs.edit()
                .putString(KEY_SNAPSHOT_JSON, json)
                .putString(KEY_SNAPSHOT_MODE, mode)
                .apply()
        } catch (_: Throwable) {
            // Snapshot persistence is a cold-start convenience only; scan
            // results remain available in memory even if writing fails.
        }
    }

    private fun parseSnapshot(json: String): List<ModelInfo> {
        val array = JSONArray(json)
        val result = ArrayList<ModelInfo>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
            val relativePath = obj.optString("localRelativePath").takeIf { it.isNotBlank() } ?: continue
            val fileName = obj.optString("ggufFileName").takeIf { it.isNotBlank() } ?: continue
            val displayName = obj.optString("displayName").takeIf { it.isNotBlank() } ?: fileName
            val description = obj.optString("descriptionResName").takeIf { it.isNotBlank() } ?: displayName
            result += ModelInfo(
                id = id,
                displayName = displayName,
                descriptionResName = description,
                ggufFileName = File(fileName).name,
                ggufBytes = obj.optLong("ggufBytes", 0L).takeIf { it > 0L },
                storageDirName = id,
                quant = obj.optString("quant"),
                architecture = obj.optString("architecture").takeIf { it.isNotBlank() },
                supportsThinkingFromMetadata = obj.optBoolean("supportsThinking", false),
                localRelativePath = relativePath,
            )
        }
        return result
    }
}