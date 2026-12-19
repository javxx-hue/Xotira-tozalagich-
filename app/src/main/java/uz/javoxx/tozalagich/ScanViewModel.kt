package uz.javoxx.tozalagich

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface UiState {
    data object Idle : UiState
    data class Scanning(val p: Scanner.Progress, val startedAt: Long) : UiState
    data class Failed(val message: String) : UiState
    data class Done(val result: ScanResult) : UiState
}

/** Natija ekranidagi bitta qator. */
sealed interface Category {
    data class ByKind(val kind: Kind) : Category
    data object Old : Category
    data object EmptyDirs : Category
}

enum class SortBy { SIZE, DATE }

class ScanViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state

    /** Necha oydan eski fayllar "eski" hisoblanadi. */
    val oldMonths = MutableStateFlow(6)
    val openCategory = MutableStateFlow<Category?>(null)
    val sortBy = MutableStateFlow(SortBy.SIZE)

    private var job: Job? = null

    fun startScan() {
        job?.cancel()
        openCategory.value = null
        stop = false
        val startedAt = System.currentTimeMillis()
        _state.value = UiState.Scanning(Scanner.Progress(0, 0, 0, ""), startedAt)
        job = viewModelScope.launch {
            try {
                val result = Scanner.scan(getApplication(), { stop }) { p ->
                    _state.value = UiState.Scanning(p, startedAt)
                }
                _state.value = UiState.Done(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.value = UiState.Failed(e.toString())
            }
        }
    }

    @Volatile private var stop = false

    /** Skanni to'xtatib, shu paytgacha topilganini ko'rsatadi. */
    fun stopAndShow() { stop = true }

    fun cancelScan() {
        job?.cancel()
        _state.value = UiState.Idle
    }

    fun filesFor(result: ScanResult, category: Category, months: Int): List<FileEntry> = when (category) {
        is Category.ByKind -> result.files.filter { category.kind in it.kinds }
        Category.Old -> {
            val limit = System.currentTimeMillis() - months * 30L * 24 * 60 * 60 * 1000
            result.files.filter { it.modified in 1 until limit }
        }
        Category.EmptyDirs -> emptyList()
    }
}
