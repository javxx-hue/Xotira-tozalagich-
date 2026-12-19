package uz.javoxx.tozalagich

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/** Fayl turlari (bitta fayl bir nechta turga tushishi mumkin, masalan video ham, yuklanma ham). */
enum class Kind(val title: String) {
    VIDEO("Videolar"),
    DOWNLOAD("Yuklanmalar (Download)"),
    DOCUMENT("Hujjatlar va arxivlar"),
    APK("APK o'rnatish fayllari"),
    AUDIO("Audio va ovozli xabarlar"),
    IMAGE("Rasmlar"),
    SCREENSHOT("Skrinshotlar"),
    MESSENGER("Telegram va WhatsApp"),
    LARGE("Katta fayllar (100 MB dan katta)"),
    THUMBS_CACHE("Eskiz va kesh papkalari"),
    OTHER("Boshqa fayllar"),
}

data class FileEntry(
    val path: String,
    val name: String,
    val size: Long,
    val modified: Long,
    val kinds: Set<Kind>,
)

data class ScanResult(
    val files: List<FileEntry>,
    val emptyDirs: List<String>,
    val restrictedDirs: List<String>,
    val unreadableDirs: Int,
    val scannedBytes: Long,
    val totalSpace: Long,
    val freeSpace: Long,
    val durationMs: Long,
)

object Scanner {

    private const val LARGE_BYTES = 100L * 1024 * 1024

    private val VIDEO = setOf("mp4", "mkv", "3gp", "webm", "avi", "mov", "m4v", "ts", "flv", "wmv")
    private val IMAGE = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "dng")
    private val AUDIO = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr", "oga")
    private val DOCUMENT = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "csv",
        "zip", "rar", "7z", "tar", "gz", "djvu", "epub",
    )
    private val APK = setOf("apk", "xapk", "apks", "apkm")

    /** Telefondagi barcha ulangan xotiralar: ichki xotira, SD karta, USB. */
    fun storageRoots(context: Context): List<File> {
        val sm = context.getSystemService(StorageManager::class.java)
        val dirs = sm.storageVolumes.mapNotNull { it.directory }.filter { it.canRead() }
        return dirs.ifEmpty { listOf(Environment.getExternalStorageDirectory()) }
    }

    suspend fun scan(
        context: Context,
        onProgress: (filesFound: Int, currentDir: String) -> Unit,
    ): ScanResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val roots = storageRoots(context)
        val rootPaths = roots.map { it.absolutePath }.toSet()

        val files = ArrayList<FileEntry>(20_000)
        val emptyDirs = ArrayList<String>()
        val restricted = ArrayList<String>()
        var unreadable = 0
        var scannedBytes = 0L

        val stack = ArrayDeque<Pair<File, String>>() // (papka, ildiz yo'li)
        roots.forEach { stack.addLast(it to it.absolutePath) }

        while (stack.isNotEmpty()) {
            ensureActive()
            val (dir, root) = stack.removeLast()
            val rel = dir.absolutePath.removePrefix(root).trimStart('/').lowercase()

            // Android 11+ boshqa ilovalarning shaxsiy papkalarini hech bir ilovaga ko'rsatmaydi.
            if (rel == "android/data" || rel == "android/obb") {
                restricted.add(dir.absolutePath)
                continue
            }

            val children = dir.listFiles()
            if (children == null) {
                unreadable++
                continue
            }
            if (children.isEmpty()) {
                if (dir.absolutePath !in rootPaths) emptyDirs.add(dir.absolutePath)
                continue
            }

            for (child in children) {
                if (child.isDirectory) {
                    // Simvolik havolalar orqali cheksiz aylanishning oldini olamiz
                    if (!Files.isSymbolicLink(child.toPath())) stack.addLast(child to root)
                } else {
                    val size = child.length()
                    scannedBytes += size
                    files.add(
                        FileEntry(
                            path = child.absolutePath,
                            name = child.name,
                            size = size,
                            modified = child.lastModified(),
                            kinds = classify(child.name, child.absolutePath.lowercase(), size),
                        )
                    )
                    if (files.size % 250 == 0) onProgress(files.size, dir.absolutePath)
                }
            }
        }
        onProgress(files.size, "")

        val stat = StatFs(roots.first().absolutePath)
        ScanResult(
            files = files,
            emptyDirs = emptyDirs,
            restrictedDirs = restricted,
            unreadableDirs = unreadable,
            scannedBytes = scannedBytes,
            totalSpace = stat.totalBytes,
            freeSpace = stat.availableBytes,
            durationMs = System.currentTimeMillis() - started,
        )
    }

    fun classify(name: String, lowerPath: String, size: Long): Set<Kind> {
        val ext = name.substringAfterLast('.', "").lowercase()
        val kinds = HashSet<Kind>(3)
        when (ext) {
            in VIDEO -> kinds.add(Kind.VIDEO)
            in IMAGE -> {
                kinds.add(Kind.IMAGE)
                if ("/screenshots/" in lowerPath || "screenshot" in name.lowercase()) kinds.add(Kind.SCREENSHOT)
            }
            in AUDIO -> kinds.add(Kind.AUDIO)
            in DOCUMENT -> kinds.add(Kind.DOCUMENT)
            in APK -> kinds.add(Kind.APK)
            else -> kinds.add(Kind.OTHER)
        }
        if ("/download/" in lowerPath || "/downloads/" in lowerPath) kinds.add(Kind.DOWNLOAD)
        if ("/telegram/" in lowerPath || "/whatsapp/" in lowerPath ||
            "com.whatsapp" in lowerPath || "org.telegram" in lowerPath
        ) kinds.add(Kind.MESSENGER)
        if ("/.thumbnails/" in lowerPath || "/cache/" in lowerPath || "/.cache/" in lowerPath) {
            kinds.add(Kind.THUMBS_CACHE)
        }
        if (size >= LARGE_BYTES) kinds.add(Kind.LARGE)
        return kinds
    }
}
