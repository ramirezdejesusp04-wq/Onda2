@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.onda.player

import android.Manifest
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// ---------- Estado del reproductor ----------
data class Snap(
    val playing: Boolean = false, val uri: Uri? = null, val mediaId: String? = null,
    val title: String = "", val artist: String = "",
    val pos: Long = 0, val dur: Long = 0, val shuffle: Boolean = false, val repeat: Int = 0,
)

private fun Player?.snap() = if (this == null) Snap() else Snap(
    isPlaying, currentMediaItem?.localConfiguration?.uri, currentMediaItem?.mediaId,
    mediaMetadata.title?.toString() ?: "", mediaMetadata.artist?.toString() ?: "",
    currentPosition.coerceAtLeast(0), duration.coerceAtLeast(0), shuffleModeEnabled, repeatMode,
)

@Composable
fun rememberSnap(player: Player?): Snap {
    var s by remember(player) { mutableStateOf(player.snap()) }
    DisposableEffect(player) {
        val l = object : Player.Listener { override fun onEvents(p: Player, e: Player.Events) { s = p.snap() } }
        player?.addListener(l)
        s = player.snap()
        onDispose { player?.removeListener(l) }
    }
    LaunchedEffect(player, s.playing) {
        while (s.playing && player != null) { s = player.snap(); delay(200) }
    }
    return s
}

// ---------- App ----------
@Composable
fun OndaApp(player: Player?, audioPermission: String) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ctx.checkSelfPermission(audioPermission) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = it[audioPermission] == true
    }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(
            if (Build.VERSION.SDK_INT >= 33) arrayOf(audioPermission, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(audioPermission)
        )
    }

    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    LaunchedEffect(granted) {
        if (granted) songs = withContext(Dispatchers.IO) { loadSongs(ctx) }
    }

    val snap = rememberSnap(player)
    var expanded by remember { mutableStateOf(false) }
    BackHandler(expanded) { expanded = false }

    Box(Modifier.fillMaxSize()) {
        Library(songs, snap, granted, onRequest = { launcher.launch(arrayOf(audioPermission)) },
            onPlay = { i ->
                player?.apply {
                    setMediaItems(songs.map { it.toMediaItem() }, i, 0)
                    prepare(); play()
                }
            },
            onMiniClick = { expanded = true },
            onToggle = { player?.let { if (it.isPlaying) it.pause() else it.play() } },
        )
        AnimatedVisibility(
            visible = expanded && player != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) { NowPlaying(player!!, snap) { expanded = false } }
    }
}

// ---------- Biblioteca ----------
@Composable
fun Library(
    songs: List<Song>, snap: Snap, granted: Boolean,
    onRequest: () -> Unit, onPlay: (Int) -> Unit, onMiniClick: () -> Unit, onToggle: () -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeTopAppBar(title = { Text("Onda", fontWeight = FontWeight.Bold) }, scrollBehavior = scroll) },
        bottomBar = {
            AnimatedVisibility(snap.mediaId != null, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                MiniPlayer(snap, onMiniClick, onToggle)
            }
        },
    ) { pad ->
        if (!granted) {
            Column(Modifier.fillMaxSize().padding(pad).padding(32.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.LibraryMusic, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                Text("Onda necesita acceso a tu música", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onRequest) { Text("Conceder permiso") }
            }
        } else if (songs.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad), Alignment.Center) {
                Text("No se encontró música", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
                items(songs.size, key = { songs[it].id }) { i ->
                    val s = songs[i]
                    val current = snap.mediaId == s.id.toString()
                    ListItem(
                        modifier = Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(20.dp))
                            .clickable { onPlay(i) },
                        colors = ListItemDefaults.colors(
                            containerColor = if (current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
                        leadingContent = { Art(s.uri, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))) },
                        headlineContent = { Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(s.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = { if (current && snap.playing) Icon(Icons.Filled.GraphicEq, null,
                            tint = MaterialTheme.colorScheme.primary) },
                    )
                }
            }
        }
    }
}

@Composable
fun MiniPlayer(snap: Snap, onClick: () -> Unit, onToggle: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(12.dp).navigationBarsPadding().clickable(onClick = onClick),
        shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 3.dp,
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(snap.uri, Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(snap.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(snap.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall)
            }
            FilledIconButton(onClick = onToggle) {
                Icon(if (snap.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Reproducir/Pausar")
            }
        }
    }
}

// ---------- Reproduciendo ahora (estilo AOSP / Android 16) ----------
@Composable
fun NowPlaying(player: Player, snap: Snap, onClose: () -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val frac = if (snap.dur > 0) (snap.pos.toFloat() / snap.dur).coerceIn(0f, 1f) else 0f
    val shown = drag ?: frac

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, "Cerrar") }
                Text("Reproduciendo", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.size(48.dp))
            }
            Spacer(Modifier.height(16.dp))
            Art(snap.uri, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(48.dp)))
            Spacer(Modifier.height(32.dp))
            Column(Modifier.fillMaxWidth()) {
                Text(snap.title, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(snap.artist, style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Spacer(Modifier.height(16.dp))

            // Barra de progreso ondulada (squiggly) como en los controles de medios de AOSP
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                LinearWavyProgressIndicator(
                    progress = { shown },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                    amplitude = { if (snap.playing) 1f else 0f },
                )
                Slider(
                    value = shown,
                    onValueChange = { drag = it },
                    onValueChangeFinished = { drag?.let { player.seekTo((it * snap.dur).toLong()) }; drag = null },
                    track = {},
                    colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val t = MaterialTheme.typography.labelMedium
                Text(fmt((shown * snap.dur).toLong()), style = t)
                Text(fmt(snap.dur), style = t)
            }
            Spacer(Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                IconToggleButton(checked = snap.shuffle, onCheckedChange = { player.shuffleModeEnabled = it }) {
                    Icon(Icons.Filled.Shuffle, "Aleatorio",
                        tint = if (snap.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconButton(onClick = { player.seekToPrevious() }, Modifier.size(64.dp)) {
                    Icon(Icons.Filled.SkipPrevious, "Anterior", Modifier.size(32.dp))
                }
                // El botón cambia de círculo a "squircle" al reproducir, como en Material 3 Expressive
                val corner by animateDpAsState(if (snap.playing) 28.dp else 48.dp, label = "corner")
                FilledIconButton(onClick = { if (snap.playing) player.pause() else player.play() },
                    Modifier.size(96.dp), shape = RoundedCornerShape(corner)) {
                    Icon(if (snap.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        "Reproducir/Pausar", Modifier.size(44.dp))
                }
                FilledTonalIconButton(onClick = { player.seekToNext() }, Modifier.size(64.dp)) {
                    Icon(Icons.Filled.SkipNext, "Siguiente", Modifier.size(32.dp))
                }
                IconButton(onClick = {
                    player.repeatMode = when (snap.repeat) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }) {
                    Icon(if (snap.repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repetir",
                        tint = if (snap.repeat != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---------- Utilidades ----------
@Composable
fun Art(uri: Uri?, modifier: Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<android.graphics.Bitmap?>(null, uri) {
        value = if (uri == null) null else withContext(Dispatchers.IO) {
            runCatching { ctx.contentResolver.loadThumbnail(uri, Size(600, 600), null) }.getOrNull()
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.MusicNote, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

private fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
