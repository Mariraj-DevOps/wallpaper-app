package com.mywallpaper.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.mywallpaper.Sensitivity
import com.mywallpaper.Target

/** Setup screen: pick images, set timer and shake, grant permissions, switch the ball on. */
class MainActivity : AppCompatActivity() {
    private lateinit var settings: SettingsStore
    private lateinit var images: ImageStore
    private var pendingTarget: Target? = null

    private val tiles = mutableMapOf<Target, ImageView>()
    private lateinit var overlayStatus: Button
    private lateinit var notifyStatus: Button
    private lateinit var batteryStatus: Button
    private lateinit var ballSwitch: SwitchCompat

    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = pendingTarget ?: return@registerForActivityResult
        pendingTarget = null
        if (uri != null) importImage(uri, target)
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        images = ImageStore(this)
        pendingTarget = savedInstanceState?.getInt(KEY_PENDING, NONE)?.let(::targetOf)
        setContentView(buildUi())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PENDING, pendingTarget?.let(::keyOf) ?: NONE)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ---------- UI ----------

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun buildUi(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }

        col.addView(heading("1. Default wallpaper"))
        col.addView(note("This is what your home screen shows normally, and what comes back automatically."))
        col.addView(tile(Target.Default, null))

        col.addView(heading("2. Your wallpapers"))
        col.addView(note("Long-press the ball to pick one of these. Tap a box to choose a photo, long-press it to remove."))
        val grid = GridLayout(this).apply { columnCount = 3 }
        for (slot in 0 until SettingsStore.MAX_CHOICES) grid.addView(tile(Target.Choice(slot), "${slot + 1}"))
        col.addView(grid)

        col.addView(heading("3. Go back to default"))
        col.addView(note("Tap the ball or shake the phone: default comes back at once. When the time below is over, default comes back the next time the phone is locked."))
        col.addView(label("Keep my chosen wallpaper for"))
        val timerNames = SettingsStore.TIMER_OPTIONS.map { if (it == 0) "Until I tap or shake" else "$it min" }
        col.addView(spinner(timerNames, SettingsStore.TIMER_OPTIONS.indexOf(settings.timerMinutes).coerceAtLeast(0)) {
            settings.timerMinutes = SettingsStore.TIMER_OPTIONS[it]
            BallService.reload(this)
        })
        col.addView(SwitchCompat(this).apply {
            text = "Shake phone to go back to default"
            isChecked = settings.shakeEnabled
            setPadding(0, dp(12), 0, dp(4))
            setOnCheckedChangeListener { _, on ->
                settings.shakeEnabled = on
                BallService.reload(this@MainActivity)
            }
        })
        col.addView(label("Shake sensitivity"))
        val levels = Sensitivity.values().toList()
        col.addView(spinner(listOf("Low (hard shake)", "Medium", "High (light shake)"), levels.indexOf(settings.sensitivity)) {
            settings.sensitivity = levels[it]
            BallService.reload(this)
        })

        col.addView(heading("4. Permissions"))
        overlayStatus = permissionButton {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        notifyStatus = permissionButton {
            if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        batteryStatus = permissionButton { askBattery() }
        col.addView(overlayStatus)
        col.addView(notifyStatus)
        col.addView(batteryStatus)

        col.addView(heading("5. Floating ball"))
        ballSwitch = SwitchCompat(this).apply {
            text = "Show the floating ball"
            textSize = 18f
            setOnCheckedChangeListener { _, on -> setBall(on) }
        }
        col.addView(ballSwitch)
        col.addView(note("Tap ball = default.  Long-press ball = choose.  Drag to move it."))

        return ScrollView(this).apply { addView(col) }
    }

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        textSize = 20f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(4))
    }

    private fun note(text: String) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setPadding(0, 0, 0, dp(8))
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setPadding(0, dp(8), 0, 0)
    }

    private fun spinner(names: List<String>, selected: Int, onPick: (Int) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, names)
        setSelection(selected, false)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = onPick(pos)
            override fun onNothingSelected(p: AdapterView<*>?) = Unit
        }
    }

    private fun permissionButton(onClick: () -> Unit) = Button(this).apply {
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setOnClickListener { onClick() }
    }

    private fun tile(target: Target, number: String?): View {
        val w = dp(96)
        val frame = FrameLayout(this).apply {
            layoutParams = ViewGroup.MarginLayoutParams(w, (w * 1.6f).toInt()).apply {
                setMargins(0, 0, dp(8), dp(8))
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.argb(40, 128, 128, 128))
                setStroke(dp(1), Color.GRAY)
            }
            setOnClickListener {
                pendingTarget = target
                pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            setOnLongClickListener { confirmRemove(target); true }
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        frame.addView(TextView(this).apply {
            text = number ?: "+"
            textSize = 16f
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
            setTextColor(Color.WHITE)
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        tiles[target] = image
        return frame
    }

    // ---------- actions ----------

    private fun importImage(uri: Uri, target: Target) {
        Thread {
            val ok = runCatching { images.importImage(uri, target) }.getOrDefault(false)
            runOnUiThread {
                if (!ok) Toast.makeText(this, "Could not read that photo", Toast.LENGTH_LONG).show()
                refresh()
                if (ok && target == Target.Default) BallService.defaultChanged(this)
            }
        }.start()
    }

    private fun confirmRemove(target: Target) {
        if (images.file(target) == null) return
        if (target == Target.Default && settings.ballEnabled) {
            Toast.makeText(this, "Turn off the floating ball first (step 5).", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setMessage("Remove this wallpaper?")
            .setPositiveButton("Remove") { _, _ ->
                images.remove(target)
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askBattery() {
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun setBall(on: Boolean) {
        if (on && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow \"Display over other apps\" first (step 4).", Toast.LENGTH_LONG).show()
            ballSwitch.isChecked = false
            return
        }
        if (on && !images.hasDefault()) {
            Toast.makeText(this, "Pick a default wallpaper first (step 1).", Toast.LENGTH_LONG).show()
            ballSwitch.isChecked = false
            return
        }
        if (on == settings.ballEnabled) return
        settings.ballEnabled = on
        if (on) BallService.start(this) else BallService.stop(this)
        if (ballSwitch.isChecked != on) ballSwitch.isChecked = on
    }

    private fun refresh() {
        val thumb = dp(96)
        for ((target, view) in tiles) view.setImageBitmap(images.thumbnail(target, thumb))

        val overlayOk = Settings.canDrawOverlays(this)
        val notifyOk = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val batteryOk = (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
        overlayStatus.text = status(overlayOk, "Display over other apps (needed for the ball)")
        notifyStatus.text = status(notifyOk, "Notifications (shows the \"Default\" button)")
        batteryStatus.text = status(batteryOk, "No battery restrictions (keeps auto-default working)")

        // Permission was taken away while the ball was on: switch it off.
        if (settings.ballEnabled && !overlayOk) {
            settings.ballEnabled = false
            BallService.stop(this)
        }
        ballSwitch.isChecked = settings.ballEnabled
        // The phone may have killed the service without restarting it: bring the ball back.
        if (settings.ballEnabled && overlayOk && images.hasDefault()) BallService.start(this)
    }

    private fun status(ok: Boolean, text: String) = (if (ok) "✓  " else "Tap to allow:  ") + text

    companion object {
        private const val KEY_PENDING = "pendingTarget"
        private const val NONE = -2
        private fun keyOf(t: Target) = when (t) { Target.Default -> -1; is Target.Choice -> t.slot }
        private fun targetOf(k: Int): Target? = when {
            k == NONE -> null
            k == -1 -> Target.Default
            else -> Target.Choice(k)
        }
    }
}
