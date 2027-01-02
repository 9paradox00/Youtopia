package io.github.youtopia.tv

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import org.json.JSONException
import org.json.JSONObject

/** One that has been linked. @property id by which YouTube finds it again */
@Serializable
data class Tv(val id: String, val name: String)

/**
 * The phone as a remote control for the YouTube app on a TV, or for SmartTube there. The TV plays by itself: it's only told
 * what. All of it goes through YouTube, which calls the place where the two meet a lounge, so they needn't be in the same
 * network. No account is needed, and none is told.
 *
 * @param name how the phone is called on the TV
 * @param id of this phone, always the same
 */
class TvRemote(private val open: (url: String) -> HttpURLConnection, private val name: String, private val id: String) {
    /** @param code the one the TV shows. Null if there's no such TV, or the code is an old one. */
    suspend fun link(code: String): Tv? = find(code.filter(Char::isDigit))

    /** @param code the TV may also have been given one by the phone */
    internal suspend fun find(code: String): Tv? {
        val answer = post("$LOUNGE/pairing/get_screen", mapOf("pairing_code" to code))
        if (answer.status in 400..499) return null
        val screen = answer.json().optJSONObject("screen") ?: return null
        return Tv(screen.getString("screenId"), screen.optString("name").ifBlank { "TV" })
    }

    /** Whether the app on the TV is open. */
    suspend fun isOn(tv: Tv): Boolean {
        val token = token(tv) ?: return false
        val screens = post("$LOUNGE/pairing/get_screen_availability", mapOf("lounge_token" to token)).json().optJSONArray("screens")
        return screens?.optJSONObject(0)?.optString("status") == "online"
    }

    /** @return null if the TV doesn't know this phone any more, and has to be linked anew */
    suspend fun connect(tv: Tv): TvSession? {
        val token = token(tv) ?: return null
        val answer = post(
            "$LOUNGE/bc/bind?RID=1&VER=8&CVER=1&auth_failure_option=send_error",
            mapOf(
                "app" to "web", "mdx-version" to "3", "name" to name, "id" to id, "device" to "REMOTE_CONTROL",
                "capabilities" to "que,dsdtr,atp,vsp", "magnaKey" to "cloudPairedDevice", "ui" to "false", "theme" to "cl", "loungeIdToken" to token,
            ),
        )
        if (answer.status == HttpURLConnection.HTTP_UNAUTHORIZED) return null
        answer.check()
        return TvSession(open, common = mapOf("name" to name, "loungeIdToken" to token, "device" to "REMOTE_CONTROL", "app" to "youtube-desktop", "VER" to "8", "v" to "2"), answer.text)
    }

    /** Goes on with a connection that was [left], without the TV noticing. @return null if that's over */
    suspend fun resume(left: LeftSession): TvSession? = TvSession(open, left).takeIf { it.isAlive() }

    /** It's only good for a while, so it's asked for each time. */
    private suspend fun token(tv: Tv): String? {
        val screens = post("$LOUNGE/pairing/get_lounge_token_batch", mapOf("screen_ids" to tv.id)).json().optJSONArray("screens")
        return screens?.optJSONObject(0)?.optString("loungeToken")?.ifEmpty { null }
    }

    private suspend fun post(url: String, fields: Map<String, String>) = runInterruptible(Dispatchers.IO) { open.post(url, fields) }

    internal companion object {
        const val LOUNGE = "https://www.youtube.com/api/lounge"
    }
}

internal class TvAnswer(val status: Int, val text: String) {
    fun check() {
        if (status !in 200..299) throw IOException("HTTP status $status")
    }

    fun json(): JSONObject {
        check()
        return try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw IOException("Not what a TV is told of by", e)
        }
    }
}

internal fun Map<String, String>.encoded() = entries.joinToString("&") { (name, value) -> "${URLEncoder.encode(name, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}" }

internal fun ((String) -> HttpURLConnection).post(url: String, fields: Map<String, String>): TvAnswer {
    val connection = this(url)
    connection.connectTimeout = TIMEOUT_MS
    connection.readTimeout = TIMEOUT_MS
    connection.requestMethod = "POST"
    connection.doOutput = true
    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
    connection.outputStream.use { it.write(fields.encoded().toByteArray()) }
    val status = connection.responseCode
    val text = (if (status < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
    return TvAnswer(status, text)
}

private const val TIMEOUT_MS = 10_000
