package dev.stapler.stelekit.platform

/**
 * Boolean, default on: links lose their tracking parameters when they are pasted, shared in or exported.
 * The Share dialog starts from it and can differ for one share.
 */
const val STRIP_LINK_TRACKING_KEY = "strip_link_tracking"

fun Settings.stripsLinkTracking(): Boolean = getBoolean(STRIP_LINK_TRACKING_KEY, true)
