package com.smscore.app.data

import com.smscore.guard.Combine
import com.smscore.guard.Condition
import com.smscore.guard.ConditionKind
import com.smscore.guard.Field
import com.smscore.guard.GuardAction
import com.smscore.guard.Operator
import com.smscore.guard.Rule
import org.json.JSONArray
import org.json.JSONObject

/** Rule (de)serialization for storage and for import/export files. */
object RuleJson {
    const val FORMAT = "smscore-rules"
    const val FORMAT_VERSION = 1

    fun conditionsTo(conditions: List<Condition>): String = JSONArray().apply {
        conditions.forEach { put(conditionTo(it)) }
    }.toString()

    fun conditionsFrom(json: String): List<Condition> {
        val a = JSONArray(json)
        return (0 until a.length()).map { conditionFrom(a.getJSONObject(it)) }
    }

    private fun conditionTo(c: Condition) = JSONObject()
        .put("kind", c.kind.name).put("field", c.field.name).put("op", c.op.name)
        .put("value", c.value).put("caseSensitive", c.caseSensitive).put("negate", c.negate)

    private fun conditionFrom(o: JSONObject) = Condition(
        kind = ConditionKind.valueOf(o.optString("kind", "TEXT")),
        field = Field.valueOf(o.optString("field", "BODY")),
        op = Operator.valueOf(o.optString("op", "CONTAINS")),
        value = o.optString("value", ""),
        caseSensitive = o.optBoolean("caseSensitive", false),
        negate = o.optBoolean("negate", false),
    )

    fun export(rules: List<Rule>): String = JSONObject()
        .put("format", FORMAT).put("version", FORMAT_VERSION)
        .put("rules", JSONArray().apply {
            rules.forEach { r ->
                put(JSONObject()
                    .put("name", r.name).put("enabled", r.enabled).put("priority", r.priority)
                    .put("combine", r.combine.name).put("action", r.action.name)
                    .put("applyToNew", r.applyToNew).put("applyToHistory", r.applyToHistory)
                    .put("conditions", JSONArray(conditionsTo(r.conditions))))
            }
        }).toString(2)

    /** Parses an export file. Imported rules start disabled so nothing changes until the user reviews them. */
    /** Security review (V0.9.3): an imported file is untrusted, so its size and shape are capped. */
    const val MAX_FILE_BYTES = 1024 * 1024
    const val MAX_RULES = 500
    const val MAX_CONDITIONS = 50

    fun readBounded(input: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= MAX_FILE_BYTES) { "Rules file too large" }
        }
        return out.toString("UTF-8")
    }

    fun import(text: String): List<Rule> {
        require(text.length <= MAX_FILE_BYTES) { "Rules file too large" }
        val root = JSONObject(text)
        require(root.optString("format") == FORMAT) { "Not an SMS Core rules file" }
        val a = root.getJSONArray("rules")
        require(a.length() <= MAX_RULES) { "Too many rules" }
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            require(o.getJSONArray("conditions").length() <= MAX_CONDITIONS) { "Too many conditions" }
            Rule(
                name = o.optString("name"),
                enabled = false,
                priority = o.optInt("priority", i),
                combine = Combine.valueOf(o.optString("combine", "ALL")),
                action = GuardAction.valueOf(o.optString("action", "QUARANTINE")),
                applyToNew = o.optBoolean("applyToNew", true),
                applyToHistory = o.optBoolean("applyToHistory", true),
                conditions = conditionsFrom(o.getJSONArray("conditions").toString()),
            )
        }
    }
}
