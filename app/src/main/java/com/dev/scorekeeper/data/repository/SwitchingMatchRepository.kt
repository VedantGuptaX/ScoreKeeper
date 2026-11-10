package com.dev.scorekeeper.data.repository

import com.dev.scorekeeper.data.AppSettings
import com.dev.scorekeeper.data.model.Match
import com.dev.scorekeeper.data.model.MatchDetail
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import javax.inject.Inject
import javax.inject.Singleton

/** Viewer reads follow the "Demo mode" setting; referee writes always go to the real backend. */
@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchingMatchRepository @Inject constructor(
    private val real: MatchRepositoryImpl,
    private val demo: DemoMatchRepository,
    private val settings: AppSettings
) : MatchRepository by real {

    override fun observeMatches(): Flow<List<Match>> =
        settings.demoMode.flatMapLatest { if (it) demo.observeMatches() else real.observeMatches() }

    override fun observeLatestEvents(): Flow<Map<String, com.dev.scorekeeper.data.model.LatestEvent>> =
        settings.demoMode.flatMapLatest { if (it) demo.observeLatestEvents() else real.observeLatestEvents() }

    override fun observeMatchDetail(matchId: String): Flow<MatchDetail> =
        settings.demoMode.flatMapLatest { if (it) demo.observeMatchDetail(matchId) else real.observeMatchDetail(matchId) }
}
