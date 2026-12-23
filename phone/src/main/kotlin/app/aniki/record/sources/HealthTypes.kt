package app.aniki.record.sources

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalBodyTemperatureRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SexualActivityRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import java.time.Instant
import java.time.ZoneOffset
import kotlin.reflect.KClass

/** When a record happened. [zone] is the local offset, if the app that wrote it said so. */
class Span(val from: Instant, val to: Instant, val zone: ZoneOffset?)

/** One kind of Health Connect record: its name in the ledger and how to take it apart. */
class HealthType<T : Record>(
    val name: String,
    val kind: KClass<T>,
    private val span: (T) -> Span,
    private val fields: (T) -> List<Pair<String, Any?>>,
) {
    val permission: String = HealthPermission.getReadPermission(kind)

    @Suppress("UNCHECKED_CAST")
    fun span(record: Record): Span = span.invoke(record as T)

    @Suppress("UNCHECKED_CAST")
    fun fields(record: Record): List<Pair<String, Any?>> = fields.invoke(record as T)
}

private fun at(t: Instant, zone: ZoneOffset?) = Span(t, t, zone)

/** Samples as [milliseconds after the start, value]. */
private fun <S> samples(start: Instant, list: List<S>, time: (S) -> Instant, value: (S) -> Any) =
    "samples" to list.map { listOf(time(it).toEpochMilli() - start.toEpochMilli(), value(it)) }

/** Everything the app reads from Health Connect. It takes whatever any app or watch wrote there; it knows no brand. */
val HEALTH_TYPES: List<HealthType<*>> = listOf(
    HealthType("sleep", SleepSessionRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { r ->
        listOf(
            "title" to r.title,
            "notes" to r.notes,
            "stages" to r.stages.map {
                listOf(it.startTime.toEpochMilli() - r.startTime.toEpochMilli(), it.endTime.toEpochMilli() - r.startTime.toEpochMilli(), it.stage)
            },
        )
    },
    HealthType("heart_rate", HeartRateRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { r ->
        listOf(samples(r.startTime, r.samples, { it.time }, { it.beatsPerMinute }))
    },
    HealthType("resting_heart_rate", RestingHeartRateRecord::class, { at(it.time, it.zoneOffset) }) { listOf("bpm" to it.beatsPerMinute) },
    HealthType("heart_rate_variability", HeartRateVariabilityRmssdRecord::class, { at(it.time, it.zoneOffset) }) {
        listOf("rmssd_ms" to it.heartRateVariabilityMillis)
    },
    HealthType("oxygen_saturation", OxygenSaturationRecord::class, { at(it.time, it.zoneOffset) }) { listOf("percent" to it.percentage.value) },
    HealthType("respiratory_rate", RespiratoryRateRecord::class, { at(it.time, it.zoneOffset) }) { listOf("per_minute" to it.rate) },
    HealthType("skin_temperature", SkinTemperatureRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { r ->
        listOf(
            "baseline_c" to r.baseline?.inCelsius,
            "where" to r.measurementLocation,
            samples(r.startTime, r.deltas, { it.time }, { it.delta.inCelsius }),
        )
    },
    HealthType("body_temperature", BodyTemperatureRecord::class, { at(it.time, it.zoneOffset) }) {
        listOf("c" to it.temperature.inCelsius, "where" to it.measurementLocation)
    },
    HealthType("basal_body_temperature", BasalBodyTemperatureRecord::class, { at(it.time, it.zoneOffset) }) {
        listOf("c" to it.temperature.inCelsius, "where" to it.measurementLocation)
    },
    HealthType("blood_pressure", BloodPressureRecord::class, { at(it.time, it.zoneOffset) }) {
        listOf(
            "systolic_mmhg" to it.systolic.inMillimetersOfMercury,
            "diastolic_mmhg" to it.diastolic.inMillimetersOfMercury,
            "posture" to it.bodyPosition,
            "where" to it.measurementLocation,
        )
    },
    HealthType("blood_glucose", BloodGlucoseRecord::class, { at(it.time, it.zoneOffset) }) {
        listOf("mmol_l" to it.level.inMillimolesPerLiter, "source" to it.specimenSource, "meal" to it.mealType, "relation" to it.relationToMeal)
    },
    HealthType("steps", StepsRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { listOf("count" to it.count) },
    HealthType("distance", DistanceRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { listOf("m" to it.distance.inMeters) },
    HealthType("floors", FloorsClimbedRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { listOf("count" to it.floors) },
    HealthType("elevation", ElevationGainedRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) {
        listOf("m" to it.elevation.inMeters)
    },
    HealthType("active_calories", ActiveCaloriesBurnedRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) {
        listOf("kcal" to it.energy.inKilocalories)
    },
    HealthType("total_calories", TotalCaloriesBurnedRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) {
        listOf("kcal" to it.energy.inKilocalories)
    },
    HealthType("exercise", ExerciseSessionRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { r ->
        listOf(
            "type" to r.exerciseType,
            "title" to r.title,
            "notes" to r.notes,
            "segments" to r.segments.map {
                listOf(it.startTime.toEpochMilli() - r.startTime.toEpochMilli(), it.endTime.toEpochMilli() - r.startTime.toEpochMilli(), it.segmentType, it.repetitions)
            },
            "laps" to r.laps.map {
                listOf(it.startTime.toEpochMilli() - r.startTime.toEpochMilli(), it.endTime.toEpochMilli() - r.startTime.toEpochMilli(), it.length?.inMeters)
            },
        )
    },
    HealthType("speed", SpeedRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { r ->
        listOf(samples(r.startTime, r.samples, { it.time }, { it.speed.inMetersPerSecond }))
    },
    HealthType("power", PowerRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { r ->
        listOf(samples(r.startTime, r.samples, { it.time }, { it.power.inWatts }))
    },
    HealthType("steps_cadence", StepsCadenceRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { r ->
        listOf(samples(r.startTime, r.samples, { it.time }, { it.rate }))
    },
    HealthType("cycling_cadence", CyclingPedalingCadenceRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { r ->
        listOf(samples(r.startTime, r.samples, { it.time }, { it.revolutionsPerMinute }))
    },
    HealthType("vo2max", Vo2MaxRecord::class, { at(it.time, it.zoneOffset) }) {
        listOf("ml_kg_min" to it.vo2MillilitersPerMinuteKilogram, "method" to it.measurementMethod)
    },
    HealthType("weight", WeightRecord::class, { at(it.time, it.zoneOffset) }) { listOf("kg" to it.weight.inKilograms) },
    HealthType("height", HeightRecord::class, { at(it.time, it.zoneOffset) }) { listOf("m" to it.height.inMeters) },
    HealthType("body_fat", BodyFatRecord::class, { at(it.time, it.zoneOffset) }) { listOf("percent" to it.percentage.value) },
    HealthType("lean_mass", LeanBodyMassRecord::class, { at(it.time, it.zoneOffset) }) { listOf("kg" to it.mass.inKilograms) },
    HealthType("bone_mass", BoneMassRecord::class, { at(it.time, it.zoneOffset) }) { listOf("kg" to it.mass.inKilograms) },
    HealthType("body_water", BodyWaterMassRecord::class, { at(it.time, it.zoneOffset) }) { listOf("kg" to it.mass.inKilograms) },
    HealthType("basal_metabolic_rate", BasalMetabolicRateRecord::class, { at(it.time, it.zoneOffset) }) {
        listOf("kcal_day" to it.basalMetabolicRate.inKilocaloriesPerDay)
    },
    HealthType("hydration", HydrationRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) { listOf("ml" to it.volume.inMilliliters) },
    HealthType("nutrition", NutritionRecord::class, { Span(it.startTime, it.endTime, it.startZoneOffset) }) {
        listOf(
            "name" to it.name,
            "meal" to it.mealType,
            "kcal" to it.energy?.inKilocalories,
            "protein_g" to it.protein?.inGrams,
            "carbohydrate_g" to it.totalCarbohydrate?.inGrams,
            "sugar_g" to it.sugar?.inGrams,
            "fibre_g" to it.dietaryFiber?.inGrams,
            "fat_g" to it.totalFat?.inGrams,
            "saturated_fat_g" to it.saturatedFat?.inGrams,
            "sodium_g" to it.sodium?.inGrams,
            "potassium_g" to it.potassium?.inGrams,
            "caffeine_g" to it.caffeine?.inGrams,
        )
    },
    HealthType("sexual_activity", SexualActivityRecord::class, { at(it.time, it.zoneOffset) }) { emptyList() },
)
