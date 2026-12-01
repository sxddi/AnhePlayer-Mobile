/* Copyright (c) 2023 MakcRe, MIT. 协议适配通知见 assets/licenses/kugou-api-MIT.txt。 */
package com.dd3boh.outertune.source.kugou

import com.dd3boh.outertune.utils.AppLogManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.UnknownHostException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal val kugouJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
internal fun JsonObject.text(vararg keys: String): String = keys.firstNotNullOfOrNull { key ->
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeUnless { it == "null" || it.isBlank() }
}.orEmpty()
internal fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonObject.number(vararg keys: String): Long? = text(*keys).toLongOrNull()
internal fun JsonObject.rows(vararg keys: String): List<JsonObject> = keys.firstNotNullOfOrNull { key ->
    (this[key] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it as? JsonObject }
}.orEmpty()
internal class KugouApiException(
    val code: Long?,
    message: String,
    val authenticationExpired: Boolean = false,
    val ineligible: Boolean = false,
) : IOException(message)

/**
 * [nbx修复] 酷狗域名解析覆盖：部分网络/运营商的 DNS 对概念版网关域名
 * （如 userservice.kugou.com、specialrec.service.kugou.com）只返回 IPv6 或直接解析失败，
 * 导致 UnknownHostException / 连接中断。
 *
 * 策略（按优先级）：
 *  1. 系统 DNS 解析出的 IPv4（正常网络直接用）；
 *  2. 腾讯 DoH（doh.pub）实时查询 A 记录，带内存缓存，避免写死 IP 因酷狗调整而失效；
 *  3. 内置 IPv4 兜底表（DoH 也失败时用）。
 * 只保留 IPv4（用户网络 IPv6 不通）。URL 的 host/SNI/证书校验仍用原域名，不改变 TLS 语义。
 */
private object KugouDns : Dns {
    private val FALLBACK_IPv4 = mapOf(
        "gateway.kugou.com" to listOf("183.60.245.105", "183.2.140.241", "183.60.245.92", "183.2.140.153"),
        "userservice.kugou.com" to listOf("120.233.110.139", "120.233.110.105", "122.10.103.132"),
        "kugouvip.kugou.com" to listOf("120.233.110.139", "120.233.110.105", "122.10.103.132"),
        "specialrec.service.kugou.com" to listOf("122.10.103.132", "122.10.103.133", "122.10.103.131"),
        "login-user.kugou.com" to listOf("183.60.245.92", "183.60.245.105", "183.2.140.153", "183.2.140.241"),
        "login.user.kugou.com" to listOf("183.60.245.92", "183.2.140.153", "183.60.245.105", "183.2.140.241"),
        "loginserviceretry.kugou.com" to listOf("211.100.3.76", "211.100.3.126", "211.100.3.226", "211.100.3.133"),
        "lyrics.kugou.com" to listOf("43.141.111.180", "43.141.109.19"),
        "complexsearch.kugou.com" to listOf("183.60.245.92", "183.2.140.153", "183.2.140.241", "183.60.245.105"),
        "everydayrec.service.kugou.com" to listOf("183.2.140.241", "183.60.245.92", "183.2.140.153", "183.60.245.105"),
        "persnfm.service.kugou.com" to listOf("122.10.103.132", "122.10.103.133", "122.10.103.131"),
        "trackercdn.kugou.com" to listOf("122.10.103.131", "122.10.103.132", "122.10.103.133"),
        "usercenter.kugou.com" to listOf("211.100.3.226", "211.100.3.76", "211.100.3.126", "211.100.3.133"),
    )

    // DoH 查询客户端（走系统 DNS 解析 doh.pub 自身）与结果缓存
    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS)
        .build()
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<String>>>()
    private const val CACHE_TTL = 10 * 60 * 1000L
    private val dohJson = Json { ignoreUnknownKeys = true }

    private fun queryDoh(hostname: String): List<String> {
        val now = System.currentTimeMillis()
        val cached = cache[hostname]
        if (cached != null && now - cached.first < CACHE_TTL && cached.second.isNotEmpty()) return cached.second
        val url = "https://doh.pub/dns-query?name=$hostname&type=A"
        val result = try {
            val req = Request.Builder().url(url).header("accept", "application/dns-json")
                .header("User-Agent", "Mozilla/5.0").build()
            dohClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else {
                    val body = resp.body?.string().orEmpty()
                    val root = dohJson.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject
                    val answers = root?.get("Answer") as? kotlinx.serialization.json.JsonArray
                    answers?.mapNotNull { el ->
                        (el as? kotlinx.serialization.json.JsonObject)?.let { a ->
                            val type = (a["type"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                            val data = (a["data"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                            if (type == 1 && data != null && data.matches(Regex("[0-9.]+"))) data else null
                        }
                    }.orEmpty()
                }
            }
        } catch (e: Exception) { emptyList() }
        if (result.isNotEmpty()) cache[hostname] = now to result
        return result
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val key = hostname.lowercase()
        // 1) 系统 DNS 的 IPv4
        val systemV4 = runCatching { Dns.SYSTEM.lookup(hostname) }
            .getOrDefault(emptyList()).filter { it.address.size == 4 }
        // 非酷狗域名直接返回（含系统 IPv4 + IPv6）
        if (!FALLBACK_IPv4.containsKey(key)) {
            return runCatching { Dns.SYSTEM.lookup(hostname) }.getOrDefault(emptyList())
        }
        // 2) DoH 实时查 IPv4（带缓存）
        val dohV4 = queryDoh(key).mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        // 3) 内置兜底
        val bakedV4 = FALLBACK_IPv4[key].orEmpty()
            .mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        // 顺序：系统IPv4 → DoH → 内置；全部只取 IPv4，去重
        return (systemV4 + dohV4 + bakedV4).distinct()
    }
}

internal class KugouApi(private val session: () -> KugouSession) {
    private val TAG = "KugouApi"
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS).followRedirects(false)
        .dns(KugouDns).build()
    // 短信与领取等写请求不能在未知结果后由网络库自动重发。
    private val writeClient = client.newBuilder().retryOnConnectionFailure(false).build()
    @Volatile private var serverOffset = 0L
    @Volatile var hasConfirmedServerTime = false
        private set
    val serverNow: Long get() = System.currentTimeMillis() + serverOffset

    suspend fun request(
        path: String,
        query: Map<String, String> = emptyMap(),
        body: JsonElement? = null,
        post: Boolean = body != null,
        host: String = "gateway.kugou.com",
        router: String? = null,
        web: Boolean = false,
        includeAccount: Boolean = true,
        defaults: Boolean = true,
        extraHeaders: Map<String, String> = emptyMap(),
        checkBusiness: Boolean = true,
        sessionOverride: KugouSession? = null,
    ): JsonObject {
        val bytes = raw(path, query, body?.toString().orEmpty(), post, host, router, web, includeAccount, defaults, extraHeaders, sessionOverride)
        val parsed = try { kugouJson.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject }
        catch (_: Exception) { null } ?: run {
            AppLogManager.w(TAG, "酷狗接口返回了无法识别的内容，path=$path")
            throw IOException("酷狗接口返回了无法识别的内容")
        }
        if (checkBusiness) ensureSuccess(parsed)
        return parsed
    }

    internal fun buildRequest(
        path: String, query: Map<String, String>, body: String, post: Boolean,
        host: String = "gateway.kugou.com", router: String? = null, web: Boolean = false,
        includeAccount: Boolean = true, defaults: Boolean = true, extraHeaders: Map<String, String> = emptyMap(),
        sessionOverride: KugouSession? = null,
    ): Request {
        // 带点号的登录服务没有匹配的 TLS 证书，只能作为官方网关的 x-router 使用。
        require(host in setOf("gateway.kugou.com", "userservice.kugou.com", "login-user.kugou.com", "loginserviceretry.kugou.com", "kugouvip.kugou.com", "lyrics.kugou.com"))
        val current = sessionOverride ?: session()
        val time = (serverNow / 1000).toString()
        val params = linkedMapOf<String, String>()
        if (defaults) {
            params.putAll(mapOf("dfid" to current.dfid.ifBlank { "-" }, "mid" to current.mid, "uuid" to "-", "appid" to "3116", "clientver" to "11440", "clienttime" to time))
            if (includeAccount && current.loggedIn) params.putAll(mapOf("token" to current.token, "userid" to current.userId))
        }
        params.putAll(query)
        params["signature"] = KugouCrypto.signature(params, body, web)
        val url = "https://$host$path".toHttpUrl().newBuilder().apply { params.forEach { (key, value) -> addQueryParameter(key, value) } }.build()
        val builder = Request.Builder().url(url)
            .header("User-Agent", "Android15-1070-11440-46-0-DiscoveryDRADProtocol-wifi")
            .header("dfid", current.dfid.ifBlank { "-" }).header("mid", current.mid)
            .header("clienttime", params["clienttime"] ?: time)
            .header("kg-rc", "1").header("kg-thash", "5d816a0").header("kg-rec", "1")
            .header("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
        router?.let { builder.header("x-router", it) }
        extraHeaders.forEach { (key, value) -> builder.header(key, value) }
        if (post) builder.post(body.toRequestBody((if (body.startsWith("{")) "application/json; charset=utf-8" else "text/plain; charset=utf-8").toMediaType()))
        return builder.build()
    }

    suspend fun raw(
        path: String, query: Map<String, String>, body: String, post: Boolean,
        host: String = "gateway.kugou.com", router: String? = null, web: Boolean = false,
        includeAccount: Boolean = true, defaults: Boolean = true, extraHeaders: Map<String, String> = emptyMap(),
        sessionOverride: KugouSession? = null,
    ): ByteArray {
        val request = buildRequest(path, query, body, post, host, router, web, includeAccount, defaults, extraHeaders, sessionOverride)
        val call = (if (post) writeClient else client).newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(connectionFailure(e))
                }
                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        if (!continuation.isActive) return
                        try {
                            updateServerTime(response.header("Date"))
                            if (response.header("ssa-code") != null) {
                                AppLogManager.w(TAG, "酷狗返回 ssa-code 安全验证标记（HTTP ${response.code}）")
                                throw KugouApiException(20028, "账号需要安全验证，请前往官方酷狗 APP 完成")
                            }
                            if (!response.isSuccessful) {
                                AppLogManager.w(TAG, "酷狗请求失败：HTTP ${response.code}，path=${path}")
                                throw IOException("酷狗请求失败（HTTP ${response.code}）")
                            }
                            val bytes = response.body?.let { body ->
                                try { body.bytes() } catch (e: IOException) { throw connectionFailure(e) }
                            } ?: throw IOException("酷狗接口没有返回内容")
                            if (continuation.isActive) continuation.resume(bytes)
                        } catch (e: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(e)
                        }
                    }
                }
            })
        }
    }

    internal fun connectionFailure(error: IOException): IOException {
        // 只按异常类型分类，不保留可能带手机号、token 或完整 URL 的底层消息与 cause。
        val message = when (error) {
            is UnknownHostException -> "酷狗域名解析失败，请检查网络或 DNS 设置"
            is SSLException -> "酷狗安全连接失败，请检查系统时间或网络代理"
            is InterruptedIOException -> "酷狗请求超时，请检查网络后重试"
            is ConnectException -> "无法连接酷狗服务，请检查网络或稍后重试"
            else -> "酷狗连接中断，请检查网络或稍后重试"
        }
        AppLogManager.w(TAG, "酷狗网络连接失败：$message")
        return IOException(message)
    }

    internal fun updateServerTime(date: String?) {
        val remote = date?.let { runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull() }
        val offset = remote?.minus(System.currentTimeMillis())
        hasConfirmedServerTime = offset != null && kotlin.math.abs(offset) < TimeUnit.DAYS.toMillis(2)
        if (hasConfirmedServerTime) serverOffset = checkNotNull(offset)
    }

    fun ensureSuccess(body: JsonObject) {
        val status = body.number("status")
        val code = body.number("error_code", "errcode", "errorcode", "errno")
        if (status == 0L || (code != null && code != 0L)) {
            val message = body.text("error_msg", "errmsg", "message").lowercase()
            // 未经确认的数字码不能直接推断登录失效，也不将原始响应中的凭据展示到界面或日志。
            val expired = listOf("token expired", "invalid token", "token无效", "token已过期", "token过期", "登录已失效", "登录状态失效", "登录已过期").any(message::contains)
            val ineligible = listOf("不符合领取", "不满足领取", "未达到领取", "未满足领取", "没有领取资格").any(message::contains)
            val safeMessage = when {
                code == 20028L -> "账号需要安全验证，请前往官方酷狗 APP 完成"
                code == 131001L -> "今日已领取 VIP"
                expired -> "酷狗登录已失效，请重新登录"
                ineligible -> "当前账号暂不符合领取条件，请在官方客户端查看资格"
                else -> "酷狗暂时无法完成请求" + code?.let { "（错误码 $it）" }.orEmpty()
            }
            AppLogManager.w(TAG, "酷狗接口业务错误（错误码 $code）：$safeMessage")
            throw KugouApiException(code, safeMessage, expired, ineligible)
        }
    }
}
