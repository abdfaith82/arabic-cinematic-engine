package com.abd.cinematicengine

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v1.5 «🎬 قصة بضغطة واحدة»: idea -> structured editable story ->
 * assign characters/places -> preview -> render. Engines ranked
 * honestly: free-online BYOK (strongest), optional local Qwen
 * download (offline/privacy), offline smart templates (not an LLM).
 */
@Composable
fun StoryOneButtonTab(
    characters: List<CharacterDef>, places: List<PlaceDef>,
    rendering: Boolean,
    onProject: (StoryProject, Boolean) -> Unit,
    onMessage: (String) -> Unit,
    notifyProgress: (String, Float) -> Unit,
    clearNotification: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("onebutton", Context.MODE_PRIVATE) }

    var idea by remember { mutableStateOf(prefs.getString("idea", "") ?: "") }
    var genre by remember { mutableStateOf(prefs.getString("genre", "قصة") ?: "قصة") }
    var audience by remember { mutableStateOf(prefs.getString("audience", "عائلة") ?: "عائلة") }
    var dialect by remember { mutableStateOf(prefs.getString("dialect", "شامي") ?: "شامي") }
    var seconds by remember { mutableIntStateOf(prefs.getInt("seconds", 60)) }
    var engine by remember { mutableIntStateOf(prefs.getInt("engine", 0)) } // 0 online 1 local 2 template

    var provider by remember {
        mutableStateOf(AiProvider.values().firstOrNull {
            it.name == prefs.getString("provider", "")
        } ?: AiProvider.OPENROUTER)
    }
    var model by remember { mutableStateOf(prefs.getString("model", "") ?: "") }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var keyInput by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(KeyVault.has(context, provider)) }

    var localSpec by remember {
        mutableStateOf(LocalStoryModel.CATALOG.firstOrNull {
            it.id == prefs.getString("localSpec", "")
        } ?: LocalStoryModel.CATALOG[0])
    }
    var localReady by remember {
        mutableStateOf(LocalStoryModel.isReady(context, localSpec))
    }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    val downloadCancel = remember { AtomicBoolean(false) }

    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var draft by remember {
        mutableStateOf(prefs.getString("draftJson", null)?.let {
            StoryJson.parseDraft(it, prefs.getString("draftEngine", "") ?: "")
        })
    }
    var assignments by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    fun toast(s: String) { Toast.makeText(context, s, Toast.LENGTH_LONG).show() }
    fun savePrefs() {
        prefs.edit().putString("idea", idea).putString("genre", genre)
            .putString("audience", audience).putString("dialect", dialect)
            .putInt("seconds", seconds).putInt("engine", engine)
            .putString("provider", provider.name).putString("model", model)
            .putString("localSpec", localSpec.id).apply()
    }
    fun setDraft(d: StoryDraft) {
        draft = d
        // default assignment: match by name, else round-robin characters
        val map = HashMap<String, String>()
        d.characters.forEachIndexed { i, name ->
            val match = characters.firstOrNull {
                it.name.contains(name) || name.contains(it.name)
            }
            map[name] = match?.id
                ?: characters.getOrNull(i % maxOf(1, characters.size))?.id
                ?: "builtin-cat"
        }
        assignments = map
        prefs.edit().putString("draftJson", MiniJson.draftToJson(d))
            .putString("draftEngine", d.engineLabel).apply()
    }

    fun generate() {
        if (idea.isBlank()) {
            onMessage("اكتب فكرة القصة أولاً، حتى لو جملة واحدة."); return
        }
        savePrefs(); busy = true
        status = when (engine) {
            0 -> "عم نكتب القصة بالنموذج الأونلاين المجاني..."
            1 -> "عم نكتب القصة بالنموذج المحلي على تلفونك (ممكن تاخد دقائق)..."
            else -> "عم نركّب القصة من القوالب الذكية..."
        }
        RenderKeepAliveService.start(context, status)
        scope.launch {
            try {
                val d = withContext(Dispatchers.Default) {
                    when (engine) {
                        0 -> {
                            val key = KeyVault.load(context, provider)
                                ?: throw IllegalStateException(
                                    "ما في مفتاح محفوظ لـ${provider.label}. " +
                                        "حط مفتاحك المجاني تحت، أو اختر القوالب الذكية.")
                            AiScript.story(provider, key, model, idea, genre,
                                audience, dialect, seconds)
                        }
                        1 -> LocalStoryModel.story(context, localSpec, idea,
                            genre, audience, dialect, seconds)
                        else -> TemplateStory.generate(idea, genre, audience,
                            dialect, seconds)
                    }
                }
                setDraft(d)
                status = "جهزت القصة (${d.engineLabel}): ${d.scenes.size} مشاهد، " +
                    "نحو ${d.totalSec().toInt()} ثانية. عدّل أي سطر، عيّن الشخصيات، " +
                    "عاين، وبعدها اخرج الفيديو."
                toast("جهزت قصتك")
            } catch (e: Exception) {
                status = ""
                onMessage(e.message ?: "تعذّر كتابة القصة، جرّب محركاً تانياً.")
            } finally {
                busy = false; RenderKeepAliveService.stop(context)
                clearNotification()
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)
    ) {
        Text("🎬 قصة بضغطة واحدة", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("اكتب فكرة، والتطبيق بيكتب قصة منظمة بمشاهد وحوار وحركات، " +
            "بتعيّن شخصياتك وأماكنك، وبيطلع فيديو بصوت وموسيقى وترجمة. " +
            "كل مرحلة قابلة للتعديل ومحفوظة تلقائياً.", fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(idea, { idea = it; savePrefs() },
            label = { Text("فكرة القصة (جملة أو جملتان)") },
            placeholder = { Text("مثال: قط حداد يصنع باباً سحرياً لجاره الأرنب") },
            modifier = Modifier.fillMaxWidth(), minLines = 2)
        Spacer(Modifier.height(8.dp))
        Text("النوع", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        ChipRowStrings(listOf("قصة", "أطفال", "إعلان", "وثائقي", "كوميديا", "درس"),
            genre) { genre = it; savePrefs() }
        Text("الجمهور واللهجة والمدة", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        ChipRowStrings(listOf("عائلة", "أطفال", "زبائن", "شباب"), audience) {
            audience = it; savePrefs()
        }
        ChipRowStrings(listOf("شامي", "فصحى", "أطفال بسيطة"), dialect) {
            dialect = it; savePrefs()
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(30, 60, 120).forEach { sec ->
                FilterChip(selected = seconds == sec,
                    onClick = { seconds = sec; savePrefs() },
                    label = { Text("$sec ثانية", fontSize = 13.sp) })
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("محرك كتابة القصة (الأقوى أولاً)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("🌐 أونلاين مجاني بمفتاحي", "📱 نموذج محلي", "⚡ قوالب ذكية")
                .forEachIndexed { i, label ->
                    FilterChip(selected = engine == i,
                        onClick = { engine = i; savePrefs() },
                        label = { Text(label, fontSize = 12.sp) })
                }
        }
        when (engine) {
            0 -> Card(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp)) {
                    Text("الأقوى: نموذج كبير مجاني أونلاين بمفتاحك. " +
                        "المفتاح بينحفظ مشفّراً على تلفونك بس، وفكرتك بتروح " +
                        "للمزوّد اللي اخترته. تنبيه خصوصية: بعض المزوّدين المجانيين " +
                        "(OpenRouter/Gemini) ممكن يحتفظوا بالنص أو يستعملوه لتحسين " +
                        "خدمتهم، فلا تحط أسراراً. الحدود اليومية من المزوّد.",
                        fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AiProvider.values().forEach { p ->
                            FilterChip(selected = provider == p, onClick = {
                                provider = p; models = emptyList(); model = ""
                                hasKey = KeyVault.has(context, p); savePrefs()
                            }, label = { Text(p.label, fontSize = 11.sp) })
                        }
                    }
                    if (hasKey) {
                        Text("مفتاح محفوظ مشفّراً: ${KeyVault.maskedHint(context, provider)}",
                            fontSize = 12.sp)
                        OutlinedButton(onClick = {
                            KeyVault.clear(context, provider); hasKey = false
                        }) { Text("احذف المفتاح") }
                    } else {
                        OutlinedTextField(keyInput, { keyInput = it },
                            label = { Text("مفتاح ${provider.label} المجاني") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true)
                        Button(onClick = {
                            if (keyInput.isBlank()) {
                                onMessage("الصق المفتاح أولاً."); return@Button
                            }
                            KeyVault.save(context, provider, keyInput.trim())
                            keyInput = ""; hasKey = true
                            toast("انحفظ المفتاح مشفّراً على تلفونك")
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("احفظ المفتاح مشفّراً")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = {
                        val key = KeyVault.load(context, provider)
                        if (key == null) {
                            onMessage("حط المفتاح واحفظه أولاً."); return@OutlinedButton
                        }
                        busy = true; status = "عم نجلب نماذج مفتاحك، المجاني أولاً..."
                        scope.launch {
                            try {
                                val list = withContext(Dispatchers.IO) {
                                    AiScript.fetchModels(provider, key)
                                }
                                models = list
                                if (model.isBlank() || model !in list) {
                                    model = list.first(); savePrefs()
                                }
                                status = "لقينا ${list.size} نموذجاً، المجاني أولاً. " +
                                    "اخترت لك الأقوى: $model"
                            } catch (e: Exception) {
                                onMessage(e.message ?: "تعذّر جلب النماذج")
                            } finally { busy = false }
                        }
                    }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                        Text("🔑 اجلب النماذج المجانية لمفتاحي")
                    }
                    if (models.isNotEmpty()) {
                        Text("النموذج (المجاني أولاً):", fontSize = 12.sp)
                        Column {
                            models.take(8).forEach { m ->
                                FilterChip(selected = model == m,
                                    onClick = { model = m; savePrefs() },
                                    label = { Text(m, fontSize = 11.sp) })
                            }
                        }
                    } else if (model.isNotBlank()) {
                        Text("النموذج المحفوظ: $model", fontSize = 12.sp)
                    }
                }
            }
            1 -> Card(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp)) {
                    Text("نموذج لغوي حقيقي على تلفونك، دون إنترنت بعد التنزيل " +
                        "ودون مفتاح. رام تلفونك نحو " +
                        "${String.format("%.1f", LocalStoryModel.totalRamGb(context))}GB. " +
                        "التنزيل على واي فاي، وبيكمل بالخلفية، وفيك تحذفه أي وقت. " +
                        if (!StoryLlmNative.available)
                            "تنبيه: محرك النموذج المحلي ما اشتغل على معالجك (يحتاج arm64)."
                        else "", fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    LocalStoryModel.CATALOG.forEach { spec ->
                        val ready = LocalStoryModel.isReady(context, spec)
                        FilterChip(selected = localSpec.id == spec.id, onClick = {
                            localSpec = spec; localReady = ready; savePrefs()
                        }, label = {
                            Text(spec.label + if (ready) " ✅ منزّل" else "",
                                fontSize = 11.sp)
                        })
                        Text("${spec.ramNote} • رخصة ${spec.licence}", fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (downloading) {
                        LinearProgressIndicator(
                            progress = downloadProgress.coerceIn(0f, 1f),
                            modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = { downloadCancel.set(true) }) {
                            Text("إلغاء التنزيل (الجزء المنزّل بينحفظ)")
                        }
                    } else if (!localReady) {
                        Button(onClick = {
                            downloadCancel.set(false); downloading = true
                            downloadProgress = 0f
                            RenderKeepAliveService.start(context,
                                "عم ننزّل نموذج القصة المحلي...")
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        LocalStoryModel.download(context, localSpec,
                                            downloadCancel) { p, msg ->
                                            downloadProgress = p; status = msg
                                            notifyProgress(msg, p)
                                        }
                                    }
                                    localReady = true
                                    toast("جهز النموذج المحلي")
                                } catch (e: Exception) {
                                    onMessage(e.message ?: "تعذّر التنزيل")
                                } finally {
                                    downloading = false
                                    RenderKeepAliveService.stop(context)
                                    clearNotification()
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("⬇️ نزّل النموذج مرة واحدة (واي فاي)")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("✅ النموذج جاهز دون إنترنت", fontSize = 13.sp)
                            OutlinedButton(onClick = {
                                LocalStoryModel.delete(context, localSpec)
                                localReady = false
                            }) { Text("احذف النموذج") }
                        }
                    }
                }
            }
            else -> Text("قوالب ذكية فورية دون إنترنت ودون تنزيل — " +
                "مو نموذج لغوي، بس بتركّب قصة منظمة من فكرتك فوراً.",
                fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        }
        if (status.isNotEmpty()) {
            Spacer(Modifier.height(6.dp)); Text(status, fontSize = 13.sp)
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Button(onClick = { generate() }, modifier = Modifier.fillMaxWidth(),
            enabled = !busy && !downloading) {
            Text("✨ اكتب القصة بضغطة واحدة")
        }

        val d = draft
        if (d != null) {
            Spacer(Modifier.height(14.dp))
            Text("📝 قصتك (${d.engineLabel})", fontSize = 17.sp,
                fontWeight = FontWeight.Bold)
            OutlinedTextField(d.title, { v ->
                setDraft(d.copy(title = v, opening = v))
            }, label = { Text("عنوان القصة") }, modifier = Modifier.fillMaxWidth(),
                singleLine = true)
            Spacer(Modifier.height(6.dp))
            Text("عيّن شخصياتك (اضغط الاسم لتبديل الشخصية):",
                fontWeight = FontWeight.Bold, fontSize = 13.sp)
            d.characters.forEach { name ->
                val assigned = characters.firstOrNull { it.id == assignments[name] }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$name ←", fontSize = 13.sp)
                    OutlinedButton(onClick = {
                        if (characters.isEmpty()) return@OutlinedButton
                        val idx = characters.indexOfFirst { it.id == assignments[name] }
                        val next = characters[(idx + 1) % characters.size]
                        assignments = assignments + (name to next.id)
                    }) { Text(assigned?.name ?: "اختر شخصية", fontSize = 12.sp) }
                }
            }
            d.scenes.forEachIndexed { si, scene ->
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(10.dp)) {
                        Text("المشهد ${si + 1}: ${scene.title} — ${scene.place} " +
                            "(${scene.durationSec.toInt()} ث)", fontWeight = FontWeight.Bold,
                            fontSize = 13.sp)
                        scene.lines.forEachIndexed { li, line ->
                            OutlinedTextField(line.text, { v ->
                                val newScenes = d.scenes.mapIndexed { a, sc ->
                                    if (a != si) sc else sc.copy(lines =
                                        sc.lines.mapIndexed { b, ln ->
                                            if (b == li) ln.copy(text = v) else ln
                                        })
                                }
                                setDraft(d.copy(scenes = newScenes))
                            }, label = { Text("${line.speaker} (${line.action})") },
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("معاينة المشهد الأول", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            val previewProject = remember(d, assignments, characters, places) {
                draftToProject(d, assignments, places, characters)
            }
            val firstScene = previewProject.episodes[0].scenes.firstOrNull()
            if (firstScene != null) {
                ScenePreview(scene = firstScene, characters = characters,
                    places = places, playing = true)
            }
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                onProject(draftToProject(d, assignments, places, characters), true)
            }, modifier = Modifier.fillMaxWidth(), enabled = !rendering) {
                Text("🎥 احفظ واخرج الفيديو الآن (بيكمل بالخلفية)")
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = {
                onProject(draftToProject(d, assignments, places, characters), false)
            }, modifier = Modifier.fillMaxWidth()) {
                Text("💾 احفظ كمشروع وعدّله باستوديو القصص")
            }
            Text("الصوت: لكل شخصية طبقة صوت مختلفة من صوت تلفونك، " +
                "وموسيقى بتوطى تحت الحوار، وترجمة SRT بتنحفظ جنب الفيديو. " +
                "بدك صوتك الحقيقي؟ سجّله من المشهد السريع.", fontSize = 12.sp)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ChipRowStrings(items: List<String>, selected: String,
                           onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(vertical = 3.dp)) {
        items.forEach { item ->
            FilterChip(selected = selected == item, onClick = { onSelect(item) },
                label = { Text(item, fontSize = 12.sp) })
        }
    }
}
