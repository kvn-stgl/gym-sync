package gdn.stieglitz.gymsync.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.TimeUnit

/** What the app knows about newer releases. The app only points to them, it never downloads or installs one. */
data class UpdateState(
    val enabled: Boolean = true,
    /** When GitHub last answered */
    val checkedAtMs: Long? = null,
    /** Version of the latest release, for example 1.2.3 */
    val latest: String? = null,
    /** The version whose hint the user has closed */
    val dismissed: String? = null,
) {
    /** At most once a day, and again if the clock was set back */
    fun isDue(nowMs: Long): Boolean = enabled && (checkedAtMs == null || checkedAtMs > nowMs || nowMs - checkedAtMs >= TimeUnit.DAYS.toMillis(1))

    /** The version to point out to someone who has [installed], or null */
    fun hint(installed: String): String? = latest?.takeIf { enabled && it != dismissed && isNewer(it, installed) }
}

private val VERSION = Regex("""v?(\d{1,6})\.(\d{1,6})\.(\d{1,6})""")
private fun version(text: String): List<Int>? = VERSION.matchEntire(text)?.groupValues?.drop(1)?.map(String::toInt)

/** By number, so 0.10.0 is newer than 0.9.0. False if one of them is not a version. */
internal fun isNewer(version: String, than: String): Boolean {
    val a = version(version) ?: return false
    val b = version(than) ?: return false
    return a.zip(b).firstOrNull { (x, y) -> x != y }?.let { (x, y) -> x > y } ?: false
}

/** Asks GitHub for the latest release of the app. The request carries nothing about the user or the installed version. */
class ReleaseApi(private val http: HttpClient = defaultHttpClient(), private val debug: DebugSink = NoDebug) {
    /**
     * The version, or null if GitHub answered but named none.
     * @throws java.io.IOException without a connection
     */
    suspend fun latest(): String? {
        val response = http.get(URL) {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header(HttpHeaders.UserAgent, "gym-sync") // GitHub refuses requests without one
        }
        val tag = if (!response.status.isSuccess()) null else runCatching {
            LanistaApi.json.parseToJsonElement(response.bodyAsText()).jsonObject["tag_name"]?.jsonPrimitive?.content
        }.getOrNull()
        val latest = tag?.takeIf { version(it) != null }?.removePrefix("v")
        debug.log(DebugCategory.HTTP, "Latest release: HTTP ${response.status.value}, ${latest ?: "no version"}", error = latest == null)
        return latest
    }

    companion object {
        private const val URL = "https://api.github.com/repos/kvn-stgl/gym-sync/releases/latest"
        private fun defaultHttpClient() = HttpClient(OkHttp) { install(HttpTimeout) { requestTimeoutMillis = 15_000 } }
    }
}
