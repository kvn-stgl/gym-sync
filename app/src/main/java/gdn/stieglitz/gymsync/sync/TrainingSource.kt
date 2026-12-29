package gdn.stieglitz.gymsync.sync

import gdn.stieglitz.gymsync.data.LedgerDay
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.SourceId
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * A service the app reads trainings from. Everything that differs between services lives behind
 * this interface; [SyncEngine] does the rest (change detection, writing, deleting, calories).
 *
 * The record IDs identify our own records in Health Connect and must never change, see AGENTS.md.
 */
interface TrainingSource {
    val id: SourceId

    /** null if the user is not logged in to this service */
    suspend fun connect(): SourceSession?

    /** Called when the service rejected the login ([gdn.stieglitz.gymsync.data.AuthExpiredException]) */
    suspend fun logout()

    fun sessionId(key: String): String
    fun calorieId(key: String): String
    fun weightId(id: String): String
    /** [type]: as in [BodyRecords]. Only for sources with [SourceSession.measurements] */
    fun measurementId(type: String, id: String): String = error("$id has no body measurements")
    /** What the body measurements are taken with */
    val measuringDevice: Device get() = Device(type = Device.TYPE_SCALE)
}

/** One logged-in run against a service. */
interface SourceSession {
    /** Successful requests so far */
    val requests: Int

    suspend fun overview(start: LocalDate, end: LocalDate): SourceOverview
    suspend fun fetch(item: OverviewItem): RawWorkout
    suspend fun weights(): List<SourceWeight>

    /**
     * All body measurements of the user, however old, or null if the service has none to offer.
     * What is missing here is deleted from Health Connect, so throw if the list is incomplete.
     */
    suspend fun measurements(): List<MeasurementItem>? = null

    /**
     * The values of one measurement; [LedgerMeasurement.status] and the like are up to the engine.
     * @throws MeasurementLockedException if the service holds it back
     * @throws IllegalStateException if it cannot be read; the others go on
     * @throws MeasurementUnavailableException if the server failed on this one; the others go on, unless it keeps failing
     */
    suspend fun measurement(item: MeasurementItem, zone: ZoneId, now: Long): LedgerMeasurement = error("No body measurements")
}

/** @property signature changes whenever the measurement changes; the values are only fetched then */
data class MeasurementItem(val id: String, val time: Instant, val signature: String)

/** The service does not hand out this measurement, for example until it is paid for. Not worked around, only shown. */
class MeasurementLockedException : Exception("Measurement is locked by the service")

/** The server failed on this measurement. It may be the only one with a problem, so it must not hold up the others. */
class MeasurementUnavailableException(message: String?) : IOException(message)

/**
 * What the service lists for the requested period.
 *
 * A workout that is missing here is deleted from Health Connect, but only from [coveredFrom] on.
 * If older workouts could not be listed, [coveredFrom] must say so. If the answer cannot be
 * understood, throw: an empty list means "the user deleted everything".
 */
data class SourceOverview(val items: List<OverviewItem>, val coveredFrom: LocalDate)

/** @property key identifies the workout within its source: the day for Lanista, else an ID of the service */
data class OverviewItem(
    val key: String,
    /** YYYY-MM-DD */
    val day: String,
    /** Changes whenever the workout changes; the details are only fetched then */
    val signature: String,
)

/**
 * A fetched workout. Mapping is a separate step, so the engine can skip a workout with broken
 * data (IllegalArgumentException, IllegalStateException) without hiding errors from the network.
 */
fun interface RawWorkout {
    /** null if the workout is empty */
    fun map(zone: ZoneId, now: Long): MappedWorkout?
}

/** Both sides of a workout: the records for Health Connect and the entry for the ledger. */
data class MappedWorkout(
    val records: DayRecords,
    val entry: LedgerDay,
    /** Part of the data could not be read this time: written as it is and fetched again on the next run */
    val incomplete: Boolean = false,
    /** Part of the data could not be read, even if it is not worth trying again and again */
    val partial: Boolean = incomplete,
)

/**
 * Record types a workout can bring besides its session and distances, and those of a body measurement. The names are stored in the
 * sync state to find the records again: never rename or remove one.
 */
object ExtraRecords {
    val types: Map<String, KClass<out Record>> = mapOf(
        "session" to ExerciseSessionRecord::class,
        "kcal" to ActiveCaloriesBurnedRecord::class,
        "heartRate" to HeartRateRecord::class,
        "power" to PowerRecord::class,
        "speed" to SpeedRecord::class,
        "steps" to StepsCadenceRecord::class,
        "pedaling" to CyclingPedalingCadenceRecord::class,
        "elevation" to ElevationGainedRecord::class,
        "floors" to FloorsClimbedRecord::class,
        "weight" to WeightRecord::class,
        "bodyFat" to BodyFatRecord::class,
        "bodyWater" to BodyWaterMassRecord::class,
        "leanMass" to LeanBodyMassRecord::class,
        "hrv" to HeartRateVariabilityRmssdRecord::class,
        "oxygen" to OxygenSaturationRecord::class,
    )

    fun ref(r: Record): String =
        name(r) + ":" + checkNotNull(r.metadata.clientRecordId)

    fun name(r: Record): String = types.entries.first { it.value == r::class }.key

    fun type(ref: String): KClass<out Record> = types.getValue(ref.substringBefore(':'))
    fun id(ref: String): String = ref.substringAfter(':')
}

data class SourceWeight(val id: String, val date: LocalDate, val kg: Double?)
