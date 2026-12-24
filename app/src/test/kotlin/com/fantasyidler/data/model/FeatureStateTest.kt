package com.fantasyidler.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class FeatureStateTest {

    @Serializable
    private data class Demo(
        @SerialName("clears") val clears: Int = 0,
        @SerialName("marks") val marks: Set<String> = emptySet(),
    )

    // Same configuration as AppModule.provideJson.
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private fun read(raw: String) = FeatureState.read(json, raw, "demo", Demo.serializer(), Demo())
    private fun update(raw: String, transform: (Demo) -> Demo) =
        FeatureState.update(json, raw, "demo", Demo.serializer(), Demo(), transform)

    @Test
    fun `empty or missing state reads as the default`() {
        assertEquals(Demo(), read(FeatureState.EMPTY))
        assertEquals(Demo(), read(""))
        assertEquals(Demo(), read("""{"other":{"x":1}}"""))
    }

    @Test
    fun `update then read round-trips`() {
        val raw = update(FeatureState.EMPTY) { it.copy(clears = 3, marks = setOf("farm")) }!!
        assertEquals(Demo(3, setOf("farm")), read(raw))
    }

    @Test
    fun `update leaves other keys untouched, including ones this build does not know`() {
        val before = """{"future_feature":{"a":[1,2,{"b":"c"}],"n":1.5},"demo":{"clears":1}}"""
        val after = update(before) { it.copy(clears = 2) }!!
        val root = json.parseToJsonElement(after).jsonObject
        assertEquals(json.parseToJsonElement(before).jsonObject["future_feature"], root["future_feature"])
        assertEquals(2, read(after).clears)
    }

    @Test
    fun `unknown fields inside a feature are tolerated and missing ones default`() {
        assertEquals(Demo(clears = 5), read("""{"demo":{"clears":5,"added_later":true}}"""))
    }

    @Test
    fun `a no-op update returns the stored string itself`() {
        val raw = """{"demo":{"clears":4,"marks":[]}}"""
        assertSame(raw, update(raw) { it })
        assertSame(FeatureState.EMPTY, update(FeatureState.EMPTY) { it })
    }

    @Test
    fun `an undecodable feature reads as default but is never overwritten`() {
        val corrupt = """{"demo":{"clears":"lots"}}"""
        assertEquals(Demo(), read(corrupt))
        assertNull(update(corrupt) { it.copy(clears = 1) })
    }

    @Test
    fun `an unparseable column is never overwritten`() {
        assertEquals(Demo(), read("not json"))
        assertNull(update("not json") { it.copy(clears = 1) })
    }
}
