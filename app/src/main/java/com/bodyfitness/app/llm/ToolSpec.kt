package com.bodyfitness.app.llm

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * A function the model may call. Parameters are deliberately flat (no nested objects): small
 * on-device models fill flat schemas far more reliably, and it is all LiteRT-LM tool sets accept.
 */
data class ToolSpec(
  val name: String,
  val description: String,
  val parameters: List<ToolParam> = emptyList(),
) {
  init {
    require(NAME.matches(name)) { "Tool name must be snake_case: $name" }
    require(parameters.map { it.name }.distinct().size == parameters.size) {
      "Duplicate parameter in tool $name"
    }
  }

  /** The OpenAPI-style function declaration most runtimes (LiteRT-LM included) accept. */
  fun toOpenApi(): JsonObject = buildJsonObject {
    put("name", name)
    put("description", description)
    putJsonObject("parameters") {
      put("type", "object")
      putJsonObject("properties") {
        for (param in parameters) {
          putJsonObject(param.name) {
            put("type", param.type.jsonType)
            put("description", param.description)
            if (param.type == ParamType.STRING_LIST) {
              putJsonObject("items") { put("type", "string") }
            }
            param.allowed?.let { values ->
              put("enum", buildJsonArray { values.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            }
          }
        }
      }
      put(
        "required",
        buildJsonArray {
          parameters.filter { it.required }.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.name)) }
        },
      )
    }
  }

  private companion object {
    val NAME = Regex("[a-z][a-z0-9_]*")
  }
}

data class ToolParam(
  val name: String,
  val type: ParamType,
  val description: String,
  val required: Boolean = true,
  /** For STRING parameters: the only accepted values. */
  val allowed: List<String>? = null,
)

enum class ParamType(val jsonType: String) {
  STRING("string"),
  INTEGER("integer"),
  NUMBER("number"),
  BOOLEAN("boolean"),
  STRING_LIST("array"),
}

/**
 * What was actually said around a tool call. A small model sometimes fills an argument with
 * something nobody said, such as the example from the tool's own description; a tool that
 * saves data can hold its arguments against this before it writes anything.
 *
 * @param userMessage the message from the user that the call answers.
 * @param recent that message together with the few before it, from both sides, for things the
 *   user is referring back to ("the chicken one").
 * @param fromUser that message and the few before it from the user alone, for what only the
 *   user's own words can settle.
 */
data class Heard(val userMessage: String, val recent: String, val fromUser: String = userMessage)

/**
 * Arguments of a tool call, read leniently. Small models routinely send `"60"` for a number,
 * `3.0` for an integer or `"true"` for a boolean; accepting those beats failing the call.
 */
class ToolArgs(private val raw: Map<String, Any?>, val heard: Heard? = null) {

  fun string(name: String): String? =
    when (val value = raw[name]) {
      null -> null
      is String -> value.trim().takeIf { it.isNotEmpty() }
      is Number -> if (value.toDouble() % 1.0 == 0.0) value.toLong().toString() else value.toString()
      else -> value.toString()
    }

  fun double(name: String): Double? =
    when (val value = raw[name]) {
      is Number -> value.toDouble()
      is String -> NUMBER.find(value.replace(",", ""))?.value?.toDoubleOrNull()
      else -> null
    }?.takeIf { it.isFinite() }

  fun int(name: String): Int? = double(name)?.let { Math.round(it).toInt() }

  fun boolean(name: String): Boolean? =
    when (val value = raw[name]) {
      is Boolean -> value
      is String ->
        when (value.trim().lowercase()) {
          "true", "yes", "1" -> true
          "false", "no", "0" -> false
          else -> null
        }
      is Number -> value.toInt() != 0
      else -> null
    }

  fun stringList(name: String): List<String> =
    when (val value = raw[name]) {
      null -> emptyList()
      is Collection<*> -> value.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
      is String -> value.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
      else -> listOf(value.toString())
    }

  fun has(name: String): Boolean = raw[name] != null

  override fun toString(): String = raw.toString()

  private companion object {
    val NUMBER = Regex("-?\\d+(\\.\\d+)?")
  }
}
