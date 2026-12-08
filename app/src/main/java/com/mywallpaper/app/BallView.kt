package com.mywallpaper.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mywallpaper.EdgeSnap
import com.mywallpaper.Target
import kotlin.math.abs

/**
 * The floating ball (drag to move, tap = default, long-press = menu) and its menu of
 * wallpaper thumbnails. Both are overlay windows drawn over other apps.
 */
class BallView(
    private val ctx: Context,
    private val settings: SettingsStore,
    private val images: ImageStore,
    private val onTap: () -> Unit,
    private val onChoose: (slot: Int) -> Unit,
) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val ballSize = dp(48)
    private var ball: View? = null
    private var menu: View? = null

    private val ballParams = WindowManager.LayoutParams(
        ballSize, ballSize,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics
    ).toInt()

    private val screenWidth get() = ctx.resources.displayMetrics.widthPixels
    private val screenHeight get() = ctx.resources.displayMetrics.heightPixels

    /** Adds the ball. Returns false if the overlay could not be shown (e.g. permission revoked). */
    fun show(): Boolean {
        val view = View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(140, 30, 30, 30))
                setStroke(dp(3), Color.argb(200, 255, 255, 255))
            }
            setOnTouchListener(BallTouch())
        }
        ballParams.x = if (settings.ballX < 0) screenWidth - ballSize else settings.ballX
        ballParams.y = settings.ballY.coerceIn(0, (screenHeight - ballSize).coerceAtLeast(0))
        return try {
            wm.addView(view, ballParams)
            ball = view
            true
        } catch (e: Exception) {
            false
        }
    }

    fun remove() {
        hideMenu()
        ball?.let { runCatching { wm.removeView(it) } }
        ball = null
    }

    fun hideMenu() {
        menu?.let { runCatching { wm.removeView(it) } }
        menu = null
    }

    private fun onBallRight() = ballParams.x + ballSize / 2 >= screenWidth / 2

    @SuppressLint("ClickableViewAccessibility")
    private fun showMenu() {
        hideMenu()
        val slots = images.filledSlots()
        if (slots.isEmpty()) {
            Toast.makeText(ctx, R.string.no_choices, Toast.LENGTH_LONG).show()
            return
        }
        val gap = dp(6)
        // Shrink thumbnails so the whole row fits beside the ball on narrow phones.
        val offset = ballSize + dp(8)
        val room = screenWidth - offset - gap * (slots.size + 1)
        val thumb = minOf(dp(56), room / slots.size)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(gap, gap, gap, gap)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(220, 20, 20, 20))
            }
        }
        for (slot in slots) {
            val cell = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(thumb, (thumb * 1.6f).toInt()).apply {
                    marginStart = if (row.childCount == 0) 0 else gap
                }
                setOnClickListener {
                    hideMenu()
                    onChoose(slot)
                }
            }
            cell.addView(ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(images.thumbnail(Target.Choice(slot), thumb))
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            cell.addView(TextView(ctx).apply {
                text = (slot + 1).toString()
                setTextColor(Color.WHITE)
                textSize = 14f
                setShadowLayer(4f, 0f, 0f, Color.BLACK)
                setPadding(dp(4), dp(2), dp(4), dp(2))
            }, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START
            ))
            row.addView(cell)
        }
        // A touch anywhere outside the menu closes it.
        row.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE) { hideMenu(); true } else false
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // Open on the side of the ball that faces the middle of the screen.
            gravity = Gravity.TOP or (if (onBallRight()) Gravity.END else Gravity.START)
            x = offset
            y = (ballParams.y - dp(20)).coerceAtLeast(0)
        }
        try {
            wm.addView(row, params)
            menu = row
        } catch (_: Exception) {
        }
    }

    private inner class BallTouch : View.OnTouchListener {
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var moved = false
        private var longPressed = false
        private val longPress = Runnable {
            longPressed = true
            ball?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showMenu()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = ballParams.x; startY = ballParams.y
                    moved = false; longPressed = false
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && !longPressed && (abs(dx) > slop || abs(dy) > slop)) {
                        moved = true
                        handler.removeCallbacks(longPress)
                        hideMenu()
                    }
                    if (moved) {
                        ballParams.x = (startX + dx).toInt()
                        ballParams.y = (startY + dy).toInt().coerceIn(0, (screenHeight - ballSize).coerceAtLeast(0))
                        runCatching { wm.updateViewLayout(v, ballParams) }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (moved) {
                        ballParams.x = EdgeSnap.snapX(ballParams.x, ballSize, screenWidth)
                        runCatching { wm.updateViewLayout(v, ballParams) }
                        settings.ballX = ballParams.x
                        settings.ballY = ballParams.y
                    } else if (!longPressed && e.actionMasked == MotionEvent.ACTION_UP) {
                        hideMenu()
                        onTap()
                    }
                }
            }
            return true
        }
    }
}
