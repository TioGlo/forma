package app.forma.coach.ai

import app.forma.coach.data.Nutrient

/**
 * JSON Schemas for Claude's structured outputs. The API guarantees responses match these, so the
 * app can decode them straight into its data classes. Structured outputs require every object to
 * list all its properties as required and to set additionalProperties to false, and do not accept
 * numeric range keywords, so ranges are stated in descriptions instead.
 */
internal object Schemas {
    private fun obj(vararg props: Pair<String, Map<String, Any?>>, description: String? = null): Map<String, Any?> =
        buildMap {
            put("type", "object")
            if (description != null) put("description", description)
            put("properties", linkedMapOf(*props))
            put("required", props.map { it.first })
            put("additionalProperties", false)
        }

    private fun str(description: String, enum: List<String>? = null): Map<String, Any?> = buildMap {
        put("type", "string")
        put("description", description)
        if (enum != null) put("enum", enum)
    }

    private fun num(description: String) = mapOf("type" to "number", "description" to description)
    private fun int(description: String) = mapOf("type" to "integer", "description" to description)
    private fun bool(description: String) = mapOf("type" to "boolean", "description" to description)
    private fun arr(items: Map<String, Any?>, description: String) =
        mapOf("type" to "array", "description" to description, "items" to items)

    private val nutrients = obj(
        *Nutrient.entries.map { n -> n.key to num("${n.label} in ${n.unit} for this whole portion.") }.toTypedArray(),
        description = "Estimated nutrient content of this item's whole portion (not per 100 g).",
    )

    val meal: Map<String, Any?> = obj(
        "is_food" to bool("False only when there is nothing edible to analyze."),
        "meal_name" to str("Short name for the meal as a whole, e.g. \"Chicken burrito bowl\"."),
        "summary" to str("One or two sentences describing what you identified."),
        "items" to arr(
            obj(
                "name" to str("The food or drink, e.g. \"Grilled chicken thigh\"."),
                "portion" to str("Household measure plus weight, e.g. \"1 cup (about 160 g)\"."),
                "grams" to num("Estimated weight of the portion in grams (millilitres for drinks)."),
                "nutrients" to nutrients,
            ),
            "Each distinct food or drink in the meal.",
        ),
        "confidence" to str("How reliable the estimate is.", listOf("low", "medium", "high")),
        "assumptions" to str("What you had to assume: hidden fats, portion guesses, preparation. One or two sentences."),
        "coach_note" to str("One or two sentences relating this meal to the user's goal and the rest of their day."),
    )

    private val exercise = obj(
        "name" to str("Exercise or pose name."),
        "equipment" to str("Which of the user's equipment it uses, or \"none\"."),
        "sets" to int("Number of sets, 1 or more. Use 1 inside a circuit block."),
        "reps" to int("Reps per set, or 0 when the exercise is timed."),
        "duration_seconds" to int("Seconds per set for timed work, holds and poses, or 0 when counted in reps."),
        "per_side" to bool("True when the reps or time are done on each side."),
        "load" to str("The load in words, from what the user owns, e.g. \"10 kg dumbbell in each hand\", \"medium band\", \"bodyweight\"."),
        "weight" to num("For an exercise done with an external weight: the weight of one implement (one dumbbell, the kettlebell, the loaded bar) as a number in weight_unit. 0 when no external weight is used, and 0 when you do not know which weights the user has."),
        "weight_unit" to str("The unit weight is given in. Use the user's preferred unit.", listOf("kg", "lb")),
        "rest_seconds" to int("Rest after each set of this exercise, in seconds. 0 for none."),
        "instructions" to str("How to do it, in two to four short sentences."),
        "form_cues" to arr(str("One short cue."), "Two or three things to focus on while doing it."),
        "easier" to str("A regression if it is too hard today."),
        "harder" to str("A progression if it is too easy today."),
    )

    val workout: Map<String, Any?> = obj(
        "title" to str("Short session title, e.g. \"Lower body strength\"."),
        "type" to str("Session type.", listOf("strength", "hiit", "cardio", "yoga", "mobility", "mixed")),
        "focus" to str("What the session trains, e.g. \"Glutes, quads and core\"."),
        "estimated_minutes" to int("Realistic total duration including rests."),
        "intensity" to str("Overall intensity.", listOf("easy", "moderate", "hard")),
        "coach_intro" to str("Two to four sentences from the trainer: what today is about and how it builds on recent sessions."),
        "blocks" to arr(
            obj(
                "name" to str("Block name shown to the user, e.g. \"Warm-up\", \"Strength\", \"Sun salutation flow\"."),
                "kind" to str("Role of the block.", listOf("warmup", "main", "flow", "cooldown")),
                "rounds" to int("1 for straight sets. More than 1 makes the block a circuit repeated that many times."),
                "exercises" to arr(exercise, "Exercises in the order they are performed."),
            ),
            "Blocks in the order they are performed.",
        ),
        "progression_note" to str("One or two sentences on what to aim for next time."),
    )

    val swap: Map<String, Any?> = obj(
        "exercise" to exercise,
        "why" to str("One sentence on why this is a good replacement."),
    )

    val debrief: Map<String, Any?> = obj(
        "debrief" to str("Three to five sentences of feedback on the session, addressed to the user."),
        "next_session_hint" to str("One or two sentences for the trainer's own notes: what the next session should do differently."),
    )
}
