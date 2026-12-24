package app.forma.coach.data

import kotlinx.serialization.Serializable

/**
 * A food someone leaves out whatever else they eat: an allergy, an intolerance or a choice.
 * [words] is how the coach is told about it, naming the places it hides.
 */
@Serializable
enum class FoodAvoid(val label: String, val words: String) {
    GLUTEN("Gluten", "gluten (wheat, barley and rye, and what is made with them: ordinary bread, pasta, seitan, soy sauce)"),
    DAIRY("Dairy", "dairy (milk, cheese, yoghurt, butter, cream, whey, casein)"),
    EGGS("Eggs", "eggs (and what is made with them: mayonnaise, egg pasta)"),
    PEANUTS("Peanuts", "peanuts (and peanut butter or oil)"),
    TREE_NUTS("Tree nuts", "tree nuts (almonds, walnuts, cashews, pistachios and the like, and their butters and milks)"),
    SOY("Soy", "soy (tofu, tempeh, edamame, soy milk, soy sauce)"),
    FISH("Fish", "fish (and fish sauce, anchovies)"),
    SHELLFISH("Shellfish", "shellfish (prawns, crab, lobster, mussels, oysters and the like)"),
    SESAME("Sesame", "sesame (and tahini, and hummus made with it)"),
    PORK("Pork", "pork (and bacon, ham, lard)"),
    BEEF("Beef", "beef"),
    ALCOHOL("Alcohol", "alcohol, in drinks and in cooking"),
}

/**
 * A way of eating. [rule] is what the coach is told it means, and [covers] the single foods it
 * already rules out, so the app does not ask about them a second time.
 */
@Serializable
enum class Diet(val label: String, val rule: String, val covers: Set<FoodAvoid> = emptySet()) {
    EVERYTHING("Everything", "they eat everything"),
    PESCATARIAN(
        "Pescatarian",
        "no meat or poultry, and nothing made from them (stock, gelatine, lard). Fish, seafood, eggs and dairy are fine",
        setOf(FoodAvoid.PORK, FoodAvoid.BEEF),
    ),
    VEGETARIAN(
        "Vegetarian",
        "no meat, poultry, fish or seafood, and nothing made from them (stock, gelatine, lard, fish sauce). Eggs and dairy are fine",
        setOf(FoodAvoid.PORK, FoodAvoid.BEEF, FoodAvoid.FISH, FoodAvoid.SHELLFISH),
    ),
    VEGAN(
        "Vegan",
        "nothing that comes from an animal: no meat, poultry, fish, seafood, dairy, eggs, honey, gelatine, whey or casein",
        setOf(FoodAvoid.PORK, FoodAvoid.BEEF, FoodAvoid.FISH, FoodAvoid.SHELLFISH, FoodAvoid.DAIRY, FoodAvoid.EGGS),
    ),
    HALAL(
        "Halal",
        "halal food only: no pork, no alcohol in drinks or cooking, and meat or poultry only when it is halal",
        setOf(FoodAvoid.PORK, FoodAvoid.ALCOHOL),
    ),
    KOSHER(
        "Kosher",
        "kosher food only: no pork or shellfish, no meat together with dairy, and meat or poultry only when it is kosher",
        setOf(FoodAvoid.PORK, FoodAvoid.SHELLFISH),
    ),
}

/** The single foods the app still has to ask about, given the way of eating chosen. */
fun avoidChoices(diet: Diet?): List<FoodAvoid> = FoodAvoid.entries.filter { it !in diet?.covers.orEmpty() }

/** What the user leaves out beyond what their way of eating already rules out. */
val Profile.alsoAvoids: List<FoodAvoid> get() = avoidChoices(diet).filter { it in avoid }

/** True once the user has told the app anything about how they eat. */
val Profile.dietStated: Boolean get() = diet != null || avoid.isNotEmpty() || dietNotes.isNotBlank()

/** True when both profiles would get the same food suggestions. */
fun Profile.eatsLike(other: Profile): Boolean =
    diet == other.diet && alsoAvoids == other.alsoAvoids && dietNotes.trim() == other.dietNotes.trim()
