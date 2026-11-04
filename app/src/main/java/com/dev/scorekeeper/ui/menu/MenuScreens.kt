package com.dev.scorekeeper.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.dev.scorekeeper.data.AppSettings
import com.dev.scorekeeper.data.model.MatchStatus
import com.dev.scorekeeper.data.repository.AuthRepository
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.DefaultAvatar
import com.dev.scorekeeper.ui.common.ScreenScaffold
import com.dev.scorekeeper.ui.common.rememberNow
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.White
import com.dev.scorekeeper.ui.viewer.HomeViewModel
import com.dev.scorekeeper.ui.viewer.MatchCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MenuViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val settings: AppSettings
) : ViewModel() {
    private val _email = MutableStateFlow(auth.currentUserEmail())
    val email: StateFlow<String?> = _email
    val demoMode: StateFlow<Boolean> = settings.demoMode
    val darkTheme: StateFlow<Boolean> = settings.darkTheme
    fun setDarkTheme(dark: Boolean) = settings.setDarkTheme(dark)

    fun refresh() { _email.value = auth.currentUserEmail() }
    fun setDemo(on: Boolean) = settings.setDemoMode(on)
    fun logout() = viewModelScope.launch { auth.logoutReferee(); _email.value = null }
}

@Composable
private fun Pill(text: String, filled: Boolean = true, onClick: () -> Unit) {
    Text(
        text, color = if (filled) Black else White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
            .background(if (filled) White else Black, RoundedCornerShape(50))
            .then(if (filled) Modifier else Modifier.background(Black))
            .clickable(onClick = onClick).padding(vertical = 14.dp)
    )
}

@Composable
fun ProfileScreen(navController: NavController, vm: MenuViewModel = hiltViewModel()) {
    val email by vm.email.collectAsState()
    ScreenScaffold("Profile", { navController.popBackStack() }) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Spacer(Modifier.height(16.dp))
            DefaultAvatar(96.dp)
            Text(if (email != null) "Referee" else "Guest", color = White, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text(email ?: "You're browsing as a guest. Viewing scores needs no account.", color = GreyText, fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            if (email == null) {
                Pill("Log in to host matches") { navController.navigate(AppRoutes.Auth.route) }
            } else {
                Pill("Referee dashboard") { navController.navigate(AppRoutes.RefereeDashboard.route) }
                Pill("Log out", filled = false) { vm.logout() }
            }
        }
    }
}

@Composable
fun PastMatchesScreen(navController: NavController, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    val past = state.matches.filter { it.status == MatchStatus.FINISHED }
    val now by rememberNow(active = false)
    ScreenScaffold("Saved & past matches", { navController.popBackStack() }) {
        if (past.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.loading) com.dev.scorekeeper.ui.common.FootballLoader() else Text("No finished matches yet.", color = GreyText, fontSize = 15.sp)
            }
        } else {
            LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("Saving favourites is coming soon. Finished matches are listed here.", color = GreyText, fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 4.dp))
                }
                items(past, key = { it.id }) { m -> MatchCard(m, now) { navController.navigate(AppRoutes.MatchDetails.createRoute(m.id)) } }
            }
        }
    }
}

@Composable
fun SettingsScreen(navController: NavController, vm: MenuViewModel = hiltViewModel()) {
    val demo by vm.demoMode.collectAsState()
    ScreenScaffold("Settings", { navController.popBackStack() }) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Demo mode", color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Show simulated matches (one is live and updates every few seconds). Works offline.", color = GreyText, fontSize = 13.sp)
                }
                Switch(
                    checked = demo, onCheckedChange = vm::setDemo,
                    colors = SwitchDefaults.colors(checkedThumbColor = Black, checkedTrackColor = White,
                        uncheckedThumbColor = White, uncheckedTrackColor = Black, uncheckedBorderColor = GreyText)
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
            val dark by vm.darkTheme.collectAsState()
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Theme", color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Choose how the app looks.", color = GreyText, fontSize = 13.sp)
                com.dev.scorekeeper.ui.common.SlidingToggle(
                    options = listOf("White on black", "Black on white"),
                    selectedIndex = if (dark) 0 else 1,
                    onSelect = { vm.setDarkTheme(it == 0) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
        }
    }
}

@Composable
fun AboutScreen(navController: NavController) {
    ScreenScaffold("About us", { navController.popBackStack() }) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("ScoreKeeper", color = White, fontSize = 28.sp, fontWeight = FontWeight.Black)
            Text("Live scores for local football.", color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                "Anyone can follow a match live, no account needed. Referees sign in to host a match and run it end to end: " +
                    "kick-off, goals, cards, substitutions, half time, added time and penalty shoot-outs, following the standard rules of football.",
                color = GreyText, fontSize = 15.sp, lineHeight = 22.sp
            )
            Text("Version 1.0", color = GreyText, fontSize = 13.sp)
        }
    }
}
