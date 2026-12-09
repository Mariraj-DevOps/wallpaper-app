package com.mywallpaper

import org.junit.Assert.assertEquals
import org.junit.Test

class SwitchControllerTest {
    private fun controller(timer: Int = 10, hasDefault: Boolean = true) =
        SwitchController(timerMinutes = timer, hasDefault = { hasDefault })

    @Test fun serviceStartAlwaysRevertsToDefault() {
        assertEquals(
            listOf(Action.CancelRevert, Action.SetWallpaper(Target.Default)),
            controller().onServiceStart()
        )
    }

    @Test fun chooseSetsChoiceAndSchedulesRevert() {
        assertEquals(
            listOf(Action.CancelRevert, Action.SetWallpaper(Target.Choice(2)), Action.ScheduleRevert(600_000)),
            controller(timer = 10).onChoose(2, 0)
        )
    }

    @Test fun chooseWithTimerOffSchedulesNothing() {
        assertEquals(
            listOf(Action.CancelRevert, Action.SetWallpaper(Target.Choice(1))),
            controller(timer = 0).onChoose(1, 0)
        )
    }

    @Test fun revertWhileChoiceSetsDefault() {
        val c = controller()
        c.onChoose(1, 0)
        assertEquals(listOf(Action.CancelRevert, Action.SetWallpaper(Target.Default)), c.onRevert())
    }

    @Test fun repeatedRevertIsSkipped() {
        val c = controller()
        c.onRevert()
        assertEquals(listOf(Action.CancelRevert), c.onRevert())
    }

    @Test fun revertWithoutDefaultIsNoop() {
        assertEquals(listOf(Action.CancelRevert, Action.NeedDefault), controller(hasDefault = false).onRevert())
    }

    @Test fun serviceStartWithoutDefaultAsksForDefault() {
        assertEquals(listOf(Action.CancelRevert, Action.NeedDefault), controller(hasDefault = false).onServiceStart())
    }

    // Screen-off right after a choice, before the choice finished setting: must still revert.
    @Test fun chooseThenImmediateRevertStillReverts() {
        val c = controller()
        c.onServiceStart()
        c.onChoose(3, 0)
        assertEquals(listOf(Action.CancelRevert, Action.SetWallpaper(Target.Default)), c.onRevert())
    }

    // If setting the default failed, the next revert must try again instead of skipping.
    @Test fun failedSetIsRetried() {
        val c = controller()
        c.onRevert()
        c.onWallpaperSetFailed()
        assertEquals(listOf(Action.CancelRevert, Action.SetWallpaper(Target.Default)), c.onRevert())
    }

    // The owner replaced the default photo while it was on screen: the next revert must apply it.
    @Test fun defaultChangedForcesNextRevert() {
        val c = controller()
        c.onRevert()
        c.onDefaultChanged()
        assertEquals(listOf(Action.CancelRevert, Action.SetWallpaper(Target.Default)), c.onRevert())
    }

    // --- Owner's rule: locking only restores the default once the chosen time is over. ---

    @Test fun lockBeforeTimeEndsKeepsChoice() {
        val c = controller(timer = 10)
        c.onChoose(1, 0)
        assertEquals(emptyList<Action>(), c.onLockCheck(nowMs = 60_000, locked = true))
    }

    @Test fun lockAfterTimeEndsReverts() {
        val c = controller(timer = 10)
        c.onChoose(1, 0)
        assertEquals(
            listOf(Action.CancelRevert, Action.SetWallpaper(Target.Default)),
            c.onLockCheck(nowMs = 600_000, locked = true)
        )
    }

    @Test fun timeEndsWhileUnlockedWaitsForLock() {
        val c = controller(timer = 10)
        c.onChoose(1, 0)
        assertEquals(emptyList<Action>(), c.onLockCheck(nowMs = 600_000, locked = false))
        assertEquals(
            listOf(Action.CancelRevert, Action.SetWallpaper(Target.Default)),
            c.onLockCheck(nowMs = 700_000, locked = true)
        )
    }

    @Test fun timerNeverKeepsChoiceOnLock() {
        val c = controller(timer = 0)
        c.onChoose(1, 0)
        assertEquals(emptyList<Action>(), c.onLockCheck(nowMs = 36_000_000, locked = true))
    }

    @Test fun choosingAgainRestartsTheTime() {
        val c = controller(timer = 10)
        c.onChoose(1, 0)
        c.onChoose(2, 500_000)
        assertEquals(emptyList<Action>(), c.onLockCheck(nowMs = 600_000, locked = true))
    }

    @Test fun lockCheckAfterManualRevertDoesNothing() {
        val c = controller(timer = 10)
        c.onChoose(1, 0)
        c.onRevert()
        assertEquals(emptyList<Action>(), c.onLockCheck(nowMs = 900_000, locked = true))
    }
}
