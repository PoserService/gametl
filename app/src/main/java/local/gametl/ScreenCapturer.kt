package local.gametl

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Keeps one virtual display attached to the screen and remembers its latest frame, so a
 * screenshot is available the moment the user taps. Register a MediaProjection.Callback on
 * the projection before calling [start] (required since Android 14).
 */
class ScreenCapturer(
    private val projection: MediaProjection,
    initialWidth: Int,
    initialHeight: Int,
    private val dpi: Int,
    private val handler: Handler,
) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var latest: Image? = null
    private var frames = 0L
    private var display: VirtualDisplay? = null

    var width = initialWidth
        private set
    var height = initialHeight
        private set
    private var reader: ImageReader = newReader(initialWidth, initialHeight)

    private fun newReader(w: Int, h: Int): ImageReader {
        val created = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        created.setOnImageAvailableListener({ source ->
            val image = try {
                source.acquireLatestImage()
            } catch (e: IllegalStateException) {
                null
            }
            if (image != null) {
                lock.withLock {
                    latest?.close()
                    latest = image
                    frames++
                    changed.signalAll()
                }
            }
        }, handler)
        return created
    }

    fun start() {
        display = projection.createVirtualDisplay(
            "GameTL",
            width,
            height,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler,
        )
    }

    fun frameCount(): Long = lock.withLock { frames }

    /** Follow a screen rotation without asking the user for permission again. */
    fun resize(w: Int, h: Int) {
        if (w == width && h == height) return
        val old = reader
        val fresh = newReader(w, h)
        lock.withLock {
            latest?.close()
            latest = null
        }
        reader = fresh
        width = w
        height = h
        display?.resize(w, h, dpi)
        display?.surface = fresh.surface
        old.close()
    }

    /** Waits (up to [waitMs]) for a frame newer than [afterFrame], then returns the latest one. */
    fun grab(afterFrame: Long, waitMs: Long): Bitmap? {
        lock.withLock {
            var left = TimeUnit.MILLISECONDS.toNanos(waitMs)
            while (frames <= afterFrame && left > 0) left = changed.awaitNanos(left)
            val image = latest ?: return null
            return toBitmap(image)
        }
    }

    private fun toBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * image.width
        val padded = Bitmap.createBitmap(image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888)
        plane.buffer.rewind()
        padded.copyPixelsFromBuffer(plane.buffer)
        if (rowPadding == 0) return padded
        val exact = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return exact
    }

    fun stop() {
        display?.release()
        display = null
        lock.withLock {
            latest?.close()
            latest = null
        }
        reader.close()
    }
}
