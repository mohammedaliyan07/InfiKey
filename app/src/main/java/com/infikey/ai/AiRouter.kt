package com.infikey.ai

import android.content.Context
import android.util.Log
import com.infikey.prefs.Prefs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Multi-model router.
 *  FAST tier  → default small on-device model (LFM2.5-1.2B) or active cloud
 *  DEEP tier  → user's chosen deep engine: an imported big GGUF, or a cloud endpoint
 */
class AiRouter(private val context: Context) {

    enum class Tier { FAST, DEEP }

    private val prefs = context.getSharedPreferences("infikey", Context.MODE_PRIVATE)
    private val cfg = Prefs(context)
    val models = ModelManager(context)

    private val endpoints = EndpointStore(
        { prefs.getString("cloud_endpoints", "[]") ?: "[]" },
        { prefs.edit().putString("cloud_endpoints", it).apply() }
    )

    @Volatile
    private var fastEngine: OnDeviceEngine? = null

    @Volatile
    private var deepEngine: AiEngine? = null

    /** Engine with a generation in flight right now — [cancelActive] stops it. */
    @Volatile
    private var activeEngine: AiEngine? = null

    var currentModelPath: String = prefs.getString("active_model_path", "") ?: ""
        private set

    /** One load at a time: two parallel llama.cpp loads exhaust the heap. */
    private val loadLock = Mutex()

    /** Loads an on-device model (any GGUF). Unloads previous FIRST: holding
     *  two models + contexts at once OOM-kills phones at the moment of 'load'.
     *  If the new load fails, the previous model is brought back so the user
     *  isn't left with nothing loaded. */
    suspend fun loadOnDevice(path: String, ctxSize: Int = 2048, gpuLayers: Int = 0): Boolean =
        loadLock.withLock { load(path, ctxSize, gpuLayers) }

    /** Reloads the last used model when the process was restarted since it
     *  was loaded — the IME is killed constantly, and "No AI loaded" right
     *  after reopening a panel is simply the saved model never coming back. */
    suspend fun ensureLoaded() = loadLock.withLock {
        val mode = prefs.getString("ai_mode", "auto")
        val path = currentModelPath
        if (fastEngine == null && mode != "cloud" && path.isNotEmpty() && File(path).isFile) {
            runCatching { load(path, 2048, 0) }.onFailure { Log.w(TAG, "model reload failed", it) }
        }
        Unit
    }

    private suspend fun load(path: String, ctxSize: Int, gpuLayers: Int): Boolean {
        // #7: unload the old model before loading the new one so two GGUFs
        // are never resident together (peak RAM ~2x a single model).
        val oldPath = currentModelPath
        fastEngine?.unload()
        fastEngine = null
        val engine = OnDeviceEngine(path, ctxSize, gpuLayers = gpuLayers)
        if (engine.load()) {
            fastEngine = engine
            currentModelPath = path
            prefs.edit().putString("active_model_path", path).apply()
            return true
        }
        engine.unload()
        currentModelPath = ""
        prefs.edit().putString("active_model_path", "").apply()
        if (oldPath.isNotEmpty() && oldPath != path) {
            val fallback = OnDeviceEngine(oldPath, ctxSize)
            if (fallback.load()) {
                fastEngine = fallback
                currentModelPath = oldPath
                prefs.edit().putString("active_model_path", oldPath).apply()
            }
        }
        return false
    }

    fun isModelLoaded(): Boolean = fastEngine?.isReady == true

    /** Frees memory when the loaded model file is deleted from disk. */
    fun unloadIfCurrent(path: String) {
        if (currentModelPath == path) {
            fastEngine?.unload()
            fastEngine = null
            currentModelPath = ""
            prefs.edit().putString("active_model_path", "").apply()
        }
    }

    fun setDeepEngine(engine: AiEngine) { deepEngine = engine }

    fun setDeepCloud(endpointId: String) {
        endpoints.active(endpointId)?.let { setDeepEngine(CloudEngine(it)) }
    }

    fun activeCloud(): CloudEndpoint? {
        // any-site cloud API (#55): endpoints vanish when the toggle is off.
        // Never fall back to the first endpoint — a user who hasn't chosen one
        // must not have their text sent somewhere they didn't pick.
        if (!cfg.feature("cloud_any")) return null
        val id = prefs.getString("active_cloud_endpoint", "") ?: ""
        return endpoints.active(id)
    }

    fun engineFor(tier: Tier): AiEngine? {
        val mode = prefs.getString("ai_mode", "auto") ?: "auto"
        // fully offline mode (#59): airplane-proof — cloud engines never answer
        if (mode == "offline" || cfg.feature("offline_mode")) return fastEngine
        if (mode == "cloud") return activeCloud()?.let { CloudEngine(it) }
        return when (tier) {
            Tier.FAST -> fastEngine ?: activeCloud()?.let { CloudEngine(it) }
            // multi-model routing (#53): off → every tier runs the fast engine
            Tier.DEEP -> if (!cfg.feature("multi_model_router")) fastEngine
                else deepEngine ?: (if (prefs.getBoolean("deep_prefer_ondevice", false)) fastEngine
                    else activeCloud()?.let { CloudEngine(it) })
        }
    }

    suspend fun chat(
        tier: Tier,
        messages: List<ChatMessage>,
        opts: GenOptions = GenOptions()
    ): Result<String> = runCatching {
        val engine = engineFor(tier)
            ?: throw IllegalStateException("no AI engine available — load a model or add a cloud API")
        activeEngine = engine
        try {
            val out = engine.chat(messages, opts)
            logAi(engine, out.length)
            out
        } finally {
            if (activeEngine === engine) activeEngine = null
        }
    }

    /** AI transparency log (#57): record every AI send, on-device or cloud. */
    private fun logAi(engine: AiEngine, chars: Int) {
        if (cfg.aiLogEnabled) cfg.appendAiLog(if (engine.id.startsWith("cloud")) "cloud" else "device", chars)
    }

    /**
     * Streaming chat used by the AI panel. Streams whatever the engine can
     * deliver; falls back to one-shot chat for engines without streaming.
     */
    suspend fun streamChat(
        messages: List<ChatMessage>,
        tone: String,
        fieldHint: String,
        onPartial: (String) -> Unit
    ): String {
        val engine = engineFor(Tier.FAST) ?: engineFor(Tier.DEEP)
            ?: throw IllegalStateException("no AI engine — load a model or add a cloud API")
        activeEngine = engine
        try {
            val sb = StringBuilder()
            engine.stream(messages, GenOptions(maxTokens = 600)) { token ->
                sb.append(token)
                onPartial(sb.toString())
            }
            logAi(engine, sb.length)
            return sb.toString()
        } finally {
            if (activeEngine === engine) activeEngine = null
        }
    }

    /** Stops the in-flight generation (AI panel closed). For cloud engines this
     *  disconnects the socket immediately instead of letting it read for 90 s. */
    fun cancelActive() {
        runCatching { activeEngine?.cancel() }
    }

    fun unloadAll() {
        fastEngine?.unload()
        fastEngine = null
    }

    companion object { const val TAG = "AiRouter" }
}
