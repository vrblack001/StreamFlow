package dev.streamflow.android.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.R
import dev.streamflow.android.data.local.dao.SearchHistoryDao
import dev.streamflow.android.data.local.entity.SearchHistoryEntity
import dev.streamflow.android.data.model.StreamItem
import dev.streamflow.android.data.repository.VideoRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject

data class SearchUiState(
    val results: List<StreamItem> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val nextpage: String? = null,
    val searchHistory: List<String> = emptyList()
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: VideoRepository,
    private val searchHistoryDao: SearchHistoryDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private var suggestionJob: Job? = null

    init {
        viewModelScope.launch {
            searchHistoryDao.getRecentSearches().collect { history ->
                _uiState.update { it.copy(searchHistory = history) }
            }
        }
    }

    fun onQueryChanged(query: String) {
        suggestionJob?.cancel()
        if (query.trim().length < 2) {
            _suggestions.value = emptyList()
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(300)
            repository.getSearchSuggestions(query)
                .onSuccess { _suggestions.value = it }
        }
    }

    fun search(query: String, filter: String = "all") {
        val clean = query.trim().take(120)
        if (clean.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, results = emptyList()) }
            _suggestions.value = emptyList()
            searchHistoryDao.insert(SearchHistoryEntity(query = clean))

            repository.search(clean, filter)
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(
                            results = result.items,
                            nextpage = result.nextpage,
                            isLoading = false
                        )
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(isLoading = false, error = context.getString(R.string.error_load_content_generic))
                    }
                }
        }
    }

    fun loadMoreResults(query: String, filter: String = "all") {
        val nextpage = _uiState.value.nextpage ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            repository.search(query.trim().take(120), filter, nextpage)
                .onSuccess { result ->
                    _uiState.update { state ->
                        state.copy(
                            results = state.results + result.items,
                            nextpage = result.nextpage,
                            isLoadingMore = false
                        )
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(isLoadingMore = false) }
                }
        }
    }

    fun clearSearch() {
        _uiState.update { it.copy(results = emptyList(), error = null, nextpage = null, isLoading = false) }
        _suggestions.value = emptyList()
    }

    fun clearHistory() {
        viewModelScope.launch { searchHistoryDao.clearAll() }
    }
}
