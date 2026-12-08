package com.mywallpaper.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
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
        // A bounds-only decode always returns null by design; success is shown by outWidth/outHeight.
        val stream = app.contentResolver.openInputStream(uri) ?: return false
        stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return false
        // Camera photos are often stored sideways with an EXIF "rotate" tag that BitmapFactory ignores.
        val bitmap = rotateUpright(decoded, uri)

        val tmp = File(dir, "import.tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
        return tmp.renameTo(path(target))
    }

    private fun rotateUpright(bitmap: Bitmap, uri: Uri): Bitmap {
        val orientation = runCatching {
            app.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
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
