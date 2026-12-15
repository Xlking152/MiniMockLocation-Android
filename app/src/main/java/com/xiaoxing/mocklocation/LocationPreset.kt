package com.xiaoxing.mocklocation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class LocationPreset(
    val name: String,
    val lat: Double,
    val lon: Double,
    val isGcj02: Boolean = true
)

object PresetStore {
    private const val PREF_NAME = "mock_location_presets"
    private const val KEY_LIST = "presets_json"

    private val defaultPresets = listOf(
        LocationPreset("北京天安门", 39.908722, 116.397499, true),
        LocationPreset("上海东方明珠", 31.239693, 121.499755, true)
    )

    fun load(context: Context): MutableList<LocationPreset> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LIST, null) ?: return defaultPresets.toMutableList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<LocationPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    LocationPreset(
                        name = obj.getString("name"),
                        lat = obj.getDouble("lat"),
                        lon = obj.getDouble("lon"),
                        isGcj02 = obj.optBoolean("isGcj02", true)
                    )
                )
            }
            list
        } catch (_: Exception) {
            defaultPresets.toMutableList()
        }
    }

    fun save(context: Context, presets: List<LocationPreset>) {
        val arr = JSONArray()
        presets.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("name", p.name)
                    put("lat", p.lat)
                    put("lon", p.lon)
                    put("isGcj02", p.isGcj02)
                }
            )
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, arr.toString())
            .apply()
    }
}
