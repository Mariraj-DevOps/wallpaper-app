package com.mywallpaper

/** Snaps the floating ball to the nearest left or right screen edge. */
object EdgeSnap {
    fun snapX(x: Int, ballWidth: Int, screenWidth: Int): Int {
        val centre = x + ballWidth / 2.0
        return if (centre >= screenWidth / 2.0) screenWidth - ballWidth else 0
    }
}
