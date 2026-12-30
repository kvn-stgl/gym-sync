package gdn.stieglitz.gymsync.ui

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

/** Made-up body measurements, texts included. No real person's data and no texts of vicoach. */
object BodySamples {
    private fun rated(value: Double, position: Int, steps: Int = 7, ranges: List<StepRange> = emptyList()) = RatedValue(value, Rating(position, steps, ranges))

    /** Made-up limits: open at both ends, best last. */
    private fun ranges(vararg limits: Pair<Double?, Double?>) = limits.map { StepRange(it.first, it.second) }
    /** Seven made-up levels, more is better, with [value] in the middle of level [position]. */
    private fun rising(value: Double, position: Int): RatedValue {
        val limits = (1..6).map { Math.round((value + (it - position + 0.5) * value * 0.06) * 10) / 10.0 }
        return rated(value, position, ranges = (0..6).map { StepRange(limits.getOrNull(it - 1), limits.getOrNull(it)) })
    }
    private val heartRanges = ranges(110.0 to null, 105.0 to 110.0, 100.0 to 104.0, 90.0 to 99.0, 80.0 to 89.0, 75.0 to 79.0, null to 75.0)
    private val oxygenRanges = ranges(null to 90.0, 90.0 to 94.0, 95.0 to 100.0)
    private val fatRanges = ranges(30.0 to null, 26.0 to 30.0, 22.0 to 25.9, 18.0 to 21.9, 14.0 to 17.9, 10.0 to 13.9, null to 10.0)
    private val visceralRanges = ranges(4.5 to null, 3.5 to 4.5, 2.5 to 3.4, 1.5 to 2.4, 1.0 to 1.4, 0.6 to 0.9, null to 0.6)
    private val cellRanges = ranges(null to 3.0, 3.0 to 3.9, 4.0 to 4.9, 5.0 to 5.4, 5.5 to 5.9, 6.0 to 6.9, 6.9 to null)
    private val balanceRanges = ranges(48.0 to null, 46.0 to 48.0, 44.0 to 45.9, 42.0 to 43.9, 38.0 to 41.9, 35.0 to 37.9, null to 35.0)
    private val ageRanges = ranges(46.0 to null, 33.0 to 46.0, null to 33.0)

    private fun sample(id: String, time: String, weight: Double, fat: Double, muscle: Double, visceral: Double, shift: Int = 0) = LedgerMeasurement(
        id = id, source = SourceId.VICOACH, time = time, syncedAtMs = SampleData.nowMs,
        inHealthConnect = setOf("weight", "bodyFat", "bodyWater", "leanMass", "heartRate", "oxygen", "hrv"),
        weightKg = weight, bodyFatPercent = fat, leanMassKg = weight * (100 - fat) / 100, waterKg = weight * 0.58, waterRating = rising(weight * 0.58, 5 - shift).rating,
        heartRate = 62.0, oxygenPercent = 97.0, hrvMs = 48.0, hrvNormal = ValueRange(20.0, 70.0),
        hrvOwnNormal = if (shift == 0) ValueRange(38.0, 56.0) else null, heartRating = Rating(7, 7, heartRanges), oxygenRating = Rating(3, 3, oxygenRanges), hrvRating = Rating(3, 3),
        bmi = weight / 3.24,
        muscle = rising(muscle, 5 - shift),
        muscleParts = mapOf(
            BodyPart.LEFT_ARM to rising(muscle * 0.066, 4 - shift), BodyPart.RIGHT_ARM to rising(muscle * 0.071, 5 - shift),
            BodyPart.TRUNK to rising(muscle * 0.463, 6 - shift), BodyPart.LEFT_LEG to rising(muscle * 0.198, 2), BodyPart.RIGHT_LEG to rising(muscle * 0.202, 3)),
        composition = mapOf(TissueKind.WATER to 58.0, TissueKind.MUSCLE_PROTEIN to 11.0, TissueKind.PASSIVE_TISSUE to 31.0 - fat,
            TissueKind.ESSENTIAL_FAT to 4.0, TissueKind.FAT_RESERVE to 10.0, TissueKind.EXCESS_FAT to fat - 14),
        fatMass = rated(weight * fat / 100, if (shift < 2) 5 else 4, ranges = fatRanges),
        fatParts = mapOf(TissueKind.ESSENTIAL_FAT to weight * 0.04, TissueKind.FAT_RESERVE to weight * 0.1, TissueKind.EXCESS_FAT to weight * (fat - 14) / 100),
        visceralFat = rated(visceral, 4, ranges = visceralRanges), waterInCellsKg = weight * 0.58 * 0.61, waterOutsideCellsKg = weight * 0.58 * 0.39, waterBalance = Rating(5, 7, balanceRanges),
        cellFitness = rated(6.2, 6, ranges = cellRanges), bioAge = rated(36.0, 2, 3, ageRanges),
        trainingZones = TrainingZones(95.0, listOf(114.0, 133.0, 152.0, 171.0, 190.0)),
        advice = MeasurementAdvice("en", listOf(
            MeasurementAdvice.Item("Example headline", "An invented sentence that says what could be done.", "Another invented sentence that says how to go about it."),
            MeasurementAdvice.Item("Second example", "Invented <b>text</b> with a link: https://example.org", "Invented instructions."),
        )),
    )

    val latest = sample("m3", "2026-12-10T09:24:00+01:00", 79.6, 18.4, 36.4, 1.6)
    val before = sample("m2", "2026-06-02T17:05:00+02:00", 81.2, 20.2, 35.9, 2.0, shift = 1)
    val first = sample("m1", "2023-07-17T10:12:00+02:00", 84.0, 22.3, 35.1, 2.4, shift = 2)
    val all = listOf(latest, before, first)
}
