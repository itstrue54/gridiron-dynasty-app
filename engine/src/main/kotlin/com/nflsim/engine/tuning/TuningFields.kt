package com.nflsim.engine.tuning

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToLong

/**
 * Every value in a TuningTable, by group, for the tuning screen (SPEC 12).
 *
 * Read through the table's own serializer rather than a hand-kept list, so a
 * coefficient added to the table reaches the screen with nothing else to
 * change. Only numbers are listed.
 */
object TuningFields {

    data class Field(
        val group: String,
        val name: String,
        val value: Double,
        /** The Realistic preset's value: it sets the slider's range. */
        val default: Double,
        val isInt: Boolean,
    ) {
        /**
         * The slider's range. A positive value runs from zero to twice the
         * Realistic value. A negative one - a cut, a floor, a minimum - runs
         * from twice it to as far the other side: a goal-line cut of -0.12 may
         * be taken to -0.24 or turned into a lean of +0.12. A zero runs to one.
         * The range once started at zero for every value, so a negative one
         * showed as zero and could only be set positive.
         */
        val min: Double get() = if (default < 0.0) default * 2 else 0.0
        val max: Double get() = when {
            default > 0.0 -> default * 2
            default < 0.0 -> -default
            else -> 1.0
        }
    }

    private val json = Json { encodeDefaults = true }

    private fun encode(table: TuningTable): JsonObject =
        json.encodeToJsonElement(TuningTable.serializer(), table).jsonObject

    private fun isInt(p: JsonPrimitive) = !p.content.contains('.') && !p.content.contains('e', ignoreCase = true)

    fun list(table: TuningTable): List<Field> {
        val base = encode(TuningTable.REALISTIC)
        return encode(table).flatMap { (group, fields) ->
            val obj = fields as? JsonObject ?: return@flatMap emptyList()
            obj.mapNotNull { (name, v) ->
                val p = v as? JsonPrimitive ?: return@mapNotNull null
                if (p.isString) return@mapNotNull null
                val value = p.content.toDoubleOrNull() ?: return@mapNotNull null
                val default = (base[group] as? JsonObject)?.get(name)?.jsonPrimitive?.content?.toDoubleOrNull() ?: value
                Field(group, name, value, default, isInt(p))
            }
        }
    }

    /** The table with one value changed; an Int value is rounded. */
    fun set(table: TuningTable, group: String, name: String, value: Double): TuningTable {
        val obj = encode(table)
        val g = obj[group] as? JsonObject ?: return table
        val old = g[name] as? JsonPrimitive ?: return table
        val prim = if (isInt(old)) JsonPrimitive(value.roundToLong()) else JsonPrimitive(value.toFloat())
        return json.decodeFromJsonElement(TuningTable.serializer(), JsonObject(obj + (group to JsonObject(g + (name to prim)))))
    }

    /**
     * `group.name:value,group.name:value` over [table], for a calibration sweep
     * (engine-cli `--set`). Unlike [set], a group or name the table doesn't
     * have, or a value that isn't a number, is an error: a misspelt setting
     * would otherwise measure the defaults.
     */
    fun overrides(table: TuningTable, spec: String): TuningTable {
        val known = list(table).map { it.group to it.name }.toSet()
        return spec.split(',').filter { it.isNotBlank() }.fold(table) { t, entry ->
            val kv = entry.split(':')
            require(kv.size == 2) { "a setting is group.name:value, not \"$entry\"" }
            val key = kv[0].split('.')
            require(key.size == 2) { "a setting is group.name:value, not \"$entry\"" }
            val (group, name) = key
            require((group to name) in known) { "the tuning table has no number $group.$name" }
            val value = requireNotNull(kv[1].toDoubleOrNull()) { "\"${kv[1]}\" is not a number, in \"$entry\"" }
            set(t, group, name, value)
        }
    }

    /** One group put back to the Realistic preset. */
    fun resetGroup(table: TuningTable, group: String): TuningTable {
        val realistic = encode(TuningTable.REALISTIC)[group] ?: return table
        return json.decodeFromJsonElement(TuningTable.serializer(), JsonObject(encode(table) + (group to realistic)))
    }
}
