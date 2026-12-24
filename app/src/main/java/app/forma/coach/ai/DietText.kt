package app.forma.coach.ai

import app.forma.coach.data.Diet
import app.forma.coach.data.Profile
import app.forma.coach.data.alsoAvoids

/**
 * What the coach is told about how the user eats. Every model gets this with every request, since
 * a food suggestion that ignores it is the one mistake the user cannot shrug off.
 *
 * [compact] is the short form for a model with very little room.
 */
internal fun dietText(profile: Profile, compact: Boolean = false): String {
    val diet = profile.diet
    val avoids = profile.alsoAvoids
    val notes = profile.dietNotes.trim()

    if (compact) {
        return buildString {
            append("Eats: ")
            append(
                when (diet) {
                    null -> "not stated, so do not assume they eat meat, fish, dairy or eggs"
                    Diet.EVERYTHING -> "everything"
                    else -> "${diet.label.lowercase()} (${diet.rule})"
                },
            )
            appendLine(".")
            if (avoids.isNotEmpty()) appendLine("Never eats: ${avoids.joinToString { it.label.lowercase() }}.")
            if (notes.isNotEmpty()) appendLine("Their notes on food: ${notes.take(160)}")
        }
    }

    return buildString {
        val limited = (diet != null && diet != Diet.EVERYTHING) || avoids.isNotEmpty()
        if (limited) appendLine("These are firm limits on every food you name. The user set them.")
        appendLine(
            when (diet) {
                null -> "Way of eating: not stated. They have not told the app whether they eat meat, fish, dairy or eggs."
                Diet.EVERYTHING ->
                    if (avoids.isEmpty()) "Way of eating: they eat everything. Nothing is ruled out."
                    else "Way of eating: they eat everything except what is listed below."
                else -> "Way of eating: ${diet.label}. That means ${diet.rule}."
            },
        )
        if (avoids.isNotEmpty()) {
            appendLine("Never include, for an allergy, an intolerance or a choice (treat each as an allergy):")
            avoids.forEach { appendLine("- ${it.words}") }
        }
        if (notes.isNotEmpty()) appendLine("In their own words: $notes")
    }
}
