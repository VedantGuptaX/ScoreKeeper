package com.dev.scorekeeper.ui.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.repository.AuthRepository
import com.dev.scorekeeper.data.repository.MatchRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val loading: Boolean = true,
    val matches: List<Match> = emptyList(),
    val error: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val matches: MatchRepository,
    private val auth: AuthRepository,
    private val settings: com.dev.scorekeeper.data.AppSettings
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state
    private var job: Job? = null

    init {
        load()
        // Switching Demo mode on/off swaps the data source: drop the old list so stale matches never linger
        viewModelScope.launch { settings.demoMode.drop(1).collect { load(reset = true) } }
    }

    /** (Re)subscribes to the live match list. */
    fun load(reset: Boolean = false) {
        job?.cancel()
        if (reset) _state.value = HomeUiState()
        _state.update { it.copy(loading = it.matches.isEmpty(), error = null) }
        job = viewModelScope.launch {
            matches.observeMatches()
                .catch { e -> _state.update { it.copy(loading = false, error = com.dev.scorekeeper.ui.common.friendlyError(e, "Couldn't load matches")) } }
                .collect { list -> _state.value = HomeUiState(loading = false, matches = list) }
        }
    }

    fun isReferee(): Boolean = auth.isRefereeLoggedIn()
    fun email(): String? = auth.currentUserEmail()
    fun enableDemo() = settings.setDemoMode(true)
}
