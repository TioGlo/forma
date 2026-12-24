package app.forma.coach.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Shared JSON codec. Lenient on input because some of it is model-written. */
val AppJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
}

// ---------------------------------------------------------------------------------------------
// Nutrition
// ---------------------------------------------------------------------------------------------

enum class NutrientGroup(val label: String) {
    ENERGY("Energy"),
    MACRO("Macronutrients"),
    DETAIL("Carb & fat detail"),
    MINERAL("Minerals"),
    VITAMIN("Vitamins"),
}

/**
 * Every nutrient the app tracks. [key] is the field name used in the AI's JSON and in stored meals.
 * [dailyValue] is the FDA reference Daily Value for adults; for [isLimit] nutrients it is a ceiling,
 * not a goal.
 */
enum class Nutrient(
    val key: String,
    val label: String,
    val unit: String,
    val dailyValue: Double,
    val group: NutrientGroup,
    val isLimit: Boolean = false,
) {
    CALORIES("calories", "Calories", "kcal", 2000.0, NutrientGroup.ENERGY),
    PROTEIN("protein_g", "Protein", "g", 50.0, NutrientGroup.MACRO),
    CARBS("carbs_g", "Carbs", "g", 275.0, NutrientGroup.MACRO),
    FAT("fat_g", "Fat", "g", 78.0, NutrientGroup.MACRO),
    FIBER("fiber_g", "Fiber", "g", 28.0, NutrientGroup.DETAIL),
    SUGAR("sugar_g", "Sugar", "g", 50.0, NutrientGroup.DETAIL, isLimit = true),
    SATURATED_FAT("saturated_fat_g", "Saturated fat", "g", 20.0, NutrientGroup.DETAIL, isLimit = true),
    CHOLESTEROL("cholesterol_mg", "Cholesterol", "mg", 300.0, NutrientGroup.DETAIL, isLimit = true),
    SODIUM("sodium_mg", "Sodium", "mg", 2300.0, NutrientGroup.MINERAL, isLimit = true),
    POTASSIUM("potassium_mg", "Potassium", "mg", 4700.0, NutrientGroup.MINERAL),
    CALCIUM("calcium_mg", "Calcium", "mg", 1300.0, NutrientGroup.MINERAL),
    IRON("iron_mg", "Iron", "mg", 18.0, NutrientGroup.MINERAL),
    MAGNESIUM("magnesium_mg", "Magnesium", "mg", 420.0, NutrientGroup.MINERAL),
    ZINC("zinc_mg", "Zinc", "mg", 11.0, NutrientGroup.MINERAL),
    VITAMIN_A("vitamin_a_mcg", "Vitamin A", "mcg", 900.0, NutrientGroup.VITAMIN),
    VITAMIN_C("vitamin_c_mg", "Vitamin C", "mg", 90.0, NutrientGroup.VITAMIN),
    VITAMIN_D("vitamin_d_mcg", "Vitamin D", "mcg", 20.0, NutrientGroup.VITAMIN),
    VITAMIN_E("vitamin_e_mg", "Vitamin E", "mg", 15.0, NutrientGroup.VITAMIN),
    VITAMIN_K("vitamin_k_mcg", "Vitamin K", "mcg", 120.0, NutrientGroup.VITAMIN),
    VITAMIN_B6("vitamin_b6_mg", "Vitamin B6", "mg", 1.7, NutrientGroup.VITAMIN),
    VITAMIN_B12("vitamin_b12_mcg", "Vitamin B12", "mcg", 2.4, NutrientGroup.VITAMIN),
    FOLATE("folate_mcg", "Folate", "mcg", 400.0, NutrientGroup.VITAMIN);

    companion object {
        val micros: List<Nutrient> = entries.filter { it.group == NutrientGroup.MINERAL || it.group == NutrientGroup.VITAMIN }
        val details: List<Nutrient> = entries.filter { it.group == NutrientGroup.DETAIL }
    }
}

/** Nutrient amounts keyed by [Nutrient.key]. */
typealias NutrientValues = Map<String, Double>

fun NutrientValues.of(n: Nutrient): Double = this[n.key] ?: 0.0

fun NutrientValues.scaled(factor: Double): NutrientValues = mapValues { it.value * factor }

fun Iterable<NutrientValues>.total(): NutrientValues {
    val out = HashMap<String, Double>()
    for (m in this) for ((k, v) in m) out[k] = (out[k] ?: 0.0) + v
    return out
}

@Serializable
data class MealItem(
    val name: String = "",
    val portion: String = "",
    val grams: Double = 0.0,
    val nutrients: Map<String, Double> = emptyMap(),
)

/** What the model returns for a meal photo / description. */
@Serializable
data class MealAnalysis(
    @SerialName("is_food") val isFood: Boolean = true,
    @SerialName("meal_name") val mealName: String = "",
    val summary: String = "",
    val items: List<MealItem> = emptyList(),
    val confidence: String = "medium",
    val assumptions: String = "",
    @SerialName("coach_note") val coachNote: String = "",
)

enum class MealType(val id: String, val label: String) {
    BREAKFAST("breakfast", "Breakfast"),
    LUNCH("lunch", "Lunch"),
    DINNER("dinner", "Dinner"),
    SNACK("snack", "Snack");

    companion object {
        fun from(id: String) = entries.firstOrNull { it.id == id } ?: SNACK

        fun forHour(hour: Int) = when (hour) {
            in 4..10 -> BREAKFAST
            in 11..14 -> LUNCH
            in 17..21 -> DINNER
            else -> SNACK
        }
    }
}

/** A logged meal. [portion] scales every item (1.0 = ate everything the analysis saw). */
data class Meal(
    val id: Long,
    val timestamp: Long,
    val dayKey: String,
    val mealType: MealType,
    val name: String,
    val summary: String,
    val photoPath: String?,
    val userNote: String,
    val items: List<MealItem>,
    val portion: Double,
    val confidence: String,
    val assumptions: String,
    val coachNote: String,
    val healthConnectId: String?,
) {
    val totals: NutrientValues by lazy { items.map { it.nutrients }.total().scaled(portion) }
}

// ---------------------------------------------------------------------------------------------
// Training
// ---------------------------------------------------------------------------------------------

@Serializable
data class Exercise(
    val name: String = "",
    val equipment: String = "",
    val sets: Int = 1,
    val reps: Int = 0,
    @SerialName("duration_seconds") val durationSeconds: Int = 0,
    @SerialName("per_side") val perSide: Boolean = false,
    val load: String = "",
    /** Weight of one implement in [weightUnit], as the trainer prescribed it. 0 when there is none. */
    val weight: Double = 0.0,
    @SerialName("weight_unit") val weightUnit: String = "kg",
    @SerialName("rest_seconds") val restSeconds: Int = 0,
    val instructions: String = "",
    @SerialName("form_cues") val formCues: List<String> = emptyList(),
    val easier: String = "",
    val harder: String = "",
) {
    /** Timed holds / intervals / poses; otherwise the exercise is counted in reps. */
    val isTimed: Boolean get() = reps <= 0 && durationSeconds > 0

    fun targetLabel(): String {
        val side = if (perSide) " / side" else ""
        return if (isTimed) "${formatSeconds(durationSeconds)}$side" else "$reps reps$side"
    }
}

/** True when there is an actual load worth showing, i.e. not blank and not just bodyweight. */
val Exercise.hasLoad: Boolean get() = load.isNotBlank() && !load.equals("bodyweight", ignoreCase = true)

@Serializable
data class WorkoutBlock(
    val name: String = "",
    val kind: String = "main",
    val rounds: Int = 1,
    val exercises: List<Exercise> = emptyList(),
)

@Serializable
data class WorkoutPlan(
    val title: String = "",
    val type: String = "strength",
    val focus: String = "",
    @SerialName("estimated_minutes") val estimatedMinutes: Int = 0,
    val intensity: String = "moderate",
    @SerialName("coach_intro") val coachIntro: String = "",
    val blocks: List<WorkoutBlock> = emptyList(),
    @SerialName("progression_note") val progressionNote: String = "",
)

/** One thing the player asks the user to do: a single set, hold, pose or interval. */
data class WorkoutStep(
    val blockIndex: Int,
    val exerciseIndex: Int,
    val blockName: String,
    val blockKind: String,
    val exercise: Exercise,
    val setNumber: Int,
    val totalSets: Int,
    val isCircuit: Boolean,
)

/**
 * Flattens a plan into the order it is performed. A block with rounds > 1 is a circuit (every
 * exercise once per round); otherwise each exercise is done for all its sets before moving on.
 */
fun WorkoutPlan.steps(): List<WorkoutStep> {
    val out = ArrayList<WorkoutStep>()
    blocks.forEachIndexed { bi, block ->
        val rounds = block.rounds.coerceIn(1, 20)
        if (rounds > 1) {
            for (round in 1..rounds) {
                block.exercises.forEachIndexed { ei, ex ->
                    out += WorkoutStep(bi, ei, block.name, block.kind, ex, round, rounds, isCircuit = true)
                }
            }
        } else {
            block.exercises.forEachIndexed { ei, ex ->
                val sets = ex.sets.coerceIn(1, 20)
                for (set in 1..sets) {
                    out += WorkoutStep(bi, ei, block.name, block.kind, ex, set, sets, isCircuit = false)
                }
            }
        }
    }
    return out
}

@Serializable
data class SetLog(
    val stepIndex: Int = 0,
    val exercise: String = "",
    val set: Int = 1,
    val targetReps: Int = 0,
    val reps: Int = 0,
    val seconds: Int = 0,
    val load: String = "",
    /**
     * The weight actually used, in kilograms: 0 for none. Null in sets logged before the app
     * recorded weights, where the prescribed [load] text is the best there is.
     */
    val weightKg: Double? = null,
    val skipped: Boolean = false,
)

@Serializable
data class WorkoutRequest(
    val type: String = "auto",
    val minutes: Int = 30,
    val energy: String = "normal",
    val focus: String = "auto",
    val note: String = "",
)

enum class WorkoutStatus(val id: String) {
    PLANNED("planned"), ACTIVE("active"), DONE("done");

    companion object {
        fun from(id: String) = entries.firstOrNull { it.id == id } ?: PLANNED
    }
}

data class Workout(
    val id: Long,
    val createdAt: Long,
    val dayKey: String,
    val startedAt: Long?,
    val completedAt: Long?,
    val status: WorkoutStatus,
    val plan: WorkoutPlan,
    val request: WorkoutRequest,
    val logs: List<SetLog>,
    val durationSeconds: Int,
    val rpe: Int?,
    val feel: String?,
    val notes: String,
    val debrief: String?,
    val nextHint: String?,
    val healthConnectId: String?,
) {
    val totalSteps: Int by lazy { plan.steps().size }
    val completedSets: Int get() = logs.count { !it.skipped }
}

/** What the model returns after a finished session. */
@Serializable
data class WorkoutDebrief(
    val debrief: String = "",
    @SerialName("next_session_hint") val nextSessionHint: String = "",
)

// ---------------------------------------------------------------------------------------------
// Profile
// ---------------------------------------------------------------------------------------------

@Serializable
enum class Sex(val label: String) { FEMALE("Female"), MALE("Male"), OTHER("Prefer not to say") }

@Serializable
enum class Goal(val label: String) {
    LOSE_FAT("Lose fat"),
    BUILD_MUSCLE("Build muscle"),
    GENERAL_FITNESS("Get fitter"),
    FLEXIBILITY("Move & stretch better"),
    ENDURANCE("Build endurance"),
    DESTRESS("De-stress"),
}

@Serializable
enum class Experience(val label: String) {
    BEGINNER("New to training"),
    INTERMEDIATE("Some experience"),
    ADVANCED("Experienced"),
}

@Serializable
enum class ActivityLevel(val label: String, val factor: Double) {
    SEDENTARY("Mostly sitting", 1.2),
    LIGHT("Lightly active", 1.375),
    MODERATE("Active", 1.55),
    VERY("Very active", 1.725),
}

@Serializable
data class Targets(val calories: Int, val proteinG: Int, val carbsG: Int, val fatG: Int)

@Serializable
data class Profile(
    val name: String = "",
    val age: Int = 30,
    val sex: Sex = Sex.OTHER,
    val heightCm: Double = 170.0,
    val weightKg: Double = 70.0,
    val goal: Goal = Goal.GENERAL_FITNESS,
    val experience: Experience = Experience.BEGINNER,
    val activity: ActivityLevel = ActivityLevel.LIGHT,
    val limitations: String = "",
    /** Null until the user has said how they eat, which is not the same as eating everything. */
    val diet: Diet? = null,
    val avoid: Set<FoodAvoid> = emptySet(),
    val dietNotes: String = "",
    val sessionsPerWeek: Int = 3,
    val sessionMinutes: Int = 30,
    val useImperial: Boolean = false,
    val customTargets: Targets? = null,
) {
    val targets: Targets get() = customTargets ?: autoTargets()
}

/** [weightsKg] are the weights of this kind the user owns, e.g. each dumbbell size, in kilograms. */
@Serializable
data class EquipmentItem(
    val id: String,
    val name: String,
    val detail: String = "",
    val weightsKg: List<Double> = emptyList(),
)

/** [weightsLabel] is set for equipment that comes in weights, and says what one weight of it means. */
data class EquipmentPreset(val id: String, val name: String, val detailHint: String = "", val weightsLabel: String = "")

val EquipmentPresets = listOf(
    EquipmentPreset("yoga_mat", "Yoga mat"),
    EquipmentPreset("dumbbells", "Dumbbells", "e.g. two of each, hex rubber", "Weight of each dumbbell you have"),
    EquipmentPreset("adjustable_dumbbells", "Adjustable dumbbells", "e.g. dial type, one pair", "Each setting you use, per dumbbell"),
    EquipmentPreset("kettlebell", "Kettlebell", "e.g. one of each", "Weight of each kettlebell you have"),
    EquipmentPreset("resistance_bands", "Resistance bands", "e.g. light, medium, heavy loop bands"),
    EquipmentPreset("pull_up_bar", "Pull-up bar"),
    EquipmentPreset("bench", "Bench", "Flat or adjustable"),
    EquipmentPreset("barbell", "Barbell & plates", "e.g. 1.5 m bar, spring collars", "Total loads you can put together, bar included"),
    EquipmentPreset("jump_rope", "Jump rope"),
    EquipmentPreset("foam_roller", "Foam roller"),
    EquipmentPreset("stability_ball", "Stability ball"),
    EquipmentPreset("medicine_ball", "Medicine ball", "", "Weight of each ball you have"),
    EquipmentPreset("ab_wheel", "Ab wheel"),
    EquipmentPreset("yoga_blocks", "Yoga blocks / strap"),
    EquipmentPreset("step", "Step or sturdy box"),
    EquipmentPreset("suspension", "Suspension trainer"),
    EquipmentPreset("chair", "Sturdy chair"),
    EquipmentPreset("backpack", "Loadable backpack", "What you fill it with", "Loads you can pack into it"),
    EquipmentPreset("treadmill", "Treadmill"),
    EquipmentPreset("bike", "Exercise bike"),
)

/** What one weight means for this item, or null when it is not something that comes in weights. */
fun EquipmentItem.weightsLabel(): String? {
    val preset = EquipmentPresets.firstOrNull { it.id == id }
    return when {
        preset == null -> "Weights, if it comes in any"
        preset.weightsLabel.isNotEmpty() -> preset.weightsLabel
        else -> null
    }
}

/** True for a piece of kit the trainer needs weights for and does not have them. */
val EquipmentItem.needsWeights: Boolean
    get() = weightsKg.isEmpty() && EquipmentPresets.any { it.id == id && it.weightsLabel.isNotEmpty() }

// ---------------------------------------------------------------------------------------------
// Coach chat
// ---------------------------------------------------------------------------------------------

data class ChatMessage(
    val id: Long,
    val timestamp: Long,
    val fromUser: Boolean,
    val text: String,
    val isError: Boolean = false,
)

/** How long a session took: whole minutes, or seconds when it lasted under a minute. */
fun durationLabel(seconds: Int): String = if (seconds < 60) "${seconds.coerceAtLeast(0)}s" else "${(seconds + 30) / 60} min"

fun formatSeconds(total: Int): String {
    val t = total.coerceAtLeast(0)
    val m = t / 60
    val s = t % 60
    return when {
        m == 0 -> "${s}s"
        s == 0 -> "$m min"
        else -> "$m:${s.toString().padStart(2, '0')}"
    }
}
