package uz.javoxx.tozalagich

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Telefon tili qanday bo'lmasin, hajm va sana bir xil, tushunarli ko'rinishda chiqadi. */
fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var i = 0
    while (value >= 1024 && i < units.lastIndex) {
        value /= 1024
        i++
    }
    return if (value >= 100) String.format(Locale.US, "%.0f %s", value, units[i])
    else String.format(Locale.US, "%.1f %s", value, units[i])
}

private val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale.US)

fun formatDate(millis: Long): String = if (millis <= 0) "sana yo'q" else dateFormat.format(Date(millis))
