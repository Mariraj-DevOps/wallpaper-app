package com.mywallpaper

/** Which wallpaper is (or should be) on the home screen. */
sealed interface Target {
    data object Default : Target
    data class Choice(val slot: Int) : Target
}

/** What the Android side must do. */
sealed interface Action {
    data class SetWallpaper(val target: Target) : Action
    data class ScheduleRevert(val delayMs: Long) : Action
    data object CancelRevert : Action
    /** No default image exists yet: tell the user to pick one. */
    data object NeedDefault : Action
}

/**
 * Decides what happens on each event. Every "go back" trigger (ball tap, screen off,
 * shake, timer, notification) calls [onRevert].
 *
 * [current] is updated when a change is *requested*, not when it finishes, so a revert
 * that arrives while a choice is still being applied is never skipped.
 */
class SwitchController(var timerMinutes: Int, var hasDefault: () -> Boolean) {
    /** null = unknown (fresh start, or the last set failed). */
    var current: Target? = null
        private set

    /** Called on every service (re)start: always return to the safe default. */
    fun onServiceStart(): List<Action> {
        current = null
        return onRevert()
    }

    fun onChoose(slot: Int): List<Action> {
        val target = Target.Choice(slot)
        current = target
        val actions = mutableListOf<Action>(Action.CancelRevert, Action.SetWallpaper(target))
        if (timerMinutes > 0) actions += Action.ScheduleRevert(timerMinutes * 60_000L)
        return actions
    }

    fun onRevert(): List<Action> {
        if (!hasDefault()) return listOf(Action.CancelRevert, Action.NeedDefault)
        if (current == Target.Default) return listOf(Action.CancelRevert)
        current = Target.Default
        return listOf(Action.CancelRevert, Action.SetWallpaper(Target.Default))
    }

    /** The default image file was replaced: the next revert must apply it even if Default is on. */
    fun onDefaultChanged() {
        if (current == Target.Default) current = null
    }

    /** The last SetWallpaper failed: forget what is on screen so the next revert retries. */
    fun onWallpaperSetFailed() {
        current = null
    }
}
