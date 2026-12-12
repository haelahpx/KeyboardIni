package com.keyboardini.app.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class SavedDevice(
    val id: String,          // unique key: "bt:<mac>"
    val type: String,        // "BLUETOOTH"
    val name: String,
    val address: String,     // Bluetooth MAC address
    val lastUsed: Long = System.currentTimeMillis()
)

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("keyboardini_prefs", Context.MODE_PRIVATE)

    var sensitivity: Float
        get() = sp.getFloat("sensitivity", 1.5f)
        set(value) = sp.edit().putFloat("sensitivity", value.coerceIn(0.4f, 4.0f)).apply()

    var scrollSpeed: Float
        get() = sp.getFloat("scroll_speed", 1.0f)
        set(value) = sp.edit().putFloat("scroll_speed", value.coerceIn(0.3f, 3.0f)).apply()

    var naturalScroll: Boolean
        get() = sp.getBoolean("natural_scroll", true)
        set(value) = sp.edit().putBoolean("natural_scroll", value).apply()

    var tapToClick: Boolean
        get() = sp.getBoolean("tap_to_click", true)
        set(value) = sp.edit().putBoolean("tap_to_click", value).apply()

    var haptics: Boolean
        get() = sp.getBoolean("haptics", true)
        set(value) = sp.edit().putBoolean("haptics", value).apply()

    var keepScreenOn: Boolean
        get() = sp.getBoolean("keep_screen_on", false)
        set(value) = sp.edit().putBoolean("keep_screen_on", value).apply()

    var autoConnect: Boolean
        get() = sp.getBoolean("auto_connect", true)
        set(value) = sp.edit().putBoolean("auto_connect", value).apply()

    var leftHanded: Boolean
        get() = sp.getBoolean("left_handed", false)
        set(value) = sp.edit().putBoolean("left_handed", value).apply()

    var airMouse: Boolean
        get() = sp.getBoolean("air_mouse", false)
        set(value) = sp.edit().putBoolean("air_mouse", value).apply()

    /** 0 = Off (System Volume), 1 = Scroll Page, 2 = Next/Prev Slide */
    var volumeKeyMode: Int
        get() = sp.getInt("volume_key_mode", 0)
        set(value) = sp.edit().putInt("volume_key_mode", value.coerceIn(0, 2)).apply()

    /** "PS" or "XBOX" */
    var gamepadLayout: String
        get() = sp.getString("gamepad_layout", "PS") ?: "PS"
        set(value) = sp.edit().putString("gamepad_layout", value).apply()

    /** 0 = Off, 1 = Aim, 2 = ADS (Hold L2/LT), 3 = Steer */
    var gamepadGyroMode: Int
        get() = sp.getInt("gamepad_gyro_mode", 0)
        set(value) = sp.edit().putInt("gamepad_gyro_mode", value.coerceIn(0, 3)).apply()

    /** "DEFAULT", "FPS", or "RACING" */
    var gamepadPreset: String
        get() = sp.getString("gamepad_preset", "DEFAULT") ?: "DEFAULT"
        set(value) = sp.edit().putString("gamepad_preset", value).apply()

    private fun presetKey(prefix: String, landscape: Boolean, preset: String): String {
        val orient = if (landscape) "land" else "port"
        return "${prefix}_${preset.lowercase()}_$orient"
    }

    fun getGamepadPositions(landscape: Boolean, preset: String = gamepadPreset): Map<String, Pair<Float, Float>> {
        val raw = sp.getString(presetKey("gp_pos", landscape, preset), "") ?: ""
        val map = mutableMapOf<String, Pair<Float, Float>>()
        if (raw.isBlank()) return map
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = obj.optJSONArray(k) ?: continue
                if (arr.length() >= 2) {
                    map[k] = arr.optDouble(0).toFloat() to arr.optDouble(1).toFloat()
                }
            }
        } catch (_: Exception) {
        }
        return map
    }

    fun saveGamepadPositions(landscape: Boolean, positions: Map<String, Pair<Float, Float>>, preset: String = gamepadPreset) {
        val obj = JSONObject()
        for ((k, v) in positions) {
            obj.put(k, JSONArray().apply {
                put(v.first.toDouble())
                put(v.second.toDouble())
            })
        }
        sp.edit().putString(presetKey("gp_pos", landscape, preset), obj.toString()).apply()
    }

    fun getGamepadScales(landscape: Boolean, preset: String = gamepadPreset): Map<String, Float> {
        val raw = sp.getString(presetKey("gp_scale", landscape, preset), "") ?: ""
        val map = mutableMapOf<String, Float>()
        if (raw.isBlank()) return map
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.optDouble(k, 1.0).toFloat().coerceIn(0.65f, 1.6f)
            }
        } catch (_: Exception) {
        }
        return map
    }

    fun saveGamepadScales(landscape: Boolean, scales: Map<String, Float>, preset: String = gamepadPreset) {
        val obj = JSONObject()
        for ((k, v) in scales) {
            obj.put(k, v.toDouble())
        }
        sp.edit().putString(presetKey("gp_scale", landscape, preset), obj.toString()).apply()
    }

    fun getGamepadKeyMap(preset: String = gamepadPreset): Map<String, String> {
        val raw = sp.getString("gp_keys_${preset.lowercase()}", "") ?: ""
        val map = mutableMapOf<String, String>()
        if (raw.isBlank()) return map
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.optString(k)
            }
        } catch (_: Exception) {
        }
        return map
    }

    fun saveGamepadKeyMap(keyMap: Map<String, String>, preset: String = gamepadPreset) {
        val obj = JSONObject()
        for ((k, v) in keyMap) {
            obj.put(k, v)
        }
        sp.edit().putString("gp_keys_${preset.lowercase()}", obj.toString()).apply()
    }

    fun clearGamepadPreset(landscape: Boolean, preset: String = gamepadPreset) {
        sp.edit()
            .remove(presetKey("gp_pos", landscape, preset))
            .remove(presetKey("gp_scale", landscape, preset))
            .remove("gp_keys_${preset.lowercase()}")
            .apply()
    }

    /** 0 = System, 1 = Light, 2 = Dark */
    var themeMode: Int
        get() = sp.getInt("theme_mode", 0)
        set(value) = sp.edit().putInt("theme_mode", value.coerceIn(0, 2)).apply()

    fun getSavedDevices(): List<SavedDevice> {
        val raw = sp.getString("saved_devices_json", "[]") ?: "[]"
        val list = mutableListOf<SavedDevice>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val type = o.optString("type")
                if (type != "BLUETOOTH") continue
                list.add(
                    SavedDevice(
                        id = o.optString("id"),
                        type = type,
                        name = o.optString("name"),
                        address = o.optString("address"),
                        lastUsed = o.optLong("lastUsed", 0L)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list.sortedByDescending { it.lastUsed }
    }

    fun saveDevice(device: SavedDevice) {
        val current = getSavedDevices().toMutableList()
        current.removeAll { it.id == device.id }
        current.add(0, device.copy(lastUsed = System.currentTimeMillis()))
        val trimmed = current.take(10)
        writeSavedDevices(trimmed)
    }

    fun removeSavedDevice(id: String) {
        val current = getSavedDevices().filterNot { it.id == id }
        writeSavedDevices(current)
    }

    fun getLastDevice(): SavedDevice? = getSavedDevices().firstOrNull()

    private fun writeSavedDevices(list: List<SavedDevice>) {
        val arr = JSONArray()
        for (d in list) {
            arr.put(
                JSONObject().apply {
                    put("id", d.id)
                    put("type", d.type)
                    put("name", d.name)
                    put("address", d.address)
                    put("lastUsed", d.lastUsed)
                }
            )
        }
        sp.edit().putString("saved_devices_json", arr.toString()).apply()
    }
}
