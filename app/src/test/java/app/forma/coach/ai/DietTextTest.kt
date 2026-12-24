package app.forma.coach.ai

import app.forma.coach.data.AppJson
import app.forma.coach.data.Diet
import app.forma.coach.data.FoodAvoid
import app.forma.coach.data.Profile
import app.forma.coach.data.alsoAvoids
import app.forma.coach.data.avoidChoices
import app.forma.coach.data.dietStated
import app.forma.coach.data.eatsLike
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the coach is told about how the user eats: this is all a model has to keep its food ideas in bounds. */
class DietTextTest {
    private val vegan = Profile(diet = Diet.VEGAN, avoid = setOf(FoodAvoid.GLUTEN, FoodAvoid.DAIRY), dietNotes = " no mushrooms ")

    @Test
    fun `a way of eating is spelled out as a firm limit`() {
        val text = dietText(vegan)
        assertTrue(text, text.startsWith("These are firm limits on every food you name."))
        assertTrue(text, "Way of eating: Vegan. That means nothing that comes from an animal" in text)
        for (food in listOf("meat", "poultry", "fish", "dairy", "eggs", "honey", "whey")) assertTrue(food, food in text)
        assertTrue(text, "In their own words: no mushrooms" in text)
    }

    @Test
    fun `foods to leave out are listed once, without what the diet already covers`() {
        val text = dietText(vegan)
        assertTrue(text, "- gluten (wheat, barley and rye" in text)
        assertFalse("dairy is already ruled out by vegan", "- dairy" in text)
        assertEquals(listOf(FoodAvoid.GLUTEN), vegan.alsoAvoids)
        // The choice is kept, so it comes back if they stop being vegan.
        assertEquals(listOf(FoodAvoid.GLUTEN, FoodAvoid.DAIRY), vegan.copy(diet = Diet.EVERYTHING).alsoAvoids)
    }

    @Test
    fun `nothing stated is not the same as eating everything`() {
        val unset = dietText(Profile())
        assertTrue(unset, "Way of eating: not stated." in unset)
        assertFalse(unset, "firm limits" in unset)
        val everything = dietText(Profile(diet = Diet.EVERYTHING))
        assertTrue(everything, "they eat everything. Nothing is ruled out." in everything)
        assertFalse(Profile().dietStated)
        assertTrue(Profile(diet = Diet.EVERYTHING).dietStated)
        assertTrue(Profile(avoid = setOf(FoodAvoid.PEANUTS)).dietStated)
    }

    @Test
    fun `an allergy still counts for someone who eats everything`() {
        val text = dietText(Profile(diet = Diet.EVERYTHING, avoid = setOf(FoodAvoid.PEANUTS, FoodAvoid.SHELLFISH)))
        assertTrue(text, text.startsWith("These are firm limits"))
        assertTrue(text, "they eat everything except what is listed below" in text)
        assertTrue(text, "- peanuts" in text && "- shellfish" in text)
    }

    @Test
    fun `the short form keeps the rule, the avoided foods and the notes`() {
        val text = dietText(vegan, compact = true)
        assertTrue(text, text.startsWith("Eats: vegan (nothing that comes from an animal"))
        assertTrue(text, "Never eats: gluten." in text)
        assertTrue(text, "Their notes on food: no mushrooms" in text)
        assertTrue(text, text.length < 400)
        val unset = dietText(Profile(), compact = true)
        assertTrue(unset, unset.startsWith("Eats: not stated, so do not assume they eat meat"))
        assertEquals("Eats: everything.\n", dietText(Profile(diet = Diet.EVERYTHING), compact = true))
    }

    @Test
    fun `each way of eating hides the choices it already makes`() {
        assertEquals(FoodAvoid.entries, avoidChoices(null))
        assertEquals(FoodAvoid.entries, avoidChoices(Diet.EVERYTHING))
        val forVegans = avoidChoices(Diet.VEGAN)
        for (covered in listOf(FoodAvoid.DAIRY, FoodAvoid.EGGS, FoodAvoid.FISH, FoodAvoid.SHELLFISH, FoodAvoid.PORK, FoodAvoid.BEEF)) assertFalse(covered.name, covered in forVegans)
        for (open in listOf(FoodAvoid.GLUTEN, FoodAvoid.SOY, FoodAvoid.PEANUTS, FoodAvoid.TREE_NUTS, FoodAvoid.SESAME, FoodAvoid.ALCOHOL)) assertTrue(open.name, open in forVegans)
        assertTrue(FoodAvoid.FISH in avoidChoices(Diet.PESCATARIAN))
        assertFalse(FoodAvoid.ALCOHOL in avoidChoices(Diet.HALAL))
        assertFalse(FoodAvoid.SHELLFISH in avoidChoices(Diet.KOSHER))
    }

    @Test
    fun `a profile saved before diets existed still loads, with the diet unset`() {
        val old = """{"name":"Sam","age":41,"weightKg":82.0,"dietNotes":"vegetarian","sessionsPerWeek":4}"""
        val profile = AppJson.decodeFromString<Profile>(old)
        assertNull(profile.diet)
        assertTrue(profile.avoid.isEmpty())
        assertEquals("vegetarian", profile.dietNotes)
        assertEquals(4, profile.sessionsPerWeek)
        assertTrue("their old note still reaches the coach", "In their own words: vegetarian" in dietText(profile))

        val saved = AppJson.decodeFromString<Profile>(AppJson.encodeToString(vegan))
        assertEquals(vegan, saved)
    }

    @Test
    fun `only a change in what they eat counts as a change`() {
        assertTrue(vegan.eatsLike(vegan.copy(name = "Sam", weightKg = 60.0, avoid = setOf(FoodAvoid.GLUTEN))))
        assertFalse(vegan.eatsLike(vegan.copy(diet = Diet.VEGETARIAN)))
        assertFalse(vegan.eatsLike(vegan.copy(avoid = emptySet())))
        assertFalse(vegan.eatsLike(vegan.copy(dietNotes = "")))
    }

    @Test
    fun `every prompt that can name a food carries the eating rules`() {
        for (prompt in listOf(Prompts.meal, Prompts.insight, Prompts.chat)) {
            assertTrue("how_they_eat block" in prompt)
            assertTrue("do not assume they eat meat" in prompt)
        }
        for (prompt in listOf(Prompts.Small.meal, Prompts.Small.insight, Prompts.Small.chat)) {
            assertTrue(prompt, "Follow the Eats and Never eats lines below exactly." in prompt)
        }
        // The lines a small model is pointed at are the ones the short context writes.
        val compact = dietText(vegan, compact = true)
        assertTrue(compact.lines().any { it.startsWith("Eats: ") } && compact.lines().any { it.startsWith("Never eats: ") })
    }
}
