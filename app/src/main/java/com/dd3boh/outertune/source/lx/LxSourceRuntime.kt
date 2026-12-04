package com.dd3boh.outertune.source.lx

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.util.Log
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceQualityKey
import com.dd3boh.outertune.constants.LxSourceScriptKey
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object LxSourceRuntime {
    private const val TAG = "LxSourceRuntime"
    private const val DEFAULT_QUALITY = "320k"
    private const val EXTRA_REQUEST_TIMEOUT_MS = 15_000L
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private lateinit var appContext: Context
    private val httpClient = OkHttpClient()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var context: QuickJSContext? = null
    private var loadedScriptHash: String? = null
    private var runtimeKey: String = ""

    /**
     * 当前音源脚本在 init 阶段声明的各平台可用音质。
     * 换源脚本后脚本会重新 init，这份声明随之更新，下载音质候选据此动态生成，不写死档位。
     */
    private val declaredQualities = ConcurrentHashMap<String, List<String>>()

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * 返回当前脚本声明的某音源可用音质（保持脚本给出的顺序）。
     * 脚本尚未声明或该音源未被声明时返回空列表，由调用方决定降级策略。
     */
    fun supportedQualities(source: String?): List<String> =
        source?.let { declaredQualities[it].orEmpty() }.orEmpty()

    /** 一档可下载音质：内部 quality 标识 + 可选大小（字节）。 */
    data class DownloadQuality(val quality: String, val sizeBytes: Long?)

    /**
     * 生成某首在线歌曲的下载音质候选。
     * 候选档位优先取当前脚本对该音源的声明（换源后自动同步），其次取歌曲搜索结果自带的音质，
     * 最后回退到通用四档。每档的大小尽量从搜索结果里带出，缺失则为 null（UI 显示“未知”）。
     */
    fun describeDownloadQualities(metadata: MediaMetadata): List<DownloadQuality> {
        val info = metadata.sourceData?.let { raw ->
            runCatching { lxJson.decodeFromString<LxMusicInfo>(raw) }.getOrNull()
        }
        val declared = supportedQualities(metadata.source)
        val fromSong = info?.meta?.qualitys.orEmpty().map { it.type }
            .plus(info?.meta?._qualitys?.keys.orEmpty())
        val candidates = (declared + fromSong + DEFAULT_QUALITY_ORDER)
            .filter(String::isNotBlank)
            .distinct()

        return candidates.map { quality ->
            val sizeText = info?.meta?.qualitys?.firstOrNull { it.type.equals(quality, true) }?.size
                ?: info?.meta?._qualitys?.entries?.firstOrNull { it.key.equals(quality, true) }?.value?.size
            DownloadQuality(quality, sizeText?.toLongOrNull())
        }
    }

    private val DEFAULT_QUALITY_ORDER = listOf("128k", "320k", "flac", "flac24bit")

    /**
     * 联网探测某首歌在指定音质下的真实文件大小（字节）。
     * 流程：先解析出该音质的播放地址，再优先发 HEAD 读 Content-Length；
     * 部分 CDN 不支持 HEAD 时回退到 Range: bytes=0-0，从 Content-Range 里取总长度。
     * 任何失败都返回 null（UI 显示“大小未知”），绝不抛异常影响弹窗。
     */
    suspend fun probeQualitySize(metadata: MediaMetadata, quality: String): Long? = withContext(Dispatchers.IO) {
        runCatching<Long?> {
            val url = resolve(metadata, qualityOverride = quality)
            val ua = DEFAULT_USER_AGENT
            var result: Long? = null

            // 1) HEAD
            runCatching {
                val headReq = Request.Builder().url(url).head()
                    .header("User-Agent", ua).header("Accept", "*/*").build()
                httpClient.newCall(headReq).execute().use { resp ->
                    parseContentLength(resp)?.let { if (it > 0) result = it }
                }
            }
            if (result != null) return@runCatching result

            // 2) 回退：Range GET，只取首字节
            runCatching {
                val rangeReq = Request.Builder().url(url)
                    .header("User-Agent", ua).header("Accept", "*/*")
                    .header("Range", "bytes=0-0").build()
                httpClient.newCall(rangeReq).execute().use { resp ->
                    parseContentLength(resp)?.let { if (it > 0) result = it }
                }
            }
            result
        }.getOrNull()
    }

    /** 从响应里解析总长度：优先 Content-Range 的 "/总长"，其次 Content-Length。 */
    private fun parseContentLength(resp: Response): Long? {
        resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()?.let { return it }
        return resp.header("Content-Length")?.toLongOrNull()
    }

    suspend fun resolve(metadata: MediaMetadata, qualityOverride: String? = null): String = withContext(Dispatchers.IO) {
        check(::appContext.isInitialized) { "洛雪音源运行时尚未初始化" }
        val script = requireScript()
        ensureLoaded(script)

        val source = metadata.source ?: error("歌曲缺少洛雪来源信息")
        val musicInfo = metadata.sourceData?.let { lxJson.parseToJsonElement(it).jsonObject.toScriptMusicInfo() }
            ?: error("歌曲缺少洛雪音源参数")
        val requestedQuality = qualityOverride ?: appContext.dataStore.get(LxSourceQualityKey, DEFAULT_QUALITY)
        val quality = selectSupportedQuality(musicInfo, requestedQuality)
        val requestKey = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<JsonObject>()
        pending[requestKey] = deferred
        val payload = buildJsonObject {
            put("requestKey", requestKey)
            put("data", buildJsonObject {
                put("source", source)
                put("action", "musicUrl")
                put("info", buildJsonObject {
                    put("type", quality)
                    put("musicInfo", musicInfo)
                })
            })
        }
        handler?.post {
            // [nbx v64] JS 侧脚本函数或 JSON.parse 抛错不能冲垮 HandlerThread，
            // 否则整个进程崩溃。失败时补发一个失败响应，让 await 正常结束。
            runCatching {
                context?.getGlobalObject()?.getJSFunction("__lx_native__")
                    ?.call(runtimeKey, "request", payload.toString())
            }.onFailure { e ->
                Log.w(TAG, "音源 request 调用失败: ${e.message}")
                pending.remove(requestKey)?.complete(buildJsonObject {
                    put("status", kotlinx.serialization.json.JsonPrimitive(false))
                    put("errorMessage", kotlinx.serialization.json.JsonPrimitive(e.message ?: "音源脚本执行失败"))
                })
            }
        }
        try {
            val result = withTimeout(60_000) { deferred.await() }
            check(result["status"]?.jsonPrimitive?.contentOrNull == "true") {
                result["errorMessage"]?.jsonPrimitive?.contentOrNull ?: "洛雪音源解析失败"
            }
            result["result"]?.jsonObject
                ?.get("data")?.jsonObject
                ?.get("url")?.jsonPrimitive?.contentOrNull
                ?.also { url ->
                    runCatching { URI(url).scheme?.lowercase() }.getOrNull()?.let { scheme ->
                        Log.i(TAG, "音源播放地址协议: $scheme")
                    }
                    // debug 包打印完整地址，便于排查 CDN 404 / 403 类问题
                    if (BuildConfig.DEBUG) Log.d(TAG, "音源解析地址: $url")
                }
                ?: error("洛雪音源没有返回播放地址")
        } finally {
            pending.remove(requestKey)
        }
    }

    /**
     * 从洛雪音源获取歌词（失败返回 null，不抛异常）
     */
    suspend fun resolveLyric(metadata: MediaMetadata): String? = withContext(Dispatchers.IO) {
        val data = requestExtra(metadata, "lyric") ?: return@withContext null
        data["lyric"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    /**
     * 从洛雪音源获取封面地址（失败返回 null，不抛异常）
     */
    suspend fun resolvePic(metadata: MediaMetadata): String? = withContext(Dispatchers.IO) {
        val data = requestExtra(metadata, "pic") ?: return@withContext null
        data["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    /**
     * 通用附加信息请求（lyric / pic），任何失败都返回 null
     */
    private suspend fun requestExtra(metadata: MediaMetadata, action: String): JsonObject? {
        return try {
            if (!::appContext.isInitialized) return null
            val source = metadata.source ?: return null
            val musicInfo = metadata.sourceData?.let { lxJson.parseToJsonElement(it).jsonObject.toScriptMusicInfo() } ?: return null

            val script = getActiveScript() ?: return null
            ensureLoaded(script)

            val requestKey = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<JsonObject>()
            pending[requestKey] = deferred
            val payload = buildJsonObject {
                put("requestKey", requestKey)
                put("data", buildJsonObject {
                    put("source", source)
                    put("action", action)
                    put("info", musicInfo)
                })
            }
            handler?.post {
                // [nbx v64] 同 resolve：JS 异常兜底，补发失败响应避免线程崩溃与 await 挂起
                runCatching {
                    context?.getGlobalObject()?.getJSFunction("__lx_native__")
                        ?.call(runtimeKey, "request", payload.toString())
                }.onFailure { e ->
                    Log.w(TAG, "音源附加信息 request 调用失败($action): ${e.message}")
                    pending.remove(requestKey)?.complete(buildJsonObject {
                        put("status", kotlinx.serialization.json.JsonPrimitive(false))
                        put("errorMessage", kotlinx.serialization.json.JsonPrimitive(e.message ?: "音源脚本执行失败"))
                    })
                }
            }
            try {
                val result = withTimeoutOrNull(EXTRA_REQUEST_TIMEOUT_MS) { deferred.await() } ?: return null
                if (result["status"]?.jsonPrimitive?.contentOrNull != "true") return null
                result["result"]?.jsonObject?.get("data")?.jsonObject
            } finally {
                pending.remove(requestKey)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "获取洛雪附加信息失败($action): ${e.message}")
            null
        }
    }

    /** 读取用户激活的音源脚本；未导入时给出明确配置提示，不再回退内置音源 */
    private fun requireScript(): String =
        getActiveScript()
            ?: error("尚未导入洛雪音源，请前往「设置 → 洛雪音源」导入音源脚本")

    /** 获取当前激活的音源脚本，优先从多音源列表读取激活项，平滑回退单音源键 */
    private fun getActiveScript(): String? {
        val rawList = appContext.dataStore[LxSourceListKey]
        if (!rawList.isNullOrBlank()) {
            val list = runCatching {
                lxJson.decodeFromString<List<LxSourceItem>>(rawList)
            }.getOrDefault(emptyList())
            val activeId = appContext.dataStore[LxActiveSourceIdKey]
            val activeItem = list.find { it.id == activeId } ?: list.firstOrNull()
            if (activeItem != null && activeItem.script.isNotBlank()) {
                return activeItem.script
            }
        }
        return appContext.dataStore[LxSourceScriptKey]?.takeIf(String::isNotBlank)
    }

    @Synchronized
    private fun ensureLoaded(script: String) {
        val scriptHash = script.sha256()
        if (loadedScriptHash == scriptHash && context != null) return
        destroyRuntime()
        QuickJSLoader.init()
        runtimeKey = UUID.randomUUID().toString()
        thread = HandlerThread("LxSourceRuntime").apply { start() }
        handler = Handler(thread!!.looper)
        val ready = CompletableDeferred<Unit>()
        var failure: Throwable? = null
        handler!!.post {
            try {
                val js = QuickJSContext.create()
                context = js
                js.setConsole(object : QuickJSContext.Console {
                    override fun log(info: String) { Log.d(TAG, info) }
                    override fun info(info: String) { Log.i(TAG, info) }
                    override fun warn(info: String) { Log.w(TAG, info) }
                    override fun error(info: String) { Log.e(TAG, info) }
                })
                createNativeBridge(js)
                js.evaluate(appContext.assets.open("script/user-api-preload.js").bufferedReader().use { it.readText() })
                js.getGlobalObject().getJSFunction("lx_setup").call(
                    runtimeKey, "outertune_lx", "AnhePlayer 洛雪音源", "", "1.0.0", "", "", script
                )
                js.evaluate(script)
                loadedScriptHash = scriptHash
            } catch (throwable: Throwable) {
                failure = throwable
            } finally {
                ready.complete(Unit)
            }
        }
        kotlinx.coroutines.runBlocking { ready.await() }
        failure?.let { throw IllegalStateException("加载洛雪音源失败：${it.message}", it) }
    }

    private fun createNativeBridge(js: QuickJSContext) {
        js.getGlobalObject().setProperty("__lx_native_call__") { args ->
            // [nbx v64] 脚本传入的参数类型/内容异常时兜底，避免抛回 JS 边界冲垮运行时
            runCatching {
                if (args[0] == runtimeKey) handleScriptAction(args[1] as String, args[2] as String)
            }.onFailure { e ->
                Log.w(TAG, "音源脚本回调参数异常: ${e.message}")
            }
            null
        }
        js.getGlobalObject().setProperty("__lx_native_call__set_timeout") { args ->
            handler?.postDelayed({ callJs("__set_timeout__", args[0].toString()) }, (args[1] as Number).toLong())
            null
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_str2b64") { args ->
            Base64.encodeToString((args[0] as String).toByteArray(), Base64.NO_WRAP)
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_b642buf") { args ->
            Base64.decode(args[0] as String, Base64.NO_WRAP).joinToString(prefix = "[", postfix = "]") { (it.toInt() and 0xff).toString() }
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_str2md5") { args ->
            val decoded = URLDecoder.decode(args[0] as String, StandardCharsets.UTF_8.name())
            MessageDigest.getInstance("MD5").digest(decoded.toByteArray()).joinToString("") { "%02x".format(it) }
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_aes_encrypt") { args ->
            aesEncrypt(args[0] as String, args[1] as String, args[2] as String, args[3] as String)
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_rsa_encrypt") { "" }
    }

    private fun handleScriptAction(action: String, data: String) {
        val json = runCatching { lxJson.parseToJsonElement(data).jsonObject }.getOrNull() ?: return
        when (action) {
            "request" -> executeHttpRequest(json)
            "response" -> json["requestKey"]?.jsonPrimitive?.contentOrNull?.let { pending.remove(it)?.complete(json) }
            "init" -> {
                Log.i(TAG, "洛雪音源初始化完成")
                parseDeclaredQualities(json)
            }
            "log" -> Log.d(TAG, data)
        }
    }

    /** 解析脚本 init 回传的 sources 能力声明，缓存每个音源的可用音质。 */
    private fun parseDeclaredQualities(json: JsonObject) {
        declaredQualities.clear()
        val sources = json["info"]?.jsonObject?.get("sources")?.jsonObject ?: return
        sources.forEach { (sourceId, value) ->
            val qualityArray = (value as? JsonObject)?.get("qualitys") as? JsonArray
            val qualities = qualityArray
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
                .orEmpty()
            if (qualities.isNotEmpty()) declaredQualities[sourceId] = qualities
        }
        Log.i(TAG, "音源音质声明: $declaredQualities")
    }

    private fun executeHttpRequest(data: JsonObject) {
        val requestKey = data["requestKey"]?.jsonPrimitive?.contentOrNull ?: return
        val url = data["url"]?.jsonPrimitive?.contentOrNull ?: return
        val options = data["options"]?.jsonObject ?: JsonObject(emptyMap())
        val request = try {
            buildScriptHttpRequest(url, options)
        } catch (error: Exception) {
            respondHttp(requestKey, error.message ?: "构造请求失败", null)
            return
        }
        if (BuildConfig.DEBUG) {
            Log.d(
                TAG,
                "音源 HTTP ${request.method} body=${request.body?.contentLength() ?: 0} type=${request.body?.contentType()}",
            )
        }
        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = respondHttp(requestKey, e.message ?: "网络请求失败", null)
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val body = it.body.string()
                    respondHttp(requestKey, null, buildJsonObject {
                        put("statusCode", it.code)
                        put("statusMessage", it.message)
                        put("headers", buildJsonObject { it.headers.forEach { header -> put(header.first, header.second) } })
                        put("body", runCatching { lxJson.parseToJsonElement(body) }.getOrElse { kotlinx.serialization.json.JsonPrimitive(body) })
                    })
                }
            }
        })
    }

    /**
     * 把 lx.request 的 options 转成 OkHttp 请求。
     *
     * JS 桥接字段是 body / form / formData；保留 data 作为旧脚本兼容字段。对象 body 按 JSON 发送；
     * 字符串 body 取原始内容，避免 toString() 再包一层引号。
     */
    internal fun buildScriptHttpRequest(url: String, options: JsonObject): Request {
        val method = options["method"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: "GET"
        val headers = options["headers"] as? JsonObject
        val form = options["form"] as? JsonObject
        val formData = options["formData"] as? JsonObject
        val body = options["body"] ?: options["data"]
        val builder = Request.Builder().url(url)
        var hasUserAgent = false
        headers?.forEach { (name, value) ->
            if (form == null && formData != null && name.equals("Content-Type", ignoreCase = true)) {
                return@forEach
            }
            val headerValue = (value as? JsonPrimitive)?.contentOrNull ?: return@forEach
            if (name.equals("User-Agent", ignoreCase = true)) hasUserAgent = true
            builder.addHeader(name, headerValue)
        }
        if (!hasUserAgent) builder.addHeader("User-Agent", DEFAULT_USER_AGENT)
        builder.method(method, scriptRequestBody(method, headers, form, formData, body))
        return builder.build()
    }

    private fun scriptRequestBody(
        method: String,
        headers: JsonObject?,
        form: JsonObject?,
        formData: JsonObject?,
        body: JsonElement?,
    ): RequestBody? {
        if (method == "GET" || method == "HEAD") return null
        if (form != null) {
            return FormBody.Builder().apply {
                form.forEach { (key, value) -> add(key, scriptFormValue(value)) }
            }.build()
        }
        if (formData != null) {
            return MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .apply {
                    formData.forEach { (key, value) ->
                        addFormDataPart(key, scriptFormValue(value))
                    }
                }
                .build()
        }
        return when (body) {
            null -> ByteArray(0).toRequestBody(null)
            is JsonObject, is JsonArray -> body.toString().toRequestBody(scriptContentType(headers, true))
            is JsonPrimitive -> body.contentOrNull?.toRequestBody(
                scriptContentType(headers, defaultJson = !body.isString),
            ) ?: ByteArray(0).toRequestBody(null)
        }
    }

    private fun scriptFormValue(value: JsonElement): String = when {
        value is JsonNull -> ""
        value is JsonPrimitive -> value.content
        else -> value.toString()
    }

    /** 脚本显式给了 Content-Type 就沿用；对象、数组和标量默认按 JSON，字符串默认按纯文本。 */
    private fun scriptContentType(headers: JsonObject?, defaultJson: Boolean = true): MediaType? {
        val raw = headers?.entries
            ?.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.let { (it.value as? JsonPrimitive)?.contentOrNull }
        val fallback = if (defaultJson) {
            "application/json; charset=utf-8"
        } else {
            "text/plain; charset=utf-8"
        }
        return (raw ?: fallback).toMediaTypeOrNull()
    }

    private fun respondHttp(requestKey: String, error: String?, response: JsonObject?) {
        val payload = buildJsonObject {
            put("requestKey", requestKey)
            if (error == null) put("error", kotlinx.serialization.json.JsonNull) else put("error", error)
            if (response == null) put("response", kotlinx.serialization.json.JsonNull) else put("response", response)
        }
        callJs("response", payload.toString())
    }

    private fun callJs(action: String, data: String) {
        handler?.post {
            // [nbx v64] response / set_timeout 回调同样兜底：脚本处理 HTTP 响应时
            // 若对纯文本错误页(如 'Internal Server Error')做 JSON.parse 会抛错，
            // 绝不能让它冲垮 HandlerThread 导致整个 App 崩溃。
            runCatching {
                context?.getGlobalObject()?.getJSFunction("__lx_native__")?.call(runtimeKey, action, data)
            }.onFailure { e ->
                Log.w(TAG, "音源回调 $action 执行失败: ${e.message}")
            }
        }
    }

    /**
     * 销毁 QuickJS 运行时
     *
     * QuickJS 要求 create/destroy 必须在同一个线程，所以销毁动作必须回到运行时自己的
     * HandlerThread 上执行，否则会抛 "Must be call same thread in QuickJSContext.create"。
     */
    private fun destroyRuntime() {
        val js = context
        val handlerThread = thread
        val runtimeHandler = handler
        context = null
        thread = null
        handler = null
        loadedScriptHash = null

        if (runtimeHandler == null) {
            runCatching { js?.destroy() }
                .onFailure { Log.w(TAG, "销毁洛雪音源运行时失败: ${it.message}") }
            handlerThread?.quitSafely()
            return
        }

        val done = CountDownLatch(1)
        val posted = runtimeHandler.post {
            try {
                runCatching { js?.destroy() }
                    .onFailure { Log.w(TAG, "销毁洛雪音源运行时失败: ${it.message}") }
            } finally {
                handlerThread?.quitSafely()
                done.countDown()
            }
        }
        if (!posted || !done.await(3, TimeUnit.SECONDS)) {
            Log.w(TAG, "销毁洛雪音源运行时超时，强制释放资源")
            handlerThread?.quitSafely()
        }
    }

    private fun selectSupportedQuality(info: JsonObject, requested: String): String {
        val metadata = runCatching { lxJson.decodeFromString<LxMusicInfo>(info.toString()) }.getOrNull()
        val supported = metadata?.meta?.qualitys.orEmpty().map { it.type }
            .plus(metadata?.meta?._qualitys?.keys.orEmpty())
            .filter(String::isNotBlank)
            .distinct()
        return requested.takeIf { it in supported }
            ?: supported.firstOrNull()
            ?: requested
    }

    private fun String.sha256() = MessageDigest.getInstance("SHA-256")
        .digest(toByteArray()).joinToString("") { "%02x".format(it) }

    private fun aesEncrypt(data: String, key: String, iv: String, mode: String): String = runCatching {
        val transformation = if (mode.contains("cbc", true)) "AES/CBC/PKCS7Padding" else "AES/ECB/NoPadding"
        val cipher = Cipher.getInstance(transformation)
        val keySpec = SecretKeySpec(Base64.decode(key, Base64.DEFAULT), "AES")
        if (transformation.contains("CBC")) {
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(Base64.decode(iv, Base64.DEFAULT)))
        } else cipher.init(Cipher.ENCRYPT_MODE, keySpec)
        Base64.encodeToString(cipher.doFinal(Base64.decode(data, Base64.DEFAULT)), Base64.NO_WRAP)
    }.getOrDefault("")
}
