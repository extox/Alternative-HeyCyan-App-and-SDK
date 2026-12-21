package com.fersaiyan.cyanbridge.shared.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fersaiyan.cyanbridge.shared.glasses.GlassesAssistantMode
import com.fersaiyan.cyanbridge.shared.prefs.AppPrefs
import com.fersaiyan.cyanbridge.shared.prefs.get
import com.fersaiyan.cyanbridge.shared.ui.live.LiveVoiceTip
import com.fersaiyan.cyanbridge.shared.ui.live.LiveVoiceTipDialog
import com.fersaiyan.cyanbridge.shared.ui.onboarding.isOnboardingCompleted

/**
 * Android 2.6.0 LiveVoiceTipController on iOS: the app's one-time dialogs after setup, with the custom AI provider.
 * On-device models are not bundled in this iOS build, so the no-local-model download dialog is skipped.
 * The tip on starting Gemini Live by voice ([LiveVoiceTip]) still shows once.
 *
 * Older iOS builds recorded setup as `welcome_done`, so setup counts through [isOnboardingCompleted].
 */
internal object IosLiveVoiceTip {
    private const val TAG = "LiveVoiceTip"

    private var visible by mutableStateOf(false)

    /** One of its dialogs is up (another dialog waits for it). */
    val isShowing: Boolean get() = visible

    /** The app came to the front with setup done (Android: the glasses screen became visible). */
    fun maybeShow() {
        if (visible) return
        val store = AppPrefs.Main.store()
        if (!isOnboardingCompleted(store, AppPrefs.IosOnboarding.store())) return
        // iOS has no phone-assistant hand-off (it needs Tasker): questions always use the custom AI provider.
        val mode = GlassesAssistantMode.CUSTOM_AI_PROVIDER
        visible = !IosDirectGemini.isActive && !store[AppPrefs.Main.liveVoiceTipShown] && mode == GlassesAssistantMode.CUSTOM_AI_PROVIDER
        if (visible) PlatformLogger.i(TAG, "Showing the Gemini Live voice tip")
    }

    /** Shown over the app; never over another dialog ([otherDialogShown]). */
    @Composable
    fun Dialog(otherDialogShown: Boolean, startGeminiLive: () -> Unit) {
        if (otherDialogShown) return
        if (!visible) return
        LiveVoiceTipDialog(
            onDismiss = {
                visible = false
                LiveVoiceTip.markShown(AppPrefs.Main.store())
            },
            downloadNote = false,
        )
    }
}

/**
 * Android 2.6.0 LocalFirstMigration, once: before 2.6.0 a saved Pro choice without an active plan meant free answers
 * from the relay; now questions answer on the phone and Gemini Live starts only when asked for. Such a choice becomes
 * Local Models; Pro users keep Pro. iOS has no preparation markers (IosLocalModelReadiness), so that step is not needed.
 */
internal object IosLocalFirstMigration {
    private const val TAG = "LocalFirstMigration"

    fun runOnce() {
        if (AppPrefs.Main.localFirstMigrationDone.get()) return
        runCatching {
            val stored = AppPrefs.SharedSettings.providerType.get().trim().uppercase()
            val savedPro = stored == com.fersaiyan.cyanbridge.shared.settings.AgentProviderType.PRO_SUBSCRIPTION.name || stored == "API_MODELS"
            if (savedPro && !IosProAccountPlatform.isSignedInAndActive) {
                AppPrefs.SharedSettings.providerType.set(com.fersaiyan.cyanbridge.shared.settings.AgentProviderType.LOCAL_AGENT.name)
                PlatformLogger.i(TAG, "Saved provider $stored without an active Pro plan -> LOCAL_AGENT")
            }
        }.onFailure { PlatformLogger.w(TAG, "Provider migration failed: ${it.message}") }
        AppPrefs.Main.localFirstMigrationDone.set(true)
    }
}
