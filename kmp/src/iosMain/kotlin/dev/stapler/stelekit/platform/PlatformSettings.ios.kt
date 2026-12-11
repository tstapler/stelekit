package dev.stapler.stelekit.platform

import platform.Foundation.NSUserDefaults

actual class PlatformSettings actual constructor() : Settings {
    private val defaults = NSUserDefaults.standardUserDefaults

    actual override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        defaults.stringForKey(key)?.toBoolean() ?: defaultValue

    actual override fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())

    actual override fun getString(key: String, defaultValue: String): String =
        defaults.stringForKey(key) ?: defaultValue

    actual override fun putString(key: String, value: String) {
        defaults.setObject(value, forKey = key)
    }

    actual override fun containsKey(key: String): Boolean = defaults.objectForKey(key) != null
}
