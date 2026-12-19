package uz.javoxx.tozalagich

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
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
    val skippedDirs: List<String>,
    val unreadableDirs: Int,
    val scannedBytes: Long,
    val totalSpace: Long,
    val freeSpace: Long,
    val durationMs: Long,
    val partial: Boolean,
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
    /** Telegram, uning nusxalari (Nagram, Plus, Telegram X) va WhatsApp papkalari. */
    private val MESSENGER_MARKERS = listOf(
        "/telegram/", "/telegram x/", "/nagram/", "/plus messenger/", "/whatsapp/",
        "/org.telegram", "/com.whatsapp", "/nekox", "/xyz.nextalone.nagram",
    )
    private val APK = setOf("apk", "xapk", "apks", "apkm")

    /** Telefondagi barcha ulangan xotiralar: ichki xotira, SD karta, USB. */
    fun storageRoots(context: Context): List<File> {
        val sm = context.getSystemService(StorageManager::class.java)
        val dirs = sm.storageVolumes.mapNotNull { it.directory }.filter { it.canRead() }
        return dirs.ifEmpty { listOf(Environment.getExternalStorageDirectory()) }
    }

    /** Skan paytida ekranga chiqadigan holat. */
    data class Progress(val files: Int, val dirs: Int, val bytes: Long, val currentDir: String)

    private class Entry(val path: String, val name: String, val isDir: Boolean, val isLink: Boolean,
                        val size: Long, val modified: Long)

    private const val DIR_TIMEOUT_SEC = 10L
    private const val MAX_DEPTH = 64

    /**
     * Butun xotirani aylanib chiqadi.
     * - Har bir papka alohida ipda, 10 soniya chegarasi bilan o'qiladi: qotib qolgan papka tashlab o'tiladi.
     * - Bir papkaga ikki marta kirilmaydi (aylana yo'llardan himoya), chuqurlik cheklangan.
     * - stopRequested() true bo'lsa, shu paytgacha topilgani bilan to'xtaydi.
     */
    suspend fun scan(
        context: Context,
        stopRequested: () -> Boolean,
        onProgress: (Progress) -> Unit,
    ): ScanResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val roots = storageRoots(context)
        val rootPaths = roots.map { it.absolutePath }.toSet()

        val files = ArrayList<FileEntry>(50_000)
        val emptyDirs = ArrayList<String>()
        val restricted = ArrayList<String>()
        val skipped = ArrayList<String>()
        var unreadable = 0
        var scannedBytes = 0L
        var dirCount = 0
        var lastUi = 0L
        val visited = HashSet<String>()

        var pool = Executors.newSingleThreadExecutor()

        data class Item(val dir: File, val root: String, val depth: Int)
        val stack = ArrayDeque<Item>()
        roots.forEach { stack.addLast(Item(it, it.absolutePath, 0)) }

        try {
            while (stack.isNotEmpty() && !stopRequested()) {
                ensureActive()
                val (dir, root, depth) = stack.removeLast()
                val abs = dir.absolutePath
                val rel = abs.removePrefix(root).trimStart('/').lowercase()

                // Android 11+ boshqa ilovalarning shaxsiy papkalarini hech bir ilovaga ko'rsatmaydi.
                if (rel == "android/data" || rel == "android/obb") {
                    restricted.add(abs)
                    continue
                }
                if (depth > MAX_DEPTH) { skipped.add(abs); continue }
                val key = try { dir.canonicalPath } catch (e: Exception) { abs }
                if (!visited.add(key)) continue

                val now = System.currentTimeMillis()
                if (now - lastUi > 200) {
                    lastUi = now
                    onProgress(Progress(files.size, dirCount, scannedBytes, abs))
                }

                // Papkani alohida ipda o'qiymiz, qotib qolsa 10 soniyadan keyin tashlab o'tamiz
                val future = pool.submit(Callable { listDir(dir) })
                val entries: List<Entry>? = try {
                    future.get(DIR_TIMEOUT_SEC, TimeUnit.SECONDS)
                } catch (e: TimeoutException) {
                    future.cancel(true)
                    pool.shutdownNow()
                    pool = Executors.newSingleThreadExecutor()
                    skipped.add(abs)
                    continue
                } catch (e: Exception) {
                    null
                }
                dirCount++

                if (entries == null) { unreadable++; continue }
                if (entries.isEmpty()) {
                    if (abs !in rootPaths) emptyDirs.add(abs)
                    continue
                }
                for (e in entries) {
                    if (e.isLink) continue
                    if (e.isDir) {
                        stack.addLast(Item(File(e.path), root, depth + 1))
                    } else {
                        scannedBytes += e.size
                        files.add(FileEntry(e.path, e.name, e.size, e.modified, classify(e.name, e.path.lowercase(), e.size)))
                    }
                }
            }
        } finally {
            pool.shutdownNow()
        }
        onProgress(Progress(files.size, dirCount, scannedBytes, ""))

        val stat = StatFs(roots.first().absolutePath)
        ScanResult(
            files = files,
            emptyDirs = emptyDirs,
            restrictedDirs = restricted,
            skippedDirs = skipped,
            unreadableDirs = unreadable,
            scannedBytes = scannedBytes,
            totalSpace = stat.totalBytes,
            freeSpace = stat.availableBytes,
            durationMs = System.currentTimeMillis() - started,
            partial = stack.isNotEmpty(),
        )
    }

    /** Bitta papkani o'qiydi: har bir element uchun bitta tizim so'rovi (tezroq). */
    private fun listDir(dir: File): List<Entry>? {
        val out = ArrayList<Entry>()
        try {
            Files.newDirectoryStream(dir.toPath()).use { ds ->
                for (p in ds) {
                    try {
                        val a = Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                        out.add(Entry(p.toString(), p.fileName.toString(), a.isDirectory, a.isSymbolicLink,
                            a.size(), a.lastModifiedTime().toMillis()))
                    } catch (e: Exception) {
                        // bitta faylni o'qib bo'lmasa, qolganlarini davom ettiramiz
                    }
                }
            }
        } catch (e: Exception) {
            return null
        }
        return out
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
        if (MESSENGER_MARKERS.any { it in lowerPath }) kinds.add(Kind.MESSENGER)
        if ("/.thumbnails/" in lowerPath || "/cache/" in lowerPath || "/.cache/" in lowerPath) {
            kinds.add(Kind.THUMBS_CACHE)
        }
        if (size >= LARGE_BYTES) kinds.add(Kind.LARGE)
        return kinds
    }
}
