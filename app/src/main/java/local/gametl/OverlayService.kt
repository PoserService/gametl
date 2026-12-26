package local.gametl

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Runs while the translator is on: owns the screen capture, the floating controls and the
 * balloons. One tap on "TR" captures the screen, reads the text, translates it and draws
 * the balloons over the game.
 */
class OverlayService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var settings: AppSettings
    private lateinit var translator: Translator
    private var projection: MediaProjection? = null
    private var capturer: ScreenCapturer? = null
    private var overlay: Overlay? = null
    private var busy = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        translator = Translator(settings)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (capturer != null) return START_NOT_STICKY
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        }
        if (data == null) {
            AppLog.add("Serviço iniciado sem permissão de captura.")
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startAsForeground()
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val created = manager.getMediaProjection(code, data)
            projection = created
            created.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        main.post {
                            AppLog.add("O Android encerrou a captura de tela.")
                            stopSelf()
                        }
                    }
                },
                main,
            )
            val (width, height) = realSize()
            val capture = ScreenCapturer(created, width, height, resources.displayMetrics.densityDpi, main)
            capture.start()
            capturer = capture
            val controls = Overlay(this, { onTranslateTap() }, { stopSelf() })
            controls.show()
            overlay = controls
            running = true
            AppLog.add("Tradutor ligado (${width}x$height).")
        } catch (e: Exception) {
            AppLog.add("Não consegui iniciar: ${e.javaClass.simpleName}: ${e.message}")
            toast("Não consegui iniciar o tradutor. Veja o log no app.")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val (width, height) = realSize()
        capturer?.resize(width, height)
        overlay?.clearBalloons()
    }

    override fun onDestroy() {
        running = false
        overlay?.destroy()
        overlay = null
        capturer?.stop()
        capturer = null
        projection?.stop()
        projection = null
        worker.shutdownNow()
        AppLog.add("Tradutor desligado.")
        super.onDestroy()
    }

    private fun startAsForeground() {
        val channel = NotificationChannel(CHANNEL, "GameTL", NotificationManager.IMPORTANCE_LOW)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val action = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Parar",
            stop,
        ).build()
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("GameTL está ligado")
            .setContentText("Toque em TR sobre o jogo para traduzir a tela.")
            .setContentIntent(open)
            .addAction(action)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun realSize(): Pair<Int, Int> {
        val manager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = manager.currentWindowMetrics.bounds
            return Pair(bounds.width(), bounds.height())
        }
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        manager.defaultDisplay.getRealMetrics(metrics)
        return Pair(metrics.widthPixels, metrics.heightPixels)
    }

    private fun toast(text: String) {
        Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
    }

    private fun finish(message: String?) {
        main.post {
            busy = false
            overlay?.setBusy(false)
            overlay?.restore()
            if (message != null) toast(message)
        }
    }

    private fun onTranslateTap() {
        val controls = overlay ?: return
        val capture = capturer ?: return
        if (busy) return
        busy = true
        controls.setBusy(true)
        controls.clearBalloons()
        val before = capture.frameCount()
        controls.hideForCapture()
        worker.execute {
            try {
                Thread.sleep(200)
                val bitmap = capture.grab(before, 700)
                main.post { controls.restore() }
                if (bitmap == null) {
                    finish("Não consegui capturar a tela.")
                    return@execute
                }
                if (looksBlank(bitmap)) {
                    bitmap.recycle()
                    AppLog.add("Captura preta: o jogo pode bloquear gravação de tela.")
                    finish("A captura veio preta: este jogo pode bloquear gravação de tela.")
                    return@execute
                }
                runOcr(bitmap, capture.width, capture.height)
            } catch (e: Exception) {
                AppLog.add("Erro ao capturar: ${e.javaClass.simpleName}: ${e.message}")
                finish("Erro ao capturar a tela.")
            }
        }
    }

    private fun runOcr(bitmap: Bitmap, screenWidth: Int, screenHeight: Int) {
        Ocr.recognize(
            bitmap,
            { blocks ->
                bitmap.recycle()
                translateBlocks(blocks, screenWidth, screenHeight)
            },
            { message ->
                bitmap.recycle()
                AppLog.add("OCR falhou: $message")
                finish("A leitura do texto falhou.")
            },
        )
    }

    private fun translateBlocks(blocks: List<TextBlockInfo>, screenWidth: Int, screenHeight: Int) {
        val usable = blocks.filter { it.text.length <= 400 }.take(40)
        if (usable.isEmpty()) {
            finish("Nenhum texto encontrado.")
            return
        }
        AppLog.add("OCR: ${usable.size} blocos de texto")
        worker.execute {
            try {
                val translated = translator.translate(usable.map { it.text })
                val items = ArrayList<Pair<Rect, String>>()
                for ((index, block) in usable.withIndex()) {
                    val text = translated[index].trim()
                    if (text.isNotEmpty() && text != block.text) items.add(Pair(block.box, text))
                }
                main.post {
                    overlay?.showBalloons(items, settings.balloonSp, screenWidth, screenHeight)
                }
                finish(if (items.isEmpty()) "Nada para traduzir." else null)
            } catch (failure: TranslationFailure) {
                AppLog.add("Falhou: ${failure.message}")
                finish("Erro: ${failure.message?.take(120)}")
            } catch (e: Exception) {
                AppLog.add("Erro inesperado: ${e.javaClass.simpleName}: ${e.message}")
                finish("Erro inesperado. Veja o log no app.")
            }
        }
    }

    /** A fully black frame usually means the game forbids screen recording. */
    private fun looksBlank(bitmap: Bitmap): Boolean {
        val stepX = maxOf(bitmap.width / 24, 1)
        val stepY = maxOf(bitmap.height / 24, 1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel) > 30) return false
                x += stepX
            }
            y += stepY
        }
        return true
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "local.gametl.STOP"
        private const val CHANNEL = "gametl"
        private const val NOTIFICATION_ID = 1

        @Volatile
        var running = false
    }
}
