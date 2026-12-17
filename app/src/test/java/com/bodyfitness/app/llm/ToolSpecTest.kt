package com.bodyfitness.app.llm

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSpecTest {

  @Test
  fun `declaration follows the OpenAPI function shape`() {
    val spec =
      ToolSpec(
        name = "log_food",
        description = "Log something the user ate.",
        parameters =
          listOf(
            ToolParam("name", ParamType.STRING, "Food name"),
            ToolParam("quantity", ParamType.NUMBER, "How many", required = false),
            ToolParam("meal", ParamType.STRING, "Which meal", required = false, allowed = listOf("breakfast", "lunch", "dinner", "snack")),
            ToolParam("tags", ParamType.STRING_LIST, "Labels", required = false),
          ),
      )

    val json = spec.toOpenApi()

    assertEquals("log_food", json["name"]!!.jsonPrimitive.content)
    assertEquals("Log something the user ate.", json["description"]!!.jsonPrimitive.content)
    val parameters = json["parameters"]!!.jsonObject
    assertEquals("object", parameters["type"]!!.jsonPrimitive.content)
    val properties = parameters["properties"]!!.jsonObject
    assertEquals(setOf("name", "quantity", "meal", "tags"), properties.keys)
    assertEquals("number", properties["quantity"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    assertEquals(
      listOf("breakfast", "lunch", "dinner", "snack"),
      properties["meal"]!!.jsonObject["enum"]!!.jsonArray.map { it.jsonPrimitive.content },
    )
    assertEquals("array", properties["tags"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    assertEquals("string", properties["tags"]!!.jsonObject["items"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    assertEquals(listOf("name"), parameters["required"]!!.jsonArray.map { it.jsonPrimitive.content })
  }

  @Test
  fun `a tool without parameters still declares an empty object`() {
    val parameters = ToolSpec("get_plan", "Read the plan.").toOpenApi()["parameters"]!!.jsonObject

    assertTrue(parameters["properties"]!!.jsonObject.isEmpty())
    assertTrue(parameters["required"]!!.jsonArray.isEmpty())
  }

  @Test
  fun `names must be snake case and parameters unique`() {
    assertThrows(IllegalArgumentException::class.java) { ToolSpec("logFood", "x") }
    assertThrows(IllegalArgumentException::class.java) { ToolSpec("log food", "x") }
    assertThrows(IllegalArgumentException::class.java) {
      ToolSpec("log_food", "x", listOf(ToolParam("a", ParamType.STRING, "x"), ToolParam("a", ParamType.NUMBER, "y")))
    }
  }
}

class ToolArgsTest {

  private fun args(vararg pairs: Pair<String, Any?>) = ToolArgs(mapOf(*pairs))

  @Test
  fun `numbers are read from numbers and from text`() {
    assertEquals(72.5, args("w" to 72.5).double("w")!!, 0.0)
    assertEquals(72.5, args("w" to "72.5").double("w")!!, 0.0)
    assertEquals(72.5, args("w" to "72.5 kg").double("w")!!, 0.0)
    assertEquals(1250.0, args("w" to "1,250").double("w")!!, 0.0)
    assertEquals(-3.0, args("w" to "-3").double("w")!!, 0.0)
    assertNull(args("w" to "heavy").double("w"))
    assertNull(args("w" to null).double("w"))
    assertNull(args().double("w"))
    assertNull(args("w" to Double.NaN).double("w"))
  }

  @Test
  fun `integers tolerate decimals and text`() {
    assertEquals(3, args("sets" to 3).int("sets"))
    assertEquals(3, args("sets" to 3.0).int("sets"))
    assertEquals(3, args("sets" to "3").int("sets"))
    assertEquals(10, args("reps" to "10 reps").int("reps"))
    assertNull(args("sets" to "three").int("sets"))
  }

  @Test
  fun `strings are trimmed and blanks count as missing`() {
    assertEquals("idli", args("food" to "  idli ").string("food"))
    assertNull(args("food" to "   ").string("food"))
    assertNull(args().string("food"))
    assertEquals("3", args("food" to 3.0).string("food"))
    assertEquals("2.5", args("food" to 2.5).string("food"))
  }

  @Test
  fun `booleans accept the usual spellings`() {
    assertEquals(true, args("done" to true).boolean("done"))
    assertEquals(true, args("done" to "Yes").boolean("done"))
    assertEquals(false, args("done" to "false").boolean("done"))
    assertEquals(false, args("done" to 0).boolean("done"))
    assertNull(args("done" to "maybe").boolean("done"))
  }

  @Test
  fun `lists accept arrays and separated text`() {
    assertEquals(listOf("idli", "vada"), args("items" to listOf("idli", " vada ", "", null)).stringList("items"))
    assertEquals(listOf("idli", "vada"), args("items" to "idli, vada").stringList("items"))
    assertTrue(args().stringList("items").isEmpty())
  }

  @Test
  fun `has distinguishes present from null`() {
    assertTrue(args("a" to 1).has("a"))
    assertFalse(args("a" to null).has("a"))
    assertFalse(args().has("a"))
  }
}
