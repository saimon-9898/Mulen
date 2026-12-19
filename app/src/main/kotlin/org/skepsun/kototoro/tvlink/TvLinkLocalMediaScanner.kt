package org.skepsun.kototoro.tvlink

import android.content.Context
import android.webkit.MimeTypeMap
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Scans Yokai's app-managed download directories (manga, novels, videos, archives)
 * and maps each file to a stable SHA-256 short ID so remote HTTP streaming never
 * accepts raw filesystem paths.
 */
@Singleton
class TvLinkLocalMediaScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val supportedExtensions = setOf(
        // Video
        "mp4", "mkv", "webm", "mov", "avi", "m4v", "ts",
        // Manga / Comics / Books
        "cbz", "cbr", "zip", "epub", "pdf", "txt",
        // Audio
        "mp3", "m4a", "flac", "ogg",
        // Images (standalone pages/covers)
        "jpg", "jpeg", "png", "webp", "avif",
    )

    @Volatile
    private var fileIndex: Map<String, File> = emptyMap()

    fun scanManifest(): List<LocalFileManifestEntry> {
        val roots = collectCandidateRoots()
        val seenPaths = HashSet<String>()
        val newIndex = LinkedHashMap<String, File>()
        val entries = ArrayList<LocalFileManifestEntry>()

        for (root in roots) {
            if (!root.exists() || !root.isDirectory) continue
            root.walkTopDown()
                .maxDepth(4)
                .filter { it.isFile && it.length() > 0L }
                .forEach { file ->
                    val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                    if (!seenPaths.add(canonical)) return@forEach
                    val ext = file.extension.lowercase()
                    if (ext !in supportedExtensions) return@forEach
                    val id = shortSha256(canonical)
                    newIndex[id] = file
                    val relativeGroup = runCatching {
                        file.parentFile?.relativeTo(root)?.path?.takeIf { it.isNotBlank() && it != "." }
                            ?: root.name
                    }.getOrDefault(root.name)
                    entries += LocalFileManifestEntry(
                        id = id,
                        title = file.nameWithoutExtension.replace('_', ' ').trim().ifBlank { file.name },
                        fileName = file.name,
                        relativeGroup = relativeGroup,
                        mimeType = guessMimeType(ext),
                        sizeBytes = file.length(),
                        lastModified = file.lastModified(),
                        mediaKind = classifyKind(ext),
                    )
                }
        }
        fileIndex = newIndex
        return entries.sortedByDescending { it.lastModified }
    }

    fun resolveFile(id: String): File? {
        fileIndex[id]?.let { if (it.isFile) return it }
        scanManifest()
        return fileIndex[id]?.takeIf { it.isFile }
    }

    private fun collectCandidateRoots(): List<File> {
        val candidates = ArrayList<File>()
        context.getExternalFilesDirs(null).filterNotNull().forEach { dir ->
            candidates += dir
        }
        listOf("manga", "novel", "video", "downloads").forEach { name ->
            candidates += File(context.filesDir, name)
        }
        return candidates
    }

    private fun shortSha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun classifyKind(ext: String): String = when (ext) {
        "mp4", "mkv", "webm", "mov", "avi", "m4v", "ts" -> "video"
        "mp3", "m4a", "flac", "ogg" -> "audio"
        "cbz", "cbr", "zip" -> "comic"
        "epub", "pdf", "txt" -> "book"
        else -> "image"
    }

    private fun guessMimeType(ext: String): String = when (ext) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "ts" -> "video/mp2t"
        "cbz" -> "application/vnd.comicbook+zip"
        "cbr" -> "application/vnd.comicbook-rar"
        "epub" -> "application/epub+zip"
        "pdf" -> "application/pdf"
        "avif" -> "image/avif"
        "webp" -> "image/webp"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
