package app.forma.coach.ai

import app.forma.coach.data.MealAnalysis
import app.forma.coach.data.Nutrient
import app.forma.coach.data.WorkoutDebrief
import app.forma.coach.data.WorkoutPlan
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The schemas sent to Claude and the classes that decode its replies are written separately, so
 * these tests hold them together: a reply that satisfies a schema must decode with nothing dropped.
 */
class SchemasTest {
    /** Fails on any JSON key the target class does not declare. */
    private val strict = Json { ignoreUnknownKeys = false }

    /** Builds the smallest value a schema accepts. */
    @Suppress("UNCHECKED_CAST")
    private fun sample(schema: Map<String, Any?>): JsonElement = when (schema["type"]) {
        "object" -> JsonObject((schema["properties"] as Map<String, Map<String, Any?>>).mapValues { sample(it.value) })
        "array" -> JsonArray(listOf(sample(schema["items"] as Map<String, Any?>)))
        "string" -> JsonPrimitive((schema["enum"] as List<String>?)?.first() ?: "text")
        "integer" -> JsonPrimitive(3)
        "number" -> JsonPrimitive(1.5)
        "boolean" -> JsonPrimitive(true)
        else -> error("unsupported schema type ${schema["type"]}")
    }

    /** Structured outputs reject schemas whose objects are open or have optional properties. */
    @Suppress("UNCHECKED_CAST")
    private fun assertClosed(schema: Map<String, Any?>, path: String = "$") {
        when (schema["type"]) {
            "object" -> {
                val props = schema["properties"] as Map<String, Map<String, Any?>>
                assertEquals("$path additionalProperties", false, schema["additionalProperties"])
                assertEquals("$path required", props.keys.toList(), schema["required"])
                props.forEach { (name, child) -> assertClosed(child, "$path.$name") }
            }
            "array" -> assertClosed(schema["items"] as Map<String, Any?>, "$path[]")
        }
        for (keyword in listOf("minimum", "maximum", "minLength", "maxLength", "minItems", "maxItems", "nullable")) {
            assertTrue("$path uses unsupported keyword $keyword", keyword !in schema)
        }
    }

    @Test
    fun `schemas meet the structured output rules`() {
        listOf(Schemas.meal, Schemas.workout, Schemas.swap, Schemas.debrief).forEach { assertClosed(it) }
    }

    @Test
    fun `a meal reply decodes with every field mapped`() {
        val meal = strict.decodeFromJsonElement(MealAnalysis.serializer(), sample(Schemas.meal))
        assertEquals(1, meal.items.size)
        // Every nutrient the app tracks is requested, and nothing else.
        assertEquals(Nutrient.entries.map { it.key }.toSet(), meal.items.single().nutrients.keys)
    }

    @Test
    fun `a workout reply decodes with every field mapped`() {
        val plan = strict.decodeFromJsonElement(WorkoutPlan.serializer(), sample(Schemas.workout))
        val exercise = plan.blocks.single().exercises.single()
        assertEquals(3, exercise.sets)
        assertEquals(listOf("text"), exercise.formCues)
        assertEquals("strength", plan.type)
    }

    @Test
    fun `swap and debrief replies decode with every field mapped`() {
        val swap = strict.decodeFromJsonElement(SwapResult.serializer(), sample(Schemas.swap))
        assertEquals("text", swap.exercise.name)
        val debrief = strict.decodeFromJsonElement(WorkoutDebrief.serializer(), sample(Schemas.debrief))
        assertEquals("text", debrief.nextSessionHint)
    }
}
