package local.gametl

import android.content.Context

const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
const val DEFAULT_TARGET = "Brazilian Portuguese"
const val MAX_PROMPT = 1000

/** Settings kept in the app's private storage. */
class AppSettings(context: Context) : TranslatorConfig {
    private val prefs = context.applicationContext.getSharedPreferences("gametl", Context.MODE_PRIVATE)

    /** API keys in order: the first is the main one, the rest are backups. */
    override var keys: List<String>
        get() = (prefs.getString("keys", "") ?: "").split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        set(value) {
            val clean = value.map { it.trim() }.filter { it.isNotEmpty() }
            prefs.edit().putString("keys", clean.joinToString("\n")).apply()
        }

    override var model: String
        get() = prefs.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(value) {
            prefs.edit().putString("model", value.trim()).apply()
        }

    override var target: String
        get() = prefs.getString("target", DEFAULT_TARGET) ?: DEFAULT_TARGET
        set(value) {
            prefs.edit().putString("target", value.trim()).apply()
        }

    override var game: String
        get() = prefs.getString("game", "") ?: ""
        set(value) {
            prefs.edit().putString("game", value.trim().take(100)).apply()
        }

    override var prompt: String
        get() = prefs.getString("prompt", "") ?: ""
        set(value) {
            prefs.edit().putString("prompt", value.trim().take(MAX_PROMPT)).apply()
        }

    var balloonSp: Int
        get() = prefs.getInt("balloonSp", 16).coerceIn(10, 40)
        set(value) {
            prefs.edit().putInt("balloonSp", value.coerceIn(10, 40)).apply()
        }
}
