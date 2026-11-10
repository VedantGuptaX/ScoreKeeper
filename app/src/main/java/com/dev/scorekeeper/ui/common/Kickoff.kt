package com.dev.scorekeeper.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.White
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

/** "Today 17:30", "Tomorrow 09:00", "Thu 14:00", in the phone's time zone. */
fun kickoffLabel(at: Instant, now: Instant = Clock.System.now()): String {
    val zone = TimeZone.currentSystemDefault()
    val local = at.toLocalDateTime(zone)
    val today = now.toLocalDateTime(zone).date
    val day = when (local.date) {
        today -> "Today"
        today.plus(1, DateTimeUnit.DAY) -> "Tomorrow"
        today.minus(1, DateTimeUnit.DAY) -> "Yesterday"
        else -> local.date.dayOfWeek.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
    }
    return "$day ${"%02d:%02d".format(local.hour, local.minute)}"
}

/** Just the clock time, "17:30". */
fun kickoffClock(at: Instant): String {
    val local = at.toLocalDateTime(TimeZone.currentSystemDefault())
    return "%02d:%02d".format(local.hour, local.minute)
}

/** A length of time in words, at most two units: "2 hours 10 minutes", "40 minutes", "1 day 3 hours". */
fun inWords(d: Duration): String {
    fun p(n: Long, w: String) = "$n $w" + if (n == 1L) "" else "s"
    val days = d.inWholeDays; val hours = d.inWholeHours % 24; val minutes = d.inWholeMinutes % 60
    return when {
        days > 0 -> p(days, "day") + if (hours > 0) " " + p(hours, "hour") else ""
        hours > 0 -> p(hours, "hour") + if (minutes > 0) " " + p(minutes, "minute") else ""
        else -> p(maxOf(minutes, 1), "minute")
    }
}

/** "in 2 hours 10 minutes" before kick-off, "starting soon" just after it. */
fun kickoffCountdown(at: Instant, now: Instant = Clock.System.now()): String =
    if (at > now) "in ${inWords(at - now)}" else "starting soon"

/**
 * Optional kick-off time for the host and edit forms. Tap to choose Today or Tomorrow and a time; Clear removes it.
 * Nothing is sent until the form is saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KickoffField(value: Instant?, onChange: (Instant?) -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.clip(shape).border(1.dp, White.copy(alpha = 0.45f), shape).clickable { open = true }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("Kick-off time (optional)", color = GreyText, fontSize = 11.sp)
            Text(value?.let { kickoffLabel(it) } ?: "Not set", color = if (value == null) GreyText else White, fontSize = 16.sp)
        }
        if (value != null) Text(
            "Clear", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(null) }.padding(horizontal = 8.dp, vertical = 6.dp)
        ) else Text("Set", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
    if (open) {
        val zone = TimeZone.currentSystemDefault()
        val start = value ?: (Clock.System.now() + kotlin.time.Duration.parse("1h"))
        val startLocal = start.toLocalDateTime(zone)
        val tomorrowInitially = startLocal.date > Clock.System.now().toLocalDateTime(zone).date
        var tomorrow by remember { mutableStateOf(tomorrowInitially) }
        val time = rememberTimePickerState(initialHour = startLocal.hour, initialMinute = startLocal.minute, is24Hour = true)
        AppDialog(
            "Kick-off time", "Set", { open = false },
            {
                val today = Clock.System.now().toLocalDateTime(zone).date
                val date = if (tomorrow) today.plus(1, DateTimeUnit.DAY) else today
                onChange(LocalDateTime(date.year, date.monthNumber, date.dayOfMonth, time.hour, time.minute).toInstant(zone))
                open = false
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SlidingToggle(listOf("Today", "Tomorrow"), if (tomorrow) 1 else 0, { tomorrow = it == 1 }, Modifier.fillMaxWidth())
                TimeInput(
                    state = time,
                    colors = TimePickerDefaults.colors(
                        timeSelectorSelectedContainerColor = White, timeSelectorUnselectedContainerColor = Hairline,
                        timeSelectorSelectedContentColor = Black, timeSelectorUnselectedContentColor = White
                    )
                )
                Text("Followers get a reminder 15 minutes before.", color = GreyText, fontSize = 12.sp)
            }
        }
    }
}
