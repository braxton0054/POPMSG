package com.example.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.PopRadius
import com.example.ui.theme.PopSpacing
import com.example.ui.theme.PopThemeTokens
import com.example.util.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val AvatarBitmapCache = LruCache<String, ImageBitmap>(48)

/**
 * Flat accessible contact avatar with LRU-cached photo URI or high-contrast initials.
 */
@Composable
fun ContactAvatar(
    displayName: String,
    photoUri: String? = null,
    size: Dp = 44.dp,
    highlightAccent: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var photoBitmap by remember(photoUri) {
        mutableStateOf(photoUri?.let { AvatarBitmapCache.get(it) })
    }

    LaunchedEffect(photoUri) {
        if (photoUri.isNullOrBlank()) {
            photoBitmap = null
        } else {
            val cached = AvatarBitmapCache.get(photoUri)
            if (cached != null) {
                photoBitmap = cached
            } else {
                photoBitmap = withContext(Dispatchers.IO) {
                    try {
                        val uri = Uri.parse(photoUri)
                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
                        }?.also { bmp ->
                            AvatarBitmapCache.put(photoUri, bmp)
                        }
                    } catch (_: Exception) {
                        null
                    } catch (_: OutOfMemoryError) {
                        null
                    }
                }
            }
        }
    }

    val loaded = photoBitmap
    val bgColor = if (highlightAccent) {
        PopThemeTokens.colors.accentContainer
    } else {
        PopThemeTokens.colors.surfaceHigh
    }
    val fgColor = if (highlightAccent) {
        PopThemeTokens.colors.onAccentContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = displayName,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = TimeFormat.getInitials(displayName),
                style = if (size >= 64.dp) {
                    MaterialTheme.typography.headlineMedium
                } else {
                    MaterialTheme.typography.titleSmall
                },
                fontWeight = FontWeight.SemiBold,
                color = fgColor
            )
        }
    }
}

/**
 * Flat accent unread count pill.
 */
@Composable
fun UnreadCountBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    if (count <= 0) return
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = PopSpacing.sm, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary
        )
    }
}

/**
 * Small flat channel label indicating SMS or Online.
 */
@Composable
fun ChannelBadge(
    label: String,
    isOnline: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = if (isOnline) {
        PopThemeTokens.colors.accentContainer
    } else {
        PopThemeTokens.colors.surfaceHigh
    }
    val fg = if (isOnline) {
        PopThemeTokens.colors.onAccentContainer
    } else {
        PopThemeTokens.colors.textMuted
    }
    Surface(
        shape = RoundedCornerShape(PopSpacing.xs),
        color = bg,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
