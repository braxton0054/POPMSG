package com.example.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.MmsAttachment
import com.example.data.OutgoingMmsAttachment
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun MmsAttachmentBubbleContent(
    attachments: List<MmsAttachment>,
    isOutgoing: Boolean,
    accentColor: Color,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        attachments.forEach { att ->
            when {
                att.isImage && !att.uriString.isNullOrBlank() -> {
                    MmsImageThumbnail(
                        uriString = att.uriString,
                        mimeType = att.mimeType,
                        fileName = att.fileName,
                        onError = onError
                    )
                }
                att.isAudio && !att.uriString.isNullOrBlank() -> {
                    MmsAudioPlayerRow(
                        uriString = att.uriString,
                        fileName = att.fileName ?: "Audio message",
                        isOutgoing = isOutgoing,
                        accentColor = accentColor,
                        onError = onError
                    )
                }
            }
        }
    }
}

@Composable
private fun MmsImageThumbnail(
    uriString: String,
    mimeType: String,
    fileName: String?,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(uriString) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uriString) { mutableStateOf(false) }

    LaunchedEffect(uriString) {
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(uriString)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                var sample = 1
                while (bounds.outWidth / sample > 720 || bounds.outHeight / sample > 720) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()
        }
        bitmap = decoded
        failed = decoded == null
    }

    val openViewer: () -> Unit = {
        runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(uriString), mimeType.ifBlank { "image/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(viewIntent)
        }.onFailure {
            onError("No app available to open this image")
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = fileName ?: "MMS photo",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .widthIn(min = 140.dp, max = 240.dp)
                .heightIn(min = 100.dp, max = 240.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = openViewer)
                .testTag("mms_image_attachment")
        )
    } else if (failed) {
        Surface(
            shape = RoundedCornerShape(PopRadius.card),
            color = PopThemeTokens.colors.surfaceHigh,
            modifier = Modifier
                .clickable(onClick = openViewer)
                .testTag("mms_image_fallback")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PopSpacing.md, vertical = PopSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PopSpacing.xs)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = "MMS image",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = fileName ?: "Image (tap to open)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MmsAudioPlayerRow(
    uriString: String,
    fileName: String,
    isOutgoing: Boolean,
    accentColor: Color,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    var isPlaying by remember(uriString) { mutableStateOf(false) }
    var durationMs by remember(uriString) { mutableIntStateOf(0) }
    var positionMs by remember(uriString) { mutableIntStateOf(0) }
    var player by remember(uriString) { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(uriString) {
        onDispose {
            runCatching {
                player?.stop()
                player?.release()
            }
            player = null
        }
    }

    LaunchedEffect(isPlaying, player) {
        while (isPlaying) {
            val mp = player ?: break
            positionMs = runCatching { mp.currentPosition }.getOrDefault(0)
            delay(250L)
        }
    }

    val tint = if (isOutgoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val trackBg = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f)
    } else {
        accentColor.copy(alpha = 0.20f)
    }
    val trackFg = if (isOutgoing) MaterialTheme.colorScheme.onPrimary else accentColor
    val progress = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    Row(
        modifier = Modifier
            .widthIn(min = 180.dp, max = 250.dp)
            .clip(RoundedCornerShape(PopRadius.card))
            .background(
                if (isOutgoing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surface
            )
            .padding(horizontal = PopSpacing.sm, vertical = PopSpacing.xs)
            .testTag("mms_audio_player"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PopSpacing.sm)
    ) {
        IconButton(
            onClick = {
                val active = player
                if (active != null && isPlaying) {
                    runCatching { active.pause() }
                    isPlaying = false
                } else if (active != null) {
                    runCatching { active.start() }
                        .onSuccess { isPlaying = true }
                        .onFailure { onError("Unable to play audio clip") }
                } else {
                    runCatching {
                        val mp = MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build()
                            )
                            setDataSource(context, Uri.parse(uriString))
                            prepare()
                            setOnCompletionListener {
                                isPlaying = false
                                positionMs = 0
                            }
                            start()
                        }
                        durationMs = mp.duration.coerceAtLeast(1)
                        player = mp
                        isPlaying = true
                    }.onFailure {
                        onError("Could not play audio attachment")
                    }
                }
            },
            modifier = Modifier
                .size(48.dp)
                .testTag("mms_audio_play_button")
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (isOutgoing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                        else accentColor.copy(alpha = 0.16f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause audio" else "Play audio",
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = fileName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { progress },
                color = trackFg,
                trackColor = trackBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
            )
            if (durationMs > 0) {
                val curSec = positionMs / 1000
                val totSec = durationMs / 1000
                Text(
                    text = "%d:%02d / %d:%02d".format(curSec / 60, curSec % 60, totSec / 60, totSec % 60),
                    style = MaterialTheme.typography.bodySmall,
                    color = tint.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
fun PendingMmsAttachmentStrip(
    attachments: List<OutgoingMmsAttachment>,
    accentColor: Color,
    onRemove: (OutgoingMmsAttachment) -> Unit,
    modifier: Modifier = Modifier
) {
    if (attachments.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        attachments.forEach { att ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                modifier = Modifier
                    .border(1.dp, accentColor.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .testTag("mms_pending_chip")
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (att.mimeType.startsWith("audio/")) {
                            Icons.Rounded.Audiotrack
                        } else {
                            Icons.Rounded.Image
                        },
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = att.fileName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 120.dp)
                    )
                    IconButton(onClick = { onRemove(att) }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Remove attachment",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
