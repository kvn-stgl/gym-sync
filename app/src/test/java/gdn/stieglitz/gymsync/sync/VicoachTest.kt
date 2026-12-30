package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import gdn.stieglitz.gymsync.data.AccessRestrictedException
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.BodyPart
import gdn.stieglitz.gymsync.data.ClientOutdatedException
import gdn.stieglitz.gymsync.data.DebugCategory
import gdn.stieglitz.gymsync.data.DebugSink
import gdn.stieglitz.gymsync.data.LanistaApi
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.Rating
import gdn.stieglitz.gymsync.data.RatedValue
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.ValueRange
import gdn.stieglitz.gymsync.data.StepRange
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.TissueKind
import gdn.stieglitz.gymsync.data.VicoachApi
import gdn.stieglitz.gymsync.data.VicoachException
import gdn.stieglitz.gymsync.data.VicoachLoginException
import gdn.stieglitz.gymsync.data.VicoachServerException
import gdn.stieglitz.gymsync.data.VicoachSession
import gdn.stieglitz.gymsync.data.ZoneKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.reflect.KClass

private val NOW: Instant = Instant.parse("2026-12-16T12:00:00Z")

/** A made-up vicoach: answers in the shape of docs/API-VICOACH.md, values invented. */
class FakeVicoach {
    data class Call(val method: HttpMethod, val url: String, val body: String, val cookie: String?, val bearer: String?)
    val calls = mutableListOf<Call>()
    fun count(part: String) = calls.count { part in it.url }

    /** ID -> time */
    val scans = linkedMapOf(
        "scan-new" to NOW.minus(10, ChronoUnit.DAYS).toEpochMilli(),
        "scan-old" to NOW.minus(1248, ChronoUnit.DAYS).toEpochMilli(),
    )
    var result: (id: String) -> String = { id -> resultJson(id, scans.getValue(id)) }
    /** What meta.total says instead of the truth */
    var total: Int? = null
    var brokenList = false
    var listAnswer: String? = null

    var session = "s1"
    var token = "token-1-aaaaaaaaaaaa"
    /** null: this one is refused with 401 */
    var validToken: String? = token
    var refreshAnswer: (() -> Unit)? = null
    var refreshFails = false
    var status: HttpStatusCode? = null
    /** Status of the result only */
    var resultStatus: HttpStatusCode? = null
    /** The result of these fails with [failStatus] */
    var failing = setOf<String>()
    var failStatus = HttpStatusCode.InternalServerError
    /** Redirect targets of the login, one after the other */
    var redirects = listOf("https://auth.vicoach.io/session/one?state=x", "/cb-auth", "https://vicoach.io/cb-app")
    var loginBody = "{}"
    var loginSession = true
    var offline = false
    /** Fails like a timeout of Ktor, whose message names the whole address */
    var timeoutAt: String? = null

    private fun ok(payload: String, meta: String = "") = """{"error":false,"timestamp":1,"payload":$payload$meta}"""

    val client = HttpClient(MockEngine { req -> answer(req) })

    private suspend fun io.ktor.client.engine.mock.MockRequestHandleScope.answer(req: HttpRequestData): io.ktor.client.request.HttpResponseData {
        if (offline) throw IOException("offline")
        if (timeoutAt?.let { it in req.url.toString() } == true) throw IOException("timeout has expired [url=${req.url}]")
        val body = (req.body as? TextContent)?.text.orEmpty()
        val bearer = req.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
        calls += Call(req.method, req.url.toString(), body, req.headers[HttpHeaders.Cookie], bearer)
        val path = req.url.encodedPath
        fun sessionHeaders() = Headers.build { append("koasess", session); append("koasesssig", "sig-$session") }

        // Login: every step sets a cookie, the last one carries the session
        val step = calls.takeLastWhile { "/login-app" !in it.url }.size
        val inLogin = calls.any { "/login-app" in it.url } && (path == "/login-app" || req.url.host == "auth.vicoach.io" || path.startsWith("/cb"))
        if (inLogin) {
            redirects.getOrNull(step)?.let { target ->
                return respond("", HttpStatusCode.Found, Headers.build { append(HttpHeaders.Location, target); append(HttpHeaders.SetCookie, "step$step=v$step; Path=/; HttpOnly") })
            }
            return respond(loginBody, headers = if (loginSession) sessionHeaders() else Headers.Empty)
        }
        status?.let { return respond("", it) }
        val cookieOk = req.headers[HttpHeaders.Cookie] == "koa:sess=$session; koa:sess.sig=sig-$session"
        return when (path) {
            "/me" -> respond(if (cookieOk) "\"$token\"" else "{}")
            "/refresh" -> {
                refreshAnswer?.invoke()
                if (!cookieOk || refreshFails) return respond("""{"error":true,"errorDetails":["NO_SESSION"]}""")
                session += "+"; token += "+"; validToken = token
                respond(ok("\"$token\""), headers = sessionHeaders())
            }
            else -> when {
                bearer != validToken -> respond("", HttpStatusCode.Unauthorized)
                path == "/user-info" -> respond(ok("""{"_id":"user-1","firstName":"Secretname"}"""))
                path == "/user/measurements" -> {
                    listAnswer?.let { return respond(it) }
                    if (brokenList) return respond(ok("""{"unexpected":true}"""))
                    val o = LanistaApi.json.parseToJsonElement(body).jsonObject["searchOptions"]!!.jsonObject
                    val page = scans.entries.drop(o["skip"]!!.jsonPrimitive.int).take(o["limit"]!!.jsonPrimitive.int)
                    respond(ok(page.joinToString(",", "[", "]") { """{"_id":"${it.key}","timestamp":${it.value},"type":1}""" }, ""","meta":{"total":${total ?: scans.size}}"""))
                }
                path == "/measurement/mescan/result" -> {
                    val id = LanistaApi.json.parseToJsonElement(body).jsonObject["_id"]!!.jsonPrimitive.content
                    (resultStatus ?: failStatus.takeIf { id in failing })?.let { respond("", it) } ?: respond(result(id))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
    }

    companion object {
        fun rating(position: Any = 3, steps: Any = 7) = """"rating":{"positionInRange":$position,"numberOfRanges":$steps,"ranges":["a","b"]}"""

        fun resultJson(id: String, at: Long, edit: (String) -> String = { it }) = edit("""{"error":false,"timestamp":1,"payload":{
            "measurementInfo":{"_id":"$id","timestamp":$at,"notes":"Secretnote"},
            "result":{
              "overview":{"userAtMeasurementTime":{"weight":80.0,"height":180,"name":"Secretname"},"data":{"muscleProtein":10.0,"water":58.0,"passiveBodyTissue":12.0,
                "essentialFat":4.0,"fatReserve":11.0,"excessiveFat":5.0,"fatFreeMassValue":80.0,"fatMassValue":20.0,"unit":"%"}},
              "fatMass":{"data":{"essentialFat":3.2,"essentialFatPercent":4,"fatReserve":8.8,"excessiveFat":4.0,"total":16.0,"unit":"kg"},${rating(5)}},
              "muscleMass":{"data":{"total":30.0,"unit":"kg"},${rating()}},
              "muscleDistribution":{
                "leftArm":{"data":{"total":2.0,"unit":"kg"},${rating(1)}},"rightArm":{"data":{"total":2.5,"unit":"kg"},${rating(7)}},
                "trunk":{"data":{"total":13.5,"unit":"kg"},${rating(4)}},"leftLeg":{"data":{"total":5.7,"unit":"kg"},${rating(5)}},
                "rightLeg":{"data":{"total":6.3,"unit":"kg"},${rating(6)}}},
              "water":{"data":{"total":46.4,"intraCellularWater":28.0,"extraCellularWater":18.4,"unit":"kg"},
                "rating":{"positionInRange":2,"numberOfRanges":3,"ranges":["<40,0kg","40,0-49,9kg",">49,9kg"]}},
              "waterBalance":{"data":{},${rating(5)}},
              "visceralFat":{"data":{"visceralFat":1.7,"unit":"kg"},${rating(4)}},
              "cellFitness":{"data":{"cellFitnessValue":6.3,"unit":"°"},${rating(6)}},
              "ecg":{"data":{"avgHeartRate":61.6,"unit":"bpm"},"rating":{"positionInRange":2,"numberOfRanges":2,"ranges":["> 70 bpm","50 - 70bpm"]}},
              "oxygen":{"data":{"spo2":97.0,"unit":"%"},${rating(3, 3)}},
              "hrvWorkoutReadiness":{"data":{"rmssd":42.0,"baselineStandard":{"min":20.0,"max":70.0},"baselineIndividual":{"min":35.0,"max":55.0},"unit":"ms"},"rating":{"positionInRange":2,"numberOfRanges":3,"ranges":[["low"],["medium"],["high"]]}},
              "bioAge":{"data":{"bioAge":34.0,"unit":""},${rating(2, 3)}},
              "trainingRanges":{"data":{"trainingRanges":{"regenerativeMin":95.4,"regenerativeMax":114.0,"basicExtensiveMax":133.0,
                "basicIntensiveMax":152.0,"developmentMax":171.0,"peakMax":190.0},"rangesNotRecommended":[],"unit":""}}},
            "recommendations":[{"short":"Second","what":"W2","how":"H2","recommendation":"W2","ranking":2},{"short":"First","what":"<b>W1</b>","how":"H1","recommendation":"W1","ranking":1}]}}""")
    }
}

class VicoachTest {
    private val server = FakeVicoach()
    private val logged = StringBuilder()
    private val debug = object : DebugSink {
        override fun log(category: DebugCategory, message: String, detail: String?, error: Boolean) { logged.appendLine("$message|$detail") }
    }
    private val api = VicoachApi(server.client, pauseMillis = 0, debug)
    private val storage = FakeStorage().apply { tokens.clear(); tokens[SourceId.VICOACH] = VicoachSource.encode(VicoachSession("s1", "sig-s1")) }
    private val health = FakeHealth()
    private val source = VicoachSource(api, storage, "de")
    private val zone = ZoneId.of("Europe/Berlin")
    private val clock = Clock.fixed(NOW, ZoneId.of("UTC"))
    private val engine = SyncEngine(listOf(source), storage, health, zone, clock, debug)

    private suspend fun sync(force: Boolean = false, dryRun: Boolean = false): SyncResult {
        val r = engine.run(30, force, dryRun)
        r.error?.let { throw it }
        return r.total!!
    }
    private val ids get() = health.upserted.map { it.metadata.clientRecordId }.toSet()
    private val state get() = storage.states.getValue(SourceId.VICOACH).measurements
    private fun ledger(id: String) = storage.ledger.measurements["VICOACH/$id"]
    private inline fun <reified T : Record> written(id: String) = health.upserted.filterIsInstance<T>().single { it.metadata.clientRecordId!!.endsWith("-$id") }
    private inline fun <reified T : Throwable> assertFails(block: () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw e }
        fail("no ${T::class.simpleName}"); error("")
    }

    // ---- Login ----

    @Test fun `the login follows its redirects by GET with cookies and sends the password once`() = runTest {
        assertEquals(VicoachSession("s1", "sig-s1"), api.login("me@example.org", "p\"w-secret"))
        assertEquals(listOf(HttpMethod.Post, HttpMethod.Get, HttpMethod.Get, HttpMethod.Get), server.calls.map { it.method })
        assertEquals(listOf("vicoach.io", "auth.vicoach.io", "auth.vicoach.io", "vicoach.io"), server.calls.map { io.ktor.http.Url(it.url).host })
        assertTrue("secret" in server.calls.first().body)
        assertTrue(server.calls.drop(1).all { it.body.isEmpty() && "secret" !in it.url })
        // The subdomain also gets those of vicoach.io, but not the other way round
        assertEquals("step0=v0; step1=v1", server.calls[2].cookie)
        assertEquals("step0=v0", server.calls[3].cookie)
    }

    @Test fun `the login does not follow redirects to other hosts, to http, to other ports or without end`() = runTest {
        listOf("https://evil.example/cb", "http://vicoach.io/cb-app", "https://vicoach.io.evil.example/", "https://vicoach.io:8443/cb", "https://a@vicoach.io/cb",
            "https://api.vicoach.io/cb", "").forEach { target ->
            server.calls.clear()
            server.redirects = listOf(target)
            assertFails<VicoachException> { api.login("me@example.org", "pw") }
            assertEquals(target, 1, server.calls.size)
        }
        server.calls.clear()
        server.redirects = List(50) { "https://vicoach.io/cb-$it" }
        assertFails<VicoachException> { api.login("me@example.org", "pw") }
        assertEquals("first request and ten redirects", 11, server.calls.size)
    }

    @Test fun `wrong credentials and an answer without session are failures despite HTTP 200`() = runTest {
        server.redirects = emptyList()
        server.loginSession = false
        server.loginBody = """{"error":true,"errorDetails":["WRONG_CREDENTIALS"]}"""
        assertFails<AuthExpiredException> { api.login("me@example.org", "pw") }
        server.loginBody = "{}"
        assertFails<VicoachLoginException> { api.login("me@example.org", "pw") }
        assertEquals("never repeated on its own", 2, server.calls.size)
    }

    // ---- Session ----

    @Test fun `an expired token is renewed once and the new session stored, also in a preview`() = runTest {
        for (dryRun in listOf(false, true)) {
            server.validToken = null
            server.calls.clear()
            val before = storage.tokens[SourceId.VICOACH]
            assertEquals(2, sync(force = true, dryRun = dryRun).measurementsWritten)
            assertEquals(1, server.count("/refresh"))
            assertEquals("the refused request is repeated once", 2, server.count("/user-info"))
            assertTrue(storage.tokens[SourceId.VICOACH] != before)
            assertEquals(VicoachSource.encode(VicoachSession(server.session, "sig-${server.session}")), storage.tokens[SourceId.VICOACH])
        }
    }

    @Test fun `without a session the user has to log in again, and nothing is deleted`() = runTest {
        sync()
        server.session = "other"
        val r = engine.run(30)
        assertTrue(r.error is AuthExpiredException)
        assertNull(storage.tokens[SourceId.VICOACH])
        assertTrue(health.deleted.isEmpty())
        assertEquals(2, storage.ledger.measurements.size)
    }

    @Test fun `NO_SESSION from the refresh means a new login too`() = runTest {
        server.validToken = null
        server.refreshFails = true
        assertTrue(engine.run(30).error is AuthExpiredException)
    }

    @Test fun `network errors and refusals of the server keep the login`() = runTest {
        server.offline = true
        assertEquals(SyncOutcome.NETWORK_ERROR, engine.run(30).error.outcome())
        server.offline = false
        for ((status, outcome) in listOf(418 to SyncOutcome.CLIENT_OUTDATED, 423 to SyncOutcome.ACCESS_RESTRICTED, 500 to SyncOutcome.NETWORK_ERROR, 302 to SyncOutcome.ERROR)) {
            server.status = HttpStatusCode.fromValue(status)
            val error = engine.run(30).error
            assertEquals("$status", outcome, error.outcome())
            if (status == 418) assertTrue(error is ClientOutdatedException)
            if (status == 423) assertTrue(error is AccessRestrictedException)
        }
        assertNotNull(storage.tokens[SourceId.VICOACH])
    }

    @Test fun `a refresh does not bring back a login the user removed meanwhile`() = runTest {
        server.validToken = null
        server.refreshAnswer = { storage.tokens.remove(SourceId.VICOACH) }
        assertTrue(engine.run(30).error is IOException)
        assertNull(storage.tokens[SourceId.VICOACH])
        assertTrue(health.upserted.isEmpty())
    }

    @Test fun `disconnecting while a sync runs waits for it and then removes everything`() = runTest {
        health.gate = kotlinx.coroutines.CompletableDeferred()
        val run = async { engine.run(30) }
        health.entered.await()
        val purge = async { engine.purge(SourceId.VICOACH) }
        testScheduler.runCurrent()
        assertFalse(purge.isCompleted)
        health.gate!!.complete(Unit)
        run.await(); purge.await()
        assertEquals(ids, health.deleted.map { it.second }.toSet())
        assertTrue(storage.ledger.measurements.isEmpty())
        assertTrue(storage.states[SourceId.VICOACH]?.measurements.orEmpty().isEmpty())
    }

    // ---- List ----

    @Test fun `more than one page is read completely`() = runTest {
        repeat(60) { server.scans["s$it"] = NOW.minusSeconds(3600L * it + 60).toEpochMilli() }
        assertEquals(62, sync().measurementsWritten)
        assertEquals(3, server.count("/user/measurements"))
    }

    @Test fun `an incomplete or strange list is an error and deletes nothing`() = runTest {
        sync()
        server.scans.remove("scan-old")
        server.total = 2
        assertTrue(engine.run(30).error is VicoachException)
        server.brokenList = true
        assertTrue(engine.run(30).error is VicoachException)
        assertTrue(health.deleted.isEmpty())
        assertEquals(2, storage.ledger.measurements.size)
        assertEquals(2, state.size)
    }

    @Test fun `measurements before the chosen period are not loaded, and come with a longer one`() = runTest {
        suspend fun sync(days: Int, force: Boolean = false) = engine.run(30, force, measurementDays = days).also { r -> r.error?.let { throw it } }.total!!
        assertEquals(1, sync(365).measurementsWritten)
        assertEquals(setOf("scan-new"), state.keys)
        assertEquals("the preview shows the same", 1, engine.run(30, dryRun = true, measurementDays = 365).total!!.preview!!.measurements.size)
        assertEquals(1, sync(0).measurementsWritten)
        assertEquals(setOf("scan-new", "scan-old"), state.keys)
    }

    @Test fun `a shorter period leaves older measurements alone, but one deleted at vicoach still goes`() = runTest {
        sync()
        val written = health.upserted.size
        val results = server.count("/measurement/mescan/result")
        val r = engine.run(30, force = true, measurementDays = 365).total!!
        assertEquals(1, r.measurementsWritten)
        assertEquals(0, r.measurementsDeleted)
        assertEquals("only the new one is read again", results + 1, server.count("/measurement/mescan/result"))
        assertTrue(health.upserted.drop(written).none { it.metadata.clientRecordId!!.endsWith("-scan-old") })
        assertEquals(2, storage.ledger.measurements.size)
        assertTrue(health.deleted.isEmpty())
        server.scans.remove("scan-old")
        assertEquals(1, engine.run(30, measurementDays = 365).total!!.measurementsDeleted)
        assertEquals(setOf("VICOACH/scan-new"), storage.ledger.measurements.keys)
    }

    @Test fun `a type that is allowed later also reaches measurements before the period, without asking again`() = runTest {
        health.denied += BodyFatRecord::class
        sync()
        val before = state.getValue("scan-old").signature
        health.denied.clear(); health.upserted.clear(); server.calls.clear()
        engine.run(30, measurementDays = 365).error?.let { throw it }
        assertTrue("vicoach-bodyfat-scan-old" in ids)
        assertEquals(0, server.count("/result"))
        assertEquals(before, state.getValue("scan-old").signature)
        assertTrue(state.getValue("scan-old").leftOut.isEmpty())
    }

    @Test fun `a half written measurement before the period is finished`() = runTest {
        server.scans.remove("scan-new")
        health.stopAfterUpsert = true
        assertTrue(runCatching { engine.run(30) }.let { it.isFailure || it.getOrThrow().error != null })
        assertNull(ledger("scan-old"))
        health.stopAfterUpsert = false
        engine.run(30, measurementDays = 365).error?.let { throw it }
        assertNotNull(ledger("scan-old"))
        assertEquals(1, engine.run(30, measurementDays = 0).total!!.measurementsUnchanged)
    }

    @Test fun `a measurement deleted at vicoach is removed`() = runTest {
        sync()
        server.scans.remove("scan-old")
        val r = sync()
        assertEquals(1, r.measurementsDeleted)
        assertEquals(1, r.measurementsUnchanged)
        assertEquals(7, health.deleted.size)
        assertTrue(health.deleted.all { it.second.endsWith("-scan-old") })
        assertEquals(setOf("VICOACH/scan-new"), storage.ledger.measurements.keys)
        assertEquals(setOf("scan-new"), state.keys)
    }

    // ---- Mapping ----

    private fun map(edit: (String) -> String = { it }) = VicoachMapper.map("scan", payload(edit), "de", zone, NOW.toEpochMilli())
    private fun payload(edit: (String) -> String = { it }) =
        LanistaApi.json.parseToJsonElement(FakeVicoach.resultJson("scan", 1_750_000_000_000, edit)).jsonObject.getValue("payload") as JsonObject

    @Test fun `percent and kilograms arrive in the right records at the time of the measurement`() = runTest {
        sync()
        assertEquals(80.0, written<WeightRecord>("scan-new").weight.inKilograms, 1e-9)
        assertEquals(20.0, written<BodyFatRecord>("scan-new").percentage.value, 1e-9)
        assertEquals(46.4, written<BodyWaterMassRecord>("scan-new").mass.inKilograms, 1e-9)
        assertEquals("80 % of 80 kg", 64.0, written<LeanBodyMassRecord>("scan-new").mass.inKilograms, 1e-9)
        assertEquals(42.0, written<HeartRateVariabilityRmssdRecord>("scan-new").heartRateVariabilityMillis, 1e-9)
        assertEquals(97.0, written<OxygenSaturationRecord>("scan-new").percentage.value, 1e-9)
        val heart = written<HeartRateRecord>("scan-new")
        assertEquals(listOf(62L), heart.samples.map { it.beatsPerMinute })
        val at = Instant.ofEpochMilli(server.scans.getValue("scan-new"))
        assertEquals(at, heart.startTime)
        assertEquals(at, written<WeightRecord>("scan-new").time)
        assertEquals("summer time in 2023", 7200, written<WeightRecord>("scan-old").zoneOffset!!.totalSeconds)
        assertEquals("winter time", 3600, written<WeightRecord>("scan-new").zoneOffset!!.totalSeconds)
        assertEquals(listOf("bodyfat", "heartrate", "hrv", "leanmass", "spo2", "water", "weight").map { "vicoach-$it-scan-new" },
            ids.filterNotNull().filter { it.endsWith("scan-new") }.sorted())
    }

    @Test fun `what the app shows is taken over, personal data is not`() {
        val m = map()
        assertEquals(30.0, m.muscle!!.value, 0.0)
        assertEquals(Rating(1, 7), m.muscleParts.getValue(BodyPart.LEFT_ARM).rating)
        assertEquals(2.5, m.muscleParts.getValue(BodyPart.RIGHT_ARM).value, 0.0)
        assertEquals(100.0, m.composition.values.sum(), 1e-9)
        assertEquals(58.0, m.composition.getValue(TissueKind.WATER), 0.0)
        assertEquals(1.7, m.visceralFat!!.value, 0.0)
        assertEquals(28.0, m.waterInCellsKg!!, 0.0)
        assertEquals(Rating(5, 7), m.waterBalance)
        assertEquals(Rating(2, 3, listOf(StepRange(max = 40.0), StepRange(40.0, 49.9), StepRange(min = 49.9))), m.waterRating)
        assertEquals(RatedValue(16.0, Rating(5, 7)), m.fatMass)
        assertEquals(mapOf(TissueKind.ESSENTIAL_FAT to 3.2, TissueKind.FAT_RESERVE to 8.8, TissueKind.EXCESS_FAT to 4.0), m.fatParts)
        assertEquals(20.0, m.hrvNormal!!.min, 0.0)
        assertEquals(ValueRange(35.0, 55.0), m.hrvOwnNormal)
        assertEquals("words are no limits", Rating(2, 3), m.hrvRating)
        assertEquals(Rating(2, 2, listOf(StepRange(min = 70.0), StepRange(50.0, 70.0))), m.heartRating)
        assertEquals(Rating(3, 3), m.oxygenRating)
        assertEquals("80 kg at 1.80 m", 24.69, m.bmi!!, 0.01)
        assertEquals(95.4, m.trainingZones!!.from, 0.0)
        assertEquals(ZoneKind.entries.size, m.trainingZones.upTo.size)
        assertEquals(listOf("First", "Second"), m.advice!!.items.map { it.title })
        assertEquals("<b>W1</b>", m.advice.items.first().what)
        assertEquals("de", m.advice.language)
        assertFalse("Secret" in LanistaApi.json.encodeToString(m))
    }

    @Test fun `missing fields and values in an unexpected unit are left out`() {
        val m = map {
            it.replace(""""weight":80.0,""", "").replace(""""total":46.4,"intraCellularWater":28.0,"extraCellularWater":18.4,"unit":"kg"""", """"total":46.4,"unit":"l"""")
                .replace(""""excessiveFat":5.0,""", "").replace(""""spo2":97.0""", """"spo2":0""").replace(""""avgHeartRate":61.6""", """"avgHeartRate":"61"""")
                .replace(""""leftLeg":{"data":{"total":5.7,"unit":"kg"}""", """"leftLeg":{"data":{"total":5.7,"unit":"%"}""")
                .replace(""""peakMax":190.0""", """"peakMax":150.0""")
        }
        assertNull(m.weightKg)
        assertNull("needs the weight", m.leanMassKg)
        assertNull(m.waterKg)
        assertNull(m.oxygenPercent)
        assertNull(m.heartRate)
        assertEquals(20.0, m.bodyFatPercent!!, 0.0)
        assertFalse(TissueKind.EXCESS_FAT in m.composition)
        assertEquals(BodyPart.entries.toSet() - BodyPart.LEFT_LEG, m.muscleParts.keys)
        assertNull("zones out of order", m.trainingZones)
        val records = BodyRecords.map(m, 1, source.measuringDevice) { it }
        assertEquals(setOf<KClass<out Record>>(BodyFatRecord::class, HeartRateVariabilityRmssdRecord::class), records.map { it::class }.toSet())
    }

    @Test fun `a value keeps its place without a usable rating`() {
        listOf(0 to 7, 8 to 7, 1 to 1, 1 to 99, "\"2\"" to "null", "null" to 7).forEach { (position, steps) ->
            val m = map { it.replace(""""visceralFat":1.7,"unit":"kg"},${FakeVicoach.rating(4)}""", """"visceralFat":1.7,"unit":"kg"},${FakeVicoach.rating(position, steps)}""") }
            assertEquals(1.7, m.visceralFat!!.value, 0.0)
            assertNull("$position of $steps", m.visceralFat.rating)
        }
        assertNotNull(Rating.of(7, 7))
        assertNotNull(Rating.of(1, 7))
    }

    @Test fun `the limits of the levels are read in every spelling, or not at all`() {
        fun ranges(vararg texts: String): List<StepRange> {
            val list = texts.joinToString(",") { "\"$it\"" }
            val json = FakeVicoach.resultJson("x", NOW.toEpochMilli()) { it.replace(
                """"visceralFat":{"data":{"visceralFat":1.7,"unit":"kg"},${FakeVicoach.rating(4)}}""",
                """"visceralFat":{"data":{"visceralFat":1.7,"unit":"kg"},"rating":{"positionInRange":2,"numberOfRanges":3,"ranges":[$list]}}""") }
            val payload = LanistaApi.json.parseToJsonElement(json).jsonObject["payload"]!!.jsonObject
            return VicoachMapper.map("x", payload, "de", zone, NOW.toEpochMilli()).visceralFat!!.rating!!.also { assertEquals(2, it.position) }.ranges
        }
        val expected = listOf(StepRange(min = 9.5), StepRange(8.0, 9.5), StepRange(max = 8.0))
        assertEquals(expected, ranges(">9,5 kg", "9,5-8,0 kg", "<8,0 kg"))
        assertEquals(expected, ranges("> 9.5", "8 - 9.5", "< 8"))
        assertEquals(StepRange(7.0, 7.0), ranges(">9kg", "7kg", "<5kg")[1])
        assertTrue("words", ranges("low", "medium", "high").isEmpty())
        assertTrue("another unit", ranges(">9 %", "8-9 %", "<8 %").isEmpty())
        assertTrue("one is missing", ranges(">9 kg", "<8 kg").isEmpty())
        assertTrue("one is unclear", ranges(">9 kg", "8 to 9 kg", "<8 kg").isEmpty())
    }

    @Test fun `without an own range, height or value nothing is made up`() {
        val m = map { it.replace(""""baselineIndividual":{"min":35.0,"max":55.0}""", """"baselineIndividual":null""").replace(""""height":180""", """"height":0""") }
        assertNull(m.hrvOwnNormal)
        assertEquals(20.0, m.hrvNormal!!.min, 0.0)
        assertNull(m.bmi)
        val bare = LedgerMeasurement("x", SourceId.VICOACH, m.time, heartRating = m.heartRating, oxygenRating = m.oxygenRating, hrvRating = m.hrvRating, hrvOwnNormal = ValueRange(1.0, 2.0))
        assertFalse("a rating alone is no value", bare.hasValues)
    }

    @Test fun `zones are only marked if their name is beyond doubt`() {
        val m = map { it.replace(""""rangesNotRecommended":[]""", """"rangesNotRecommended":["peak","somethingElse",4]""") }
        assertEquals(setOf(ZoneKind.PEAK), m.trainingZones!!.notRecommended)
    }

    @Test fun `a result of another measurement, of the future or without values is refused`() {
        assertFails<IllegalStateException> { VicoachMapper.map("other", payload(), "de", zone, NOW.toEpochMilli()) }
        assertFails<IllegalStateException> { VicoachMapper.map("scan", payload(), "de", zone, 1_749_999_999_999) }
        val empty = JsonObject(payload() + ("result" to JsonObject(emptyMap())))
        assertFails<IllegalStateException> { VicoachMapper.map("scan", empty, "de", zone, NOW.toEpochMilli()) }
    }

    @Test fun `only what withholds the values counts as locked`() {
        fun with(name: String, result: Boolean = true) =
            JsonObject(payload().filterKeys { result || it != "result" } + (name to JsonPrimitive(true)))
        assertTrue(VicoachMapper.isLocked(with("paymentRequired")))
        assertTrue(VicoachMapper.isLocked(with("pendingPayment")))
        assertFalse("may only name the tariff", VicoachMapper.isLocked(with("mescanPaySubscription")))
        assertTrue(VicoachMapper.isLocked(with("mescanPaySubscription", result = false)))
        assertFalse(VicoachMapper.isLocked(payload()))
    }

    // ---- Sync ----

    @Test fun `a measurement 1248 days old arrives, and a second run writes and fetches nothing`() = runTest {
        val first = sync()
        assertEquals(2, first.measurementsWritten)
        assertEquals(0, first.daysWritten)
        assertTrue("vicoach-weight-scan-old" in ids)
        assertEquals(LedgerStatus.SYNCED, ledger("scan-old")!!.status)
        assertEquals("de", LanistaApi.json.parseToJsonElement(server.calls.last().body).jsonObject["locale"]!!.jsonPrimitive.content)
        health.upserted.clear(); server.calls.clear()
        val second = sync()
        assertEquals(2, second.measurementsUnchanged)
        assertEquals(0, second.measurementsWritten)
        assertTrue(health.upserted.isEmpty())
        assertEquals(0, server.count("/result"))
        assertEquals(2, sync(force = true).measurementsWritten)
    }

    @Test fun `without permissions the values are shown and written later without asking again`() = runTest {
        val all = BodyRecords.map(map(), 1, source.measuringDevice) { it }.map { it::class }
        health.denied += all
        sync()
        assertTrue(health.upserted.isEmpty())
        assertEquals(80.0, ledger("scan-new")!!.weightKg!!, 0.0)
        assertTrue(ledger("scan-new")!!.inHealthConnect.isEmpty())
        assertEquals(7, state.getValue("scan-new").leftOut.size)

        server.calls.clear()
        health.denied -= setOf(WeightRecord::class, HeartRateRecord::class)
        assertEquals(2, sync().measurementsWritten)
        assertEquals(0, server.count("/result"))
        assertEquals(setOf("weight", "heartRate"), ledger("scan-old")!!.inHealthConnect)
        assertEquals(setOf("vicoach-weight-scan-new", "vicoach-weight-scan-old", "vicoach-heartrate-scan-new", "vicoach-heartrate-scan-old"), ids)
        assertEquals("the other types are still not allowed", 2, sync().measurementsUnchanged)
    }

    @Test fun `a locked or unreadable measurement is skipped and keeps what was written`() = runTest {
        sync()
        val before = state
        server.result = { id -> if (id == "scan-new") """{"error":false,"payload":{"paymentRequired":true}}""" else """{"error":false,"payload":{"measurementInfo":5}}""" }
        val r = sync(force = true)
        assertEquals(1, r.measurementsLocked)
        assertEquals(1, r.measurementsSkipped)
        server.resultStatus = HttpStatusCode.Locked
        assertEquals(2, sync(force = true).measurementsLocked)
        assertTrue(health.deleted.isEmpty())
        assertEquals(before, state)
        assertEquals(2, storage.ledger.measurements.size)
    }

    @Test fun `a measurement the server fails on does not hold up the older ones`() = runTest {
        server.failing = setOf("scan-new")
        val r = sync()
        assertEquals(1, r.measurementsSkipped)
        assertEquals(1, r.measurementsWritten)
        assertNotNull(ledger("scan-old"))
        // The clean-up is reached too, and the failed one is tried again
        server.scans.remove("scan-old")
        server.failing = emptySet()
        val second = sync()
        assertEquals(1, second.measurementsDeleted)
        assertEquals(1, second.measurementsWritten)
    }

    @Test fun `a server that keeps failing or asks for a pause ends the run and deletes nothing`() = runTest {
        sync()
        repeat(4) { server.scans["scan-$it"] = NOW.minus(20L + it, ChronoUnit.DAYS).toEpochMilli() }
        server.failing = server.scans.keys.toSet()
        server.scans.remove("scan-old")
        var before = server.count("/result")
        assertFails<MeasurementUnavailableException> { sync() }
        assertEquals(3, server.count("/result") - before)
        server.failStatus = HttpStatusCode.TooManyRequests
        before = server.count("/result")
        assertFails<VicoachServerException> { sync() }
        assertEquals(1, server.count("/result") - before)
        assertTrue(health.deleted.isEmpty())
        assertNotNull(ledger("scan-old"))
    }

    @Test fun `a value that disappears is deleted, and stays known without write permission`() = runTest {
        sync()
        server.result = { id -> FakeVicoach.resultJson(id, server.scans.getValue(id)) { it.replace(""""spo2":97.0,""", "").replace(""""rmssd":42.0,""", "") } }
        health.denied += OxygenSaturationRecord::class
        sync(force = true)
        assertEquals(setOf("vicoach-hrv-scan-new", "vicoach-hrv-scan-old"), health.deleted.map { it.second }.toSet())
        assertTrue("oxygen:vicoach-spo2-scan-new" in state.getValue("scan-new").records)
        // The user forbids a type and the measurement disappears: the app must not forget its record
        server.scans.clear()
        assertEquals(2, sync().measurementsDeleted)
        assertEquals(listOf("oxygen:vicoach-spo2-scan-new"), state.getValue("scan-new").records)
        assertEquals("counted only once", 0, sync().measurementsDeleted)
        health.denied.clear()
        sync()
        assertTrue(state.isEmpty())
        assertTrue(health.deleted.any { it.second == "vicoach-spo2-scan-new" })
    }

    @Test fun `a preview stores and writes nothing`() = runTest {
        val r = sync(dryRun = true)
        assertEquals(setOf("VICOACH/scan-new", "VICOACH/scan-old"), r.preview!!.measurements.keys)
        assertTrue(r.preview!!.measurements.values.all { it.status == LedgerStatus.PREVIEW && it.inHealthConnect.size == 7 })
        assertTrue(health.upserted.isEmpty())
        assertTrue(storage.ledger.measurements.isEmpty())
        assertTrue(storage.states[SourceId.VICOACH]?.measurements.orEmpty().isEmpty())
    }

    @Test fun `a run stopped right after writing leaves no record the app does not know`() = runTest {
        health.stopAfterUpsert = true
        assertNotNull(engine.run(30).error)
        val written = ids
        assertEquals(7, written.size)
        health.stopAfterUpsert = false
        engine.purge(SourceId.VICOACH)
        assertEquals(written, health.deleted.map { it.second }.toSet())
    }

    @Test fun `a rewrite that was stopped is done again`() = runTest {
        sync()
        server.result = { id -> FakeVicoach.resultJson(id, server.scans.getValue(id)) { it.replace(""""weight":80.0""", """"weight":81.0""") } }
        health.stopAfterUpsert = true
        assertNotNull(engine.run(30, force = true).error)
        health.stopAfterUpsert = false
        assertEquals(80.0, ledger("scan-new")!!.weightKg!!, 0.0)
        sync()
        assertEquals(81.0, ledger("scan-new")!!.weightKg!!, 0.0)
    }

    @Test fun `a measurement Health Connect refuses does not hold up the others`() = runTest {
        health.refused += "vicoach-weight-scan-new"
        val r = sync()
        assertEquals(1, r.measurementsSkipped)
        assertEquals(1, r.measurementsWritten)
        assertNotNull(ledger("scan-old"))
    }

    @Test fun `disconnecting during a run ends it without deleting anything`() = runTest {
        sync()
        health.upserted.clear()
        server.scans["scan-3"] = NOW.minus(1, ChronoUnit.DAYS).toEpochMilli()
        server.scans["scan-4"] = NOW.minus(2, ChronoUnit.DAYS).toEpochMilli()
        val answer = server.result
        server.result = { id -> storage.tokens.remove(SourceId.VICOACH); answer(id) }
        engine.run(30)
        assertTrue("the one that was being read", ids.all { it!!.endsWith("scan-3") })
        assertTrue(health.deleted.isEmpty())
    }

    @Test fun `an old login that is refused does not remove a new one`() = runTest {
        val fresh = VicoachSource.encode(VicoachSession("other", "sig-other"))
        server.validToken = null
        server.refreshFails = true
        server.refreshAnswer = { storage.tokens[SourceId.VICOACH] = fresh }
        assertEquals(SyncOutcome.AUTH_EXPIRED, engine.run(30).sources.single().report().outcome)
        assertEquals(fresh, storage.tokens[SourceId.VICOACH])
    }

    @Test fun `any kind of error next to an empty list deletes nothing`() = runTest {
        sync()
        for (answer in listOf(""""error":{"code":1}""", """"error":"broken"""", """"errorDetails":["SOMETHING"]""")) {
            server.listAnswer = """{$answer,"payload":[],"meta":{"total":0}}"""
            assertFails<VicoachException> { sync() }
        }
        assertTrue(health.deleted.isEmpty())
        assertEquals(2, storage.ledger.measurements.size)
    }

    @Test fun `disconnecting deletes all entries of vicoach and only those`() = runTest {
        storage.tokens[SourceId.LANISTA] = "T"
        val both = SyncEngine(listOf(LanistaSource(LanistaApi(FakeLanista().client, pauseMillis = 0), storage, TITLES, "DE"), source), storage, health, zone, clock)
        both.run(30).error?.let { throw it }
        val lanista = health.upserted.filter { it.metadata.clientRecordId!!.startsWith("lanista-") }
        assertTrue(lanista.any { it is ExerciseSessionRecord } && lanista.any { it is WeightRecord })
        both.purge(SourceId.VICOACH)
        assertEquals(ids.filterNotNull().filter { it.startsWith("vicoach-") }.toSet(), health.deleted.map { it.second }.toSet())
        assertEquals(14, health.deleted.size)
        assertTrue(storage.ledger.measurements.isEmpty())
        assertEquals(2, storage.ledger.days.size)
        assertEquals(1, storage.ledger.weights.size)
    }

    @Test fun `removing Lanista keeps the measurements`() = runTest {
        storage.tokens[SourceId.LANISTA] = "T"
        val both = SyncEngine(listOf(LanistaSource(LanistaApi(FakeLanista().client, pauseMillis = 0), storage, TITLES, "DE"), source), storage, health, zone, clock)
        both.run(30)
        both.purge(SourceId.LANISTA)
        assertEquals(2, storage.ledger.measurements.size)
        assertEquals(2, state.size)
    }

    @Test fun `disconnecting without deleting forgets the values but not the records`() = runTest {
        sync()
        engine.forgetMeasurements(SourceId.VICOACH)
        assertTrue(storage.ledger.measurements.isEmpty())
        assertTrue(health.deleted.isEmpty())
        assertEquals(7, state.getValue("scan-new").records.size)
        // Logged in again: the values come back, under the same record IDs
        health.upserted.clear()
        assertEquals(2, sync().measurementsWritten)
        assertEquals(14, ids.size)
        assertTrue(health.deleted.isEmpty())
    }

    @Test fun `an error at vicoach does not disturb the other services`() = runTest {
        storage.tokens[SourceId.LANISTA] = "T"
        server.brokenList = true
        val all = SyncEngine(listOf(LanistaSource(LanistaApi(FakeLanista().client, pauseMillis = 0), storage, TITLES, "DE"), FakeSource(), source), storage, health, zone, clock)
        val r = all.run(30)
        assertEquals(listOf(SyncOutcome.SUCCESS, SyncOutcome.SUCCESS, SyncOutcome.ERROR), r.sources.sortedBy { it.source }.map { it.report().outcome })
        assertEquals(4, r.total!!.daysWritten)
    }

    @Test fun `a service without permissions is skipped, the others run`() = runTest {
        storage.tokens[SourceId.LANISTA] = "T"
        val lanista = FakeLanista()
        val both = SyncEngine(listOf(LanistaSource(LanistaApi(lanista.client, pauseMillis = 0), storage, TITLES, "DE"), source), storage, health, zone, clock)
        val connected = setOf(SourceId.LANISTA, SourceId.VICOACH)
        val blocked = SourcePermissions.blocked(connected, granted = emptySet())
        assertEquals(setOf(SourceId.LANISTA), blocked)
        assertEquals(listOf(SourceId.VICOACH), both.run(30, skip = blocked).sources.map { it.source })
        assertTrue(lanista.calls.isEmpty())
    }

    // ---- Log ----

    @Test fun `a timeout in the login does not show the address of the redirect`() = runTest {
        server.timeoutAt = "state=x"
        val e = assertFails<IOException> { api.login("me@example.org", "p\"w-secret") }
        assertFalse("state=x" in e.stackTraceToString())
        assertFalse("state=x" in logged.toString())
    }

    @Test fun `no credentials, session, token or health data reach the log`() = runTest {
        api.login("me@example.org", "p\"w-secret")
        server.validToken = null
        sync()
        val log = logged.toString()
        assertTrue("auth.vicoach.io" in log)
        listOf("me@example.org", "secret", "sig-s1", "token-1", "state=x", "Secretname", "Secretnote", "46.4", "W1", "scan-new").forEach { assertFalse("$it in $log", it in log) }
        assertFalse("sig-s1" in VicoachSession("s1", "sig-s1").toString())
    }
}
