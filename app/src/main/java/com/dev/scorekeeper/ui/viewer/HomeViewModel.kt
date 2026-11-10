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
import kotlinx.coroutines.flow.retryWhen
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
    private val settings: com.dev.scorekeeper.data.AppSettings,
    private val followRepo: com.dev.scorekeeper.data.push.FollowRepository
) : ViewModel() {

    /** What this phone follows: entries like "match|<id>" and "team|<lower-case name>". */
    val follows: StateFlow<Set<String>> = followRepo.follows
    fun followsMatch(set: Set<String>, matchId: String) = followRepo.isFollowingMatch(set, matchId)
    fun followsTeam(set: Set<String>, team: String) = followRepo.isFollowingTeam(set, team)

    /** Stops following [target] ("match" id or "team" name). [done] gets null on success or a short error text. */
    fun unfollow(kind: String, target: String, done: (String?) -> Unit) {
        val following = when (kind) {
            "match" -> followRepo.isFollowingMatch(follows.value, target)
            "player" -> followRepo.isFollowingPlayer(follows.value, target)
            else -> followRepo.isFollowingTeam(follows.value, target)
        }
        if (!following) { done(null); return }   // toggling would follow it again
        viewModelScope.launch {
            done(runCatching { followRepo.toggle(kind, target) }.exceptionOrNull()?.let {
                com.dev.scorekeeper.ui.common.friendlyError(it, "Couldn't update alerts")
            })
        }
    }

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state

    private val _latest = MutableStateFlow<Map<String, com.dev.scorekeeper.data.model.LatestEvent>>(emptyMap())
    /** Latest goal / card of each live match, for the live cards. Optional: the list works without it. */
    val latest: StateFlow<Map<String, com.dev.scorekeeper.data.model.LatestEvent>> = _latest
    private var job: Job? = null

    init {
        load()
        // Switching Demo mode on/off swaps the data source: drop the old list so stale matches never linger
        viewModelScope.launch { settings.demoMode.drop(1).collect { load(reset = true); _latest.value = emptyMap() } }
        viewModelScope.launch {
            matches.observeLatestEvents()
                .retryWhen { _, _ -> kotlinx.coroutines.delay(15_000); true }   // never blocks the list; try again later
                .collect { _latest.value = it }
        }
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
    /** Whether this account may use demo mode (invite only). */
    val demoAvailable: StateFlow<Boolean> = settings.demoModeAvailable
    fun enableDemo() = settings.setDemoMode(true)   // ignored unless demo mode was granted
}
