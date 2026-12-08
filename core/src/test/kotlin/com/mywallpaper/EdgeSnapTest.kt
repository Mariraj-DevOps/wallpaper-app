package com.mywallpaper

import org.junit.Assert.assertEquals
import org.junit.Test

class EdgeSnapTest {
    @Test fun leftHalfSnapsLeft() = assertEquals(0, EdgeSnap.snapX(100, 50, 1080))
    @Test fun rightHalfSnapsRight() = assertEquals(1030, EdgeSnap.snapX(900, 50, 1080))
    @Test fun centreTieGoesRight() = assertEquals(1030, EdgeSnap.snapX(515, 50, 1080))
}
