package com.dev.scorekeeper.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.scorekeeper.ui.common.DefaultAvatar
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.Hairline
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White

enum class MenuItem(val label: String) {
    HOST("Host a match"), JOIN("Join a match (players)"), PROFILE("Profile"), PAST("Saved & past matches"), SETTINGS("Settings"), ABOUT("About us")
}

/** Controls opened from the avatar on the home header. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuSheet(email: String?, onSelect: (MenuItem) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceDark,
        contentColor = White
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                DefaultAvatar(56.dp)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(if (email != null) "Referee" else "Guest", color = White, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    Text(email ?: "Sign in to host matches", color = GreyText, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
            MenuItem.values().forEach { item ->
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(item) }.padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(item.label, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("›", color = GreyText, fontSize = 22.sp)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
            }
        }
    }
}
