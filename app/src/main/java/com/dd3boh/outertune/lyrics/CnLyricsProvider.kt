package com.dd3boh.outertune.lyrics

import android.content.Context
import android.text.Html
import android.util.Base64
import com.dd3boh.outertune.utils.reportException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 国产平台公开歌词接口兜底：洛雪音源脚本和 LrcLib 都取不到词时，
 * 依次按歌名 + 歌手在网易云 / QQ 音乐 / 酷狗搜索并拉取 LRC。
 *
 * 只使用公开的搜索与歌词接口，不涉及账号、VIP 或播放地址。
 */
object CnLyricsProvider : LyricsProvider {
    override val name = "网络歌词"

    override fun isEnabled(context: Context): Boolean = true

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        duration: Int,
    ): Result<String> = runCatching {
        CnLyricsClient.fetch(title, artist, duration) ?: error("未找到歌词")
    }
}

internal object CnLyricsClient {
    private const val NET_EASE_SEARCH_URL = "https://music.163.com/api/search/get/web"
    private const val NET_EASE_LYRIC_URL = "https://music.163.com/api/song/lyric"
    private const val QQ_SEARCH_URL = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp"
    private const val QQ_LYRIC_URL = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg"
    private const val KUGOU_SEARCH_URL = "https://mobiles.kugou.com/api/v3/search/song"
    private const val KUGOU_KRC_URL = "https://krcs.kugou.com/search"
    private const val KUGOU_DOWNLOAD_URL = "https://lyrics.kugou.com/download"

    private val json = Json { ignoreUnknownKeys = true }

    private val client = HttpClient(OkHttp) {
        install(io.ktor.client.plugins.HttpTimeout) {
            requestTimeoutMillis = 8_000
            connectTimeoutMillis = 5_000
            socketTimeoutMillis = 8_000
        }
        defaultRequest {
            header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
        }
    }

    /** 按 网易云 → QQ → 酷狗 顺序尝试，返回第一个能匹配到的 LRC。 */
    suspend fun fetch(title: String, artist: String, duration: Int): String? {
        if (title.isBlank()) return null
        return runCatching { netease(title, artist) }.getOrNull()?.takeIf(String::isNotBlank)
            ?: runCatching { qq(title, artist) }.getOrNull()?.takeIf(String::isNotBlank)
            ?: runCatching { kugou(title, artist, duration) }.getOrNull()?.takeIf(String::isNotBlank)
    }

    private suspend fun netease(title: String, artist: String): String? {
        val response = client.get(NET_EASE_SEARCH_URL) {
            parameter("s", "$title $artist".trim())
            parameter("type", 1)
            parameter("offset", 0)
            parameter("total", true)
            parameter("limit", 6)
            parameter("csrf_token", "")
        }
        if (!response.status.isSuccess()) return null
        val songs = json.parseToJsonElement(response.body<String>()).jsonObject
            .obj("result")?.arr("songs").orEmpty()

        val best = songs.mapNotNull { element ->
            val song = element as? JsonObject ?: return@mapNotNull null
            val id = song.str("id").ifBlank { return@mapNotNull null }
            val candidateTitle = song.str("name")
            val candidateArtist = song.arr("artists", "ar").orEmpty()
                .mapNotNull { (it as? JsonObject)?.str("name")?.takeIf(String::isNotBlank) }
                .joinToString(" / ")
            Triple(id, candidateTitle, candidateArtist)
        }.maxByOrNull { score(title, artist, it.second, it.third) } ?: return null

        if (score(title, artist, best.second, best.third) < 2) return null

        val lyricResponse = client.get(NET_EASE_LYRIC_URL) {
            parameter("id", best.first)
            parameter("lv", -1)
            parameter("kv", -1)
            parameter("tv", -1)
        }
        if (!lyricResponse.status.isSuccess()) return null
        val body = json.parseToJsonElement(lyricResponse.body<String>()).jsonObject
        return body.obj("lrc")?.str("lyric")?.takeIf(String::isNotBlank)
    }

    private suspend fun qq(title: String, artist: String): String? {
        val response = client.get(QQ_SEARCH_URL) {
            parameter("p", 1)
            parameter("n", 6)
            parameter("w", "$title $artist".trim())
            parameter("format", "json")
            header("Referer", "https://y.qq.com/")
        }
        if (!response.status.isSuccess()) return null
        val songs = json.parseToJsonElement(response.body<String>()).jsonObject
            .obj("data")?.obj("song")?.arr("list").orEmpty()

        val best = songs.mapNotNull { element ->
            val song = element as? JsonObject ?: return@mapNotNull null
            val mid = song.str("songmid").ifBlank { return@mapNotNull null }
            val candidateTitle = song.str("songname")
            val candidateArtist = song.arr("singer").orEmpty()
                .mapNotNull { (it as? JsonObject)?.str("name")?.takeIf(String::isNotBlank) }
                .joinToString(" / ")
            Triple(mid, candidateTitle, candidateArtist)
        }.maxByOrNull { score(title, artist, it.second, it.third) } ?: return null

        if (score(title, artist, best.second, best.third) < 2) return null

        val lyricResponse = client.get(QQ_LYRIC_URL) {
            parameter("songmid", best.first)
            parameter("format", "json")
            parameter("nobase64", 1)
            parameter("g_tk", 5381)
            header("Referer", "https://y.qq.com/portal/player.html")
        }
        if (!lyricResponse.status.isSuccess()) return null
        val raw = lyricResponse.body<String>()
        // 接口偶尔返回 JSONP 包裹，截取第一个 JSON 对象
        val jsonText = raw.substring(raw.indexOf('{').takeIf { it >= 0 } ?: return null)
            .substringBeforeLast(')')
        val lyric = json.parseToJsonElement(jsonText).jsonObject.str("lyric")
        return Html.fromHtml(lyric, Html.FROM_HTML_MODE_LEGACY).toString()
            .takeIf(String::isNotBlank)
    }

    private suspend fun kugou(title: String, artist: String, duration: Int): String? {
        val response = client.get(KUGOU_SEARCH_URL) {
            parameter("format", "json")
            parameter("keyword", "$title $artist".trim())
            parameter("page", 1)
            parameter("pagesize", 6)
            parameter("showtype", 1)
        }
        if (!response.status.isSuccess()) return null
        val songs = json.parseToJsonElement(response.body<String>()).jsonObject
            .obj("data")?.arr("info").orEmpty()

        val best = songs.mapNotNull { element ->
            val song = element as? JsonObject ?: return@mapNotNull null
            val hash = song.str("hash").ifBlank { return@mapNotNull null }
            Triple(hash, song.str("songname"), song.str("singername"))
        }.maxByOrNull { score(title, artist, it.second, it.third) } ?: return null

        if (score(title, artist, best.second, best.third) < 2) return null

        val durationSeconds = duration.takeIf { it > 0 }?.toString().orEmpty()
        val krcResponse = client.get(KUGOU_KRC_URL) {
            parameter("ver", 1)
            parameter("man", "yes")
            parameter("client", "mobi")
            parameter("keyword", "$title $artist".trim())
            parameter("duration", durationSeconds)
            parameter("hash", best.first)
        }
        if (!krcResponse.status.isSuccess()) return null
        val candidate = json.parseToJsonElement(krcResponse.body<String>()).jsonObject
            .arr("candidates").orEmpty().firstOrNull() as? JsonObject ?: return null
        val id = candidate.str("id").ifBlank { return null }
        val accessKey = candidate.str("accesskey").ifBlank { return null }

        val downloadResponse = client.get(KUGOU_DOWNLOAD_URL) {
            parameter("ver", 1)
            parameter("client", "pc")
            parameter("id", id)
            parameter("accesskey", accessKey)
            parameter("fmt", "lrc")
            parameter("charset", "utf8")
        }
        if (!downloadResponse.status.isSuccess()) return null
        val content = json.parseToJsonElement(downloadResponse.body<String>()).jsonObject.str("content")
        if (content.isBlank()) return null
        return runCatching {
            String(Base64.decode(content, Base64.DEFAULT), Charsets.UTF_8)
        }.onFailure { if (it is CancellationException) throw it else reportException(it) }.getOrNull()
            ?.takeIf(String::isNotBlank)
    }

    /** 标题/歌手匹配度，低于 2 视为不可信。 */
    private fun score(title: String, artist: String, candidateTitle: String, candidateArtist: String): Int {
        val wantTitle = normalize(title)
        val gotTitle = normalize(candidateTitle)
        val wantArtist = normalize(artist)
        val gotArtist = normalize(candidateArtist)
        if (wantTitle.isEmpty() || gotTitle.isEmpty()) return 0

        var score = 0
        when {
            wantTitle == gotTitle -> score += 3
            gotTitle.contains(wantTitle) || wantTitle.contains(gotTitle) -> score += 2
            else -> return 0
        }
        if (wantArtist.isNotEmpty() && gotArtist.isNotEmpty()) {
            val artists = wantArtist.split('/', '&', ',', '、')
            if (artists.any { it.isNotBlank() && gotArtist.contains(it) }) score += 2
        } else {
            score += 1
        }
        return score
    }

    private fun normalize(value: String): String = value
        .lowercase()
        .replace(Regex("[（(\\[【].*?[）)\\]】]"), "")
        .replace(Regex("[\\s\\p{Punct}·、，,。.!！?？'\"“”‘’-]"), "")

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(vararg keys: String): JsonArray? =
        keys.firstNotNullOfOrNull { this[it] as? JsonArray }

    private fun JsonObject.str(vararg keys: String): String =
        keys.firstNotNullOfOrNull { this[it]?.jsonPrimitive?.contentOrNull }.orEmpty()
}
