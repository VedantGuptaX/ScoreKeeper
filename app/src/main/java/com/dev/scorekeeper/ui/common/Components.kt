package com.dev.scorekeeper.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White

/** Default profile picture: a minimal person silhouette in a circle (no image asset needed). */
@Composable
fun DefaultAvatar(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(com.dev.scorekeeper.ui.theme.LightBlack)
            .border(1.dp, White.copy(alpha = 0.35f), CircleShape)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            drawCircle(White.copy(alpha = 0.85f), radius = w * 0.17f, center = Offset(w / 2, w * 0.38f))
            drawCircle(White.copy(alpha = 0.85f), radius = w * 0.31f, center = Offset(w / 2, w * 1.0f))
        }
    }
}

/**
 * Segmented toggle with a white pill that glides between options (spring animation).
 */
@Composable
fun SlidingToggle(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Optional count per option, shown as a small red pill after the label (0 or missing = none). */
    badges: List<Int> = emptyList(),
    /** Smaller text lets five options fit on a narrow phone. */
    fontSize: androidx.compose.ui.unit.TextUnit = 13.sp
) {
    BoxWithConstraints(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(50))
            .background(SurfaceDark)
            .border(1.dp, White.copy(alpha = 0.18f), RoundedCornerShape(50))
    ) {
        val segment = maxWidth / options.size
        val offset by animateDpAsState(
            targetValue = segment * selectedIndex,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            label = "toggle_offset"
        )
        Box(
            Modifier
                .offset(x = offset)
                .width(segment)
                .fillMaxHeight()
                .padding(3.dp)
                .background(White, RoundedCornerShape(50))
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, label ->
                val textColor by animateColorAsState(if (i == selectedIndex) Black else White, label = "toggle_text")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = textColor, fontSize = fontSize, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        val count = badges.getOrElse(i) { 0 }
                        if (count > 0) Text(
                            "$count", color = androidx.compose.ui.graphics.Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(start = 6.dp).background(com.dev.scorekeeper.ui.theme.LiveRed, RoundedCornerShape(50))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Black page with a back arrow and a bold title; used by the menu screens. */
@Composable
fun ScreenScaffold(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(Black).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = White, fontSize = 32.sp, modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 12.dp))
            Text(title, color = White, fontSize = 20.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            actions()
            androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
        content()
    }
}

/** Small pulsing red dot for live matches. */
@Composable
fun LiveDot(modifier: Modifier = Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "live_dot")
    val alpha by t.animateFloat(
        1f, 0.15f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "live_dot_alpha"
    )
    Box(modifier.size(8.dp).clip(CircleShape).background(com.dev.scorekeeper.ui.theme.LiveRed.copy(alpha = alpha)))
}
