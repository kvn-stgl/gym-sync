package gdn.stieglitz.gymsync.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UpdatesTest {
    private val requests = mutableListOf<HttpRequestData>()
    private fun api(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        ReleaseApi(HttpClient(MockEngine { requests += it; respond(body, status) }))

    @Test fun `versions are compared by number`() {
        assertTrue(isNewer("0.4.3", "0.4.2"))
        assertTrue(isNewer("0.10.0", "0.9.9"))
        assertTrue(isNewer("1.0.0", "0.99.99"))
        assertFalse(isNewer("0.4.2", "0.4.2"))
        assertFalse(isNewer("0.4.1", "0.4.2"))
        assertFalse("not a version", isNewer("nightly", "0.4.2"))
        assertFalse(isNewer("0.5.0", "dev"))
    }

    @Test fun `the latest release is read without saying anything about the user`() = runTest {
        assertEquals("0.5.0", api("""{"tag_name":"v0.5.0","name":"x","assets":[]}""").latest())
        val request = requests.single()
        assertEquals("https://api.github.com/repos/kvn-stgl/gym-sync/releases/latest", request.url.toString())
        assertEquals("gym-sync", request.headers[HttpHeaders.UserAgent])
        assertNull(request.headers[HttpHeaders.Authorization])
    }

    @Test fun `an answer without a version is none`() = runTest {
        assertNull(api("""{"message":"rate limit"}""", HttpStatusCode.Forbidden).latest())
        assertNull(api("""{"tag_name":"nightly"}""").latest())
        assertNull(api("""{"tag_name":null}""").latest())
        assertNull(api("[]").latest())
        assertNull(api("<html>").latest())
    }

    @Test fun `no connection is an error, so the next start tries again`() = runTest {
        val offline = ReleaseApi(HttpClient(MockEngine { throw IOException("offline") }))
        assertTrue(runCatching { offline.latest() }.exceptionOrNull() is IOException)
    }

    @Test fun `it looks at most once a day and not when switched off`() {
        val day = 86_400_000L
        assertTrue(UpdateState().isDue(day))
        assertFalse(UpdateState(checkedAtMs = day).isDue(2 * day - 1))
        assertTrue(UpdateState(checkedAtMs = day).isDue(2 * day))
        assertTrue("the clock was set back", UpdateState(checkedAtMs = 3 * day).isDue(2 * day))
        assertFalse(UpdateState(enabled = false).isDue(day))
    }

    @Test fun `the hint is for a newer version the user has not closed`() {
        val state = UpdateState(latest = "0.5.0")
        assertEquals("0.5.0", state.hint("0.4.2"))
        assertNull("installed", state.hint("0.5.0"))
        assertNull(state.copy(dismissed = "0.5.0").hint("0.4.2"))
        assertEquals("closing one does not close the next", "0.5.0", state.copy(dismissed = "0.4.3").hint("0.4.2"))
        assertNull(state.copy(enabled = false).hint("0.4.2"))
        assertNull(UpdateState().hint("0.4.2"))
    }
}
