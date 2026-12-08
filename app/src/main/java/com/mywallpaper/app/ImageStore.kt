package com.mywallpaper.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.mywallpaper.Target
import java.io.File

/**
 * Keeps private, screen-sized copies of the default and choice images:
 * filesDir/default.jpg and filesDir/slot_0.jpg .. slot_5.jpg.
 */
class ImageStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val dir = app.filesDir

    private fun path(target: Target): File = when (target) {
        Target.Default -> File(dir, "default.jpg")
        is Target.Choice -> File(dir, "slot_${target.slot}.jpg")
    }

    fun file(target: Target): File? = path(target).takeIf { it.exists() && it.length() > 0 }

    fun hasDefault(): Boolean = file(Target.Default) != null

    fun filledSlots(): List<Int> =
        (0 until SettingsStore.MAX_CHOICES).filter { file(Target.Choice(it)) != null }

    fun remove(target: Target) {
        path(target).delete()
    }

    /**
     * Copies [uri] into private storage, scaled down so neither side is more than about
     * twice the screen size. Large photos (50 MP+) are decoded with inSampleSize so they
     * never load full-size into memory. Returns false if the image could not be read.
     */
    fun importImage(uri: Uri, target: Target): Boolean {
        val metrics = app.resources.displayMetrics
        val maxSide = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1080)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: return false
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return false

        val tmp = File(dir, "import.tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        return tmp.renameTo(path(target))
    }

    /** A small square-ish preview for the menu and the settings screen. */
    fun thumbnail(target: Target, sizePx: Int): Bitmap? {
        val f = file(target) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
