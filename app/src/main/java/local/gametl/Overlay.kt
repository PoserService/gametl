package local.gametl

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Two overlay windows above the game: a small draggable control bar, and a full-screen
 * layer that holds the translation balloons and lets every touch through to the game.
 */
class Overlay(
    private val context: Context,
    private val onTranslate: () -> Unit,
    private val onStop: () -> Unit,
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val layer = FrameLayout(context)
    private val bar = LinearLayout(context)
    private val translateButton: TextView
    private val layerParams: WindowManager.LayoutParams
    private val barParams: WindowManager.LayoutParams
    private var shown = false

    init {
        layerParams = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // Android blocks touches that pass through an overlay more opaque than 0.8.
            alpha = 0.8f
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        barParams = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(24)
            y = dp(120)
        }

        val handle = label("≡")
        translateButton = label("TR")
        val clear = label("✕")
        val stop = label("■")
        bar.orientation = LinearLayout.HORIZONTAL
        bar.background = rounded(Color.argb(0xCC, 0x22, 0x22, 0x22), 28)
        for (view in listOf(handle, translateButton, clear, stop)) bar.addView(view)

        translateButton.setOnClickListener { onTranslate() }
        clear.setOnClickListener { clearBalloons() }
        stop.setOnClickListener { onStop() }
        handle.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var downX = 0f
            private var downY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = barParams.x
                        startY = barParams.y
                        downX = event.rawX
                        downY = event.rawY
                    }
                    MotionEvent.ACTION_MOVE -> {
                        barParams.x = startX + (event.rawX - downX).toInt()
                        barParams.y = startY + (event.rawY - downY).toInt()
                        if (shown) windowManager.updateViewLayout(bar, barParams)
                    }
                }
                return true
            }
        })
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val drawable = GradientDrawable()
        drawable.setColor(color)
        drawable.cornerRadius = dp(radiusDp).toFloat()
        return drawable
    }

    private fun label(text: String): TextView {
        val view = TextView(context)
        view.text = text
        view.setTextColor(Color.WHITE)
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        view.gravity = Gravity.CENTER
        view.minWidth = dp(48)
        view.minHeight = dp(48)
        return view
    }

    fun show() {
        if (shown) return
        windowManager.addView(layer, layerParams)
        windowManager.addView(bar, barParams)
        shown = true
    }

    fun hideForCapture() {
        layer.visibility = View.INVISIBLE
        bar.visibility = View.INVISIBLE
    }

    fun restore() {
        layer.visibility = View.VISIBLE
        bar.visibility = View.VISIBLE
    }

    fun setBusy(busy: Boolean) {
        translateButton.text = if (busy) "…" else "TR"
    }

    fun clearBalloons() {
        layer.removeAllViews()
    }

    fun hasBalloons(): Boolean = layer.childCount > 0

    fun showBalloons(items: List<Pair<Rect, String>>, textSp: Int, screenWidth: Int, screenHeight: Int) {
        layer.removeAllViews()
        val margin = dp(4)
        for ((box, text) in items) {
            val view = TextView(context)
            view.text = text
            view.setTextColor(Color.WHITE)
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp.toFloat())
            view.setPadding(dp(8), dp(4), dp(8), dp(4))
            view.background = rounded(Color.argb(0xF2, 0x10, 0x18, 0x28), 10)

            val wanted = maxOf(box.width() + dp(16), minOf((screenWidth * 0.35f).toInt(), dp(320)))
            val width = minOf(wanted, screenWidth - 2 * margin)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val height = view.measuredHeight
            val left = minOf(maxOf(box.left, margin), maxOf(screenWidth - width - margin, margin))
            val top = minOf(maxOf(box.top, margin), maxOf(screenHeight - height - margin, margin))

            val params = FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            params.gravity = Gravity.TOP or Gravity.START
            params.leftMargin = left
            params.topMargin = top
            layer.addView(view, params)
        }
    }

    fun destroy() {
        if (!shown) return
        shown = false
        try {
            windowManager.removeView(layer)
        } catch (e: IllegalArgumentException) {
            AppLog.add("Camada já removida")
        }
        try {
            windowManager.removeView(bar)
        } catch (e: IllegalArgumentException) {
            AppLog.add("Barra já removida")
        }
    }
}
