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
    data class Scanning(val filesFound: Int, val currentDir: String) : UiState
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
        _state.value = UiState.Scanning(0, "")
        job = viewModelScope.launch {
            val result = Scanner.scan(getApplication()) { n, dir ->
                _state.value = UiState.Scanning(n, dir)
            }
            _state.value = UiState.Done(result)
        }
    }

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
