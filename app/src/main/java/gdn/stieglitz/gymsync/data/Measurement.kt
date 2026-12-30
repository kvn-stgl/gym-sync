package gdn.stieglitz.gymsync.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.OffsetDateTime

/**
 * One body measurement at a point in time, in a form that knows no service. Everything is optional:
 * what a service did not deliver stays null and is never shown or written as 0.
 *
 * Holds more than Health Connect can take, because the app shows it. Nothing that is not shown
 * belongs in here (no name, age, height, gym).
 */
@Serializable
data class LedgerMeasurement(
    /** ID of the measurement in its source */
    val id: String,
    val source: SourceId,
    /** ISO 8601 with offset */
    val time: String,
    val status: LedgerStatus = LedgerStatus.SYNCED,
    val syncedAtMs: Long = 0,
    /** Types that are in Health Connect (names in ExtraRecords); in a preview those that would be */
    val inHealthConnect: Set<String> = emptySet(),

    val weightKg: Double? = null,
    val bodyFatPercent: Double? = null,
    val leanMassKg: Double? = null,
    val waterKg: Double? = null,
    /** Rates [waterKg]; [waterBalance] is about how the water is spread */
    val waterRating: Rating? = null,
    val heartRate: Double? = null,
    val oxygenPercent: Double? = null,
    val hrvMs: Double? = null,
    /** Range the service considers normal for everybody */
    val hrvNormal: ValueRange? = null,
    /** Range the service considers normal for this person; it needs several measurements for that */
    val hrvOwnNormal: ValueRange? = null,
    val heartRating: Rating? = null,
    val oxygenRating: Rating? = null,
    val hrvRating: Rating? = null,
    /** Calculated when mapping, because the height itself is not kept */
    val bmi: Double? = null,

    val muscle: RatedValue? = null,
    val muscleParts: Map<BodyPart, RatedValue> = emptyMap(),
    /** Share of the body weight in percent */
    val composition: Map<TissueKind, Double> = emptyMap(),
    /** All fat of the body in kilograms */
    val fatMass: RatedValue? = null,
    /** What [fatMass] is made of, in kilograms; only the kinds of fat */
    val fatParts: Map<TissueKind, Double> = emptyMap(),
    val visceralFat: RatedValue? = null,
    val waterInCellsKg: Double? = null,
    val waterOutsideCellsKg: Double? = null,
    val waterBalance: Rating? = null,
    /** In degrees; the app of vicoach calls it the phase angle */
    val cellFitness: RatedValue? = null,

    val bioAge: RatedValue? = null,
    val trainingZones: TrainingZones? = null,
    val advice: MeasurementAdvice? = null,
) {
    /** Key in [Ledger.measurements] */
    val ledgerId get() = source.ledgerKey(id)
    val instant: Instant get() = OffsetDateTime.parse(time).toInstant()

    /** false if the service delivered nothing the app can use */
    val hasValues get() = copy(inHealthConnect = emptySet(), hrvNormal = null, hrvOwnNormal = null, heartRating = null, oxygenRating = null, hrvRating = null,
        waterRating = null, waterBalance = null, advice = null) !=
        LedgerMeasurement(id, source, time, status, syncedAtMs)
}

/** How the service rates a value: step [position] of [steps], counted from 1. */
@Serializable
data class Rating(
    val position: Int,
    val steps: Int,
    /** What each step stands for, in the unit of the value and in the order of the steps; empty if the service did not say it clearly */
    val ranges: List<StepRange> = emptyList(),
) {
    companion object {
        /** null unless it is a usable scale; [ranges] only count if there is one for every step */
        fun of(position: Int?, steps: Int?, ranges: List<StepRange> = emptyList()): Rating? =
            if (position != null && steps != null && steps in 2..MAX_STEPS && position in 1..steps)
                Rating(position, steps, ranges.takeIf { it.size == steps }.orEmpty())
            else null

        private const val MAX_STEPS = 12
    }
}

@Serializable
data class RatedValue(val value: Double, val rating: Rating? = null)

/** Limits of one step of a [Rating]; the first and the last are open at one end. */
@Serializable
data class StepRange(val min: Double? = null, val max: Double? = null)

@Serializable
data class ValueRange(val min: Double, val max: Double)

/** Side of the measured person, not of the picture. Stored by name: never rename an entry. */
@Serializable
enum class BodyPart { LEFT_ARM, RIGHT_ARM, TRUNK, LEFT_LEG, RIGHT_LEG }

/** What the body weight is made of. Stored by name: never rename an entry. */
@Serializable
enum class TissueKind {
    /** All water of the body, not only that in the muscles */
    WATER, MUSCLE_PROTEIN, PASSIVE_TISSUE, ESSENTIAL_FAT, FAT_RESERVE, EXCESS_FAT;

    val isFat get() = this in FAT

    companion object {
        val FAT = listOf(ESSENTIAL_FAT, FAT_RESERVE, EXCESS_FAT)
    }
}

/** Stored by name: never rename an entry. */
@Serializable
enum class ZoneKind { REGENERATIVE, BASIC_EXTENSIVE, BASIC_INTENSIVE, DEVELOPMENT, PEAK }

/** Training ranges as the service estimated them, presumably beats per minute. */
@Serializable
data class TrainingZones(
    /** Lower limit of the first zone */
    val from: Double,
    /** Upper limit of each [ZoneKind] in order; a zone starts where the one before ends */
    val upTo: List<Double>,
    val notRecommended: Set<ZoneKind> = emptySet(),
)

/**
 * Texts of the service about a measurement, stored word for word: they are its content, not text of
 * the app, and cannot be rebuilt from codes. A deliberate exception to "never persist display text".
 */
@Serializable
data class MeasurementAdvice(
    /** Language the texts were asked for in */
    val language: String,
    /** Most important first */
    val items: List<Item>,
) {
    @Serializable
    data class Item(val title: String, val what: String = "", val how: String = "")
}
