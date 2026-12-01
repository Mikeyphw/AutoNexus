package io.github.mikeyphw.autonexus.autoinput

import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets

/** The reviewed original APK, not a promise about a similarly named installed build. */
internal object AiIdentity {
    val target = PinnedTargets.Target("com.joaomgcd.autoinput", "3.0.12", 104,
        "f98e7d194889fdf561efc63db3db22996d0411ec198e1406315602378454c226",
        "4f33f46c2a8b4ff7b4e7c54a93b0ae63fdfcc09f5b1654b185e2f6d2e4295b05", 5823894L)
    private const val activity = "com.joaomgcd.autoinput.activity.ActivityConfig"
    val editors = setOf("Actionv2", "GestureEvent", "Gestures", "InputActionEvent", "IssueCommand",
        "KeyEvent", "Keyguard", "KeyguardAction", "Modes", "PerformAction", "PerformGlobalAction",
        "ScreenCapture", "Settings", "TurnOffScreen", "UIQuery", "UIUpdateEvent", "UIState", "UnlockScreen")
        .map { activity + it }.toSet()
}
