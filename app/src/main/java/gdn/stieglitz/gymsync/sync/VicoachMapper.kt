package gdn.stieglitz.gymsync.sync

import gdn.stieglitz.gymsync.data.BodyPart
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.MeasurementAdvice
import gdn.stieglitz.gymsync.data.RatedValue
import gdn.stieglitz.gymsync.data.Rating
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.StepRange
import gdn.stieglitz.gymsync.data.TissueKind
import gdn.stieglitz.gymsync.data.TrainingZones
import gdn.stieglitz.gymsync.data.ValueRange
import gdn.stieglitz.gymsync.data.ZoneKind
import gdn.stieglitz.gymsync.data.obj
import gdn.stieglitz.gymsync.data.prim
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.ZoneId

/**
 * vicoach result -> body measurement. Mapping rules: docs/MAPPING.md. Pure, without Android services.
 *
 * Takes only what the app shows or writes. A value that is missing, implausible or in another unit
 * than expected is left out.
 */
object VicoachMapper {
    /** Part of the records in Health Connect: must never change */
    fun recordId(type: String, id: String) = "vicoach-$type-$id"

    /** Whether the service holds the values back. The two subscription flags alone may only name the tariff. */
    fun isLocked(payload: JsonObject): Boolean {
        val result = payload.obj("result")
        fun flag(name: String) = listOf(payload, result).any { it?.prim(name)?.booleanOrNull == true }
        return flag("paymentRequired") || flag("pendingPayment") ||
            (result.isNullOrEmpty() && (flag("mescanPayPerUse") || flag("mescanPaySubscription")))
    }

    /**
     * @param zone vicoach names no time zone; ASSUMPTION: the one of the phone
     * @throws IllegalStateException if this is not the result of measurement [id]
     */
    fun map(id: String, payload: JsonObject, language: String, zone: ZoneId, now: Long): LedgerMeasurement {
        val info = payload.obj("measurementInfo") ?: error("no measurementInfo")
        check(info.prim("_id")?.contentOrNull == id) { "result of another measurement" }
        val at = info.prim("timestamp")?.longOrNull?.takeIf { it > 0 } ?: error("no time")
        // Health Connect refuses those; the next run tries again
        check(at <= now) { "time lies in the future" }
        val result = payload.obj("result") ?: error("no result")

        val overview = result.data("overview", "%")
        val weight = result.obj("overview")?.obj("userAtMeasurementTime").positive("weight", MAX_KG)
        // In centimetres. Only used for the BMI and not kept
        val height = result.obj("overview")?.obj("userAtMeasurementTime").positive("height", 250.0)?.takeIf { it >= 100 }
        val muscles = result.obj("muscleDistribution")
        val water = result.data("water", "kg")
        val hrv = result.data("hrvWorkoutReadiness", "ms")
        val measurement = LedgerMeasurement(
            id = id,
            source = SourceId.VICOACH,
            time = Instant.ofEpochMilli(at).atZone(zone).toOffsetDateTime().toString(),
            weightKg = weight,
            bodyFatPercent = overview.positive("fatMassValue", 100.0),
            leanMassKg = overview.positive("fatFreeMassValue", 100.0)?.let { percent -> weight?.let { it * percent / 100 } },
            waterKg = water.positive("total", MAX_KG),
            waterRating = result.obj("water")?.rating("kg"),
            heartRate = result.data("ecg", "bpm").positive("avgHeartRate", 300.0),
            oxygenPercent = result.data("oxygen", "%").positive("spo2", 100.0),
            hrvMs = hrv.positive("rmssd", 1000.0),
            hrvNormal = hrv?.obj("baselineStandard")?.range(),
            hrvOwnNormal = hrv?.obj("baselineIndividual")?.range(),
            heartRating = result.obj("ecg")?.rating("bpm"),
            oxygenRating = result.obj("oxygen")?.rating("%"),
            hrvRating = result.obj("hrvWorkoutReadiness")?.rating("ms"),
            bmi = height?.let { h -> weight?.let { it / (h / 100 * h / 100) } },
            muscle = result.rated("muscleMass", "kg", "total", MAX_KG),
            muscleParts = PARTS.mapNotNull { (part, name) -> muscles?.rated(name, "kg", "total", MAX_KG)?.let { part to it } }.toMap(),
            // 0 is a real value here: not everybody has excess fat
            composition = TISSUES.mapNotNull { (kind, name) -> overview?.number(name)?.takeIf { it in 0.0..100.0 }?.let { kind to it } }.toMap(),
            fatMass = result.rated("fatMass", "kg", "total", MAX_KG),
            fatParts = result.data("fatMass", "kg").let { fat ->
                TISSUES.filter { (kind, _) -> kind.isFat }.mapNotNull { (kind, name) -> fat?.number(name)?.takeIf { it in 0.0..MAX_KG }?.let { kind to it } }.toMap()
            },
            visceralFat = result.rated("visceralFat", "kg", "visceralFat", MAX_KG),
            waterInCellsKg = water.positive("intraCellularWater", MAX_KG),
            waterOutsideCellsKg = water.positive("extraCellularWater", MAX_KG),
            waterBalance = result.obj("waterBalance")?.rating("%"),
            cellFitness = result.rated("cellFitness", "°", "cellFitnessValue", 90.0),
            bioAge = result.rated("bioAge", "", "bioAge", 150.0),
            trainingZones = result.data("trainingRanges", "")?.let(::zones),
            advice = advice(payload, language),
        )
        check(measurement.hasValues) { "no usable value" }
        return measurement
    }

    private fun JsonObject.range(): ValueRange? {
        val min = number("min")
        val max = number("max")
        return if (min != null && max != null && min >= 0 && min < max) ValueRange(min, max) else null
    }

    private fun zones(data: JsonObject): TrainingZones? {
        val ranges = data.obj("trainingRanges") ?: return null
        val limits = ZONE_LIMITS.map { ranges.number(it)?.takeIf { v -> v in 20.0..300.0 } ?: return null }
        if (limits.zipWithNext().any { (a, b) -> a >= b }) return null
        // Was always empty so far. Only what names a zone beyond doubt counts
        val avoid = (data["rangesNotRecommended"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(ZONE_NAMES::get) }.toSet()
        return TrainingZones(limits.first(), limits.drop(1), avoid)
    }

    private fun advice(payload: JsonObject, language: String): MeasurementAdvice? =
        (payload["recommendations"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .sortedBy { it.number("ranking") ?: Double.MAX_VALUE }
            .mapNotNull { r ->
                fun text(name: String) = r.prim(name)?.takeIf { it.isString }?.content?.trim().orEmpty()
                MeasurementAdvice.Item(text("short"), text("what"), text("how")).takeIf { it.title.isNotEmpty() || it.what.isNotEmpty() || it.how.isNotEmpty() }
            }.takeIf { it.isNotEmpty() }?.let { MeasurementAdvice(language, it) }

    /** The values of a block, or null if they are in another unit than [unit] */
    private fun JsonObject.data(block: String, unit: String): JsonObject? =
        obj(block)?.obj("data")?.takeIf { d -> d["unit"].let { if (it == null || it is JsonNull) "" else (it as? JsonPrimitive)?.content?.trim() } == unit }

    private fun JsonObject.rated(block: String, unit: String, value: String, max: Double): RatedValue? =
        data(block, unit).positive(value, max)?.let { RatedValue(it, obj(block)?.rating(unit)) }

    private fun JsonObject.rating(unit: String): Rating? = obj("rating")?.let {
        Rating.of(it.prim("positionInRange")?.intOrNull, it.prim("numberOfRanges")?.intOrNull, ranges(it, unit))
    }

    /** The limits come as texts such as "<1,5 kg", "3,5-2,4kg" or "2 kg". All of them must be understood, or none is shown. */
    private fun ranges(rating: JsonObject, unit: String): List<StepRange> = (rating["ranges"] as? JsonArray).orEmpty().map {
        val text = (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: return emptyList()
        val (sign, first, second, textUnit) = RANGE.matchEntire(text.trim())?.destructured ?: return emptyList()
        if (textUnit.isNotEmpty() && textUnit != unit) return emptyList()
        val a = first.replace(',', '.').toDouble()
        val b = second.ifEmpty { null }?.replace(',', '.')?.toDouble()
        when {
            sign.isEmpty() -> StepRange(minOf(a, b ?: a), maxOf(a, b ?: a))
            b != null -> return emptyList()
            sign == "<" -> StepRange(max = a)
            else -> StepRange(min = a)
        }
    }

    private fun JsonObject.number(key: String): Double? = prim(key)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

    private fun JsonObject?.positive(key: String, max: Double): Double? = this?.number(key)?.takeIf { it > 0 && it <= max }

    private const val MAX_KG = 1000.0
    private val RANGE = Regex("""([<>]?)\s*(\d{1,4}(?:[.,]\d{1,2})?)(?:\s*-\s*(\d{1,4}(?:[.,]\d{1,2})?))?\s*(kg|%|°|bpm|)""")

    private val PARTS = listOf(BodyPart.LEFT_ARM to "leftArm", BodyPart.RIGHT_ARM to "rightArm", BodyPart.TRUNK to "trunk",
        BodyPart.LEFT_LEG to "leftLeg", BodyPart.RIGHT_LEG to "rightLeg")

    private val TISSUES = listOf(TissueKind.WATER to "water", TissueKind.MUSCLE_PROTEIN to "muscleProtein", TissueKind.PASSIVE_TISSUE to "passiveBodyTissue",
        TissueKind.ESSENTIAL_FAT to "essentialFat", TissueKind.FAT_RESERVE to "fatReserve", TissueKind.EXCESS_FAT to "excessiveFat")

    private val ZONE_LIMITS = listOf("regenerativeMin", "regenerativeMax", "basicExtensiveMax", "basicIntensiveMax", "developmentMax", "peakMax")
    private val ZONE_NAMES = mapOf("regenerative" to ZoneKind.REGENERATIVE, "basicExtensive" to ZoneKind.BASIC_EXTENSIVE,
        "basicIntensive" to ZoneKind.BASIC_INTENSIVE, "development" to ZoneKind.DEVELOPMENT, "peak" to ZoneKind.PEAK)
}
