package app.almanac.journal.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.db.EntrySearchResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val repo: JournalRepository,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _includePrivate = MutableStateFlow(true)
    val includePrivate: StateFlow<Boolean> = _includePrivate.asStateFlow()

    private val _hasInkOnly = MutableStateFlow(false)
    val hasInkOnly: StateFlow<Boolean> = _hasInkOnly.asStateFlow()

    private val _selectedTag = MutableStateFlow<String?>(null)
    val selectedTag: StateFlow<String?> = _selectedTag.asStateFlow()

    private val _authorTypeFilter = MutableStateFlow<String?>(null)
    val authorTypeFilter: StateFlow<String?> = _authorTypeFilter.asStateFlow()

    val availableTags: StateFlow<List<String>> = repo.observeAllActiveTags()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val results: StateFlow<List<EntrySearchResult>> = combine(
        _query.debounce(150),
        _includePrivate,
        _hasInkOnly,
        _selectedTag,
        _authorTypeFilter,
    ) { q, incPriv, inkOnly, tag, author ->
        FilterSpec(q, incPriv, inkOnly, tag, author)
    }.flatMapLatest { (q, incPriv, inkOnly, tag, author) ->
        repo.searchEntries(
            query = q,
            includePrivate = incPriv,
            hasInkOnly = inkOnly,
            requiredTag = tag,
            authorTypeFilter = author,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun onQueryChange(q: String) {
        _query.value = q
    }

    fun setIncludePrivate(include: Boolean) {
        _includePrivate.value = include
    }

    fun setHasInkOnly(inkOnly: Boolean) {
        _hasInkOnly.value = inkOnly
    }

    fun selectTag(tag: String?) {
        _selectedTag.value = if (_selectedTag.value == tag) null else tag
    }

    fun selectAuthorType(authorType: String?) {
        _authorTypeFilter.value = if (_authorTypeFilter.value == authorType) null else authorType
    }

    private data class FilterSpec(
        val query: String,
        val includePrivate: Boolean,
        val hasInkOnly: Boolean,
        val tag: String?,
        val authorType: String?,
    )
}
