package app.forma.coach.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import app.forma.coach.data.Meal
import app.forma.coach.data.MealType
import app.forma.coach.data.Nutrient
import app.forma.coach.data.Workout
import app.forma.coach.data.of
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import androidx.health.connect.client.records.MealType as HcMealType

enum class HealthAvailability { AVAILABLE, NEEDS_UPDATE, UNAVAILABLE }

data class ExternalActivity(val title: String, val startMillis: Long, val minutes: Long)

/** What the app reads back from Health Connect (and so from Samsung Health, which syncs into it). */
data class HealthSnapshot(
    val stepsToday: Long? = null,
    val activeKcalToday: Double? = null,
    val sleepMinutes: Long? = null,
    val weightKg: Double? = null,
    val weightAtMillis: Long? = null,
    val restingHeartRate: Long? = null,
    val recentActivities: List<ExternalActivity> = emptyList(),
    /** When these figures were read from Health Connect. */
    val readAtMillis: Long = 0,
) {
    val isEmpty: Boolean
        get() = stepsToday == null && activeKcalToday == null && sleepMinutes == null &&
            weightKg == null && restingHeartRate == null && recentActivities.isEmpty()
}

/**
 * Bridge to Health Connect, Android's shared health data store. Samsung Health syncs with Health
 * Connect in both directions, so reading here picks up steps, sleep, weight and workouts recorded
 * by Samsung Health or a Galaxy Watch, and the meals and sessions written here show up there.
 */
class HealthConnectManager(private val context: Context) {

    val readPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
    )

    val writePermissions: Set<String> = setOf(
        HealthPermission.getWritePermission(NutritionRecord::class),
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
    )

    val allPermissions: Set<String> = readPermissions + writePermissions

    fun availability(): HealthAvailability = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.NEEDS_UPDATE
        else -> HealthAvailability.UNAVAILABLE
    }

    private fun client(): HealthConnectClient? =
        if (availability() == HealthAvailability.AVAILABLE) runCatching { HealthConnectClient.getOrCreate(context) }.getOrNull()
        else null

    fun permissionContract(): ActivityResultContract<Set<String>, Set<String>> =
        PermissionController.createRequestPermissionResultContract()

    suspend fun grantedPermissions(): Set<String> =
        runCatching { client()?.permissionController?.getGrantedPermissions() }.getOrNull() ?: emptySet()

    /** Opens the Health Connect app (or its Play Store page when it needs installing/updating). */
    fun settingsIntent(): Intent = when (availability()) {
        HealthAvailability.AVAILABLE -> Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
        else -> Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata"))
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // --- Reading --------------------------------------------------------------------------------

    suspend fun snapshot(): HealthSnapshot? {
        val client = client() ?: return null
        val granted = grantedPermissions()
        if (granted.none { it in readPermissions }) return null
        fun can(type: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>) =
            HealthPermission.getReadPermission(type) in granted

        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        // The whole calendar day, not midnight until now. Samsung Health keeps the day's steps in one
        // record that spans the day, and a total only counts the share of a record that lies inside
        // the range asked for, so asking up to now would report a fraction of the steps taken.
        val (dayStart, dayEnd) = dayBounds(LocalDate.now(zone), zone)
        val today = TimeRangeFilter.between(dayStart, dayEnd)

        val steps = if (can(StepsRecord::class)) runCatching {
            client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), today))[StepsRecord.COUNT_TOTAL]
        }.getOrNull() else null

        val activeKcal = if (can(ActiveCaloriesBurnedRecord::class)) runCatching {
            client.aggregate(AggregateRequest(setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL), today))[
                ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
            ]?.inKilocalories
        }.getOrNull() else null

        // "Last night" = sleep sessions that ended since 6 pm yesterday.
        val sleepMinutes = if (can(SleepSessionRecord::class)) runCatching {
            val from = LocalDate.now().minusDays(1).atTime(LocalTime.of(18, 0)).atZone(zone).toInstant()
            // Two apps (a watch and a phone, say) can both record the same night.
            val sessions = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(from, now)))
            minutesCovered(sessions.records.map { it.startTime to it.endTime }).takeIf { it > 0 }
        }.getOrNull() else null

        val weight = if (can(WeightRecord::class)) runCatching {
            client.readRecords(
                ReadRecordsRequest(
                    WeightRecord::class,
                    TimeRangeFilter.between(now.minus(Duration.ofDays(120)), now),
                    ascendingOrder = false,
                    pageSize = 1,
                ),
            ).records.firstOrNull()
        }.getOrNull() else null

        val restingHr = if (can(RestingHeartRateRecord::class)) runCatching {
            client.readRecords(
                ReadRecordsRequest(
                    RestingHeartRateRecord::class,
                    TimeRangeFilter.between(now.minus(Duration.ofDays(14)), now),
                    ascendingOrder = false,
                    pageSize = 1,
                ),
            ).records.firstOrNull()?.beatsPerMinute
        }.getOrNull() else null

        // Activity recorded by other apps (Samsung Health, a watch), so the trainer sees the whole week.
        val activities = if (can(ExerciseSessionRecord::class)) runCatching {
            client.readRecords(
                ReadRecordsRequest(
                    ExerciseSessionRecord::class,
                    TimeRangeFilter.between(now.minus(Duration.ofDays(7)), now),
                    ascendingOrder = false,
                    pageSize = 30,
                ),
            ).records
                .filter { it.metadata.dataOrigin.packageName != context.packageName }
                .map {
                    ExternalActivity(
                        title = it.title?.takeIf(String::isNotBlank) ?: exerciseTypeName(it.exerciseType),
                        startMillis = it.startTime.toEpochMilli(),
                        minutes = Duration.between(it.startTime, it.endTime).toMinutes(),
                    )
                }
        }.getOrNull().orEmpty() else emptyList()

        return HealthSnapshot(
            stepsToday = steps,
            activeKcalToday = activeKcal,
            sleepMinutes = sleepMinutes,
            weightKg = weight?.weight?.inKilograms,
            weightAtMillis = weight?.time?.toEpochMilli(),
            restingHeartRate = restingHr,
            recentActivities = activities,
            readAtMillis = now.toEpochMilli(),
        )
    }

    // --- Writing --------------------------------------------------------------------------------

    private suspend fun canWrite(type: kotlin.reflect.KClass<out androidx.health.connect.client.records.Record>) =
        HealthPermission.getWritePermission(type) in grantedPermissions()

    /** Writes the meal with its macro- and micronutrients. Returns the Health Connect record id. */
    suspend fun writeMeal(meal: Meal): String? {
        val client = client() ?: return null
        if (!canWrite(NutritionRecord::class)) return null
        val end = Instant.ofEpochMilli(meal.timestamp)
        val start = end.minus(Duration.ofMinutes(10))
        val t = meal.totals
        fun grams(n: Nutrient) = Mass.grams(t.of(n).coerceIn(0.0, 100_000.0))
        fun milligrams(n: Nutrient) = Mass.milligrams(t.of(n).coerceIn(0.0, 100_000.0))
        fun micrograms(n: Nutrient) = Mass.micrograms(t.of(n).coerceIn(0.0, 100_000_000.0))
        return runCatching {
            val record = NutritionRecord(
                startTime = start,
                startZoneOffset = offsetAt(start),
                endTime = end,
                endZoneOffset = offsetAt(end),
                metadata = Metadata.manualEntry(),
                name = meal.name,
                mealType = when (meal.mealType) {
                    MealType.BREAKFAST -> HcMealType.MEAL_TYPE_BREAKFAST
                    MealType.LUNCH -> HcMealType.MEAL_TYPE_LUNCH
                    MealType.DINNER -> HcMealType.MEAL_TYPE_DINNER
                    MealType.SNACK -> HcMealType.MEAL_TYPE_SNACK
                },
                energy = Energy.kilocalories(t.of(Nutrient.CALORIES).coerceIn(0.0, 100_000.0)),
                protein = grams(Nutrient.PROTEIN),
                totalCarbohydrate = grams(Nutrient.CARBS),
                totalFat = grams(Nutrient.FAT),
                dietaryFiber = grams(Nutrient.FIBER),
                sugar = grams(Nutrient.SUGAR),
                saturatedFat = grams(Nutrient.SATURATED_FAT),
                cholesterol = milligrams(Nutrient.CHOLESTEROL),
                sodium = milligrams(Nutrient.SODIUM),
                potassium = milligrams(Nutrient.POTASSIUM),
                calcium = milligrams(Nutrient.CALCIUM),
                iron = milligrams(Nutrient.IRON),
                magnesium = milligrams(Nutrient.MAGNESIUM),
                zinc = milligrams(Nutrient.ZINC),
                vitaminA = micrograms(Nutrient.VITAMIN_A),
                vitaminC = milligrams(Nutrient.VITAMIN_C),
                vitaminD = micrograms(Nutrient.VITAMIN_D),
                vitaminE = milligrams(Nutrient.VITAMIN_E),
                vitaminK = micrograms(Nutrient.VITAMIN_K),
                vitaminB6 = milligrams(Nutrient.VITAMIN_B6),
                vitaminB12 = micrograms(Nutrient.VITAMIN_B12),
                folate = micrograms(Nutrient.FOLATE),
            )
            client.insertRecords(listOf(record)).recordIdsList.firstOrNull()
        }.getOrNull()
    }

    suspend fun deleteMeal(recordId: String) {
        val client = client() ?: return
        runCatching { client.deleteRecords(NutritionRecord::class, listOf(recordId), emptyList()) }
    }

    /** Writes a finished session as an exercise record. Returns the Health Connect record id. */
    suspend fun writeWorkout(workout: Workout): String? {
        val client = client() ?: return null
        if (!canWrite(ExerciseSessionRecord::class)) return null
        val end = Instant.ofEpochMilli(workout.completedAt ?: System.currentTimeMillis())
        val seconds = workout.durationSeconds.coerceAtLeast(60).toLong()
        val start = end.minusSeconds(seconds)
        return runCatching {
            val record = ExerciseSessionRecord(
                startTime = start,
                startZoneOffset = offsetAt(start),
                endTime = end,
                endZoneOffset = offsetAt(end),
                metadata = Metadata.activelyRecorded(Device(type = Device.TYPE_PHONE)),
                exerciseType = when (workout.plan.type) {
                    "strength" -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
                    "hiit" -> ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING
                    "yoga" -> ExerciseSessionRecord.EXERCISE_TYPE_YOGA
                    "mobility" -> ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING
                    "cardio" -> ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS
                    else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
                },
                title = workout.plan.title,
                notes = workout.plan.focus,
            )
            client.insertRecords(listOf(record)).recordIdsList.firstOrNull()
        }.getOrNull()
    }

    private fun offsetAt(instant: Instant): ZoneOffset = ZoneId.systemDefault().rules.getOffset(instant)

    private fun exerciseTypeName(type: Int): String = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "Walk"
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "Run"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "Bike ride"
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "Hike"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "Swim"
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "Yoga"
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> "Pilates"
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "Strength training"
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "HIIT"
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "Elliptical"
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "Rowing"
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING -> "Stair climbing"
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> "Dancing"
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> "Stretching"
        else -> "Workout"
    }
}

/** Midnight at the start of [date] and midnight at its end in [zone]: 23 or 25 hours apart when the clocks change. */
internal fun dayBounds(date: LocalDate, zone: ZoneId): Pair<Instant, Instant> =
    date.atStartOfDay(zone).toInstant() to date.plusDays(1).atStartOfDay(zone).toInstant()

/** Total minutes covered by [spans], counting any stretch that several of them share only once. */
internal fun minutesCovered(spans: List<Pair<Instant, Instant>>): Long {
    var total = Duration.ZERO
    var start: Instant? = null
    var end: Instant? = null
    for ((from, to) in spans.filter { it.second > it.first }.sortedBy { it.first }) {
        val currentEnd = end
        if (start == null || currentEnd == null || from > currentEnd) {
            if (start != null && currentEnd != null) total += Duration.between(start, currentEnd)
            start = from
            end = to
        } else if (to > currentEnd) {
            end = to
        }
    }
    if (start != null && end != null) total += Duration.between(start, end)
    return total.toMinutes()
}
