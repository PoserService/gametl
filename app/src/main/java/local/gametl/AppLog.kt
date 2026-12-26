package local.gametl

import android.util.Log
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Small in-memory log the user can copy from the main screen. Never write API keys here. */
object AppLog {
    private val lines = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun add(message: String) {
        try {
            Log.i("GameTL", message)
        } catch (e: RuntimeException) {
            // Not running on Android (unit tests).
        }
        lines.addLast(clock.format(Date()) + "  " + message)
        while (lines.size > 300) lines.removeFirst()
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    @Synchronized
    fun clear() {
        lines.clear()
    }
}
