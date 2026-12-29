package gdn.stieglitz.gymsync.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The privacy policy promises how much the diagnostic log keeps; these tests hold the code to it. */
class DebugLogTest {
    private fun tempFile(): File = Files.createTempFile("debug", ".jsonl").toFile().apply { delete(); deleteOnExit() }

    @Test
    fun fileNeverHoldsMoreThanTheLimit() {
        val file = tempFile()
        val log = DebugLog(file)
        repeat(DebugLog.MAX_FILE_ENTRIES * 3 + 7) { log.log(DebugCategory.ENGINE, "event $it", null, false) }
        val lines = file.readLines().filter { it.isNotBlank() }
        assertTrue("file has ${lines.size} entries", lines.size <= DebugLog.MAX_FILE_ENTRIES)
        assertTrue(lines.last().contains("event ${DebugLog.MAX_FILE_ENTRIES * 3 + 6}"))
        assertEquals(DebugLog.MAX, log.entries.value.size)
    }

    @Test
    fun limitHoldsAcrossRestarts() {
        val file = tempFile()
        repeat(3) { round -> DebugLog(file).also { log -> repeat(DebugLog.MAX_FILE_ENTRIES - 1) { log.log(DebugCategory.ENGINE, "r$round e$it", null, false) } } }
        assertTrue(file.readLines().count { it.isNotBlank() } <= DebugLog.MAX_FILE_ENTRIES)
    }

    @Test
    fun vicoachLoginsAreRedacted() {
        val secret = "s3cr3tValue"
        listOf(
            """{"user":"me@example.org","password":"$secret"}""", """{"koasess":"$secret","koasesssig":"$secret"}""",
            """{"koa:sess":"$secret","koa:sess.sig":"$secret"}""", """{"Cookie":"a=$secret","Set-Cookie":"b=$secret"}""",
            "koasess: $secret", "koasesssig=$secret", "koa:sess=$secret; koa:sess.sig=$secret",
            "Cookie: a=1; b=$secret", "set-cookie: b=$secret; Path=/; HttpOnly", "\"$secret-long-enough-token\"",
        ).forEach { line ->
            val red = Redact.text(line)
            assertTrue(red, secret !in red && "example.org" !in red)
        }
        assertEquals("the rest stays readable", "{\"status\":\"ok\"}", Redact.text("{\"status\":\"ok\"}"))
        assertEquals("\"short\"", Redact.text("\"short\""))
        assertEquals("next line", Redact.text("Cookie: a=1\nnext line").lines().last())
    }

    @Test
    fun clearRemovesTheFile() {
        val file = tempFile()
        val log = DebugLog(file)
        log.log(DebugCategory.ENGINE, "x", null, false)
        log.clear()
        assertTrue(!file.exists())
        assertTrue(log.entries.value.isEmpty())
    }
}
