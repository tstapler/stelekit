package dev.stapler.stelekit.platform

// Stub: the iOS app bundles no demo-graph resources yet.
actual fun platformResourceLoader(): ResourceLoader = object : ResourceLoader {
    override fun readResource(path: String): String? = null
    override fun listResourceDirectory(path: String): List<String> = emptyList()
}
