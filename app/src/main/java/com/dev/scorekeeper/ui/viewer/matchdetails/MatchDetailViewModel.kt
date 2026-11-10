package com.dev.scorekeeper.ui.viewer.matchdetails

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.repository.MatchRepository
import com.dev.scorekeeper.navigation.AppRoutes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MatchDetailUiState(
    val loading: Boolean = true,
    val detail: MatchDetail? = null,
    val error: String? = null
)

@HiltViewModel
class MatchDetailViewModel @Inject constructor(
    private val matches: MatchRepository,
    private val auth: com.dev.scorekeeper.data.repository.AuthRepository,
    private val followRepo: com.dev.scorekeeper.data.push.FollowRepository,
    savedState: SavedStateHandle
) : ViewModel() {

    private val matchId: String = checkNotNull(savedState[AppRoutes.MatchDetails.MATCH_ID_ARG])
    /** Which tab to open first (0 timeline, 1 lineup, 2 stats, 3 info); set by deep links. */
    val initialTab: Int = savedState.get<Int>("tab") ?: 0

    val follows: StateFlow<Set<String>> = followRepo.follows
    fun following(kind: String, target: String, set: Set<String>) = when (kind) {
        "match" -> followRepo.isFollowingMatch(set, target)
        "player" -> followRepo.isFollowingPlayer(set, target)
        else -> followRepo.isFollowingTeam(set, target)
    }

    /** A demo match is not in the database, so what you follow from it stays on this phone. */
    private val isDemoMatch: Boolean = !matchId.matches(Regex("[0-9a-fA-F-]{36}"))

    /** Follow / unfollow; [done] gets null on success or a short error text. */
    fun toggleFollow(kind: String, target: String, done: (String?) -> Unit) {
        viewModelScope.launch {
            done(runCatching { followRepo.toggle(kind, target, localOnly = isDemoMatch) }.exceptionOrNull()?.let {
                com.dev.scorekeeper.ui.common.friendlyError(it, "Couldn't update alerts")
            })
        }
    }

    private val _state = MutableStateFlow(MatchDetailUiState())
    val state: StateFlow<MatchDetailUiState> = _state
    private var job: Job? = null

    init { load() }

    /** True when the signed-in referee owns this match. */
    fun isOwner(refereeId: String): Boolean = auth.currentUserId() != null && auth.currentUserId() == refereeId

    fun load() {
        job?.cancel()
        _state.update { it.copy(loading = it.detail == null, error = null) }
        job = viewModelScope.launch {
            matches.observeMatchDetail(matchId)
                .catch { e -> _state.update { it.copy(loading = false, error = com.dev.scorekeeper.ui.common.friendlyError(e, "Couldn't load match")) } }
                .collect { d -> _state.value = MatchDetailUiState(loading = false, detail = d) }
        }
    }
}
