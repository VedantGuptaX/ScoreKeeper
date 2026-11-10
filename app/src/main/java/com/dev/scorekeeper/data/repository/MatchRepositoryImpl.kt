package com.dev.scorekeeper.data.repository

import com.dev.scorekeeper.data.model.CardEvent
import com.dev.scorekeeper.data.model.CardType
import com.dev.scorekeeper.data.model.EventKind
import com.dev.scorekeeper.data.model.GoalEvent
import com.dev.scorekeeper.data.model.JoinInfo
import com.dev.scorekeeper.data.model.Player
import com.dev.scorekeeper.data.model.SaveEvent
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchDetail
import com.dev.scorekeeper.data.model.MatchEvent
import com.dev.scorekeeper.data.model.inMatchOrder
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.model.PenaltyEvent
import com.dev.scorekeeper.data.model.SubstitutionEvent
import com.dev.scorekeeper.data.model.TeamSide
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.storage.storage
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import com.dev.scorekeeper.data.offline.OfflineSync
import com.dev.scorekeeper.data.offline.OpKind
import com.dev.scorekeeper.data.offline.QueuedOp
import com.dev.scorekeeper.data.offline.RefereeOpApi
import com.dev.scorekeeper.data.offline.isTransientFailure
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private const val VIEWER_POLL_MS = 5_000L
private const val IMMEDIATE_TIMEOUT_MS = 8_000L

@Singleton
class MatchRepositoryImpl @Inject constructor(
    private val supabase: SupabaseClient,
    private val api: RefereeOpApi,
    private val sync: OfflineSync
) : MatchRepository {

    // ------------------------------------------------------------------ viewer

    /** Viewer list: served by the server 30 s behind the referee, so it is polled (realtime would leak the live change). */
    override fun observeMatches(): Flow<List<Match>> = pollingQuery(VIEWER_POLL_MS) {
        supabase.postgrest.rpc("viewer_matches", buildJsonObject { put("p_limit", 200) }).decodeList<Match>()
    }

    override fun observeLatestEvents(): Flow<Map<String, com.dev.scorekeeper.data.model.LatestEvent>> = pollingQuery(VIEWER_POLL_MS) {
        supabase.postgrest.rpc("viewer_latest_events").decodeList<com.dev.scorekeeper.data.model.LatestEvent>().associateBy { it.matchId }
    }

    override fun observeMatchDetail(matchId: String): Flow<MatchDetail> = pollingQuery(VIEWER_POLL_MS) {
        val dto = supabase.postgrest.rpc("viewer_match_detail", buildJsonObject { put("p_match", matchId) })
            .data.takeIf { it.isNotBlank() && it != "null" }
            ?.let { viewerJson.decodeFromString<ViewerDetailDto>(it) }
            ?: throw Exception("This match isn't available yet. Matches appear to viewers about $VIEWER_DELAY_SECONDS seconds after they are created.")
        val events: List<MatchEvent> = (dto.goals + dto.cards + dto.subs).inMatchOrder(dto.match)
        MatchDetail(dto.match, events, dto.penalties.sortedBy { it.penaltyShotNumber }, dto.players, dto.saves)
    }

    /** Referee / admin view of one match: live (realtime), straight from the tables. */
    override fun observeManagedMatch(matchId: String): Flow<MatchDetail> = liveQuery(
        listOf("matches", "goal_events", "card_events", "substitution_events", "penalty_events", "players", "save_events")
    ) { fetchDetail(matchId) }

    @Serializable
    private data class ViewerDetailDto(
        val match: Match,
        val goals: List<GoalEvent> = emptyList(),
        val cards: List<CardEvent> = emptyList(),
        val subs: List<SubstitutionEvent> = emptyList(),
        val saves: List<SaveEvent> = emptyList(),
        val penalties: List<PenaltyEvent> = emptyList(),
        val players: List<Player> = emptyList()
    )

    private val viewerJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Re-runs [fetch] every [intervalMs]. The first failure reaches the collector; later ones are retried silently. */
    private fun <T> pollingQuery(intervalMs: Long, fetch: suspend () -> T): Flow<T> = flow {
        emit(fetch())
        while (true) {
            delay(intervalMs)
            runCatching { fetch() }.onSuccess { emit(it) }
        }
    }.distinctUntilChanged()

    override suspend fun matchDetail(matchId: String): MatchDetail = fetchDetail(matchId)

    /** The 7 queries are independent, so run them at the same time (the project is far away; latency adds up). */
    private suspend fun fetchDetail(matchId: String): MatchDetail = coroutineScope {
        val match = async { supabase.from("matches").select { filter { eq("id", matchId) } }.decodeSingle<Match>() }
        val goals = async { supabase.from("goal_events").select { filter { eq("match_id", matchId) } }.decodeList<GoalEvent>() }
        val cards = async { supabase.from("card_events").select { filter { eq("match_id", matchId) } }.decodeList<CardEvent>() }
        val subs = async { supabase.from("substitution_events").select { filter { eq("match_id", matchId) } }.decodeList<SubstitutionEvent>() }
        val pens = async { supabase.from("penalty_events").select { filter { eq("match_id", matchId) } }.decodeList<PenaltyEvent>() }
        val players = async { supabase.from("players").select { filter { eq("match_id", matchId) } }.decodeList<Player>() }
        val saves = async { supabase.from("save_events").select { filter { eq("match_id", matchId) } }.decodeList<SaveEvent>() }
        val events: List<MatchEvent> = (goals.await() + cards.await() + subs.await()).inMatchOrder(match.await())
        MatchDetail(match.await(), events, pens.await().sortedBy { it.penaltyShotNumber }, players.await(), saves.await())
    }

    /**
     * Emits [fetch] once, then again whenever one of [tables] changes (Supabase Realtime).
     * A 20s poll is the safety net if the realtime socket drops.
     */
    @OptIn(FlowPreview::class)
    private fun <T> liveQuery(tables: List<String>, fetch: suspend () -> T): Flow<T> = channelFlow {
        send(fetch()) // initial load; a failure here reaches the collector
        val channel = supabase.channel("rt-${UUID.randomUUID()}")
        val changes = tables.map { t -> channel.postgresChangeFlow<PostgresAction>(schema = "public") { table = t } }
        launch { runCatching { channel.subscribe() } }
        launch { changes.merge().debounce(300).collect { refresh(fetch) } }
        launch { while (true) { delay(20_000); refresh(fetch) } }
        try {
            awaitCancellation()
        } finally {
            withContext(NonCancellable) {
                runCatching { channel.unsubscribe(); supabase.realtime.removeChannel(channel) }
            }
        }
    }

    private suspend fun <T> ProducerScope<T>.refresh(fetch: suspend () -> T) {
        runCatching { fetch() }.onSuccess { send(it) }
    }

    // ------------------------------------------------------------------ player join

    override suspend fun joinInfo(code: String): JoinInfo {
        val list = try {
            supabase.postgrest.rpc("get_join_info", buildJsonObject { put("p_token", code.trim()) }).decodeList<JoinInfo>()
        } catch (e: Exception) { throw Exception("Couldn't check the code. Check your connection.", e) }
        return list.firstOrNull() ?: throw Exception("No match found for this code")
    }

    override suspend fun joinMatch(code: String, side: TeamSide, name: String, number: Int, position: String, photoUrl: String?): String =
        rpc("join_match", buildJsonObject {
            put("p_token", code.trim()); put("p_side", side.name); put("p_name", name)
            put("p_number", number); put("p_position", position); put("p_photo_url", photoUrl)
        }).trim('"')

    override suspend fun withdrawFromMatch(withdrawToken: String) {
        rpc("withdraw_player", buildJsonObject { put("p_withdraw_token", withdrawToken) })
    }

    override suspend fun uploadPhoto(bytes: ByteArray): String = try {
        val path = "players/${UUID.randomUUID()}.jpg"
        val bucket = supabase.storage.from("player-photos")
        bucket.upload(path, bytes) { contentType = io.ktor.http.ContentType.Image.JPEG }
        bucket.publicUrl(path)
    } catch (e: Exception) { throw Exception("Photo upload failed: ${e.message?.lineSequence()?.firstOrNull()}", e) }

    // ------------------------------------------------------------------ referee: matches

    override fun observeMyMatches(): Flow<List<Match>> = liveQuery(listOf("matches")) {
        val uid = supabase.auth.currentUserOrNull()?.id ?: throw Exception("Please log in")
        // Row-level security already limits this to: my matches, matches I assist, and (admins) everything
        supabase.from("matches").select { order("created_at", Order.DESCENDING) }.decodeList<Match>()
    }

    override suspend fun hostMatch(
        name: String, location: String, durationMinutes: Int, teamA: String, teamB: String, maxSubstitutions: Int,
        formationA: String, formationB: String, kickoffAt: kotlinx.datetime.Instant?
    ): String = rpc("host_match", buildJsonObject {
        put("p_name", name); put("p_location", location); put("p_duration", durationMinutes)
        put("p_team_a", teamA); put("p_team_b", teamB); put("p_max_subs", maxSubstitutions)
        put("p_formation_a", formationA); put("p_formation_b", formationB)
        if (kickoffAt != null) put("p_kickoff", kickoffAt.toString())
    }).trim('"')

    override suspend fun setKickoff(matchId: String, kickoffAt: kotlinx.datetime.Instant?) {
        wrap {
            supabase.from("matches").update({
                if (kickoffAt == null) setToNull("kickoff_at") else set("kickoff_at", kickoffAt.toString())
            }) { filter { eq("id", matchId) } }
        }
    }

    override suspend fun updateMatch(matchId: String, name: String, location: String, teamA: String, teamB: String, formationA: String, formationB: String) {
        wrap {
            supabase.from("matches").update({
                set("match_name", name); set("location", location)
                set("team_a_name", teamA); set("team_b_name", teamB)
                set("team_a_formation", formationA); set("team_b_formation", formationB)
            }) { filter { eq("id", matchId) } }
        }
    }

    override suspend fun deleteMatch(matchId: String) {
        wrap { supabase.from("matches").delete { filter { eq("id", matchId) } } }
    }

    @Serializable private data class SecretRow(@SerialName("join_token") val joinToken: String)

    override suspend fun joinCode(matchId: String): String? = wrap {
        supabase.from("match_secrets").select { filter { eq("match_id", matchId) } }
            .decodeList<SecretRow>().firstOrNull()?.joinToken
    }

    // ------------------------------------------------------------------ assistant referees

    override suspend fun joinAsAssistant(code: String): String =
        rpc("join_as_assistant", buildJsonObject { put("p_code", code.trim()) }).trim('"')

    override suspend fun assistantCode(matchId: String): String? =
        rpc("assistant_code", buildJsonObject { put("p_match", matchId) }).trim('"').takeIf { it.isNotBlank() && it != "null" }

    override suspend fun newAssistantCode(matchId: String): String =
        rpc("new_assistant_code", buildJsonObject { put("p_match", matchId) }).trim('"')

    override suspend fun assistants(matchId: String): List<com.dev.scorekeeper.data.model.Assistant> =
        kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(rpc("list_assistants", buildJsonObject { put("p_match", matchId) }))

    override suspend fun removeAssistant(matchId: String, userId: String) {
        rpc("remove_assistant", buildJsonObject { put("p_match", matchId); put("p_user", userId) })
    }

    override suspend fun leaveAssistant(matchId: String) { rpc("leave_assistant", buildJsonObject { put("p_match", matchId) }) }

    override suspend fun officials(matchId: String): List<com.dev.scorekeeper.data.model.Official> =
        kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(rpc("match_officials", buildJsonObject { put("p_match", matchId) }))

    // ------------------------------------------------------------------ referee: lifecycle & clock
    // Every action goes through op(): sent right away when there is signal, otherwise saved on the phone and
    // sent later, in order, with the moment it was tapped (see data/offline).

    override suspend fun setMatchStatus(matchId: String, status: MatchStatus) {
        op(matchId, OpKind.SET_STATUS, buildJsonObject { put("status", status.name) })
    }

    override suspend fun revertStatus(matchId: String) { op(matchId, OpKind.REVERT_STATUS, buildJsonObject { }) }

    override suspend fun setClock(matchId: String, seconds: Long) {
        op(matchId, OpKind.SET_CLOCK, buildJsonObject { put("seconds", seconds) })
    }

    override suspend fun setExtraTime(matchId: String, half: Int, seconds: Long) {
        op(matchId, OpKind.ADDED_TIME, buildJsonObject { put("half", half); put("seconds", seconds) })
    }

    override suspend fun startExtraTime(matchId: String, minutesPerHalf: Int) {
        op(matchId, OpKind.START_EXTRA_TIME, buildJsonObject { put("minutes", minutesPerHalf) })
    }

    @Serializable private data class AdminRow(@SerialName("is_admin") val isAdmin: Boolean = false)

    private var adminCache: Pair<String, Boolean>? = null
    override suspend fun isAdmin(): Boolean {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return false
        adminCache?.takeIf { it.first == uid }?.let { return it.second }
        val admin = runCatching {
            supabase.from("profiles").select { filter { eq("id", uid) } }.decodeList<AdminRow>().firstOrNull()?.isAdmin == true
        }.getOrDefault(false)
        adminCache = uid to admin
        return admin
    }

    override suspend fun cancelMatch(matchId: String) { op(matchId, OpKind.CANCEL_MATCH, buildJsonObject { }) }

    override suspend fun finishAsDraw(matchId: String) { op(matchId, OpKind.FINISH_AS_DRAW, buildJsonObject { }) }

    // ------------------------------------------------------------------ referee: roster

    override suspend fun addPlayer(
        matchId: String, side: TeamSide, name: String, number: Int, position: String,
        photoUrl: String?, substitute: Boolean, captain: Boolean
    ) {
        wrap {
            supabase.from("players").insert(buildJsonObject {
                put("match_id", matchId); put("side", side.name); put("name", name); put("jersey_number", number)
                put("position", position); put("photo_url", photoUrl); put("is_substitute", substitute); put("is_captain", captain)
            })
        }
    }

    override suspend fun movePlayer(playerId: String, side: TeamSide, position: String, substitute: Boolean) {
        wrap {
            supabase.from("players").update({
                set("side", side.name); set("position", position); set("is_substitute", substitute)
            }) { filter { eq("id", playerId) } }
        }
    }

    override suspend fun removePlayer(playerId: String) {
        wrap { supabase.from("players").delete { filter { eq("id", playerId) } } }
    }

    // ------------------------------------------------------------------ referee: events

    override suspend fun addGoal(matchId: String, side: TeamSide, playerId: String?, playerName: String?, assistId: String?, assistName: String?, ownGoal: Boolean) {
        op(matchId, OpKind.GOAL, buildJsonObject {
            put("side", side.name); put("player_name", playerName); put("own_goal", ownGoal)
            put("player_id", playerId); put("assist_id", assistId); put("assist_name", assistName)
        })
    }

    override suspend fun addCard(matchId: String, side: TeamSide, card: CardType, playerId: String?, playerName: String?) {
        op(matchId, OpKind.CARD, buildJsonObject {
            put("side", side.name); put("card", card.name); put("player_name", playerName); put("player_id", playerId)
        })
    }

    override suspend fun addSubstitution(matchId: String, side: TeamSide, inId: String?, inName: String, outId: String?, outName: String) {
        op(matchId, OpKind.SUB, buildJsonObject {
            put("side", side.name); put("in", inName); put("out", outName); put("in_id", inId); put("out_id", outId)
        })
    }

    override suspend fun addSave(matchId: String, side: TeamSide, playerId: String?, playerName: String?) {
        op(matchId, OpKind.SAVE, buildJsonObject { put("side", side.name); put("player_id", playerId); put("player_name", playerName) })
    }

    override suspend fun deleteEvent(matchId: String, kind: EventKind, eventId: String) {
        // an event id only exists once the server has it; reverting an unsynced action is done by cancelling it in the queue
        op(matchId, OpKind.DELETE_EVENT, buildJsonObject { put("kind", kind.key); put("event", eventId) })
    }

    override suspend fun addPenaltyKick(matchId: String, side: TeamSide, isGoal: Boolean, playerName: String?) {
        op(matchId, OpKind.PENALTY, buildJsonObject { put("side", side.name); put("is_goal", isGoal); put("player_name", playerName) })
    }

    /**
     * Sends a referee action. With signal it is applied immediately. Without signal (or if the server is busy) it is
     * saved on the phone and sent later, in order. A rule violation ("goals only while live") is reported right away.
     * The same operation id is used for the immediate try and the queued copy, so the server applies it only once.
     */
    private suspend fun op(matchId: String, kind: String, args: JsonObject) {
        val uid = api.currentUserId() ?: throw Exception("Please log in")
        val opId = UUID.randomUUID().toString()
        val tappedAt = sync.serverNowMillis()
        val waiting = sync.queue.ops.value.any { it.userId == uid }         // keep order: never jump the queue
        if (!waiting) {
            try {
                withTimeout(IMMEDIATE_TIMEOUT_MS) { api.send(opId, matchId, kind, args, atMillis = null) }
                return
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                if (!isTransientFailure(e)) {
                    throw Exception(e.message?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: "Action failed", e)
                }
            }
        }
        sync.queue.add(QueuedOp(opId, uid, matchId, kind, args, tappedAt))
        sync.kick()
    }

    private suspend fun <T> wrap(block: suspend () -> T): T = try {
        block()
    } catch (e: Exception) {
        val first = e.message?.lineSequence()?.firstOrNull { it.isNotBlank() }
        throw Exception(
            if (first?.contains("players_unique_number") == true) "That jersey number is already used in that team" else first ?: "Action failed", e
        )
    }

    private suspend fun rpc(function: String, params: JsonObject): String = try {
        supabase.postgrest.rpc(function, params).data
    } catch (e: Exception) {
        // Surface the rule message raised by the SQL function (e.g. "Substitution limit (5) reached").
        throw Exception(e.message?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: "Action failed", e)
    }
}
