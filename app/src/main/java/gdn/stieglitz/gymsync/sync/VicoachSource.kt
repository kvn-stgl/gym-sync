package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.records.metadata.Device
import gdn.stieglitz.gymsync.data.AccessRestrictedException
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.LanistaApi
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.VicoachApi
import gdn.stieglitz.gymsync.data.VicoachException
import gdn.stieglitz.gymsync.data.VicoachServerException
import gdn.stieglitz.gymsync.data.VicoachSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.SerializationException

/** vicoach: body measurements (mescan) and no trainings. */
class VicoachSource(
    private val api: VicoachApi,
    private val storage: SyncStorage,
    /** For the texts of vicoach. Only "de" is known to work */
    private val language: String = if (Locale.getDefault().language == "de") "de" else "en",
) : TrainingSource {
    override val id = SourceId.VICOACH
    override val measuringDevice = Device(type = Device.TYPE_SCALE, manufacturer = "cardioscan", model = "mescan")

    /** The login of the current run in its stored form; runs never overlap */
    private var login: String? = null

    override suspend fun connect(): SourceSession? = storage.token(id)?.let { login = it; Session(decode(it)) }

    private fun decode(stored: String): VicoachSession = try {
        LanistaApi.json.decodeFromString(stored)
    } catch (_: SerializationException) {
        throw AuthExpiredException("Stored vicoach login is unreadable") // the original message quotes it
    }

    override suspend fun logout() = storage.clearToken(id, only = login)

    // Never written: there are no trainings, and the weight is part of a measurement
    override fun sessionId(key: String) = "vicoach-session-$key"
    override fun calorieId(key: String) = "vicoach-estimate-$key"
    override fun weightId(id: String) = measurementId(BodyRecords.WEIGHT, id)
    override fun measurementId(type: String, id: String) = VicoachMapper.recordId(type, id)

    private inner class Session(session: VicoachSession) : SourceSession {
        /** A renewed session is stored at once, also in a preview: the old one may be worthless by then */
        private val connection = api.Connection(session) { _, new ->
            val stored = encode(new)
            storage.replaceToken(id, checkNotNull(login), stored).also { if (it) login = stored }
        }
        override val requests get() = connection.requests

        override suspend fun overview(start: LocalDate, end: LocalDate) = SourceOverview(emptyList(), start)
        override suspend fun fetch(item: OverviewItem): RawWorkout = error("vicoach has no trainings")
        override suspend fun weights() = emptyList<SourceWeight>()

        override suspend fun measurements(): List<MeasurementItem> =
            connection.measurements().map { MeasurementItem(it.id, Instant.ofEpochMilli(it.timestamp), signature = "${it.timestamp}|$SHAPE") }

        override suspend fun measurement(item: MeasurementItem, zone: ZoneId, now: Long): LedgerMeasurement {
            val payload = try {
                connection.result(item.id, language)
            } catch (_: AccessRestrictedException) {
                throw MeasurementLockedException()
            } catch (e: VicoachServerException) {
                // Too many requests: going on would make it worse
                throw if (e.status == 429) e else MeasurementUnavailableException(e.message)
            } catch (e: VicoachException) {
                throw IllegalStateException(e.message, e)
            }
            if (VicoachMapper.isLocked(payload)) throw MeasurementLockedException()
            return VicoachMapper.map(item.id, payload, language, zone, now)
        }
    }

    companion object {
        /** Raised when the app takes more from a result than before, so stored measurements are loaded again once */
        private const val SHAPE = 4

        /** The form in which the login is stored */
        fun encode(session: VicoachSession): String = LanistaApi.json.encodeToString(session)
    }
}
