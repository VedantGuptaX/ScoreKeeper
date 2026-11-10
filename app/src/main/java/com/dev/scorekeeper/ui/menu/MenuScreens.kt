package com.dev.scorekeeper.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.size
import com.dev.scorekeeper.ui.theme.SurfaceDark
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
import com.dev.scorekeeper.ui.theme.GreyDim
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
    private val settings: AppSettings,
    private val followRepo: com.dev.scorekeeper.data.push.FollowRepository,
    private val accessRepo: com.dev.scorekeeper.data.access.AccessRequestRepository
) : ViewModel() {
    /** Only signed-in accounts can ask for an invite-only feature; guests have no identity to approve. */
    val signedIn: Boolean get() = auth.isRefereeLoggedIn()

    private val _accessRequest = MutableStateFlow<com.dev.scorekeeper.data.access.AccessRequest?>(null)
    /** The signed-in account's latest request for demo mode (null = never asked, or unknown while offline). */
    val accessRequest: StateFlow<com.dev.scorekeeper.data.access.AccessRequest?> = _accessRequest

    init {
        // opening Settings picks up an approval that happened since the app started, and the request's current status
        if (signedIn) viewModelScope.launch {
            runCatching { auth.refreshExperimentalAccess() }
            runCatching { accessRepo.latest(com.dev.scorekeeper.data.ExperimentalAccess.DEMO_MODE) }.onSuccess { _accessRequest.value = it }
        }
    }

    /** [done] gets null on success or a message to show. */
    fun requestDemoAccess(reason: String, description: String, done: (String?) -> Unit) {
        viewModelScope.launch {
            done(runCatching { accessRepo.request(com.dev.scorekeeper.data.ExperimentalAccess.DEMO_MODE, reason, description) }
                .onSuccess { _accessRequest.value = com.dev.scorekeeper.data.access.AccessRequest(status = "pending", reason = reason.trim()) }
                .exceptionOrNull()?.let { com.dev.scorekeeper.ui.common.friendlyError(it, "Couldn't send your request. Please try again.") })
        }
    }

    /** Alert kinds switched off (goal, card, status, match). */
    val alertsOff: StateFlow<Set<String>> = followRepo.alertsOff
    /** [done] gets null on success or a short error text. */
    fun setAlert(kind: String, on: Boolean, done: (String?) -> Unit) {
        viewModelScope.launch {
            done(runCatching { followRepo.setAlert(kind, on) }.exceptionOrNull()?.let {
                com.dev.scorekeeper.ui.common.friendlyError(it, "Couldn't change this alert")
            })
        }
    }

    private val _email = MutableStateFlow(auth.currentUserEmail())
    val email: StateFlow<String?> = _email
    val demoMode: StateFlow<Boolean> = settings.demoMode
    /** True only for accounts that were granted demo mode (invite only). */
    val demoAvailable: StateFlow<Boolean> = settings.demoModeAvailable
    val darkTheme: StateFlow<Boolean> = settings.darkTheme
    fun setDarkTheme(dark: Boolean) = settings.setDarkTheme(dark)
    val silentNotifications: StateFlow<Boolean> = settings.silentNotifications
    fun setSilentNotifications(silent: Boolean) = settings.setSilentNotifications(silent)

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
    val silent by vm.silentNotifications.collectAsState()
    val dark by vm.darkTheme.collectAsState()
    ScreenScaffold("Settings", { navController.popBackStack() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)) {
            SettingsLabel("NOTIFICATIONS")
            SettingsGroup {
                SettingRow(
                    Icons.Outlined.NotificationsOff, "Silent notifications",
                    "Alerts still arrive, but muted: no sound, vibration or pop-up. Slide down to see them."
                ) { SettingSwitch(silent, vm::setSilentNotifications) }
            }

            SettingsLabel("ALERTS YOU GET")
            val off by vm.alertsOff.collectAsState()
            val context = androidx.compose.ui.platform.LocalContext.current
            fun change(kind: String, on: Boolean) = vm.setAlert(kind, on) { err ->
                if (err != null) android.widget.Toast.makeText(context, err, android.widget.Toast.LENGTH_LONG).show()
            }
            SettingsGroup {
                SettingRow(Icons.Outlined.SportsSoccer, "Goals", "When a goal is scored.") { SettingSwitch("goal" !in off) { change("goal", it) } }
                SettingDivider()
                SettingRow(Icons.Outlined.Style, "Cards", "Yellow and red cards.") { SettingSwitch("card" !in off) { change("card", it) } }
                SettingDivider()
                SettingRow(Icons.Outlined.Flag, "Kick-off and full time", "Kick-off, half time, full time and penalties.") { SettingSwitch("status" !in off) { change("status", it) } }
                SettingDivider()
                SettingRow(Icons.Outlined.Event, "New matches and reminders", "A new match for a team or player you follow, and a reminder before kick-off.") { SettingSwitch("match" !in off) { change("match", it) } }
            }
            Text("These apply to the matches, teams and players you follow.", color = GreyText, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, top = 8.dp))

            SettingsLabel("WIDGET")
            SettingsGroup {
                SettingRow(Icons.Outlined.Widgets, "Home-screen widget", "The live score of a match you follow, on your home screen.") {
                    Text(
                        "Add", color = White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, White.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .clickable { addWidget(context) }.padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }

            SettingsLabel("APPEARANCE")
            SettingsGroup {
                SettingRow(Icons.Outlined.DarkMode, "Theme", "Choose how the app looks.") {}
                com.dev.scorekeeper.ui.common.SlidingToggle(
                    options = listOf("White on black", "Black on white"),
                    selectedIndex = if (dark) 0 else 1,
                    onSelect = { vm.setDarkTheme(it == 0) },
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                )
            }

            // invite only: granted accounts get the real switch; other signed-in accounts get a locked one that asks for access
            val demoAvailable by vm.demoAvailable.collectAsState()
            val request by vm.accessRequest.collectAsState()
            var asking by remember { mutableStateOf(false) }
            if (demoAvailable) {
                SettingsLabel("EXPERIMENTAL FEATURES")
                SettingsGroup {
                    SettingRow(Icons.Outlined.Science, "Demo mode", "Invite only. Shows simulated matches for testing. Works offline.") { SettingSwitch(demo, vm::setDemo) }
                }
            } else if (vm.signedIn) {
                val pending = request?.status == "pending"
                SettingsLabel("EXPERIMENTAL FEATURES")
                SettingsGroup {
                    SettingRow(
                        Icons.Outlined.Science, "Demo mode",
                        when (request?.status) {
                            "pending" -> "Invite only. Your request was sent and is waiting for review."
                            "approved" -> "Approved. Connect to the internet and reopen Settings to switch it on."
                            "denied" -> "Your request was declined" + (request?.adminNote?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "") + ". Tap the switch to ask again."
                            "revoked" -> "Access was withdrawn. Tap the switch to ask again."
                            else -> "Invite only. Tap the switch to ask for access."
                        }
                    ) {
                        Switch(
                            checked = false, onCheckedChange = { if (!pending) asking = true }, enabled = !pending,
                            colors = SwitchDefaults.colors(uncheckedThumbColor = White, uncheckedTrackColor = Black, uncheckedBorderColor = GreyText,
                                disabledUncheckedThumbColor = GreyText, disabledUncheckedTrackColor = Black, disabledUncheckedBorderColor = GreyDim)
                        )
                    }
                }
            }
            if (asking) RequestAccessDialog(onClose = { asking = false }, onSend = vm::requestDemoAccess)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Pop-up asking why someone wants an invite-only feature. The request goes to the admin, who approves it in the dashboard. */
@Composable
private fun RequestAccessDialog(onClose: () -> Unit, onSend: (String, String, (String?) -> Unit) -> Unit) {
    var reason by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    com.dev.scorekeeper.ui.common.AppDialog(
        "Request access", if (busy) "Sending…" else "Send request", onClose,
        {
            busy = true; error = null
            onSend(reason, description) { err ->
                busy = false
                if (err == null) {
                    android.widget.Toast.makeText(context, "Request sent. We will review it.", android.widget.Toast.LENGTH_LONG).show()
                    onClose()
                } else error = err
            }
        },
        confirmEnabled = !busy && com.dev.scorekeeper.data.ExperimentalAccess.requestValid(reason, description)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Demo mode is invite only. Tell us why you would like access and we will review it.", color = GreyText, fontSize = 13.sp, lineHeight = 18.sp)
            com.dev.scorekeeper.ui.common.AppField(reason, { reason = it.take(100) }, "Reason (for example: testing)")
            com.dev.scorekeeper.ui.common.AppField(
                description, { description = it.take(1000) }, "Why do you want access?",
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp), singleLine = false
            )
            error?.let { Text(it, color = com.dev.scorekeeper.ui.theme.LiveRed, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun SettingsLabel(text: String) {
    Text(text, color = GreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 6.dp, top = 20.dp, bottom = 8.dp))
}

/** Rounded block that holds one or more setting rows. */
@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(SurfaceDark).border(1.dp, Hairline, shape)) { content() }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, description: String, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Hairline), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = White, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(description, color = GreyText, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
        }
        trailing()
    }
}

/** Asks Android to pin the widget to the home screen (Android 8+); older phones are told how to add it by hand. */
private fun addWidget(context: android.content.Context) {
    val manager = android.appwidget.AppWidgetManager.getInstance(context)
    if (android.os.Build.VERSION.SDK_INT >= 26 && manager.isRequestPinAppWidgetSupported) {
        manager.requestPinAppWidget(android.content.ComponentName(context, com.dev.scorekeeper.widget.ScoreWidgetProvider::class.java), null, null)
    } else {
        android.widget.Toast.makeText(context, "Press and hold your home screen, tap Widgets, then choose ScoreKeeper.", android.widget.Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun SettingDivider() = Box(Modifier.fillMaxWidth().padding(start = 62.dp).height(1.dp).background(Hairline))

@Composable
private fun SettingSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = Switch(
    checked = checked, onCheckedChange = onChange,
    colors = SwitchDefaults.colors(checkedThumbColor = Black, checkedTrackColor = White,
        uncheckedThumbColor = White, uncheckedTrackColor = Black, uncheckedBorderColor = GreyText)
)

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
            Spacer(Modifier.height(6.dp))
            Pill("Give us feedback") { navController.navigate(AppRoutes.Feedback.route) }
            Text("Version 1.0", color = GreyText, fontSize = 13.sp)
        }
    }
}
