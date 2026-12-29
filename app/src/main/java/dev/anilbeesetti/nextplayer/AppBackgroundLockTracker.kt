package dev.anilbeesetti.nextplayer

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks process-level foreground/background transitions across all app activities
 * (`MainActivity`, `PlayerActivity`, etc.) so app lock only re-engages when the entire
 * app leaves the foreground — not when navigating between `MainActivity` and `PlayerActivity`
 * or rotating the screen.
 */
object AppBackgroundLockTracker : Application.ActivityLifecycleCallbacks {

    private var startedActivityCount = 0
    private var isChangingConfigurations = false

    private val backgroundEpochInternal = MutableStateFlow(0L)

    /** Increments each time the entire app moves to background. */
    val backgroundEpoch: StateFlow<Long> = backgroundEpochInternal.asStateFlow()

    fun register(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        if (!isChangingConfigurations) {
            startedActivityCount++
        }
        isChangingConfigurations = false
    }

    override fun onActivityStopped(activity: Activity) {
        isChangingConfigurations = activity.isChangingConfigurations
        if (!isChangingConfigurations) {
            startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
            if (startedActivityCount == 0) {
                backgroundEpochInternal.value += 1L
            }
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
