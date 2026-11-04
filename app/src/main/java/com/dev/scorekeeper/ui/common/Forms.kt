package com.dev.scorekeeper.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.dev.scorekeeper.data.model.Formation
import com.dev.scorekeeper.ui.theme.Black
import com.dev.scorekeeper.ui.theme.GreyText
import com.dev.scorekeeper.ui.theme.SurfaceDark
import com.dev.scorekeeper.ui.theme.White
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@Composable
fun AppField(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth(),
    keyboardType: KeyboardType = KeyboardType.Text, singleLine: Boolean = true
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier,
        label = { Text(label, color = GreyText) }, singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = White, unfocusedBorderColor = White.copy(alpha = 0.45f), cursorColor = White,
            focusedTextColor = White, unfocusedTextColor = White, focusedLabelColor = White, unfocusedLabelColor = GreyText
        )
    )
}

/** White pill button; [outlined] gives the black version with a white border. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier.fillMaxWidth(), enabled: Boolean = true, outlined: Boolean = false) {
    val shape = RoundedCornerShape(50)
    Text(
        text, color = if (outlined) White else Black, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
        modifier = modifier
            .clip(shape)
            .background(if (outlined) Black else White.copy(alpha = if (enabled) 1f else 0.35f))
            .then(if (outlined) Modifier.border(1.dp, White.copy(alpha = if (enabled) 0.7f else 0.25f), shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 16.dp)
    )
}

@Composable
fun <T> DropdownField(label: String, selectedText: String, options: List<T>, optionLabel: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, White.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .clickable { open = true }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, color = GreyText, fontSize = 11.sp)
                Text(selectedText.ifBlank { "Choose…" }, color = if (selectedText.isBlank()) GreyText else White, fontSize = 16.sp)
            }
            Text("▾", color = GreyText, fontSize = 18.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = SurfaceDark) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(optionLabel(o), color = White) }, onClick = { open = false; onSelect(o) })
            }
        }
    }
}

/**
 * Pick the number of players first, then one of the formations that fit that number.
 * The two dropdowns sit next to each other.
 */
@Composable
fun FormationPicker(teamLabel: String, formation: String, onChange: (String) -> Unit) {
    val count = Formation.players(formation).coerceIn(5, 11)
    Column(Modifier.fillMaxWidth()) {
        Text(teamLabel, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            DropdownField(
                "Players", "$count", Formation.SIZES, { "$it players" },
                { n -> onChange(Formation.forCount(n).first()) }, Modifier.weight(0.42f)
            )
            DropdownField("Formation", formation, Formation.forCount(count), { it }, onChange, Modifier.weight(0.58f))
        }
    }
}

/** Photo (from URL) or initials in a circle. */
@Composable
fun PlayerAvatar(photoUrl: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    if (!photoUrl.isNullOrBlank()) {
        AsyncImage(
            model = photoUrl, contentDescription = name, contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(CircleShape).background(SurfaceDark).border(1.dp, White.copy(alpha = 0.5f), CircleShape)
        )
    } else {
        TeamBadge(name = name.ifBlank { "?" }, size = size, modifier = modifier)
    }
}

/** Themed dialog with Cancel / confirm. */
@Composable
fun AppDialog(
    title: String, confirmText: String, onDismiss: () -> Unit, onConfirm: () -> Unit,
    confirmEnabled: Boolean = true, content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = SurfaceDark, titleContentColor = White, textContentColor = White,
        title = { Text(title, fontWeight = FontWeight.Black) },
        text = { Column(verticalArrangementSpacing()) { content() } },
        confirmButton = { TextButton(onClick = onConfirm, enabled = confirmEnabled) { Text(confirmText, color = if (confirmEnabled) White else GreyText, fontWeight = FontWeight.ExtraBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = GreyText) } }
    )
}

private fun verticalArrangementSpacing() = Modifier.width(280.dp).padding(top = 4.dp)

/**
 * Returns a function that opens the system photo picker; the chosen image is downscaled to
 * ~800px JPEG (small, fast uploads) and delivered as bytes.
 */
@Composable
fun rememberPhotoPicker(onPicked: (ByteArray) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { compressImage(context, uri) }.getOrNull() }
            if (bytes != null) onPicked(bytes)
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

private fun compressImage(context: Context, uri: Uri, maxSide: Int = 800): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
    val bmp = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("Can't read image")
    val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
    val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
    return ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}
