package com.dev.scorekeeper.ui.menu

import android.util.Patterns
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.dev.scorekeeper.data.feedback.FeedbackRepository
import com.dev.scorekeeper.data.repository.AuthRepository
import com.dev.scorekeeper.ui.common.AppField
import com.dev.scorekeeper.ui.common.PrimaryButton
import com.dev.scorekeeper.ui.common.ScreenScaffold
import com.dev.scorekeeper.ui.common.friendlyError
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.LiveRed
import com.dev.scorekeeper.ui.theme.White
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

const val FEEDBACK_MAX_LENGTH = 2000

/** Opens this app's store page, in the Play Store app if there is one, otherwise in the browser. */
private fun openStorePage(context: android.content.Context) {
    val id = context.packageName
    val intent = { uri: String -> android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
    runCatching { context.startActivity(intent("market://details?id=$id")) }
        .onFailure { runCatching { context.startActivity(intent("https://play.google.com/store/apps/details?id=$id")) } }
}

data class FeedbackState(
    val email: String = "",
    val rating: Int = 0,          // 0 = not chosen yet
    val message: String = "",
    val sending: Boolean = false,
    val sent: Boolean = false,
    val error: String? = null
) {
    val emailValid get() = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val canSend get() = emailValid && rating in 1..10 && message.isNotBlank() && !sending
}

@HiltViewModel
class FeedbackViewModel @Inject constructor(
    private val feedback: FeedbackRepository,
    auth: AuthRepository
) : ViewModel() {
    // Signed-in referees get their email filled in; guests type it.
    private val _state = MutableStateFlow(FeedbackState(email = auth.currentUserEmail().orEmpty()))
    val state: StateFlow<FeedbackState> = _state

    fun setEmail(v: String) = _state.update { it.copy(email = v.take(254), error = null) }
    fun setRating(v: Int) = _state.update { it.copy(rating = v, error = null) }
    fun setMessage(v: String) = _state.update { it.copy(message = v.take(FEEDBACK_MAX_LENGTH), error = null) }

    fun send() {
        val s = _state.value
        if (!s.canSend) return
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            runCatching { feedback.submit(s.email, s.rating, s.message) }
                .onSuccess { _state.update { it.copy(sending = false, sent = true) } }
                .onFailure { e -> _state.update { it.copy(sending = false, error = friendlyError(e)) } }
        }
    }
}

@Composable
fun FeedbackScreen(navController: NavController, vm: FeedbackViewModel = hiltViewModel()) {
    val s by vm.state.collectAsState()
    ScreenScaffold("Give us feedback", { navController.popBackStack() }) {
        if (s.sent) {
            Column(
                Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
            ) {
                Text("Thank you!", color = White, fontSize = 28.sp, fontWeight = FontWeight.Black)
                Text("Your feedback has been sent. It helps us make ScoreKeeper better.", color = GreyText, fontSize = 15.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                if (s.rating >= 9) {
                    // happy users are the ones to ask for a store rating
                    val context = LocalContext.current
                    Text("Enjoying ScoreKeeper?", color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    PrimaryButton("Rate the app", { openStorePage(context) })
                }
                PrimaryButton("Done", { navController.popBackStack() }, outlined = s.rating >= 9)
            }
        } else {
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Found a problem or have an idea? Tell us, we read every message.", color = GreyText, fontSize = 15.sp, lineHeight = 22.sp)

                AppField(s.email, vm::setEmail, "Your email", keyboardType = KeyboardType.Email)
                if (s.email.isNotBlank() && !s.emailValid) {
                    Text("Enter a valid email address.", color = LiveRed, fontSize = 12.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("How would you rate ScoreKeeper?", color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    RatingScale(s.rating, vm::setRating)
                    Row(Modifier.fillMaxWidth()) {
                        Text("1 = Poor", color = GreyText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(if (s.rating > 0) "${s.rating} / 10" else "Tap a number", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("10 = Excellent", color = GreyText, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    }
                }

                AppField(
                    s.message, vm::setMessage, "Describe the issue or suggestion",
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp), singleLine = false
                )
                Text("${s.message.length} / $FEEDBACK_MAX_LENGTH", color = GreyText, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())

                s.error?.let { Text(it, color = LiveRed, fontSize = 13.sp) }

                PrimaryButton(if (s.sending) "Sending…" else "Send feedback", vm::send, enabled = s.canSend)
            }
        }
    }
}

/** 1-10 as two rows of five big tap targets. Tapping the chosen number again keeps it (a rating is required). */
@Composable
private fun RatingScale(selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(1..5, 6..10).forEach { range ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                range.forEach { n ->
                    val on = n == selected
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
                            .background(if (on) White else Black)
                            .border(1.dp, White.copy(alpha = if (on) 1f else 0.45f), CircleShape)
                            .clickable { onSelect(n) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("$n", color = if (on) Black else White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}
