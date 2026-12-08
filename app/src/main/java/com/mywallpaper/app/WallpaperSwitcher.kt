package com.mywallpaper.app

import android.app.WallpaperManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.mywallpaper.Target
import java.util.concurrent.Executors

/**
 * Sets the HOME screen wallpaper only (FLAG_SYSTEM; the lock screen is never touched).
 * Requests run one at a time on a single background thread, in order, so the last
 * request always wins.
 */
class WallpaperSwitcher(ctx: Context, private val images: ImageStore) {
    private val app = ctx.applicationContext
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager

    fun set(target: Target, onDone: (success: Boolean) -> Unit) {
        // Keep the CPU awake from now until the set finishes: this often runs right after
        // the screen turns off, and the phone must not sleep before the task even starts.
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyWallpaper:set")
        lock.acquire(10_000)
        executor.execute {
            val ok = try {
                val file = images.file(target) ?: throw IllegalStateException("no image for $target")
                file.inputStream().use {
                    WallpaperManager.getInstance(app).setStream(it, null, true, WallpaperManager.FLAG_SYSTEM)
                }
                true
            } catch (e: Exception) {
                Log.w("MyWallpaper", "Could not set $target", e)
                false
            } finally {
                if (lock.isHeld) lock.release()
            }
            main.post { onDone(ok) }
        }
    }

    fun shutdown() = executor.shutdown()
}
