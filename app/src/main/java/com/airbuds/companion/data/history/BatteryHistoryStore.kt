package com.airbuds.companion.data.history

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One battery reading with the time it was taken. */
data class BatterySample(
    val at: Long,
    val left: Int?,
    val right: Int?,
    val case: Int?,
)

/**
 * Per-device battery history, sampled by the controller.
 *
 * The store keeps a rolling 24 h window so the chart and the file stay small;
 * the history is keyed by Bluetooth address and survives app restarts. Parsed
 * samples are cached because the controller samples once a minute and reading
 * the JSON back each time would be wasted work.
 */
class BatteryHistoryStore(context: Context) {

    private val preferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val cache = mutableMapOf<String, List<BatterySample>>()

    /** Samples in chronological order, oldest first. */
    @Synchronized
    fun samples(address: String): List<BatterySample> {
        cache[address]?.let { return it }
        val raw = preferences.getString(key(address), null) ?: return emptyList()
        val cutoff = System.currentTimeMillis() - WINDOW_MS
        val parsed = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val at = item.optLong("at", 0L)
                    if (at < cutoff) continue
                    add(
                        BatterySample(
                            at = at,
                            left = item.optInt("l", -1).takeIf { it >= 0 },
                            right = item.optInt("r", -1).takeIf { it >= 0 },
                            case = item.optInt("c", -1).takeIf { it >= 0 },
                        ),
                    )
                }
            }.sortedBy { it.at }
        }.getOrDefault(emptyList())
        cache[address] = parsed
        return parsed
    }

    /** Appends a sample and returns the current window, oldest first. */
    @Synchronized
    fun add(address: String, sample: BatterySample): List<BatterySample> {
        val cutoff = System.currentTimeMillis() - WINDOW_MS
        val samples = (samples(address).filter { it.at >= cutoff } + sample)
            .takeLast(MAX_SAMPLES)
        cache[address] = samples
        save(address, samples)
        return samples
    }

    @Synchronized
    fun clear(address: String) {
        cache.remove(address)
        preferences.edit().remove(key(address)).apply()
    }

    private fun save(address: String, samples: List<BatterySample>) {
        val array = JSONArray()
        samples.forEach { sample ->
            array.put(
                JSONObject()
                    .put("at", sample.at)
                    .put("l", sample.left ?: -1)
                    .put("r", sample.right ?: -1)
                    .put("c", sample.case ?: -1),
            )
        }
        preferences.edit().putString(key(address), array.toString()).apply()
    }

    private fun key(address: String) = "history_$address"

    companion object {
        private const val PREFS = "sonabud_history"
        private const val WINDOW_MS = 24 * 60 * 60 * 1000L

        /** One minute of samples fits 1 440 readings; keep a small margin. */
        private const val MAX_SAMPLES = 1_500
    }
}
