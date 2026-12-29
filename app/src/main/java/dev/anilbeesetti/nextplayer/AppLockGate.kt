package dev.anilbeesetti.nextplayer

import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.AppleButtonStyle
import dev.anilbeesetti.nextplayer.core.ui.components.AppleCard
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePrimaryButton
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleTheme

/**
 * Guards the entire app behind biometric / fingerprint authentication when [appLockEnabled] is on.
 *
 * - Preserves unlocked state across screen rotations and in-app navigation (`MainActivity` <-> `PlayerActivity`).
 * - Re-locks automatically only when the whole app moves to background ([AppBackgroundLockTracker]).
 * - Applies [WindowManager.LayoutParams.FLAG_SECURE] so recent-apps previews hide thumbnails.
 */
@Composable
internal fun AppLockGate(
    activity: FragmentActivity,
    appLockEnabled: Boolean,
    isLoadingPreferences: Boolean,
    disguiseLockScreen: Boolean = false,
    content: @Composable () -> Unit,
) {
    val backgroundEpoch by AppBackgroundLockTracker.backgroundEpoch.collectAsStateWithLifecycle()
    var hasInitialized by rememberSaveable { mutableStateOf(false) }
    var isUnlocked by rememberSaveable { mutableStateOf(false) }
    var lastObservedEpoch by rememberSaveable { mutableLongStateOf(backgroundEpoch) }
    var lastEnabledState by rememberSaveable { mutableStateOf(false) }
    var isPromptActive by remember { mutableStateOf(false) }

    LaunchedEffect(
        appLockEnabled,
        isLoadingPreferences,
    ) {
        if (isLoadingPreferences) return@LaunchedEffect
        if (!hasInitialized) {
            hasInitialized = true
            lastEnabledState = appLockEnabled
            isUnlocked = !appLockEnabled
        } else if (!lastEnabledState && appLockEnabled) {
            // User just enabled app lock in Settings; keep current session unlocked until backgrounded.
            lastEnabledState = true
            isUnlocked = true
        } else if (!appLockEnabled) {
            lastEnabledState = false
            isUnlocked = true
        }
    }

    // Re-lock only when the entire app was backgrounded (not when switching to PlayerActivity or rotating).
    LaunchedEffect(
        backgroundEpoch,
        appLockEnabled,
    ) {
        if (backgroundEpoch != lastObservedEpoch) {
            lastObservedEpoch = backgroundEpoch
            if (appLockEnabled) {
                isUnlocked = false
            }
        }
    }

    // Protect recent-apps thumbnail preview when app lock is enabled.
    DisposableEffect(
        activity,
        appLockEnabled,
    ) {
        if (appLockEnabled) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {}
    }

    if (isLoadingPreferences) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppleTheme.colors.bg),
        )
        return
    }

    if (appLockEnabled && !isUnlocked) {
        val promptTitle = stringResource(R.string.app_lock_prompt_title)
        val promptSubtitle = stringResource(R.string.app_lock_prompt_subtitle)
        val cancelText = stringResource(R.string.cancel)

        fun triggerPrompt() {
            if (isPromptActive) return
            isPromptActive = true
            launchBiometricPrompt(
                activity = activity,
                title = promptTitle,
                subtitle = promptSubtitle,
                cancelText = cancelText,
                onUnlocked = {
                    isPromptActive = false
                    isUnlocked = true
                },
                onDismissed = {
                    isPromptActive = false
                },
            )
        }

        LaunchedEffect(
            isUnlocked,
            backgroundEpoch,
            disguiseLockScreen,
        ) {
            // In disguised mode, wait for the user to tap "=" instead of immediately showing a prompt.
            if (!isUnlocked && !disguiseLockScreen) {
                triggerPrompt()
            }
        }

        if (disguiseLockScreen) {
            DisguisedCalculatorLockScreen(onUnlockClick = ::triggerPrompt)
        } else {
            AppLockScreen(onUnlockClick = ::triggerPrompt)
        }
    } else {
        content()
    }
}

@Composable
private fun DisguisedCalculatorLockScreen(onUnlockClick: () -> Unit) {
    val appleColors = AppleTheme.colors
    var display by remember { mutableStateOf("0") }
    val rows = listOf(
        listOf(
            "C",
            "±",
            "%",
            "÷",
        ),
        listOf(
            "7",
            "8",
            "9",
            "×",
        ),
        listOf(
            "4",
            "5",
            "6",
            "−",
        ),
        listOf(
            "1",
            "2",
            "3",
            "+",
        ),
        listOf(
            "0",
            ".",
            "=",
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appleColors.bg)
            .padding(
                horizontal = 24.dp,
                vertical = 32.dp,
            ),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text = display,
            style = MaterialTheme.typography.displayLarge,
            color = appleColors.label,
            maxLines = 1,
            modifier = Modifier.padding(
                horizontal = 8.dp,
                vertical = 16.dp,
            ),
        )
        Column(
            modifier = Modifier.fillMaxWidth().widthIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { key ->
                        val isEquals = key == "="
                        val isOp = key in setOf(
                            "÷",
                            "×",
                            "−",
                            "+",
                            "=",
                        )
                        val isUtil = key in setOf(
                            "C",
                            "±",
                            "%",
                        )
                        val bg = when {
                            isEquals -> appleColors.blue
                            isOp -> appleColors.orangeTint
                            isUtil -> appleColors.surfaceMuted
                            else -> appleColors.surface
                        }
                        val fg = when {
                            isEquals -> androidx.compose.ui.graphics.Color.White
                            isOp -> appleColors.orange
                            else -> appleColors.label
                        }
                        Box(
                            modifier = Modifier
                                .weight(if (key == "0") 2f else 1f)
                                .height(64.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(bg)
                                .clickable {
                                    when {
                                        isEquals -> onUnlockClick()

                                        key == "C" -> display = "0"

                                        key in "0".."9" -> {
                                            display =
                                                if (display ==
                                                    "0"
                                                ) {
                                                    key
                                                } else {
                                                    (display + key).take(12)
                                                }
                                        }

                                        key == "." && !display.contains(".") -> display += "."
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = key,
                                style = MaterialTheme.typography.titleLarge,
                                color = fg,
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.privacy_disguise_unlock_hint),
            style = MaterialTheme.typography.labelSmall,
            color = appleColors.tertiaryLabel,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AppLockScreen(onUnlockClick: () -> Unit) {
    val appleColors = AppleTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appleColors.bg)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        AppleCard(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 360.dp),
            contentPadding = PaddingValues(
                horizontal = 24.dp,
                vertical = 28.dp,
            ),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(appleColors.blueTint),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = NextIcons.Fingerprint,
                        contentDescription = null,
                        tint = appleColors.blue,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.app_lock_prompt_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = appleColors.label,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.app_lock_prompt_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = appleColors.secondaryLabel,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(6.dp))
                ApplePrimaryButton(
                    text = stringResource(R.string.app_lock_unlock_button),
                    onClick = onUnlockClick,
                    style = AppleButtonStyle.Blue,
                    leadingIcon = NextIcons.Fingerprint,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun launchBiometricPrompt(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    cancelText: String,
    onUnlocked: () -> Unit,
    onDismissed: () -> Unit,
) {
    val manager = BiometricManager.from(activity)
    val allowedAuthenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        BIOMETRIC_STRONG or BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    } else {
        BIOMETRIC_STRONG or BIOMETRIC_WEAK
    }

    if (manager.canAuthenticate(allowedAuthenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
        // Device no longer has biometrics/lock enrolled — avoid locking the user out.
        onUnlocked()
        return
    }

    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onUnlocked()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                    errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_CANCELED
                ) {
                    Toast.makeText(
                        activity,
                        errString,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                onDismissed()
            }
        },
    )

    val builder = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        builder.setAllowedAuthenticators(allowedAuthenticators)
    } else {
        builder.setNegativeButtonText(cancelText)
    }

    prompt.authenticate(builder.build())
}
