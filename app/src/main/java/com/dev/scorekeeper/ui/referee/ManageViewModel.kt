package com.dev.scorekeeper.ui.referee

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.isSentOff
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.Player
import com.dev.scorekeeper.data.model.TeamSide
import com.dev.scorekeeper.data.repository.AuthRepository
import com.dev.scorekeeper.data.repository.MatchRepository
import com.dev.scorekeeper.ui.common.friendlyError
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ------------------------------------------------------------------ dashboard

data class DashboardState(val loading: Boolean = true, val matches: List<Match> = emptyList(), val error: String? = null, val loggedIn: Boolean = true, val isAdmin: Boolean = false)

@HiltViewModel
class DashboardViewModel @Inject constructor(private val repo: MatchRepository, private val auth: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state
    private var job: Job? = null
    init { load() }

    val userId: String? get() = auth.currentUserId()
    val assistBusy = MutableStateFlow(false)
    val assistError = MutableStateFlow<String?>(null)
    fun clearAssistError() { assistError.value = null }

    fun joinAsAssistant(code: String, onJoined: (String) -> Unit) {
        viewModelScope.launch {
            assistBusy.value = true; assistError.value = null
            try { onJoined(repo.joinAsAssistant(code)) }
            catch (e: Exception) { assistError.value = friendlyError(e, "Couldn't join") }
            finally { assistBusy.value = false }
        }
    }

    fun load() {
        job?.cancel()
        if (!auth.isRefereeLoggedIn()) { _state.value = DashboardState(loading = false, loggedIn = false); return }
        _state.update { it.copy(loading = it.matches.isEmpty(), error = null, loggedIn = true) }
        job = viewModelScope.launch {
            val admin = runCatching { repo.isAdmin() }.getOrDefault(false)
            repo.observeMyMatches()
                .catch { e -> _state.update { it.copy(loading = false, error = friendlyError(e, "Couldn't load your matches"), isAdmin = admin) } }
                .collect { _state.value = DashboardState(loading = false, matches = it, isAdmin = admin) }
        }
    }
}

// ------------------------------------------------------------------ match setup

@HiltViewModel
class SetupViewModel @Inject constructor(private val repo: MatchRepository) : ViewModel() {
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    fun create(name: String, venue: String, halfMinutes: Int, teamA: String, teamB: String, formationA: String, formationB: String, kickoffAt: kotlinx.datetime.Instant? = null, onDone: (String) -> Unit) {
        viewModelScope.launch {
            busy.value = true; error.value = null
            try { onDone(repo.hostMatch(name.trim(), venue.trim(), halfMinutes * 2, teamA.trim(), teamB.trim(), 99, formationA, formationB, kickoffAt)) }
            catch (e: Exception) { error.value = friendlyError(e, "Couldn't create the match") }
            finally { busy.value = false }
        }
    }
}

// ------------------------------------------------------------------ manage (roster + control)

data class ManageUiState(
    val loading: Boolean = true,
    val detail: MatchDetail? = null,
    val error: String? = null,
    val joinCode: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    /** Actions saved on this phone, waiting for signal. */
    val pending: List<com.dev.scorekeeper.data.offline.QueuedOp> = emptyList(),
    /** Waiting actions the server refused when they were finally sent. */
    val rejections: List<com.dev.scorekeeper.data.offline.Rejection> = emptyList(),
    val syncing: Boolean = false,
    /** False for an assistant referee: no phase/clock/cancel/settings controls. */
    val isOwner: Boolean = true,
    val assistantCode: String? = null,
    val assistants: List<com.dev.scorekeeper.data.model.Assistant> = emptyList(),
    val reportBusy: Boolean = false
)

@HiltViewModel
class ManageViewModel @Inject constructor(
    private val repo: MatchRepository,
    private val auth: AuthRepository,
    private val offline: com.dev.scorekeeper.data.offline.OfflineSync,
    savedState: SavedStateHandle
) : ViewModel() {
    val matchId: String = checkNotNull(savedState["matchId"])
    private val _state = MutableStateFlow(ManageUiState())
    val state: StateFlow<ManageUiState> = _state
    private var job: Job? = null
    private var admin = false

    private fun ownerOf(match: Match) = admin || (auth.currentUserId() != null && auth.currentUserId() == match.refereeId)

    init {
        load()
        viewModelScope.launch {
            admin = runCatching { repo.isAdmin() }.getOrDefault(false)
            _state.value.detail?.let { d -> _state.update { it.copy(isOwner = ownerOf(d.match)) } }
        }
        viewModelScope.launch { runCatching { repo.joinCode(matchId) }.onSuccess { c -> _state.update { it.copy(joinCode = c) } } }
        // waiting actions, refused actions and the sync indicator for this match
        viewModelScope.launch {
            var before = offline.queue.ops.value.count { it.matchId == matchId }
            offline.queue.ops.collect { all ->
                val mine = all.filter { it.matchId == matchId }
                _state.update { it.copy(pending = mine) }
                if (mine.size < before) runCatching { repo.matchDetail(matchId) }.onSuccess { d -> _state.update { it.copy(detail = d) } }   // something just synced
                before = mine.size
            }
        }
        viewModelScope.launch { offline.engine.rejections.collect { all -> _state.update { it.copy(rejections = all.filter { r -> r.op.matchId == matchId }) } } }
        viewModelScope.launch { offline.engine.syncing.collect { s -> _state.update { it.copy(syncing = s) } } }
    }

    /** Send the waiting actions now (also happens automatically when the network returns). */
    fun syncNow() = offline.kick()
    /** Take a waiting action back before it was ever sent (the offline version of "revert"). */
    fun cancelPending(opId: String) { viewModelScope.launch { offline.queue.remove(opId) } }
    fun dismissRejections() = offline.engine.dismissRejections(matchId)

    fun load() {
        job?.cancel()
        _state.update { it.copy(loading = it.detail == null, error = null) }
        job = viewModelScope.launch {
            repo.observeManagedMatch(matchId)
                .catch { e -> _state.update { it.copy(loading = false, error = friendlyError(e, "Couldn't load the match")) } }
                .collect { d ->
                    val owner = ownerOf(d.match)
                    val first = _state.value.detail == null
                    _state.update { it.copy(loading = false, detail = d, error = null, isOwner = owner) }
                    if (first && owner) refreshAssistants()
                }
        }
    }

    // ---- assistant referees (owner only)
    fun refreshAssistants() {
        viewModelScope.launch {
            runCatching { repo.assistantCode(matchId) }.onSuccess { c -> _state.update { it.copy(assistantCode = c) } }
            runCatching { repo.assistants(matchId) }.onSuccess { l -> _state.update { it.copy(assistants = l) } }
        }
    }
    fun newAssistantCode() = run("New assistant code") { newAssistantCode(matchId).let { c -> _state.update { it.copy(assistantCode = c) } } }
    fun removeAssistant(userId: String) { run("Assistant removed") { removeAssistant(matchId, userId) }; refreshAssistantsSoon() }
    private fun refreshAssistantsSoon() { viewModelScope.launch { kotlinx.coroutines.delay(600); refreshAssistants() } }
    /** An assistant stops assisting this match. */
    fun leaveAssistant(onDone: () -> Unit) {
        viewModelScope.launch {
            try { repo.leaveAssistant(matchId); onDone() } catch (e: Exception) { showMessage(friendlyError(e, "Couldn't leave")) }
        }
    }

    // ---- match report (PDF)
    fun buildReport(context: android.content.Context, onReady: (java.io.File) -> Unit) {
        val d = _state.value.detail ?: return
        viewModelScope.launch {
            _state.update { it.copy(reportBusy = true) }
            try {
                val officials = runCatching { repo.officials(matchId) }.getOrDefault(emptyList())
                onReady(MatchReport.create(context, d, officials, kotlinx.datetime.Clock.System.now()))
            } catch (e: Exception) { showMessage(friendlyError(e, "Couldn't create the report")) }
            finally { _state.update { it.copy(reportBusy = false) } }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
    fun showMessage(text: String) = _state.update { it.copy(message = text) }

    /** Runs a referee action, shows its error (or [success]) and refreshes the match right away. */
    fun run(success: String? = null, block: suspend MatchRepository.() -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val waitingBefore = offline.queue.ops.value.count { it.matchId == matchId }
                repo.block()
                runCatching { repo.matchDetail(matchId) }.onSuccess { d -> _state.update { it.copy(detail = d) } }
                val savedOffline = offline.queue.ops.value.count { it.matchId == matchId } > waitingBefore
                if (savedOffline) _state.update { it.copy(message = "No signal: saved on this phone, it will be sent automatically") }
                else if (success != null) _state.update { it.copy(message = success) }
            } catch (e: Exception) {
                _state.update { it.copy(message = friendlyError(e, "Action failed")) }
            } finally { _state.update { it.copy(busy = false) } }
        }
    }

    fun player(side: TeamSide, number: Int?): Player? =
        if (number == null) null else _state.value.detail?.players?.firstOrNull { it.side == side && it.jerseyNumber == number }

    /** True when the player with this jersey number (on the sheet, or logged as "#n") has been sent off. */
    fun isSentOff(side: TeamSide, number: Int?): Boolean {
        val d = _state.value.detail ?: return false
        if (number == null) return false
        val p = player(side, number)
        return d.isSentOff(side, p?.id, p?.name ?: "#$number")
    }

    /** Uploads a photo and returns its public URL (or null after showing the error). */
    suspend fun upload(bytes: ByteArray): String? = try { repo.uploadPhoto(bytes) }
        catch (e: Exception) { _state.update { it.copy(message = friendlyError(e, "Upload failed")) }; null }
}

// ------------------------------------------------------------------ player join

data class JoinState(
    val code: String = "",
    val info: com.dev.scorekeeper.data.model.JoinInfo? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val joined: Boolean = false,
    val withdrawToken: String? = null,
    val withdrawn: Boolean = false
)

@HiltViewModel
class JoinViewModel @Inject constructor(private val repo: MatchRepository, savedState: SavedStateHandle) : ViewModel() {
    private val _state = MutableStateFlow(JoinState(code = (savedState.get<String>("code") ?: "").uppercase()))
    val state: StateFlow<JoinState> = _state

    init { if (_state.value.code.length >= 6) lookup() }

    fun setCode(c: String) = _state.update { it.copy(code = c.uppercase().take(12), error = null) }

    fun lookup() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try { val i = repo.joinInfo(_state.value.code); _state.update { it.copy(info = i) } }
            catch (e: Exception) { _state.update { it.copy(error = friendlyError(e, "Invalid code")) } }
            finally { _state.update { it.copy(busy = false) } }
        }
    }

    fun back() = _state.update { it.copy(info = null, error = null) }

    fun join(side: TeamSide, name: String, number: Int, position: String, photo: ByteArray?) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                val url = photo?.let { repo.uploadPhoto(it) }
                val token = repo.joinMatch(_state.value.code, side, name.trim(), number, position, url)
                _state.update { it.copy(joined = true, withdrawToken = token) }
            } catch (e: Exception) { _state.update { it.copy(error = friendlyError(e, "Couldn't join")) } }
            finally { _state.update { it.copy(busy = false) } }
        }
    }

    /** The player changed their mind: remove themselves from the team sheet (only before kick-off). */
    fun withdraw() {
        val token = _state.value.withdrawToken ?: return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try { repo.withdrawFromMatch(token); _state.update { it.copy(withdrawn = true) } }
            catch (e: Exception) { _state.update { it.copy(error = friendlyError(e, "Couldn't withdraw")) } }
            finally { _state.update { it.copy(busy = false) } }
        }
    }
}
