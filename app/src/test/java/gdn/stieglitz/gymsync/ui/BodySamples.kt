package gdn.stieglitz.gymsync.ui

import gdn.stieglitz.gymsync.data.BodyPart
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.MeasurementAdvice
import gdn.stieglitz.gymsync.data.RatedValue
import gdn.stieglitz.gymsync.data.Rating
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.TissueKind
import gdn.stieglitz.gymsync.data.TrainingZones
import gdn.stieglitz.gymsync.data.ValueRange

/** Made-up body measurements, texts included. No real person's data and no texts of vicoach. */
object BodySamples {
    private fun rated(value: Double, position: Int, steps: Int = 7) = RatedValue(value, Rating(position, steps))

    private fun sample(id: String, time: String, weight: Double, fat: Double, muscle: Double, visceral: Double, shift: Int = 0) = LedgerMeasurement(
        id = id, source = SourceId.VICOACH, time = time, syncedAtMs = SampleData.nowMs,
        inHealthConnect = setOf("weight", "bodyFat", "bodyWater", "leanMass", "heartRate", "oxygen", "hrv"),
        weightKg = weight, bodyFatPercent = fat, leanMassKg = weight * (100 - fat) / 100, waterKg = weight * 0.58,
        heartRate = 62.0, oxygenPercent = 97.0, hrvMs = 48.0, hrvNormal = ValueRange(20.0, 70.0),
        muscle = rated(muscle, 5 - shift),
        muscleParts = mapOf(
            BodyPart.LEFT_ARM to rated(muscle * 0.066, 4 - shift), BodyPart.RIGHT_ARM to rated(muscle * 0.071, 5 - shift),
            BodyPart.TRUNK to rated(muscle * 0.463, 6 - shift), BodyPart.LEFT_LEG to rated(muscle * 0.198, 2), BodyPart.RIGHT_LEG to rated(muscle * 0.202, 3)),
        composition = mapOf(TissueKind.WATER to 58.0, TissueKind.MUSCLE_PROTEIN to 11.0, TissueKind.PASSIVE_TISSUE to 31.0 - fat,
            TissueKind.ESSENTIAL_FAT to 4.0, TissueKind.FAT_RESERVE to 10.0, TissueKind.EXCESS_FAT to fat - 14),
        visceralFat = rated(visceral, 4), waterInCellsKg = weight * 0.58 * 0.61, waterOutsideCellsKg = weight * 0.58 * 0.39, waterBalance = Rating(5, 7),
        cellFitness = rated(6.2, 6), bioAge = rated(36.0, 2, 3),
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
