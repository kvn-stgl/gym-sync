package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.kilograms
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import java.time.OffsetDateTime
import kotlin.math.roundToLong

/**
 * Body measurement -> Health Connect, the same for every service. Pure, so it runs as a JVM test.
 *
 * Works on the stored measurement, so a value whose permission comes later can be added without
 * asking the service again. Values outside the limits of Health Connect are left out.
 */
object BodyRecords {
    // Part of the clientRecordId: never change one, or the app loses track of its own records
    const val WEIGHT = "weight"
    const val BODY_FAT = "bodyfat"
    const val BODY_WATER = "water"
    const val LEAN_MASS = "leanmass"
    const val HRV = "hrv"
    const val HEART_RATE = "heartrate"
    const val OXYGEN = "spo2"

    private val MASS = 0.0..1000.0
    private val PERCENT = 0.0..100.0
    private val HRV_MS = 1.0..200.0
    private val BPM = 1L..300L

    /** @param recordId clientRecordId for one of the types above */
    fun map(m: LedgerMeasurement, version: Long, device: Device, recordId: (type: String) -> String): List<Record> {
        val at = OffsetDateTime.parse(m.time)
        val time = at.toInstant()
        val offset = at.offset
        // The user stepped on the device to be measured, so neither typed in nor recorded by the way
        fun meta(type: String) = Metadata.activelyRecorded(device = device, clientRecordId = recordId(type), clientRecordVersion = version)
        fun Double?.within(range: ClosedFloatingPointRange<Double>) = this?.takeIf { it > 0 && it in range }
        return listOfNotNull(
            m.weightKg.within(MASS)?.let { WeightRecord(time, offset, it.kilograms, meta(WEIGHT)) },
            m.bodyFatPercent.within(PERCENT)?.let { BodyFatRecord(time, offset, Percentage(it), meta(BODY_FAT)) },
            m.waterKg.within(MASS)?.let { BodyWaterMassRecord(time, offset, it.kilograms, meta(BODY_WATER)) },
            m.leanMassKg.within(MASS)?.let { LeanBodyMassRecord(time, offset, it.kilograms, meta(LEAN_MASS)) },
            m.hrvMs.within(HRV_MS)?.let { HeartRateVariabilityRmssdRecord(time, offset, it, meta(HRV)) },
            // Health Connect allows a series of a single moment
            m.heartRate?.roundToLong()?.takeIf { it in BPM }?.let {
                HeartRateRecord(time, offset, time, offset, listOf(HeartRateRecord.Sample(time, it)), meta(HEART_RATE))
            },
            m.oxygenPercent.within(PERCENT)?.let { OxygenSaturationRecord(time, offset, Percentage(it), meta(OXYGEN)) },
        )
    }
}
