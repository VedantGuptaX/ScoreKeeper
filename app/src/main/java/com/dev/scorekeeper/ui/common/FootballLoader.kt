package com.dev.scorekeeper.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.White

/** A white football (Material "sports soccer" ball) that spins forever. */
@Composable
fun FootballLoader(size: Dp = 64.dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "football")
    val angle by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1400, easing = LinearEasing), RepeatMode.Restart),
        label = "football_angle"
    )
    Icon(
        imageVector = Icons.Filled.SportsSoccer,
        contentDescription = "Loading",
        tint = White,
        modifier = modifier.size(size).rotate(angle)
    )
}

/** Centered loader with an optional caption, for full-screen loading states. */
@Composable
fun FootballLoading(caption: String? = null, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FootballLoader(size = 72.dp)
            if (caption != null) {
                Spacer(Modifier.height(16.dp))
                Text(caption, color = GreyText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
