package gdn.stieglitz.gymsync.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.setCookie
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException

/**
 * Unofficial client for vicoach (cardioscan mescan), read-only. See docs/API-VICOACH.md.
 *
 * Fails closed like [TechnogymApi]: HTTP 200 means nothing here, and an answer that is not
 * understood throws. No body is ever logged: they hold the password, the session, personal data
 * or health data.
 */
class VicoachApi(
    http: HttpClient = defaultHttpClient(),
    private val pauseMillis: Long = 500,
    private val debug: DebugSink = NoDebug,
) {
    // Whatever client is passed in: only the login follows redirects, and it does so itself
    private val http = http.config { followRedirects = false; expectSuccess = false }
    private var requestCount = 0

    /**
     * The password goes into the first request only. The login is a chain of redirects; the session
     * is in the headers of its last answer.
     *
     * @throws AuthExpiredException if the credentials are wrong
     */
    suspend fun login(email: String, password: String): VicoachSession {
        val cookies = AcceptAllCookiesStorage() // for this login only
        var url = "$APP/login-app"
        var answer = send("Login", HttpMethod.Post, url, body = buildJsonObject { put("user", email); put("password", password) }, cookies = cookies)
        var hops = 0
        while (answer.status in REDIRECTS) {
            if (++hops > MAX_REDIRECTS) throw VicoachException("Login: too many redirects")
            url = redirectTarget(url, answer.header(HttpHeaders.Location))
            answer = send("Login", HttpMethod.Get, url, cookies = cookies)
        }
        val codes = errorCodes(answer.json())
        if (answer.status == 401 || WRONG_CREDENTIALS in codes) throw AuthExpiredException("vicoach login refused")
        if (answer.status !in 200..299) throw refused("Login", answer.status)
        if (codes.isNotEmpty()) throw VicoachException("Login: ${codes.joinToString()}")
        return answer.session() ?: throw VicoachLoginException()
    }

    /** Only HTTPS and only the two hosts that take part in the login. */
    private fun redirectTarget(from: String, location: String?): String {
        val target = try {
            URI(from).resolve(URI(location.orEmpty()))
        } catch (_: URISyntaxException) {
            throw VicoachException("Login: redirect not readable")
        }
        if (location.isNullOrEmpty() || target.scheme != "https" || target.host !in LOGIN_HOSTS || target.port !in setOf(-1, 443) || target.userInfo != null)
            throw VicoachException("Login: redirect to a place that is not allowed (${target.scheme}://${target.host})")
        return target.toString()
    }

    /**
     * Requests of one run with a stored login. The token lasts three hours and stays in memory.
     *
     * @param save stores a renewed session at once and says whether the login is still the user's
     */
    inner class Connection(private var session: VicoachSession, private val save: suspend (old: VicoachSession, new: VicoachSession) -> Boolean) {
        private var token: String? = null
        private var user: String? = null
        var requests = 0
            private set

        /** Every mescan of the user, complete or not at all. */
        suspend fun measurements(): List<VicoachListItem> {
            val userId = user ?: userId().also { user = it }
            val found = LinkedHashMap<String, VicoachListItem>()
            var total: Int? = null
            var skip = 0
            do {
                val answer = data("Measurements", HttpMethod.Post, "$API/user/measurements", buildJsonObject {
                    put("user_id", userId)
                    putJsonObject("searchOptions") { put("limit", PAGE); put("skip", skip) }
                    putJsonArray("measurementTypes") { add("mescan") }
                })
                val page = answer["payload"] as? JsonArray ?: throw VicoachException("Measurements: no list")
                val count = answer.obj("meta")?.prim("total")?.intOrNull ?: throw VicoachException("Measurements: no total")
                if (count < 0 || (total != null && total != count)) throw VicoachException("Measurements: the total changed while reading")
                total = count
                for (entry in page) {
                    val e = entry as? JsonObject
                    val id = e?.prim("_id")?.takeIf { it.isString }?.content
                    val at = e?.prim("timestamp")?.longOrNull
                    if (id.isNullOrBlank() || at == null || at <= 0) throw VicoachException("Measurements: entry not readable")
                    found[id] = VicoachListItem(id, at)
                }
                skip += page.size
            } while (page.isNotEmpty() && found.size < count && skip < MAX_ENTRIES)
            // Anything missing would look as if the user had deleted it
            if (found.size != total) throw VicoachException("Measurements: ${found.size} of $total listed")
            return found.values.toList()
        }

        /** The payload of a result, still with everything the server sent; [language]: de or en. */
        suspend fun result(id: String, language: String): JsonObject =
            data("Result", HttpMethod.Post, "$RESULTS/measurement/mescan/result", buildJsonObject {
                put("_id", id)
                put("locale", language)
                put("includeRecommendations", true)
            }).obj("payload") ?: throw VicoachException("Result: payload not readable")

        private suspend fun userId(): String =
            data("UserInfo", HttpMethod.Get, "$API/user-info", null).obj("payload")?.prim("_id")?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw VicoachException("UserInfo: no user ID")

        /** Asks with the token, renews it once if it is refused, and returns only an answer that reports success. */
        private suspend fun data(name: String, method: HttpMethod, url: String, body: JsonObject?): JsonObject {
            suspend fun ask(token: String) = send(name, method, url, body, bearer = token).also { requests++ }
            var answer = ask(token ?: fetchToken().also { token = it })
            if (answer.status == 401) {
                answer = ask(refresh())
                if (answer.status == 401) throw VicoachException("$name: renewed token refused")
            }
            if (answer.status !in 200..299) throw refused(name, answer.status)
            val json = answer.json() as? JsonObject ?: throw VicoachException("$name: unexpected answer")
            failOnError(name, json)
            if ((json["payload"] ?: JsonNull) is JsonNull) throw VicoachException("$name: answer without payload")
            return json
        }

        private suspend fun fetchToken(): String {
            val answer = send("Me", HttpMethod.Get, "$APP/me", session = session).also { requests++ }
            if (answer.status == 401) throw noSession()
            if (answer.status !in 200..299) throw refused("Me", answer.status)
            val json = answer.json() ?: throw VicoachException("Me: unexpected answer")
            failOnError("Me", json)
            // Without a valid session the server answers {}
            if (json is JsonObject && json.isEmpty()) throw noSession()
            return json.token() ?: throw VicoachException("Me: no token")
        }

        /**
         * The answer replaces the session as well. Not cancellable: if the run were stopped between
         * the answer and storing it, the user would have to log in again.
         */
        private suspend fun refresh(): String = withContext(NonCancellable) {
            val answer = send("Refresh", HttpMethod.Get, "$APP/refresh", session = session).also { requests++ }
            if (answer.status == 401) throw noSession()
            if (answer.status !in 200..299) throw refused("Refresh", answer.status)
            val json = answer.json() as? JsonObject ?: throw VicoachException("Refresh: unexpected answer")
            // Before looking at the rest: the old session may already be worthless
            answer.session()?.takeIf { it != session }?.let { new ->
                // Disconnected or logged in anew meanwhile: this run has no business going on
                if (!save(session, new)) throw IOException("vicoach login changed during the sync")
                session = new
            }
            failOnError("Refresh", json)
            (json["payload"]?.token() ?: throw VicoachException("Refresh: no token")).also { token = it }
        }
    }

    private fun noSession() = AuthExpiredException("vicoach session is no longer valid")

    private fun failOnError(name: String, json: JsonElement) {
        val codes = errorCodes(json)
        if (NO_SESSION in codes) throw noSession()
        if (codes.isNotEmpty()) throw VicoachException("$name: ${codes.joinToString()}")
    }

    /** None of these says anything about the login, so the user stays logged in. */
    private fun refused(name: String, status: Int): Exception = when {
        status == 418 -> ClientOutdatedException()
        status == 423 -> AccessRestrictedException()
        status == 429 || status >= 500 -> VicoachServerException("vicoach $name: HTTP $status", status)
        else -> VicoachException("$name: HTTP $status")
    }

    /** Empty if the answer reports no error. Only codes, because a message could quote anything. */
    private fun errorCodes(json: JsonElement?): List<String> {
        val body = json as? JsonObject ?: return emptyList()
        val details = when (val d = body["errorDetails"]) {
            is JsonArray -> d
            null, is JsonNull -> emptyList()
            else -> listOf(d)
        }
        // Anything but a plain "no error" counts as one: an empty list next to it must not look like deleted measurements
        val error = body["error"]
        val fine = error == null || error is JsonNull || (error as? JsonPrimitive)?.booleanOrNull == false
        if (fine && details.isEmpty()) return emptyList()
        return details.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(CODE::matches) }.ifEmpty { listOf("UNKNOWN_ERROR") }
    }

    private class Answer(val status: Int, val text: String, private val response: HttpResponse) {
        fun header(name: String): String? = response.headers[name]

        fun json(): JsonElement? = try {
            LanistaApi.json.parseToJsonElement(text)
        } catch (_: SerializationException) {
            null // its message quotes the input
        }

        /** In two headers; the same values may come as cookies */
        fun session(): VicoachSession? {
            val cookies = response.setCookie().associate { it.name to it.value }
            val value = header("koasess") ?: cookies["koa:sess"]
            val signature = header("koasesssig") ?: cookies["koa:sess.sig"]
            return if (value.isNullOrBlank() || signature.isNullOrBlank()) null else VicoachSession(value, signature)
        }
    }

    private suspend fun send(
        name: String,
        method: HttpMethod,
        url: String,
        body: JsonObject? = null,
        bearer: String? = null,
        session: VicoachSession? = null,
        cookies: AcceptAllCookiesStorage? = null,
    ): Answer {
        if (requestCount++ > 0 && pauseMillis > 0) delay(pauseMillis) // go easy on the server
        val target = Url(url)
        val cookie = session?.let { "koa:sess=${it.value}; koa:sess.sig=${it.signature}" }
            ?: cookies?.get(target)?.takeIf { it.isNotEmpty() }?.joinToString("; ") { "${it.name}=${it.value}" }
        val started = System.nanoTime()
        fun ms() = (System.nanoTime() - started) / 1_000_000
        try {
            val res = http.request(target) {
                this.method = method
                header(HttpHeaders.Accept, "application/json")
                header("client-type", "vicoach-app")
                header("client-version", CLIENT_VERSION)
                if (bearer != null) header(HttpHeaders.Authorization, "Bearer $bearer")
                if (cookie != null) header(HttpHeaders.Cookie, cookie)
                if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
            cookies?.let { jar -> res.setCookie().forEach { jar.addCookie(target, it) } }
            val answer = Answer(res.status.value, res.bodyAsText(), res)
            debug.log(DebugCategory.HTTP, "vicoach $name HTTP ${answer.status}, ${ms()} ms, ${answer.text.length} B", place(target),
                error = answer.status !in 200..299 && !(cookies != null && answer.status in REDIRECTS))
            return answer
        } catch (e: Exception) {
            debug.log(DebugCategory.HTTP, "vicoach $name failed after ${ms()} ms: ${e.javaClass.simpleName}", place(target), error = true)
            // Its message can hold the whole address, and a redirect of the login carries secrets there. So no cause either
            if (e is IOException) throw VicoachServerException("$name: ${e.javaClass.simpleName}")
            throw e
        }
    }

    companion object {
        private const val APP = "https://vicoach.io"
        private const val API = "https://api.vicoach.io"
        private const val RESULTS = "https://result-api.vicoach.io"
        private val LOGIN_HOSTS = setOf("vicoach.io", "auth.vicoach.io")
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private const val MAX_REDIRECTS = 10
        private const val CLIENT_VERSION = "2.49.0"
        private const val PAGE = 25
        private const val MAX_ENTRIES = 5_000
        private const val NO_SESSION = "NO_SESSION"
        private const val WRONG_CREDENTIALS = "WRONG_CREDENTIALS"
        private val CODE = Regex("[A-Z][A-Z0-9_]{2,60}")
        private val TOKEN = Regex("""[\w.~+/=-]{16,}""")

        /** Host and path for the log. Long parts of the path are IDs of the login, the query is left out. */
        private fun place(url: Url) = url.host + url.encodedPath.split("/").joinToString("/") { if (it.length < 16) it else "(id)" }

        /** A bare JSON string */
        private fun JsonElement.token(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(TOKEN::matches)

        fun defaultHttpClient() = HttpClient(OkHttp) { install(HttpTimeout) { requestTimeoutMillis = 30_000 } }
    }
}

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.prim(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

/** The login the app keeps instead of the password. Changes with every refresh. */
@Serializable
data class VicoachSession(val value: String, val signature: String) {
    override fun toString() = "VicoachSession(not shown)"
}

/** @property timestamp time of the measurement in Unix milliseconds */
data class VicoachListItem(val id: String, val timestamp: Long)

/** The answer was not understood or reports an error; asking again will not help. */
open class VicoachException(message: String) : Exception(message)

/** The login went through without an error, but also without a session. */
class VicoachLoginException : VicoachException("Login: no session")

/** The connection or the server failed on this request; it may work later. */
class VicoachServerException(message: String, val status: Int? = null) : IOException(message)

/** The service refuses access although the login is valid. Shown, never worked around. */
class AccessRestrictedException : Exception("Access restricted by the service")

/** The service no longer accepts the client version the app names. */
class ClientOutdatedException : Exception("Client version no longer accepted by the service")
