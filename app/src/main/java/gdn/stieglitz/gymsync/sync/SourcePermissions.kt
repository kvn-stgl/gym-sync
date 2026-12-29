package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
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
import gdn.stieglitz.gymsync.data.SourceId
import kotlin.reflect.KClass

/** Which Health Connect permissions the connected services need. Only those are asked for. */
object SourcePermissions {
    /** Without these nothing of a service can be synced. */
    fun required(source: SourceId): Set<String> = when (source) {
        SourceId.LANISTA, SourceId.TECHNOGYM -> write(ExerciseSessionRecord::class, DistanceRecord::class)
        // Every value stands on its own, and the app shows them even if none may be written
        SourceId.VICOACH -> emptySet()
    }

    /** Data types that are left out if the user does not allow them. */
    fun optional(source: SourceId): Set<String> = when (source) {
        SourceId.LANISTA -> write(WeightRecord::class)
        SourceId.TECHNOGYM -> write(ActiveCaloriesBurnedRecord::class, HeartRateRecord::class, PowerRecord::class, SpeedRecord::class,
            StepsCadenceRecord::class, CyclingPedalingCadenceRecord::class, ElevationGainedRecord::class, FloorsClimbedRecord::class)
        SourceId.VICOACH -> write(WeightRecord::class, BodyFatRecord::class, BodyWaterMassRecord::class, LeanBodyMassRecord::class,
            HeartRateVariabilityRmssdRecord::class, HeartRateRecord::class, OxygenSaturationRecord::class)
    }

    /** Everything to ask for. */
    fun requested(connected: Set<SourceId>): Set<String> =
        // Before anything is connected: what trainings need
        if (connected.isEmpty()) required(SourceId.LANISTA) else connected.flatMap { required(it) + optional(it) }.toSet()

    /** The connected services that cannot be synced with what the user [granted]; they never block the others. */
    fun blocked(connected: Set<SourceId>, granted: Set<String>): Set<SourceId> =
        connected.filterNot { granted.containsAll(required(it)) }.toSet()

    private fun write(vararg types: KClass<out Record>) = types.map { HealthPermission.getWritePermission(it) }.toSet()
}
