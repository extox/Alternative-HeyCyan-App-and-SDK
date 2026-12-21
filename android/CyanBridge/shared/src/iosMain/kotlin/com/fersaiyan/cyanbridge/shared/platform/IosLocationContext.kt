package com.fersaiyan.cyanbridge.shared.platform

import com.fersaiyan.cyanbridge.shared.location.AiLocationContext
import com.fersaiyan.cyanbridge.shared.location.LocationContextSource
import com.fersaiyan.cyanbridge.shared.location.LocationFix
import com.fersaiyan.cyanbridge.shared.prefs.AssistantPrefs

/** iOS CoreLocation source for [AiLocationContext]: reuses the weather [IosLocation] manager. */
internal object IosLocationContext : LocationContextSource {
    fun install() {
        AiLocationContext.source = this
        AiLocationContext.enabled = { AssistantPrefs.AiLocation.attachToQuestions.get() }
    }

    override suspend fun refresh(): LocationFix? = IosLocation.snapshotForAi()

    override fun cached(): LocationFix? = IosLocation.cachedFix()
}
