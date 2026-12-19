package uz.javoxx.tozalagich

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {

    private val vm: ScanViewModel by viewModels()
    private val hasAccess = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                val granted by hasAccess
                if (granted) MainScreen(vm) else PermissionScreen(onGrant = ::openAllFilesSettings)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Sozlamalardan qaytganda ruxsat yoqilganini qayta tekshiramiz
        hasAccess.value = Environment.isExternalStorageManager()
    }

    private fun openAllFilesSettings() {
        val forApp = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        try {
            startActivity(forApp)
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/* ---------------- Ruxsat ekrani ---------------- */

@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.Storage, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text("Xotirani to'liq ko'rish uchun ruxsat kerak", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text(
                "Dastur telefoningizdagi barcha papkalarni o'qib, qaysi fayllar joy egallayotganini ko'rsatadi. " +
                    "Buning uchun sozlamalarda \"Barcha fayllarga ruxsat\"ni yoqing.\n\n" +
                    "Dastur internetga hech narsa yubormaydi va bu bosqichda hech narsa o'chirmaydi.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onGrant, modifier = Modifier.fillMaxWidth()) { Text("Sozlamalarni ochish") }
        }
    }
}

/* ---------------- Asosiy oqim ---------------- */

@Composable
fun MainScreen(vm: ScanViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val open by vm.openCategory.collectAsStateWithLifecycle()

    when (val s = state) {
        UiState.Idle -> StartScreen(onStart = vm::startScan)
        is UiState.Scanning -> ScanningScreen(s, onStop = vm::stopAndShow, onCancel = vm::cancelScan)
        is UiState.Failed -> FailedScreen(s.message, onRetry = vm::startScan)
        is UiState.Done -> {
            val cat = open
            if (cat == null) {
                ResultsScreen(vm, s.result)
            } else {
                BackHandler { vm.openCategory.value = null }
                CategoryScreen(vm, s.result, cat, onBack = { vm.openCategory.value = null })
            }
        }
    }
}

@Composable
fun StartScreen(onStart: () -> Unit) {
    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Xotira Tozalagich", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "Telefonni boshidan oxirigacha skanerlaymiz: videolar, yuklanmalar, eski va katta fayllar.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Skanerlashni boshlash")
            }
        }
    }
}

@Composable
fun ScanningScreen(s: UiState.Scanning, onStop: () -> Unit, onCancel: () -> Unit) {
    // Har soniyada vaqtni yangilab turamiz, shunda ekran "qotgan"dek ko'rinmaydi
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val sec = ((now - s.startedAt) / 1000).coerceAtLeast(0)
    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
            Spacer(Modifier.height(24.dp))
            Text("Skanerlanmoqda…", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text("${s.p.files} ta fayl, ${s.p.dirs} ta papka", style = MaterialTheme.typography.bodyLarge)
            Text(formatSize(s.p.bytes) + " · " + String.format(java.util.Locale.US, "%d:%02d", sec / 60, sec % 60), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                s.p.currentDir.substringAfter("/emulated/0"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onStop) { Text("To'xtatib, topilganini ko'rsatish") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onCancel) { Text("Bekor qilish") }
        }
    }
}

@Composable
fun FailedScreen(message: String, onRetry: () -> Unit) {
    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Skanda xato chiqdi", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) { Text("Qayta urinish") }
        }
    }
}

/* ---------------- Natija ekrani ---------------- */

private data class Row3(val category: Category, val title: String, val icon: ImageVector, val count: Int, val bytes: Long)

private fun iconFor(kind: Kind): ImageVector = when (kind) {
    Kind.VIDEO -> Icons.Outlined.Movie
    Kind.DOWNLOAD -> Icons.Outlined.Download
    Kind.DOCUMENT -> Icons.Outlined.Description
    Kind.APK -> Icons.Outlined.Android
    Kind.AUDIO -> Icons.Outlined.MusicNote
    Kind.IMAGE -> Icons.Outlined.Image
    Kind.SCREENSHOT -> Icons.Outlined.Screenshot
    Kind.MESSENGER -> Icons.Outlined.Forum
    Kind.LARGE -> Icons.Outlined.Storage
    Kind.THUMBS_CACHE -> Icons.Outlined.Cached
    Kind.OTHER -> Icons.Outlined.InsertDriveFile
}

@Composable
fun ResultsScreen(vm: ScanViewModel, r: ScanResult) {
    val months by vm.oldMonths.collectAsStateWithLifecycle()

    val rows = remember(r, months) {
        val old = vm.filesFor(r, Category.Old, months)
        val list = mutableListOf(
            Row3(Category.Old, "$months oydan eski fayllar", Icons.Outlined.History, old.size, old.sumOf { it.size })
        )
        Kind.entries.map { k ->
            val f = r.files.filter { k in it.kinds }
            Row3(Category.ByKind(k), k.title, iconFor(k), f.size, f.sumOf { it.size })
        }.filter { it.count > 0 }.sortedByDescending { it.bytes }.forEach { list.add(it) }
        list
    }

    Scaffold { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { SummaryCard(r, onRescan = vm::startScan) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Eski deb hisoblash:", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(8.dp))
                    listOf(3, 6, 12).forEach { m ->
                        FilterChip(
                            selected = months == m,
                            onClick = { vm.oldMonths.value = m },
                            label = { Text("$m oy") },
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                }
            }
            items(rows, key = { it.title }) { row ->
                CategoryRow(row.icon, row.title, "${row.count} ta fayl", formatSize(row.bytes)) {
                    vm.sortBy.value = SortBy.SIZE
                    vm.openCategory.value = row.category
                }
            }
            if (r.emptyDirs.isNotEmpty()) {
                item {
                    CategoryRow(Icons.Outlined.FolderOff, "Bo'sh papkalar", "${r.emptyDirs.size} ta papka", "") {
                        vm.openCategory.value = Category.EmptyDirs
                    }
                }
            }
            item { RestrictedNote(r) }
        }
    }
}

@Composable
fun SummaryCard(r: ScanResult, onRescan: () -> Unit) {
    val used = r.totalSpace - r.freeSpace
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Ichki xotira", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { if (r.totalSpace > 0) used.toFloat() / r.totalSpace else 0f },
                modifier = Modifier.fillMaxWidth().height(10.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text("${formatSize(used)} band, ${formatSize(r.freeSpace)} bo'sh (jami ${formatSize(r.totalSpace)})")
            Text(
                "Skanerlangan: ${r.files.size} ta fayl, ${formatSize(r.scannedBytes)}, ${r.durationMs / 1000} soniyada",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (r.partial) Text("Skan oxirigacha yetmasdan to'xtatildi, natija to'liq emas.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (r.skippedDirs.isNotEmpty()) Text("Javob bermagan ${r.skippedDirs.size} ta papka tashlab o'tildi.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRescan) { Text("Qayta skanerlash") }
        }
    }
}

@Composable
fun CategoryRow(icon: ImageVector, title: String, subtitle: String, value: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun RestrictedNote(r: ScanResult) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(16.dp)) {
            Icon(Icons.Outlined.Lock, null)
            Spacer(Modifier.width(12.dp))
            Text(
                "Android boshqa ilovalarning shaxsiy papkalarini (Android/data, Android/obb) hech bir ilovaga " +
                    "ko'rsatmaydi. Telegram keshi kabi fayllar o'sha yerda bo'lishi mumkin. " +
                    "Ilovalar qancha joy olganini keyingi bosqichda qo'shamiz." +
                    if (r.unreadableDirs > 0) "\n\nO'qib bo'lmagan papkalar: ${r.unreadableDirs} ta." else "",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/* ---------------- Bo'lim ichidagi fayllar ---------------- */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(vm: ScanViewModel, r: ScanResult, category: Category, onBack: () -> Unit) {
    val months by vm.oldMonths.collectAsStateWithLifecycle()
    val sort by vm.sortBy.collectAsStateWithLifecycle()

    val title = when (category) {
        is Category.ByKind -> category.kind.title
        Category.Old -> "$months oydan eski fayllar"
        Category.EmptyDirs -> "Bo'sh papkalar"
    }
    val files = remember(r, category, months, sort) {
        val f = vm.filesFor(r, category, months)
        when (sort) {
            SortBy.SIZE -> f.sortedByDescending { it.size }
            SortBy.DATE -> f.sortedBy { it.modified }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Orqaga") }
                },
            )
        }
    ) { pad ->
        if (category == Category.EmptyDirs) {
            LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp)) {
                items(r.emptyDirs) { d ->
                    Text(shortPath(d), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
                    HorizontalDivider()
                }
            }
        } else Column(Modifier.fillMaxSize().padding(pad)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${files.size} ta, ${formatSize(files.sumOf { it.size })}", Modifier.weight(1f))
                FilterChip(sort == SortBy.SIZE, { vm.sortBy.value = SortBy.SIZE }, { Text("Hajm") })
                Spacer(Modifier.width(6.dp))
                FilterChip(sort == SortBy.DATE, { vm.sortBy.value = SortBy.DATE }, { Text("Eskisi") })
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
                items(files, key = { it.path }) { f -> FileRow(f) }
            }
        }
    }
}

private fun shortPath(p: String): String = p.substringAfter("/storage/emulated/0", p)

@Composable
fun FileRow(f: FileEntry) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                f.name,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(formatSize(f.size), fontWeight = FontWeight.SemiBold)
        }
        Text(
            "${formatDate(f.modified)} · ${shortPath(f.path.substringBeforeLast('/'))}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    HorizontalDivider()
}
