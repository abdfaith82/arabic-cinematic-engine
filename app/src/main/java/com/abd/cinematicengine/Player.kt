package com.abd.cinematicengine

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.MediaPlayer
import android.widget.Toast
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import kotlinx.coroutines.delay

/** Full in-app video player: controls, seek, speed, loop, mute, fullscreen, resume. */
@Composable
fun PlayerScreen(
    file: File,
    onBack: () -> Unit,
    onShare: (File) -> Unit,
    onDelete: (File) -> Unit,
    onOpenExternal: (File) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("player", Context.MODE_PRIVATE) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableIntStateOf(prefs.getInt("pos_" + file.name, 0)) }
    var durationMs by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var loop by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var seeking by remember { mutableStateOf(false) }
    var seekValue by remember { mutableFloatStateOf(0f) }

    fun savePosition() {
        val mp = player ?: return
        try { prefs.edit().putInt("pos_" + file.name, mp.currentPosition).apply() } catch (e: Exception) {}
    }

    LaunchedEffect(player) {
        while (true) {
            delay(400)
            val vv = player
            if (vv != null && !seeking) {
                try {
                    positionMs = vv.currentPosition
                    if (vv.duration > 0) durationMs = vv.duration
                    playing = vv.isPlaying
                } catch (e: Exception) {}
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            savePosition()
            try { player?.release() } catch (e: Exception) {}
            (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { savePosition(); onBack() }) { Text("رجوع") }
            Text("مشغّل الفيديو", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            OutlinedButton(onClick = {
                val act = context as? Activity
                act?.requestedOrientation =
                    if (act.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }) { Text("ملء الشاشة") }
        }
        Text(file.nameWithoutExtension, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(
            "${VideoStore.sizeLabel(file)} • ${VideoStore.dateLabel(file)}" +
                if (durationMs > 0) " • المدة ${VideoMeta.durationLabel(durationMs.toLong())}" else "",
            color = Color(0xFFA8B2CD), fontSize = 13.sp
        )
        Box(
            Modifier.fillMaxWidth().aspectRatio(9f / 16f).background(Color(0xFF050A14), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {
                                if (player != null) { player?.setSurface(holder.surface); return }
                                try {
                                    val mp = MediaPlayer()
                                    mp.setSurface(holder.surface)
                                    mp.setDataSource(file.absolutePath)
                                    mp.setOnPreparedListener { prepared ->
                                        durationMs = prepared.duration
                                        val resume = prefs.getInt("pos_" + file.name, 0)
                                        if (resume > 1000 && resume < prepared.duration - 1500) {
                                            prepared.seekTo(resume)
                                            Toast.makeText(ctx, "كملنا من محل ما وقفت", Toast.LENGTH_SHORT).show()
                                        }
                                        prepared.start()
                                        playing = true
                                    }
                                    mp.setOnCompletionListener {
                                        if (loop) { it.seekTo(0); it.start() } else {
                                            playing = false
                                            prefs.edit().putInt("pos_" + file.name, 0).apply()
                                        }
                                    }
                                    mp.setOnErrorListener { _, what, extra ->
                                        error = "تعذّر تشغيل الفيديو داخل التطبيق (رمز $what/$extra). جرّب فتحه بمشغّل الهاتف تحت."
                                        playing = false
                                        true
                                    }
                                    mp.prepareAsync()
                                    player = mp
                                } catch (e: Exception) {
                                    error = "تعذّر تجهيز المشغّل: ${e.message}. جرّب فتحه بمشغّل الهاتف تحت."
                                }
                            }
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                savePosition()
                                try { player?.setSurface(null) } catch (e: Exception) {}
                            }
                        })
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (error != null) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(error!!, color = Color(0xFFFF8A80))
                    Button(onClick = { onOpenExternal(file) }) { Text("افتح بمشغّل الهاتف") }
                }
            }
        }
        // seek
        val shownPos = if (seeking) (seekValue * durationMs).toInt() else positionMs
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(VideoMeta.durationLabel(shownPos.toLong()), color = Color.White)
            Text(VideoMeta.durationLabel(durationMs.toLong()), color = Color(0xFFA8B2CD))
        }
        Slider(
            value = if (seeking) seekValue else if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
            onValueChange = { seeking = true; seekValue = it },
            onValueChangeFinished = {
                player?.seekTo((seekValue * durationMs).toInt())
                positionMs = (seekValue * durationMs).toInt()
                seeking = false
                savePosition()
            },
            valueRange = 0f..1f
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val vv = player ?: return@Button
                if (vv.isPlaying) { vv.pause(); playing = false; savePosition() }
                else { vv.start(); playing = true }
            }) { Text(if (playing) "إيقاف مؤقت" else "تشغيل") }
            OutlinedButton(onClick = { player?.seekTo((positionMs - 10000).coerceAtLeast(0)) }) { Text("-10 ثواني") }
            OutlinedButton(onClick = { player?.seekTo((positionMs + 10000).coerceAtMost(durationMs)) }) { Text("+10 ثواني") }
            OutlinedButton(onClick = {
                muted = !muted
                try { player?.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f) } catch (e: Exception) {}
            }) { Text(if (muted) "إلغاء الكتم" else "كتم") }
        }
        Text("سرعة التشغيل", color = Color.White, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (sp in listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)) {
                FilterChip(
                    selected = speed == sp,
                    onClick = {
                        speed = sp
                        try {
                            val mp = player
                            if (mp != null) {
                                val wasPlaying = mp.isPlaying
                                mp.playbackParams = mp.playbackParams.setSpeed(sp)
                                if (!wasPlaying) mp.pause()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "هالسرعة غير مدعومة لهالفيديو", Toast.LENGTH_SHORT).show()
                        }
                    },
                    label = { Text("${sp}x") }
                )
            }
            FilterChip(selected = loop, onClick = { loop = !loop }, label = { Text("تكرار") })
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onShare(file) }) { Text("مشاركة") }
            OutlinedButton(onClick = { onOpenExternal(file) }) { Text("مشغّل الهاتف") }
            val srt = VideoMeta.srtFile(file)
            if (srt.exists()) {
                OutlinedButton(onClick = {
                    try { context.startActivity(VideoStore.shareFileIntent(context, srt, "text/plain", "مشاركة الترجمة SRT")) }
                    catch (e: Exception) { Toast.makeText(context, "تعذّرت مشاركة الترجمة", Toast.LENGTH_LONG).show() }
                }) { Text("ترجمة SRT") }
            }
            val cover = VideoMeta.coverFile(file)
            if (cover.exists()) {
                OutlinedButton(onClick = {
                    try { context.startActivity(VideoStore.shareFileIntent(context, cover, "image/png", "مشاركة الغلاف")) }
                    catch (e: Exception) { Toast.makeText(context, "تعذّرت مشاركة الغلاف", Toast.LENGTH_LONG).show() }
                }) { Text("الغلاف") }
            }
            OutlinedButton(onClick = { onDelete(file); onBack() }) { Text("حذف") }
        }
    }
}
