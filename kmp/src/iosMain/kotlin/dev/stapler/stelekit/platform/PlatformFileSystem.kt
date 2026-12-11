package dev.stapler.stelekit.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.create
import platform.Foundation.timeIntervalSince1970
import platform.posix.memcpy
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeDirectory
import platform.Foundation.NSFileTypeRegular
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL

@OptIn(ExperimentalForeignApi::class)
actual class PlatformFileSystem actual constructor() : FileSystem {
    override val supportsTempRenameWrites: Boolean get() = false
    private val maxPathLength = 4096
    private val maxFileSize = 100 * 1024 * 1024
    private val dangerousPatterns = listOf("..", "../", "..\\", "\u0000")
    private val homeDir: String by lazy {
        val fileManager = NSFileManager.defaultManager
        val urls = fileManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask)
        val documentsUrl = urls.firstOrNull() as? NSURL
        documentsUrl?.path ?: "/Documents"
    }

    actual override fun getDefaultGraphPath(): String = "$homeDir/stelekit"

    actual override fun expandTilde(path: String): String {
        return if (path.startsWith("~")) {
            path.replaceFirst("~", homeDir)
        } else {
            path
        }
    }

    actual override fun readFile(path: String): String? {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            val fileManager = NSFileManager.defaultManager
            val exists = fileManager.fileExistsAtPath(validatedPath)
            if (!exists) return null
            val content = fileManager.contentsAtPath(validatedPath)
            // Lenient like the JVM: a null here reads as "no file", and the writer would overwrite it.
            content?.toByteArray()?.decodeToString()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    actual override fun writeFile(path: String, content: String): Boolean {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            if (content.length > maxFileSize) return false
            val fileManager = NSFileManager.defaultManager
            fileManager.createFileAtPath(validatedPath, content.encodeToByteArray().toNSData(), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    actual override fun listFiles(path: String): List<String> {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            val fileManager = NSFileManager.defaultManager
            val contents = fileManager.contentsOfDirectoryAtPath(validatedPath, null)
            contents.orEmpty().mapNotNull { it as? String }.filter {
                fileTypeAtPath("$validatedPath/$it") == NSFileTypeRegular
            }.sorted()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    actual override fun listDirectories(path: String): List<String> {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            val fileManager = NSFileManager.defaultManager
            val contents = fileManager.contentsOfDirectoryAtPath(validatedPath, null)
            contents.orEmpty().mapNotNull { it as? String }.filter {
                fileTypeAtPath("$validatedPath/$it") == NSFileTypeDirectory
            }.sorted()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    actual override fun fileExists(path: String): Boolean {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            val fileManager = NSFileManager.defaultManager
            fileManager.fileExistsAtPath(validatedPath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    actual override fun directoryExists(path: String): Boolean {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            fileTypeAtPath(validatedPath) == NSFileTypeDirectory
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    actual override fun createDirectory(path: String): Boolean {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            val fileManager = NSFileManager.defaultManager
            fileManager.createDirectoryAtPath(validatedPath, true, null, null)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    actual override fun deleteFile(path: String): Boolean {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            val fileManager = NSFileManager.defaultManager
            fileManager.removeItemAtPath(validatedPath, null)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    actual override fun pickDirectory(): String? {
        return null
    }

    actual override suspend fun pickDirectoryAsync(): String? = pickDirectory()

    // iOS SSH key picker: users must place their SSH key in the Files app first.
    // See requirements doc for the iOS SSH key access prerequisite.
    override suspend fun pickFileAsync(): String? = null

    actual override fun getLastModifiedTime(path: String): Long? {
        return try {
            val expandedPath = expandTilde(path)
            val validatedPath = validatePath(expandedPath)
            val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(validatedPath, null) ?: return null
            val modDate = attrs[NSFileModificationDate] as? NSDate ?: return null
            (modDate.timeIntervalSince1970 * 1000).toLong()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun NSData.toByteArray(): ByteArray {
        val out = ByteArray(length.toInt())
        if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
        return out
    }

    private fun ByteArray.toNSData(): NSData =
        if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

    private fun fileTypeAtPath(path: String): String? {
        val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return null
        return attrs[NSFileType] as? String
    }

    private fun validatePath(path: String): String {
        require(path.length <= maxPathLength) { "Path exceeds maximum length" }
        require(!path.contains('\u0000')) { "Path contains null bytes" }
        dangerousPatterns.forEach { pattern ->
            require(!path.contains(pattern)) { "Path contains dangerous pattern: $pattern" }
        }
        val normalized = path.replace(Regex("[/\\\\]+"), "/")
        val expandedPath = expandTilde(normalized)
        require(expandedPath.startsWith(homeDir)) { "Path must be within user's home directory" }
        return expandedPath
    }
}
