package com.argos.netlite.ui.components

import android.graphics.BitmapFactory
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.argos.netlite.model.InstagramMediaSlide
import com.argos.netlite.model.ScanSettings
import com.argos.netlite.network.ArgosBackendClient
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.MonoFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class AnonMediaPayload(
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val videoUrl: String? = null,
    val isVideo: Boolean = false,
    val caption: String? = null,
    val slides: List<InstagramMediaSlide> = emptyList()
)

@Composable
fun ArgosProxiedImage(
    settings: ScanSettings,
    remoteUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    showVideoBadge: Boolean = false
) {
    var bitmap by remember(remoteUrl) { mutableStateOf<ImageBitmap?>(null) }
    var isLoading by remember(remoteUrl) { mutableStateOf(!remoteUrl.isNullOrBlank()) }

    LaunchedEffect(remoteUrl, settings.serverUrl, settings.apiToken) {
        if (remoteUrl.isNullOrBlank()) {
            bitmap = null
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val bytes = ArgosBackendClient.fetchProxiedImageBytes(settings, remoteUrl)
        bitmap = if (bytes != null) {
            withContext(Dispatchers.Default) {
                runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
            }
        } else null
        isLoading = false
    }

    Box(
        modifier = modifier.background(ArgosColors.BgElevated),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = ArgosColors.AccentCyan
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Image,
                contentDescription = contentDescription,
                tint = ArgosColors.TextMuted,
                modifier = Modifier.size(24.dp)
            )
        }

        if (showVideoBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Vídeo",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun ArgosAnonymousMediaDialog(
    settings: ScanSettings,
    media: AnonMediaPayload,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var currentIndex by remember(media) { mutableIntStateOf(0) }
    val activeSlide = media.slides.getOrNull(currentIndex)
    val activeImageUrl = activeSlide?.imageUrl ?: media.imageUrl
    val activeVideoUrl = activeSlide?.videoUrl ?: media.videoUrl
    val activeIsVideo = activeSlide?.isVideo ?: media.isVideo

    var cachedVideoFile by remember(activeVideoUrl) { mutableStateOf<File?>(null) }
    var isFetchingVideo by remember(activeVideoUrl) {
        mutableStateOf(activeIsVideo && !activeVideoUrl.isNullOrBlank())
    }
    var videoError by remember(activeVideoUrl) { mutableStateOf<String?>(null) }

    LaunchedEffect(activeVideoUrl, activeIsVideo) {
        cachedVideoFile = null
        if (activeIsVideo && !activeVideoUrl.isNullOrBlank()) {
            isFetchingVideo = true
            videoError = null
            val downloaded = ArgosBackendClient.downloadProxiedVideoToCache(settings, activeVideoUrl, context.cacheDir)
            if (downloaded == null) {
                videoError = "Não foi possível carregar o vídeo via proxy do servidor."
            }
            cachedVideoFile = downloaded
            isFetchingVideo = false
        } else {
            isFetchingVideo = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ArgosColors.BgSurface,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = ArgosColors.AccentEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Column {
                            Text(
                                text = media.title,
                                color = ArgosColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "MODO ANÔNIMO • PROXY ARGOS",
                                color = ArgosColors.AccentEmerald,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = MonoFont
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = ArgosColors.TextSecondary)
                    }
                }

                media.subtitle?.let { sub ->
                    Text(text = sub, color = ArgosColors.TextMuted, fontSize = 11.sp, fontFamily = MonoFont)
                }

                HorizontalDivider(color = ArgosColors.BorderSubtle)

                if (activeIsVideo && !activeVideoUrl.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        val vFile = cachedVideoFile
                        when {
                            isFetchingVideo -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(color = ArgosColors.AccentCyan)
                                    Text(
                                        text = "Transmitindo vídeo via servidor Argos...",
                                        color = ArgosColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            vFile != null -> {
                                AndroidView(
                                    factory = { ctx ->
                                        VideoView(ctx).apply {
                                            val controller = MediaController(ctx)
                                            controller.setAnchorView(this)
                                            setMediaController(controller)
                                            setVideoPath(vFile.absolutePath)
                                            setOnPreparedListener { mp ->
                                                mp.isLooping = true
                                                start()
                                            }
                                        }
                                    },
                                    update = { vv ->
                                        vv.setVideoPath(vFile.absolutePath)
                                        vv.start()
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            else -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!activeImageUrl.isNullOrBlank()) {
                                        ArgosProxiedImage(
                                            settings = settings,
                                            remoteUrl = activeImageUrl,
                                            contentDescription = media.title,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            text = videoError ?: "Mídia indisponível.",
                                            color = ArgosColors.AccentRose,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (!activeImageUrl.isNullOrBlank()) {
                    ArgosProxiedImage(
                        settings = settings,
                        remoteUrl = activeImageUrl,
                        contentDescription = media.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ArgosColors.BgElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Prévia de mídia não disponível para este item.",
                            color = ArgosColors.TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }

                if (media.slides.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { if (currentIndex > 0) currentIndex -= 1 },
                            enabled = currentIndex > 0
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = "Slide anterior",
                                tint = if (currentIndex > 0) ArgosColors.AccentCyan else ArgosColors.TextMuted
                            )
                        }
                        Surface(
                            color = ArgosColors.BgElevated,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "CARROSSEL ${currentIndex + 1} / ${media.slides.size}",
                                color = ArgosColors.AccentCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = MonoFont,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = { if (currentIndex < media.slides.lastIndex) currentIndex += 1 },
                            enabled = currentIndex < media.slides.lastIndex
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Próximo slide",
                                tint = if (currentIndex < media.slides.lastIndex) ArgosColors.AccentCyan else ArgosColors.TextMuted
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(media.slides) { idx, slide ->
                            val isSelected = idx == currentIndex
                            ArgosProxiedImage(
                                settings = settings,
                                remoteUrl = slide.imageUrl ?: slide.videoUrl,
                                contentDescription = "Slide ${idx + 1}",
                                showVideoBadge = slide.isVideo,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) ArgosColors.AccentCyan else ArgosColors.BorderSubtle,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { currentIndex = idx }
                            )
                        }
                    }
                }

                media.caption?.takeIf { it.isNotBlank() }?.let { cap ->
                    Spacer(Modifier.height(2.dp))
                    Text(text = cap, color = ArgosColors.TextPrimary, fontSize = 12.sp)
                }
            }
        }
    }
}
