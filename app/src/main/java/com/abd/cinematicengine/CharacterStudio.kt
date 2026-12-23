package com.abd.cinematicengine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.speech.tts.Voice
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

private enum class StudioTab(val label: String) {
    ONE_BUTTON("🎬 قصة بضغطة واحدة"), CHARACTERS("🎭 شخصياتي"),
    PLACES("🏠 أماكني"), SCENE("🎬 مشهد سريع"),
    PROJECTS("📺 استوديو القصص"), MODELS("🧠 نماذجي"), GUIDE("📖 الدليل")
}
private enum class StudioSub { NONE, IMPORT, DESIGN, PLACE_EDIT, PROJECT, SCENE_EDIT }

@Composable
fun CharacterStudioScreen(
    voiceEngine: VoiceEngine,
    selectedVoice: Voice?,
    onExit: () -> Unit,
    onRendered: (File) -> Unit,
    setKeepScreenOn: (Boolean) -> Unit,
    notifyProgress: (String, Float) -> Unit,
    clearNotification: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(StudioTab.ONE_BUTTON) }
    var sub by remember { mutableStateOf(StudioSub.NONE) }
    var characters by remember { mutableStateOf(StudioStore.loadCharacters(context)) }
    var places by remember { mutableStateOf(StudioStore.loadPlaces(context)) }
    var projects by remember { mutableStateOf(StudioStore.loadProjects(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    // quick scene + shared scene editor
    var quickScene by remember {
        mutableStateOf(SceneDef(newId("sc"), "مشهدي", "place-workshop", 9f,
            listOf(ActorScene("builtin-cat", 0.5f,
                dialogue = "مرحباً عبد، أنا القط الحداد!"))))
    }
    var editingProjectId by remember { mutableStateOf<String?>(null) }
    var editingEpisodeIdx by remember { mutableIntStateOf(0) }
    var editingSceneIdx by remember { mutableIntStateOf(-1) } // -1 = quick scene

    var rendering by remember { mutableStateOf(false) }
    var renderPhase by remember { mutableStateOf("") }
    var renderProgress by remember { mutableFloatStateOf(0f) }
    val cancelFlag = remember { AtomicBoolean(false) }

    fun saveCharacters(list: List<CharacterDef>) {
        characters = list; StudioStore.saveCharacters(context, list)
    }
    fun savePlaces(list: List<PlaceDef>) {
        places = list; StudioStore.savePlaces(context, list)
    }
    fun saveProjects(list: List<StoryProject>) {
        projects = list.sortedByDescending { it.updatedAt }
        StudioStore.saveProjects(context, projects)
    }
    fun toast(s: String) { Toast.makeText(context, s, Toast.LENGTH_LONG).show() }

    fun startRender(
        title: String, scenes: List<SceneDef>, opening: String = "", ending: String = "",
        credits: String = "", logo: String = "", music: Boolean = true, sfx: Boolean = true,
        quality1080: Boolean = false, speed: Float = 0.8f,
        overridePcm: FloatArray? = null, overrideActorId: String? = null
    ) {
        if (scenes.isEmpty() || scenes.all { it.actors.isEmpty() }) {
            message = "ضيف شخصية واحدة على الأقل للمشهد قبل الإخراج."
            return
        }
        cancelFlag.set(false); rendering = true; renderProgress = 0f
        renderPhase = "عم نجهّز الإخراج..."
        setKeepScreenOn(true)
        scope.launch {
            try {
                val file = withContext(Dispatchers.Default) {
                    renderStory(context, voiceEngine, selectedVoice, title, scenes,
                        characters, places, opening, ending, credits, logo, music, sfx,
                        quality1080, speed, overridePcm, overrideActorId,
                        onProgress = { phase, p ->
                            renderPhase = phase; renderProgress = p
                            notifyProgress(phase, p)
                        },
                        isCancelled = { cancelFlag.get() })
                }
                renderPhase = "خلص الفيديو، بتلاقيه بالمشغّل وبفيديوهاتي وبمجلد الأفلام."
                renderProgress = 1f
                toast("خلص الإخراج")
                onRendered(file)
            } catch (e: RenderCancelledException) {
                renderPhase = "أُلغي الإخراج."
            } catch (e: Exception) {
                message = "صار خطأ بالإخراج: ${e.message ?: e.javaClass.simpleName}. " +
                    "جرّب جودة 720 ومشهداً أقصر وشخصيات أقل."
            } finally {
                rendering = false; setKeepScreenOn(false); clearNotification()
            }
        }
    }

    BackHandler(enabled = sub != StudioSub.NONE) {
        sub = when (sub) {
            StudioSub.SCENE_EDIT -> if (editingSceneIdx >= 0) StudioSub.PROJECT else StudioSub.NONE
            else -> StudioSub.NONE
        }
        if (sub == StudioSub.NONE && editingSceneIdx < 0) tab = StudioTab.SCENE
    }
    BackHandler(enabled = sub == StudioSub.NONE) { onExit() }

    if (confirmDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("تأكيد الحذف") },
            text = { Text(confirmDelete!!.first) },
            confirmButton = {
                Button(onClick = { confirmDelete!!.second(); confirmDelete = null }) {
                    Text("احذف")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("إلغاء") }
            })
    }
    if (message != null) {
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text("تنبيه") }, text = { Text(message!!) },
            confirmButton = { Button(onClick = { message = null }) { Text("حسناً") } })
    }

    Column(Modifier.fillMaxSize()) {
        if (sub == StudioSub.NONE) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StudioTab.values().forEach { t ->
                    FilterChip(selected = tab == t, onClick = { tab = t },
                        label = { Text(t.label, fontSize = 13.sp) })
                }
            }
        }
        if (rendering || renderPhase.isNotEmpty()) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(renderPhase, fontSize = 14.sp)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = renderProgress,
                        modifier = Modifier.fillMaxWidth())
                    if (rendering) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { cancelFlag.set(true) }) {
                            Text("إلغاء الإخراج")
                        }
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (sub) {
                StudioSub.IMPORT -> ImportCharacterScreen(
                    editing = editingCharacter,
                    onBack = { sub = StudioSub.NONE; tab = StudioTab.CHARACTERS },
                    onSave = { def ->
                        val list = if (characters.any { it.id == def.id })
                            characters.map { if (it.id == def.id) def else it }
                        else characters + def
                        saveCharacters(list)
                        sub = StudioSub.NONE; tab = StudioTab.CHARACTERS
                        toast("انحفظت «${def.name}» في شخصياتي، اضغط «حرّكها» لتجربتها")
                    })
                StudioSub.DESIGN -> DesignCharacterScreen(
                    editing = editingCharacter,
                    onBack = { sub = StudioSub.NONE; tab = StudioTab.CHARACTERS },
                    onSave = { def ->
                        val list = if (characters.any { it.id == def.id })
                            characters.map { if (it.id == def.id) def else it }
                        else characters + def
                        saveCharacters(list)
                        sub = StudioSub.NONE; tab = StudioTab.CHARACTERS
                        toast("انحفظت «${def.name}» في شخصياتي، اضغط «حرّكها» لتجربتها")
                    })
                StudioSub.PLACE_EDIT -> PlaceEditScreen(
                    editing = editingPlace,
                    onBack = { sub = StudioSub.NONE; tab = StudioTab.PLACES },
                    onSave = { def ->
                        val list = if (places.any { it.id == def.id })
                            places.map { if (it.id == def.id) def else it }
                        else places + def
                        savePlaces(list)
                        sub = StudioSub.NONE; tab = StudioTab.PLACES
                        toast("انحفظ «${def.name}» في أماكني")
                    })
                StudioSub.PROJECT -> {
                    val project = projects.firstOrNull { it.id == editingProjectId }
                    if (project == null) {
                        sub = StudioSub.NONE; tab = StudioTab.PROJECTS
                    } else {
                        ProjectScreen(
                            project = project, characters = characters, places = places,
                            onBack = { sub = StudioSub.NONE; tab = StudioTab.PROJECTS },
                            onChange = { updated ->
                                saveProjects(projects.map {
                                    if (it.id == updated.id)
                                        updated.copy(updatedAt = System.currentTimeMillis()) else it
                                })
                            },
                            onEditScene = { epIdx, scIdx ->
                                editingEpisodeIdx = epIdx; editingSceneIdx = scIdx
                                sub = StudioSub.SCENE_EDIT
                            },
                            onRenderEpisode = { ep ->
                                startRender("${project.name} - ${ep.title}", ep.scenes,
                                    project.openingTitle, project.endingTitle,
                                    project.credits, project.logoText,
                                    project.music, project.sfx)
                            },
                            rendering = rendering
                        )
                    }
                }
                StudioSub.SCENE_EDIT -> {
                    val project = projects.firstOrNull { it.id == editingProjectId }
                    val scene = if (editingSceneIdx >= 0)
                        project?.episodes?.getOrNull(editingEpisodeIdx)
                            ?.scenes?.getOrNull(editingSceneIdx)
                    else quickScene
                    if (scene == null) {
                        sub = StudioSub.NONE
                    } else {
                        SceneEditorScreen(
                            scene = scene, characters = characters, places = places,
                            isQuick = editingSceneIdx < 0, rendering = rendering,
                            onBack = {
                                sub = if (editingSceneIdx >= 0) StudioSub.PROJECT
                                else StudioSub.NONE
                                if (editingSceneIdx < 0) tab = StudioTab.SCENE
                            },
                            onChange = { updated ->
                                if (editingSceneIdx < 0) quickScene = updated
                                else if (project != null) {
                                    val eps = project.episodes.mapIndexed { ei, ep ->
                                        if (ei != editingEpisodeIdx) ep else ep.copy(
                                            scenes = ep.scenes.mapIndexed { si, sc ->
                                                if (si == editingSceneIdx) updated else sc
                                            })
                                    }
                                    saveProjects(projects.map {
                                        if (it.id == project.id) project.copy(
                                            episodes = eps,
                                            updatedAt = System.currentTimeMillis()) else it
                                    })
                                }
                            },
                            onRender = { quality1080, speed, music, overridePcm, overrideActor ->
                                startRender(scene.title.ifBlank { "مشهد متحرك" },
                                    listOf(scene), quality1080 = quality1080, speed = speed,
                                    music = music, overridePcm = overridePcm,
                                    overrideActorId = overrideActor)
                            },
                            onMessage = { message = it }
                        )
                    }
                }
                StudioSub.NONE -> when (tab) {
                    StudioTab.ONE_BUTTON -> StoryOneButtonTab(
                        characters = characters, places = places,
                        rendering = rendering,
                        onProject = { project, renderNow ->
                            val missing = templateCharacters().filter { tc ->
                                characters.none { it.id == tc.id }
                            }
                            if (missing.isNotEmpty()) saveCharacters(characters + missing)
                            saveProjects(listOf(project) + projects)
                            if (renderNow) {
                                val ep = project.episodes[0]
                                startRender(project.name, ep.scenes,
                                    project.openingTitle, project.endingTitle,
                                    project.credits, project.logoText,
                                    project.music, project.sfx)
                                toast("انحفظت القصة في استوديو القصص وبلّش الإخراج")
                            } else {
                                editingProjectId = project.id
                                sub = StudioSub.PROJECT
                                toast("انحفظت «${project.name}» في استوديو القصص")
                            }
                        },
                        onMessage = { message = it },
                        notifyProgress = { phase, p ->
                            renderPhase = phase; renderProgress = p
                            notifyProgress(phase, p)
                        },
                        clearNotification = { clearNotification() })
                    StudioTab.CHARACTERS -> CharactersTab(
                        characters = characters,
                        onAnimate = { def ->
                            quickScene = quickScene.copy(actors = listOf(
                                ActorScene(def.id, 0.5f,
                                    dialogue = "مرحباً، أنا ${def.name}!")))
                            editingSceneIdx = -1; tab = StudioTab.SCENE
                            sub = StudioSub.SCENE_EDIT
                        },
                        onImport = { editingCharacter = null; sub = StudioSub.IMPORT },
                        onDesign = { editingCharacter = null; sub = StudioSub.DESIGN },
                        onEdit = { def ->
                            editingCharacter = def
                            sub = if (def.kind == CharKind.DESIGNED) StudioSub.DESIGN
                            else StudioSub.IMPORT
                        },
                        onDelete = { def ->
                            confirmDelete = "تحذف «${def.name}» نهائياً من شخصياتي؟" to {
                                saveCharacters(characters.filter { it.id != def.id })
                                toast("انحذفت «${def.name}»")
                            }
                        })
                    StudioTab.PLACES -> PlacesTab(
                        places = places,
                        onUse = { place ->
                            quickScene = quickScene.copy(placeId = place.id)
                            editingSceneIdx = -1; tab = StudioTab.SCENE
                            sub = StudioSub.SCENE_EDIT
                        },
                        onAdd = { editingPlace = null; sub = StudioSub.PLACE_EDIT },
                        onEdit = { place -> editingPlace = place; sub = StudioSub.PLACE_EDIT },
                        onDelete = { place ->
                            confirmDelete = "تحذف مكان «${place.name}»؟" to {
                                savePlaces(places.filter { it.id != place.id })
                            }
                        })
                    StudioTab.SCENE -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(14.dp)) {
                        Text("🎬 مشهد سريع", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("مشهد واحد بأكثر من شخصية ومكان وحوار، " +
                            "أو روح لاستوديو القصص لمسلسل وفيلم ودعاية كاملة.",
                            fontSize = 14.sp)
                        Spacer(Modifier.height(10.dp))
                        ScenePreview(scene = quickScene, characters = characters,
                            places = places, playing = true)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = {
                            editingSceneIdx = -1; sub = StudioSub.SCENE_EDIT
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("✏️ عدّل المشهد وحرّك الشخصيات")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = {
                            startRender(quickScene.title.ifBlank { "مشهد متحرك" },
                                listOf(quickScene))
                        }, modifier = Modifier.fillMaxWidth(), enabled = !rendering) {
                            Text("🎥 أخرج المشهد فيديو MP4")
                        }
                        LimitsCard()
                    }
                    StudioTab.PROJECTS -> ProjectsTab(
                        projects = projects,
                        onOpen = { project ->
                            // ensure template characters exist
                            val missing = templateCharacters().filter { tc ->
                                characters.none { it.id == tc.id }
                            }
                            if (missing.isNotEmpty()) saveCharacters(characters + missing)
                            editingProjectId = project.id; sub = StudioSub.PROJECT
                        },
                        onCreate = { kind, name ->
                            val project = StoryProject(newId("pr"), name, kind,
                                episodes = listOf(EpisodeDef(newId("ep"),
                                    if (kind == ProjectKind.SERIES) "الحلقة 1" else "المشاهد",
                                    listOf(SceneDef(newId("sc"), "المشهد 1", "place-nature",
                                        8f, listOf(ActorScene("builtin-cat", 0.5f,
                                            dialogue = "مرحباً!")))))),
                                openingTitle = name, endingTitle = "النهاية")
                            saveProjects(listOf(project) + projects)
                            editingProjectId = project.id; sub = StudioSub.PROJECT
                            toast("انعمل «$name» وانحفظ تلقائياً في استوديو القصص")
                        },
                        onTemplate = { template ->
                            val missing = templateCharacters().filter { tc ->
                                characters.none { it.id == tc.id }
                            }
                            if (missing.isNotEmpty()) saveCharacters(characters + missing)
                            val copy = template.copy(id = newId("pr"),
                                updatedAt = System.currentTimeMillis())
                            saveProjects(listOf(copy) + projects)
                            editingProjectId = copy.id; sub = StudioSub.PROJECT
                            toast("انفتح قالب «${template.name}»، عدّله على ذوقك")
                        },
                        onDelete = { project ->
                            confirmDelete = "تحذف مشروع «${project.name}» بكل حلقاته ومشاهده؟" to {
                                saveProjects(projects.filter { it.id != project.id })
                            }
                        },
                        onBackupDone = { toast(it) },
                        onMessage = { message = it },
                        onImported = {
                            characters = StudioStore.loadCharacters(context)
                            places = StudioStore.loadPlaces(context)
                            projects = StudioStore.loadProjects(context)
                        })
                    StudioTab.MODELS -> OwnModelsTab(onMessage = { message = it })
                    StudioTab.GUIDE -> GuideTab()
                }
            }
        }
    }
}

// editing holders (kept at file level to simplify navigation state)
private var editingCharacter: CharacterDef? = null
private var editingPlace: PlaceDef? = null

@Composable
private fun LimitsCard() {
    Card(Modifier.fillMaxWidth().padding(vertical = 10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Text("حدود صريحة", fontWeight = FontWeight.Bold)
            Text("• الرندر على التلفون أبطأ من الكمبيوتر، وبيزيد مع طول العمل وعدد الشخصيات: قسّم الحلقة مشاهد قصيرة.\n" +
                "• الشخصية أمامية ثابتة، حركاتها بقطع صلبة حول المفاصل بلا تشويه.\n" +
                "• دوران 360 للقط الحداد فقط، شخصيتك ما إلها مناظر جانبية.\n" +
                "• قص الخلفية ذكي بالذكاء الاصطناعي على تلفونك (ML Kit): أول مرة ممكن ينزّل النموذج عبر خدمات Google، وبعدها دون إنترنت، ومعه فرشاة إصلاح وتراجع.\n" +
                "• حتى 4 شخصيات بالمشهد، أكثر من هيك بيبطّئ الرندر والمعاينة.",
                fontSize = 13.sp)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
private fun ChipRow(items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEachIndexed { i, label ->
            FilterChip(selected = selected == i, onClick = { onSelect(i) },
                label = { Text(label, fontSize = 13.sp) })
        }
    }
}

private val COLOR_CHOICES = listOf(
    0xFFF59E0B.toInt() to "برتقالي", 0xFFF5F5F5.toInt() to "أبيض",
    0xFFBCAAA4.toInt() to "بني فاتح", 0xFF6D4C41.toInt() to "بني",
    0xFF90A4AE.toInt() to "رمادي", 0xFF212121.toInt() to "أسود",
    0xFFF2C894.toInt() to "بشرة", 0xFFE91E63.toInt() to "وردي",
    0xFF42A5F5.toInt() to "أزرق", 0xFF66BB6A.toInt() to "أخضر",
    0xFFAB47BC.toInt() to "بنفسجي", 0xFFEF5350.toInt() to "أحمر"
)

@Composable
private fun ColorRow(selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        COLOR_CHOICES.forEach { (color, label) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(38.dp).clip(CircleShape)
                    .background(Color(color))
                    .clickable { onSelect(color) }
                    .then(if (selected == color)
                        Modifier.background(Color.Transparent) else Modifier),
                    contentAlignment = Alignment.Center) {
                    if (selected == color) Text("✓", color = Color.White,
                        fontWeight = FontWeight.Bold)
                }
                Text(label, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun CharacterThumb(def: CharacterDef, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bmp = remember(def.id, def.design, def.imageFile) {
        StudioStore.characterBitmap(context, def)
    }
    Box(modifier.background(Color(0xFF263238), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp.asImageBitmap(), def.name,
            Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Text("🎭", fontSize = 34.sp)
    }
}

@Composable
private fun CharactersTab(
    characters: List<CharacterDef>,
    onAnimate: (CharacterDef) -> Unit, onImport: () -> Unit, onDesign: () -> Unit,
    onEdit: (CharacterDef) -> Unit, onDelete: (CharacterDef) -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Text("🎭 تحريك الشخصيات", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("حط شخصيتك من صورة، أو صمّمها من أجزاء، وحرّكها بصوتك وحوارك. " +
            "القط الحداد جاهز كمثال.", fontSize = 14.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onImport, modifier = Modifier.weight(1f)) {
                Text("🖼️ ضع شخصيتك")
            }
            Button(onClick = onDesign, modifier = Modifier.weight(1f)) {
                Text("🎨 صمّم شخصية")
            }
        }
        SectionTitle("شخصياتي (${characters.size})")
        characters.forEach { def ->
            Card(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CharacterThumb(def, Modifier.size(width = 64.dp, height = 92.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(def.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(when (def.kind) {
                            CharKind.BUILTIN_CAT -> "جاهز • دوران 360 متاح"
                            CharKind.IMPORTED -> if (def.halfBody)
                                "من صورتك • نصف جسم: تلويح وكلام وانحناءة"
                            else "من صورتك • جسم كامل"
                            CharKind.DESIGNED -> "من تصميمك • ${def.design.type.label}"
                        }, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { onAnimate(def) }) { Text("حرّكها") }
                            if (def.kind != CharKind.BUILTIN_CAT) {
                                OutlinedButton(onClick = { onEdit(def) }) { Text("تعديل") }
                                OutlinedButton(onClick = { onDelete(def) }) { Text("حذف") }
                            }
                        }
                    }
                }
            }
        }
        LimitsCard()
    }
}

@Composable
private fun PlacesTab(
    places: List<PlaceDef>,
    onUse: (PlaceDef) -> Unit, onAdd: () -> Unit,
    onEdit: (PlaceDef) -> Unit, onDelete: (PlaceDef) -> Unit
) {
    val context = LocalContext.current
    val workshop = remember { StudioStore.assetBitmap(context, "character/workshop.jpg") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Text("🏠 أماكني", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("صمّم مكان المشهد: طبيعة، متجر، منزل، ورشة، مقهى، مكتب، شارع، بحر، " +
            "مع وقت اليوم والألوان والعناصر، أو صورة من عندك.", fontSize = 14.sp)
        Spacer(Modifier.height(10.dp))
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Text("＋ صمّم مكاناً جديداً")
        }
        places.forEach { place ->
            Card(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(10.dp)) {
                    Canvas(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))) {
                        val photo = if (place.kind == PlaceKind.PHOTO)
                            StudioStore.loadImage(context, place.imageFile) else null
                        drawPlace(drawContext.canvas.nativeCanvas,
                            size.width.toInt(), size.height.toInt(), place,
                            1.2f, 0f, photo, workshop)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("${place.name} • ${place.kind.label} • ${place.dayTime.label}",
                        fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { onUse(place) }) { Text("استعمله بمشهد") }
                        if (!place.id.startsWith("place-")) {
                            OutlinedButton(onClick = { onEdit(place) }) { Text("تعديل") }
                            OutlinedButton(onClick = { onDelete(place) }) { Text("حذف") }
                        } else {
                            OutlinedButton(onClick = { onEdit(place.copy(
                                id = newId("myplace"), name = place.name + " (نسختي)")) }) {
                                Text("انسخه وعدّله")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ScenePreview(
    scene: SceneDef, characters: List<CharacterDef>, places: List<PlaceDef>,
    playing: Boolean, modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var t by remember(scene.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(playing, scene.id, scene.durationSec) {
        if (!playing) return@LaunchedEffect
        var start = -1L
        while (true) {
            withFrameMillis { frame ->
                if (start < 0) start = frame
                t = ((frame - start) / 1000f) % max(1f, scene.durationSec)
            }
        }
    }
    val bitmaps = remember(characters) {
        characters.mapNotNull { def ->
            StudioStore.characterBitmap(context, def)?.let { def.id to it }
        }.toMap()
    }
    val catViews = remember { StudioStore.catViews(context) }
    val workshop = remember { StudioStore.assetBitmap(context, "character/workshop.jpg") }
    val place = places.firstOrNull { it.id == scene.placeId } ?: builtinPlaces()[0]
    val placePhoto = remember(place.id, place.imageFile) {
        if (place.kind == PlaceKind.PHOTO) StudioStore.loadImage(context, place.imageFile)
        else null
    }
    val speaking = scene.actors.filter { it.dialogue.isNotBlank() }
        .associate { it.charId to 0.65f }
    val bubbles = scene.actors.filter { it.dialogue.isNotBlank() }
        .associate { it.charId to it.dialogue }
    Canvas(modifier.fillMaxWidth().aspectRatio(9f / 16f)
        .clip(RoundedCornerShape(16.dp))) {
        drawSceneFrame(drawContext.canvas.nativeCanvas,
            size.width.toInt(), size.height.toInt(), scene, t, place,
            placePhoto, workshop, bitmaps, characters.associateBy { it.id },
            catViews, speaking, bubbles)
    }
}

@Composable
private fun ImportCharacterScreen(
    editing: CharacterDef?, onBack: () -> Unit, onSave: (CharacterDef) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var original by remember {
        mutableStateOf<Bitmap?>(editing?.let { StudioStore.loadImage(context, it.imageFile) })
    }
    var processed by remember { mutableStateOf<Bitmap?>(original) }
    // cut modes: 0 smart AI (default), 1 simple edge, 2 no cut
    var cutMode by remember { mutableIntStateOf(if (editing == null) 0 else 2) }
    var sensitivity by remember { mutableFloatStateOf(0.45f) }
    var threshold by remember { mutableFloatStateOf(0.5f) }
    var feather by remember { mutableFloatStateOf(2f) }
    var edgeAdjust by remember { mutableFloatStateOf(0f) }
    var spill by remember { mutableFloatStateOf(0.6f) }
    var holeFill by remember { mutableStateOf(true) }
    var largestOnly by remember { mutableStateOf(true) }
    var crop by remember { mutableFloatStateOf(0f) }
    var halfBody by remember { mutableStateOf(editing?.halfBody ?: false) }
    var joints by remember { mutableStateOf(editing?.joints ?: defaultJoints()) }
    var step by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var cutStatus by remember { mutableStateOf("") }
    var cutFailed by remember { mutableStateOf(false) }
    var baseConf by remember { mutableStateOf<FloatArray?>(null) }
    var alphaMask by remember { mutableStateOf<FloatArray?>(null) }
    var croppedBmp by remember { mutableStateOf<Bitmap?>(null) }
    var undoStack by remember { mutableStateOf<List<FloatArray>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<FloatArray>>(emptyList()) }
    var brushMode by remember { mutableIntStateOf(0) } // 0 off, 1 erase, 2 restore, 3 pan
    var brushSize by remember { mutableFloatStateOf(0.06f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var previewBg by remember { mutableIntStateOf(0) } // 0 checker, 1 dark, 2 white, 3 green, 4 blue
    var cutJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var poseBusy by remember { mutableStateOf(false) }
    var poseStatus by remember { mutableStateOf("") }
    var jointConfidence by remember { mutableStateOf<Map<Joint, Float>>(emptyMap()) }

    fun cropSrc(src: Bitmap): Bitmap {
        var bmp = src
        if (crop > 0.01f) {
            val mx = (bmp.width * crop).toInt(); val my = (bmp.height * crop).toInt()
            if (bmp.width - 2 * mx > 40 && bmp.height - 2 * my > 40)
                bmp = Bitmap.createBitmap(bmp, mx, my, bmp.width - 2 * mx, bmp.height - 2 * my)
        }
        return bmp
    }
    fun applyAlpha() {
        val src = croppedBmp ?: return
        val alpha = alphaMask ?: return
        scope.launch {
            processed = withContext(Dispatchers.Default) {
                SmartCutout.applyMask(src, alpha, spill)
            }
        }
    }
    fun refineFromBase() {
        val src = croppedBmp ?: return
        val conf = baseConf ?: return
        scope.launch {
            val alpha = withContext(Dispatchers.Default) {
                MaskOps.refine(conf, src.width, src.height, threshold,
                    feather.toInt(), edgeAdjust.toInt(), holeFill, largestOnly)
            }
            alphaMask = alpha; undoStack = emptyList(); redoStack = emptyList()
            applyAlpha()
        }
    }
    fun runCut() {
        val src0 = original ?: return
        cutJob?.cancel()
        cutJob = scope.launch {
            busy = true; cutFailed = false
            val src = cropSrc(src0); croppedBmp = src
            try {
                when (cutMode) {
                    0 -> {
                        RenderKeepAliveService.start(context, "عم نقصّ الخلفية بالذكاء الاصطناعي...")
                        val result = SmartCutout.segment(context, src) { s -> cutStatus = s }
                        baseConf = result.confidence
                        cutStatus = result.engineLabel +
                            if (result.note.isNotEmpty()) "\n" + result.note else ""
                        refineFromBase()
                    }
                    1 -> {
                        cutStatus = "قص بسيط من الحواف (مو ذكاء اصطناعي) — بينفع للخلفيات الموحدة بس."
                        val simple = withContext(Dispatchers.Default) {
                            removeBackground(src, sensitivity)
                        }
                        val px = IntArray(simple.width * simple.height)
                        simple.getPixels(px, 0, simple.width, 0, 0, simple.width, simple.height)
                        val alpha = FloatArray(px.size) {
                            android.graphics.Color.alpha(px[it]) / 255f
                        }
                        baseConf = MaskOps.resample(alpha, simple.width, simple.height,
                            src.width, src.height)
                        refineFromBase()
                    }
                    else -> {
                        cutStatus = "بلا قص — الصورة متل ما هي."
                        baseConf = FloatArray(src.width * src.height) { 1f }
                        alphaMask = baseConf; applyAlpha()
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                cutStatus = "أُلغي القص. اضغط «أعد القص» لتجرّب من جديد."
            } catch (e: Exception) {
                cutFailed = true
                cutStatus = "تعذّر القص الذكي: ${e.message ?: e.javaClass.simpleName}. " +
                    "تأكد من الإنترنت وخدمات Google أول مرة، أو استعمل القص البسيط أو الفرشاة."
            } finally {
                busy = false
                RenderKeepAliveService.stop(context)
            }
        }
    }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val bmp = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val raw = BitmapFactory.decodeStream(input)
                            if (raw != null && max(raw.width, raw.height) > 1400) {
                                val s = 1400f / max(raw.width, raw.height)
                                Bitmap.createScaledBitmap(raw,
                                    (raw.width * s).toInt(), (raw.height * s).toInt(), true)
                            } else raw
                        }
                    }
                    if (bmp == null) error = "تعذّرت قراءة الصورة، جرّب PNG أو JPG."
                    else {
                        original = bmp; joints = defaultJoints()
                        baseConf = null; alphaMask = null
                        undoStack = emptyList(); redoStack = emptyList()
                        zoom = 1f; panX = 0f; panY = 0f
                    }
                } catch (e: Exception) { error = "تعذّرت قراءة الصورة: ${e.message}" }
            }
        }
    }
    LaunchedEffect(original, crop, cutMode) { if (original != null) runCut() }
    LaunchedEffect(sensitivity) { if (original != null && cutMode == 1) runCut() }
    LaunchedEffect(threshold, feather, edgeAdjust, holeFill, largestOnly) {
        if (baseConf != null && cutMode != 2) refineFromBase()
    }
    LaunchedEffect(spill) { if (alphaMask != null) applyAlpha() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("رجوع") }
            Spacer(Modifier.width(10.dp))
            Text("🖼️ ضع شخصيتك", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Text("صورة جسم كامل واقف من الأمام تعطي أحسن نتيجة. " +
            "القص الذكي بالذكاء الاصطناعي بيشتغل على تلفونك: أول مرة ممكن ينزّل " +
            "النموذج عبر خدمات Google (إنترنت مرة واحدة)، وبعدها دون إنترنت. " +
            "إذا ضل شي من الخلفية أو انقص شي منك، صلّحه بالفرشاة تحت.",
            fontSize = 13.sp)
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(name, { name = it }, label = { Text("اسم الشخصية") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(8.dp))
        Button(onClick = { picker.launch(arrayOf("image/*")) },
            modifier = Modifier.fillMaxWidth()) {
            Text(if (original == null) "اختر صورة من المعرض" else "غيّر الصورة")
        }
        if (original != null) {
            SectionTitle("قبل / بعد")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("قبل", fontSize = 12.sp)
                    Image(original!!.asImageBitmap(), "قبل",
                        Modifier.fillMaxWidth().aspectRatio(0.75f)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Fit)
                }
                Column(Modifier.weight(1f)) {
                    Text(if (busy) "بعد (عم نقصّ...)" else "بعد", fontSize = 12.sp)
                    Box(Modifier.fillMaxWidth().aspectRatio(0.75f)
                        .clip(RoundedCornerShape(12.dp))) {
                        CheckerBackground(previewBg, Modifier.fillMaxSize())
                        processed?.let {
                            Image(it.asImageBitmap(), "بعد", Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit)
                        }
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (cutStatus.isNotEmpty()) {
                Card(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(10.dp)) {
                        Text(cutStatus, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (busy) OutlinedButton(onClick = { cutJob?.cancel() }) {
                                Text("إلغاء القص")
                            }
                            OutlinedButton(onClick = { runCut() }, enabled = !busy) {
                                Text("أعد القص الذكي")
                            }
                            if (cutFailed) OutlinedButton(onClick = { cutMode = 1 }) {
                                Text("استعمل القص البسيط")
                            }
                        }
                    }
                }
            }
            SectionTitle("طريقة القص")
            ChipRow(listOf("✨ قص ذكي بالذكاء الاصطناعي", "قص بسيط من الحواف", "بلا قص"),
                cutMode) { cutMode = it }
            if (cutMode == 0) {
                Text("حساسية القص الذكي: ${(threshold * 100).toInt()}% " +
                    "(أعلى يعني قصّ أكثر من الحواف)", fontSize = 13.sp)
                Slider(threshold, { threshold = it }, valueRange = 0.15f..0.85f)
                Text("تنعيم الحواف: ${feather.toInt()}", fontSize = 13.sp)
                Slider(feather, { feather = it }, valueRange = 0f..6f, steps = 5)
                Text("قصّ / توسيع الحواف: ${edgeAdjust.toInt()} " +
                    "(سالب بيقصّ هالة الخلفية، موجب بيرجع تفاصيل)", fontSize = 13.sp)
                Slider(edgeAdjust, { edgeAdjust = it }, valueRange = -3f..3f, steps = 5)
                Text("تنظيف لون الخلفية عن الحواف: ${(spill * 100).toInt()}%",
                    fontSize = 13.sp)
                Slider(spill, { spill = it }, valueRange = 0f..1f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(largestOnly, { largestOnly = it })
                    Text("الشخص الأكبر بس (بيشيل القوارب والبحر والعناصر التانية)",
                        fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(holeFill, { holeFill = it })
                    Text("ملء الثقوب داخل الجسم والقميص", fontSize = 13.sp)
                }
            }
            if (cutMode == 1) {
                Text("حساسية القص البسيط: ${(sensitivity * 100).toInt()}%", fontSize = 13.sp)
                Slider(sensitivity, { sensitivity = it }, valueRange = 0f..1f)
            }
            Text("قصّ حواف الصورة: ${(crop * 100).toInt()}%", fontSize = 13.sp)
            Slider(crop, { crop = it }, valueRange = 0f..0.35f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    original = original?.let { rotateBitmap(it, 90f) }
                    baseConf = null; alphaMask = null
                }) { Text("⟳ تدوير") }
                OutlinedButton(onClick = {
                    original = original?.let { flipBitmap(it) }
                    baseConf = null; alphaMask = null
                }) { Text("⇋ قلب") }
            }
            SectionTitle("معاينة وإصلاح بالفرشاة")
            Text("خلفية المعاينة:", fontSize = 13.sp)
            ChipRow(listOf("مربعات شفافة", "غامقة", "بيضاء", "خضراء", "زرقاء"),
                previewBg) { previewBg = it }
            ChipRow(listOf("بلا فرشاة", "🧽 امسح خلفية", "🖌️ ارجع تفاصيل", "✋ حرّك الصورة"),
                brushMode) { brushMode = it }
            if (brushMode == 1 || brushMode == 2) {
                Text("حجم الفرشاة: ${(brushSize * 100).toInt()}%", fontSize = 13.sp)
                Slider(brushSize, { brushSize = it }, valueRange = 0.015f..0.2f)
            }
            Text("تكبير المعاينة: ${String.format("%.1f", zoom)}x", fontSize = 13.sp)
            Slider(zoom, { zoom = it }, valueRange = 1f..3.5f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val cur = alphaMask; val prev = undoStack.lastOrNull()
                    if (cur != null && prev != null) {
                        redoStack = redoStack + listOf(cur)
                        undoStack = undoStack.dropLast(1)
                        alphaMask = prev; applyAlpha()
                    }
                }, enabled = undoStack.isNotEmpty()) { Text("↩ تراجع") }
                OutlinedButton(onClick = {
                    val cur = alphaMask; val next = redoStack.lastOrNull()
                    if (cur != null && next != null) {
                        undoStack = undoStack + listOf(cur)
                        redoStack = redoStack.dropLast(1)
                        alphaMask = next; applyAlpha()
                    }
                }, enabled = redoStack.isNotEmpty()) { Text("↪ إعادة") }
                OutlinedButton(onClick = { refineFromBase() },
                    enabled = baseConf != null) { Text("إعادة القص الأصلي") }
            }
            processed?.let { bmp ->
                Box(Modifier.fillMaxWidth()
                    .aspectRatio(bmp.width.toFloat() / bmp.height)
                    .clip(RoundedCornerShape(14.dp))
                    .pointerInput(brushMode, zoom) {
                        if (brushMode == 0) return@pointerInput
                        detectDragGestures(
                            onDragStart = { offset ->
                                if (brushMode == 1 || brushMode == 2) {
                                    alphaMask?.let { undoStack = (undoStack + listOf(it)).takeLast(20) }
                                    redoStack = emptyList()
                                }
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                if (brushMode == 3) {
                                    panX += dragAmount.x; panY += dragAmount.y
                                } else if (brushMode == 1 || brushMode == 2) {
                                    val src = croppedBmp; val alpha = alphaMask
                                    if (src != null && alpha != null) {
                                        val nx = ((change.position.x - panX - size.width / 2f) / zoom +
                                            size.width / 2f) / size.width
                                        val ny = ((change.position.y - panY - size.height / 2f) / zoom +
                                            size.height / 2f) / size.height
                                        alphaMask = MaskOps.brush(alpha, src.width, src.height,
                                            nx * src.width, ny * src.height,
                                            brushSize * src.width / zoom, brushMode == 2)
                                        applyAlpha()
                                    }
                                }
                            })
                    }) {
                    CheckerBackground(previewBg, Modifier.fillMaxSize())
                    Image(bmp.asImageBitmap(), "معاينة القص",
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = zoom; scaleY = zoom
                            translationX = panX; translationY = panY
                        }, contentScale = ContentScale.FillBounds)
                }
                Text("امسح أي بقايا بحر أو قوارب، وارجع أي جزء انقصّ من القبعة أو القميص. " +
                    "كبّر وحرّك لتشتغل على الحواف بدقة.", fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(halfBody, { halfBody = it })
                Text("نصف جسم (بلا أرجل: تلويح وكلام وانحناءة فقط)", fontSize = 13.sp)
            }
            SectionTitle("مفاصل تلقائية بالذكاء الاصطناعي")
            Text("نموذج ML Kit بيقرأ 33 نقطة بالجسم وبيعبّي المفاصل لحاله، " +
                "مع ثقة كل نقطة. النقاط الضعيفة بتضل يدوية لتصححها باللمس تحت.",
                fontSize = 12.sp)
            Button(onClick = {
                val bmp = croppedBmp ?: original ?: return@Button
                poseBusy = true; poseStatus = "عم نقرأ مفاصل الجسم والوجه..."
                scope.launch {
                    try {
                        val auto = withContext(Dispatchers.Default) {
                            PoseFace.autoJoints(context, bmp, joints)
                        }
                        joints = auto.result.joints
                        jointConfidence = auto.result.confidence
                        if (auto.result.halfBody) halfBody = true
                        poseStatus = auto.summary
                    } catch (e: Exception) {
                        poseStatus = e.message ?: "تعذّر كشف المفاصل"
                    } finally { poseBusy = false }
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = !poseBusy && !busy) {
                Text(if (poseBusy) "عم نقرأ المفاصل..." else "✨ عبّي المفاصل تلقائياً")
            }
            if (poseStatus.isNotEmpty()) Text(poseStatus, fontSize = 12.sp)
            if (jointConfidence.isNotEmpty()) {
                Text(jointConfidence.entries.sortedBy { it.value }
                    .joinToString(" • ") {
                        "${it.key.label} ${(it.value * 100).toInt()}%"
                    }, fontSize = 11.sp)
            }
            SectionTitle("معالج المفاصل باللمس (تصحيح يدوي)")
            val jointList = Joint.values().filter {
                !halfBody || it in listOf(Joint.NECK, Joint.SHOULDER_L, Joint.ELBOW_L,
                    Joint.WRIST_L, Joint.SHOULDER_R, Joint.ELBOW_R, Joint.WRIST_R)
            }
            val currentJoint = jointList[min(step, jointList.size - 1)]
            Text("الخطوة ${min(step + 1, jointList.size)} من ${jointList.size}: " +
                "اسحب النقطة الحمراء لمكان «${currentJoint.label}» على صورتك، " +
                "أو اضغط على المكان الصحيح مباشرة.", fontSize = 14.sp)
            processed?.let { bmp ->
                Box(Modifier.fillMaxWidth()
                    .aspectRatio(bmp.width.toFloat() / bmp.height)
                    .background(Color(0xFF263238), RoundedCornerShape(14.dp))
                    .pointerInput(currentJoint) {
                        detectTapGestures { offset ->
                            val p = Pt((offset.x / size.width).coerceIn(0f, 1f),
                                (offset.y / size.height).coerceIn(0f, 1f))
                            joints = joints + (currentJoint to p)
                        }
                    }
                    .pointerInput(currentJoint) {
                        detectDragGestures { change, _ ->
                            val p = Pt((change.position.x / size.width).coerceIn(0f, 1f),
                                (change.position.y / size.height).coerceIn(0f, 1f))
                            joints = joints + (currentJoint to p)
                        }
                    }) {
                    Image(bmp.asImageBitmap(), "الشخصية", Modifier.fillMaxSize(),
                        contentScale = ContentScale.FillBounds)
                    Canvas(Modifier.fillMaxSize()) {
                        val pairs = listOf(
                            Joint.NECK to Joint.SHOULDER_L, Joint.SHOULDER_L to Joint.ELBOW_L,
                            Joint.ELBOW_L to Joint.WRIST_L, Joint.NECK to Joint.SHOULDER_R,
                            Joint.SHOULDER_R to Joint.ELBOW_R, Joint.ELBOW_R to Joint.WRIST_R,
                            Joint.NECK to Joint.HIP_L, Joint.HIP_L to Joint.KNEE_L,
                            Joint.KNEE_L to Joint.ANKLE_L, Joint.NECK to Joint.HIP_R,
                            Joint.HIP_R to Joint.KNEE_R, Joint.KNEE_R to Joint.ANKLE_R)
                        pairs.forEach { (a, b) ->
                            val pa = joints[a] ?: defaultJoints()[a]!!
                            val pb = joints[b] ?: defaultJoints()[b]!!
                            drawLine(Color(0xAAFFB020), Offset(pa.x * size.width, pa.y * size.height),
                                Offset(pb.x * size.width, pb.y * size.height), strokeWidth = 4f)
                        }
                        Joint.values().forEach { j ->
                            val p = joints[j] ?: defaultJoints()[j]!!
                            val isCur = j == currentJoint
                            drawCircle(if (isCur) Color.Red else Color(0xFFFFB020),
                                if (isCur) 22f else 13f,
                                Offset(p.x * size.width, p.y * size.height))
                            drawCircle(Color.White, if (isCur) 22f else 13f,
                                Offset(p.x * size.width, p.y * size.height),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { step = max(0, step - 1) },
                    enabled = step > 0) { Text("السابق") }
                OutlinedButton(onClick = { step = min(jointList.size - 1, step + 1) },
                    enabled = step < jointList.size - 1) { Text("تخطي / التالي") }
                OutlinedButton(onClick = { joints = defaultJoints() }) {
                    Text("إعادة النقاط")
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = {
                val bmp = processed
                if (bmp == null) { error = "اختر صورة أولاً."; return@Button }
                if (busy) { error = "استنى يخلص القص أولاً."; return@Button }
                scope.launch {
                    val fileName = withContext(Dispatchers.IO) {
                        StudioStore.saveImage(context, bmp, "char-")
                    }
                    onSave(CharacterDef(
                        id = editing?.id ?: newId("char"),
                        name = name.ifBlank { "شخصيتي" },
                        kind = CharKind.IMPORTED, imageFile = fileName,
                        joints = joints, halfBody = halfBody))
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text("💾 احفظ الشخصية في شخصياتي")
            }
        }
    }
}

@Composable
private fun CheckerBackground(kind: Int, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        when (kind) {
            1 -> drawRect(Color(0xFF263238))
            2 -> drawRect(Color.White)
            3 -> drawRect(Color(0xFF00C853))
            4 -> drawRect(Color(0xFF2962FF))
            else -> {
                val cell = 28f
                var y = 0f; var row = 0
                while (y < size.height) {
                    var x = 0f; var col = 0
                    while (x < size.width) {
                        drawRect(
                            if ((row + col) % 2 == 0) Color(0xFFECEFF1) else Color(0xFF90A4AE),
                            topLeft = Offset(x, y),
                            size = androidx.compose.ui.geometry.Size(cell, cell))
                        x += cell; col++
                    }
                    y += cell; row++
                }
            }
        }
    }
}


private fun rotateBitmap(src: Bitmap, deg: Float): Bitmap {
    val m = Matrix().apply { postRotate(deg) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
}
private fun flipBitmap(src: Bitmap): Bitmap {
    val m = Matrix().apply { postScale(-1f, 1f) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
}

@Composable
private fun DesignCharacterScreen(
    editing: CharacterDef?, onBack: () -> Unit, onSave: (CharacterDef) -> Unit
) {
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var spec by remember { mutableStateOf(editing?.design ?: DesignSpec()) }
    val preview = remember(spec) { renderDesigned(spec) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("رجوع") }
            Spacer(Modifier.width(10.dp))
            Text("🎨 صمّم شخصية", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Text("من أجزاء مرسومة داخل التطبيق، معاينة حية، وقابلة للتحريك فوراً.",
            fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(1.1f)
            .background(Color(0xFF263238), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center) {
            Image(preview.asImageBitmap(), "معاينة الشخصية", Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(name, { name = it }, label = { Text("اسم الشخصية") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        SectionTitle("النوع")
        ChipRow(DesignType.values().map { it.label }, spec.type.ordinal) {
            spec = spec.copy(type = DesignType.values()[it])
        }
        SectionTitle("لون الفرو / البشرة / الجسم")
        ColorRow(spec.bodyColor) { spec = spec.copy(bodyColor = it) }
        SectionTitle("لون الملابس")
        ColorRow(spec.clothesColor) { spec = spec.copy(clothesColor = it) }
        SectionTitle("العيون")
        ChipRow(listOf("كبيرة", "فرحة", "نعسانة"), spec.eyeStyle) {
            spec = spec.copy(eyeStyle = it)
        }
        SectionTitle("الأذنان")
        ChipRow(listOf("طويلة / مدببة", "قصيرة / مستديرة", "بلا أذنين"), spec.earStyle) {
            spec = spec.copy(earStyle = it)
        }
        SectionTitle("الملابس")
        ChipRow(listOf("قميص ومريلة", "ثوب", "جاكيت", "بسيطة"), spec.clothes) {
            spec = spec.copy(clothes = it)
        }
        SectionTitle("إكسسوار")
        ChipRow(listOf("بلا", "مطرقة", "نجمة", "فيونكة", "ربطة"), spec.accessory) {
            spec = spec.copy(accessory = it)
        }
        SectionTitle("قبعة")
        ChipRow(listOf("بلا", "كاب", "تاج", "قبعة طباخ"), spec.hat) {
            spec = spec.copy(hat = it)
        }
        Spacer(Modifier.height(14.dp))
        Button(onClick = {
            onSave(CharacterDef(
                id = editing?.id ?: newId("char"),
                name = name.ifBlank { "شخصية ${spec.type.label}" },
                kind = CharKind.DESIGNED, design = spec, joints = defaultJoints()))
        }, modifier = Modifier.fillMaxWidth()) {
            Text("💾 احفظها في شخصياتي وحرّكها فوراً")
        }
    }
}

@Composable
private fun PlaceEditScreen(
    editing: PlaceDef?, onBack: () -> Unit, onSave: (PlaceDef) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var place by remember {
        mutableStateOf(editing ?: PlaceDef(newId("myplace"), "مكاني الجديد", PlaceKind.NATURE))
    }
    var photoBmp by remember {
        mutableStateOf<Bitmap?>(place.imageFile.takeIf { it.isNotBlank() }
            ?.let { StudioStore.loadImage(context, it) })
    }
    val workshop = remember { StudioStore.assetBitmap(context, "character/workshop.jpg") }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val raw = BitmapFactory.decodeStream(input)
                    if (raw != null && max(raw.width, raw.height) > 1400) {
                        val s = 1400f / max(raw.width, raw.height)
                        Bitmap.createScaledBitmap(raw, (raw.width * s).toInt(),
                            (raw.height * s).toInt(), true)
                    } else raw
                }
            }
            if (bmp != null) {
                photoBmp = bmp
                val fileName = withContext(Dispatchers.IO) {
                    StudioStore.saveImage(context, bmp, "place-")
                }
                place = place.copy(kind = PlaceKind.PHOTO, imageFile = fileName)
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("رجوع") }
            Spacer(Modifier.width(10.dp))
            Text("🏠 صمّم المكان", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(16.dp))) {
            drawPlace(drawContext.canvas.nativeCanvas, size.width.toInt(),
                size.height.toInt(), place, 1.2f, 0f, photoBmp, workshop)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(place.name, { place = place.copy(name = it) },
            label = { Text("اسم المكان") }, modifier = Modifier.fillMaxWidth(),
            singleLine = true)
        SectionTitle("نوع المكان")
        ChipRow(PlaceKind.values().map { it.label }, place.kind.ordinal) {
            place = place.copy(kind = PlaceKind.values()[it])
        }
        if (place.kind == PlaceKind.PHOTO) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = { picker.launch(arrayOf("image/*")) },
                modifier = Modifier.fillMaxWidth()) {
                Text("اختر صورة المكان من المعرض")
            }
        }
        SectionTitle("وقت اليوم والإضاءة")
        ChipRow(DayTime.values().map { it.label }, place.dayTime.ordinal) {
            place = place.copy(dayTime = DayTime.values()[it])
        }
        SectionTitle("لون الجدران / الخلفية")
        ColorRow(place.wallColor) { place = place.copy(wallColor = it) }
        SectionTitle("لون اللمسات")
        ColorRow(place.accentColor) { place = place.copy(accentColor = it) }
        SectionTitle("عناصر المكان")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PLACE_ELEMENTS.forEach { el ->
                FilterChip(selected = el in place.elements, onClick = {
                    place = place.copy(elements = if (el in place.elements)
                        place.elements - el else place.elements + el)
                }, label = { Text(el, fontSize = 13.sp) })
            }
        }
        Spacer(Modifier.height(14.dp))
        Button(onClick = { onSave(place.copy(name = place.name.ifBlank { "مكاني" })) },
            modifier = Modifier.fillMaxWidth()) {
            Text("💾 احفظ في أماكني")
        }
    }
}

@Composable
private fun SceneEditorScreen(
    scene: SceneDef, characters: List<CharacterDef>, places: List<PlaceDef>,
    isQuick: Boolean, rendering: Boolean,
    onBack: () -> Unit, onChange: (SceneDef) -> Unit,
    onRender: (Boolean, Float, Boolean, FloatArray?, String?) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedActor by remember(scene.id) { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(0.8f) }
    var quality1080 by remember { mutableStateOf(false) }
    var music by remember { mutableStateOf(true) }
    var audioMode by remember { mutableIntStateOf(0) } // 0 dialogue TTS, 1 record, 2 import
    var recordedFile by remember { mutableStateOf<File?>(null) }
    var recorder by remember { mutableStateOf<AudioImport.Recorder?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var importedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var importedAudioName by remember { mutableStateOf("") }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val f = File(context.cacheDir, "studio-voice.wav")
            val rec = AudioImport.Recorder(f)
            if (rec.start()) { recorder = rec; recordedFile = f; isRecording = true }
        } else onMessage("بلا إذن ميكروفون ما فينا نسجّل. فيك تستورد ملفاً صوتياً.")
    }
    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            importedAudioUri = uri
            importedAudioName = uri.lastPathSegment ?: "ملف صوتي"
        }
    }

    fun updateActor(idx: Int, actor: ActorScene) {
        onChange(scene.copy(actors = scene.actors.mapIndexed { i, a ->
            if (i == idx) actor else a
        }))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("رجوع") }
            Spacer(Modifier.width(10.dp))
            Text(if (isQuick) "🎬 مشهد سريع" else "🎬 تحرير المشهد",
                fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        ScenePreview(scene = scene, characters = characters, places = places, playing = true)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(scene.title, { onChange(scene.copy(title = it)) },
            label = { Text("اسم المشهد") }, modifier = Modifier.fillMaxWidth(),
            singleLine = true)
        Text("مدة المشهد: ${scene.durationSec.toInt()} ثانية (بتطول تلقائياً إذا الحوار أطول)",
            fontSize = 13.sp)
        Slider(scene.durationSec, { onChange(scene.copy(durationSec = it)) },
            valueRange = 3f..30f)
        SectionTitle("المكان")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            places.forEach { place ->
                FilterChip(selected = scene.placeId == place.id,
                    onClick = { onChange(scene.copy(placeId = place.id)) },
                    label = { Text(place.name, fontSize = 13.sp) })
            }
        }
        SectionTitle("الشخصيات بالمشهد (${scene.actors.size} من 4)")
        if (scene.actors.size >= 4)
            Text("وصلت للحد: 4 شخصيات، أكثر من هيك بيبطّئ المعاينة والرندر.",
                fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            scene.actors.forEachIndexed { i, actor ->
                val def = characters.firstOrNull { it.id == actor.charId }
                FilterChip(selected = selectedActor == i,
                    onClick = { selectedActor = i },
                    label = { Text("${i + 1}. ${def?.name ?: "شخصية"}", fontSize = 13.sp) })
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            characters.forEach { def ->
                OutlinedButton(onClick = {
                    if (scene.actors.size >= 4) {
                        onMessage("الحد 4 شخصيات بالمشهد حتى يضل الرندر سريعاً على تلفونك.")
                    } else {
                        val x = when (scene.actors.size) {
                            0 -> 0.5f; 1 -> 0.72f; 2 -> 0.28f; else -> 0.5f
                        }
                        val actors = if (scene.actors.size == 1)
                            listOf(scene.actors[0].copy(x = 0.30f),
                                ActorScene(def.id, x, layer = 1, flip = true,
                                    dialogue = "", voicePitch = 1.2f))
                        else scene.actors + ActorScene(def.id, x,
                            layer = scene.actors.size, voicePitch = 1f + scene.actors.size * 0.12f)
                        onChange(scene.copy(actors = actors))
                        selectedActor = actors.size - 1
                    }
                }) { Text("＋ ${def.name}", fontSize = 12.sp) }
            }
        }
        val actor = scene.actors.getOrNull(selectedActor)
        if (actor != null) {
            val def = characters.firstOrNull { it.id == actor.charId }
            SectionTitle("إعدادات: ${def?.name ?: "الشخصية"}")
            if (scene.actors.size > 1) {
                OutlinedButton(onClick = {
                    onChange(scene.copy(actors = scene.actors.filterIndexed { i, _ ->
                        i != selectedActor
                    }))
                    selectedActor = 0
                }) { Text("أزلها من المشهد") }
            }
            Text("الموضع يمين/يسار", fontSize = 13.sp)
            Slider(actor.x, { updateActor(selectedActor, actor.copy(x = it)) },
                valueRange = 0.12f..0.88f)
            Text("الحجم", fontSize = 13.sp)
            Slider(actor.scale, { updateActor(selectedActor, actor.copy(scale = it)) },
                valueRange = 0.45f..1.5f)
            Text("بداية حركتها بعد: ${actor.startAt.toInt()} ثانية", fontSize = 13.sp)
            Slider(actor.startAt, { updateActor(selectedActor, actor.copy(startAt = it)) },
                valueRange = 0f..10f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = actor.flip,
                    onClick = { updateActor(selectedActor, actor.copy(flip = !actor.flip)) },
                    label = { Text("اعكس الاتجاه") })
                FilterChip(selected = actor.layer > 0,
                    onClick = {
                        updateActor(selectedActor,
                            actor.copy(layer = if (actor.layer > 0) 0 else 1))
                    }, label = { Text("بالأمام") })
            }
            SectionTitle("حركاتها بالتسلسل (اضغط للإضافة/الحذف)")
            if (def?.halfBody == true)
                Text("نصف جسم: المشي والهرولة والرقص والجلوس غير متاحة لها.",
                    fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionKind.values().filter { kind ->
                    (kind != ActionKind.ROTATE || def?.kind == CharKind.BUILTIN_CAT) &&
                    (def?.halfBody != true || kind !in listOf(
                        ActionKind.WALK, ActionKind.JOG, ActionKind.DANCE, ActionKind.SIT))
                }.forEach { kind ->
                    val inSeq = actor.actions.any { it.kind == kind }
                    FilterChip(selected = inSeq, onClick = {
                        val actions = if (inSeq) actor.actions.filter { it.kind != kind }
                        else actor.actions + ActionSeg(kind, 3f)
                        updateActor(selectedActor, actor.copy(
                            actions = actions.ifEmpty { listOf(ActionSeg(ActionKind.IDLE, 3f)) }))
                    }, label = { Text(kind.label, fontSize = 12.sp) })
                }
            }
            Text("التسلسل: " + actor.actions.joinToString(" ← ") {
                "${it.kind.label} (${it.durSec.toInt()}ث)"
            }, fontSize = 12.sp)
            SectionTitle("تعبير الوجه")
            ChipRow(Expression.values().map { it.label }, actor.expression.ordinal) {
                updateActor(selectedActor, actor.copy(expression = Expression.values()[it]))
            }
            SectionTitle("حوارها (بصوت مختلف لكل شخصية)")
            OutlinedTextField(actor.dialogue,
                { updateActor(selectedActor, actor.copy(dialogue = it)) },
                label = { Text("شو رح تقول؟") }, modifier = Modifier.fillMaxWidth())
            Text("حدة صوتها", fontSize = 13.sp)
            Slider(actor.voicePitch,
                { updateActor(selectedActor, actor.copy(voicePitch = it)) },
                valueRange = 0.6f..1.6f)
        }
        SectionTitle("الكاميرا والانتقال")
        ChipRow(CameraKind.values().map { it.label }, scene.camera.ordinal) {
            onChange(scene.copy(camera = CameraKind.values()[it]))
        }
        ChipRow(TransitionKind2.values().map { it.label }, scene.transition.ordinal) {
            onChange(scene.copy(transition = TransitionKind2.values()[it]))
        }
        SectionTitle("الطقس")
        ChipRow(WeatherKind.values().map { it.label }, scene.weather.ordinal) {
            onChange(scene.copy(weather = WeatherKind.values()[it]))
        }
        SectionTitle("عناصر بالمشهد")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PropKind.values().filter { it != PropKind.NONE }.forEach { prop ->
                FilterChip(selected = prop in scene.props, onClick = {
                    onChange(scene.copy(props = if (prop in scene.props)
                        scene.props - prop else scene.props + prop))
                }, label = { Text(prop.label, fontSize = 12.sp) })
            }
        }
        SectionTitle("مؤثرات")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("شرر", "قلوب", "غبار", "نجوم").forEach { fx ->
                FilterChip(selected = fx in scene.effects, onClick = {
                    onChange(scene.copy(effects = if (fx in scene.effects)
                        scene.effects - fx else scene.effects + fx))
                }, label = { Text(fx, fontSize = 12.sp) })
            }
            FilterChip(selected = scene.bubbles,
                onClick = { onChange(scene.copy(bubbles = !scene.bubbles)) },
                label = { Text("فقاعات كلام", fontSize = 12.sp) })
        }
        OutlinedTextField(scene.caption, { onChange(scene.copy(caption = it)) },
            label = { Text("ترجمة / نص أسفل الشاشة (اختياري)") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        SectionTitle("سرعة الحركة (أهدأ = أجمل)")
        Slider(speed, { speed = it }, valueRange = 0.45f..1.3f)
        if (isQuick) {
            SectionTitle("الصوت")
            ChipRow(listOf("حوار بصوت التلفون", "تسجيل صوتي", "استيراد صوت"), audioMode) {
                audioMode = it
            }
            when (audioMode) {
                1 -> {
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = {
                        if (isRecording) {
                            recorder?.stop(); recorder = null; isRecording = false
                            Toast.makeText(context, "انحفظ تسجيلك", Toast.LENGTH_SHORT).show()
                        } else if (ContextCompat.checkSelfPermission(context,
                                Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED) {
                            val f = File(context.cacheDir, "studio-voice.wav")
                            val rec = AudioImport.Recorder(f)
                            if (rec.start()) {
                                recorder = rec; recordedFile = f; isRecording = true
                            }
                        } else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }) { Text(if (isRecording) "⏹ أوقف التسجيل" else "🎙️ سجّل صوتك") }
                    Text("التسجيل بيحرّك فم الشخصية الأولى المختارة.",
                        fontSize = 12.sp)
                }
                2 -> {
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = { audioPicker.launch(arrayOf("audio/*")) }) {
                        Text(if (importedAudioName.isEmpty()) "استورد ملفاً صوتياً"
                        else "الصوت: $importedAudioName")
                    }
                }
                else -> Text("كل شخصية بتقول حوارها بالتناوب، وفم المتكلمة بس بيتحرك.",
                    fontSize = 12.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(music, { music = it }); Text("موسيقى مزاجية مولّدة", fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(quality1080, { quality1080 = it })
            Text("جودة 1080 (أبطأ بكثير على التلفون، 720 هي الموصى بها)", fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))
        Button(onClick = {
            when {
                !isQuick || audioMode == 0 ->
                    onRender(quality1080, speed, music, null, null)
                audioMode == 1 -> {
                    val f = recordedFile
                    if (f == null || !f.exists() || f.length() < 4000) {
                        onMessage("سجّل صوتك أولاً، أو اختر حوار بصوت التلفون.")
                    } else scope.launch {
                        val pcm = withContext(Dispatchers.IO) { AudioImport.decodeFile(f) }
                        onRender(quality1080, speed, music, pcm,
                            scene.actors.getOrNull(selectedActor)?.charId)
                    }
                }
                else -> {
                    val uri = importedAudioUri
                    if (uri == null) onMessage("استورد ملفاً صوتياً أولاً.")
                    else scope.launch {
                        val pcm = withContext(Dispatchers.IO) {
                            AudioImport.decodeUri(context, uri)
                        }
                        onRender(quality1080, speed, music, pcm,
                            scene.actors.getOrNull(selectedActor)?.charId)
                    }
                }
            }
        }, modifier = Modifier.fillMaxWidth(), enabled = !rendering) {
            Text("🎥 أخرج المشهد فيديو MP4")
        }
        LimitsCard()
    }
}

@Composable
private fun ProjectsTab(
    projects: List<StoryProject>,
    onOpen: (StoryProject) -> Unit,
    onCreate: (ProjectKind, String) -> Unit,
    onTemplate: (StoryProject) -> Unit,
    onDelete: (StoryProject) -> Unit,
    onBackupDone: (String) -> Unit,
    onMessage: (String) -> Unit,
    onImported: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var newKind by remember { mutableStateOf(ProjectKind.SERIES) }
    var newName by remember { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val tmp = File(context.cacheDir, "studio-backup.zip")
                    StudioStore.exportBackup(context, tmp)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        tmp.inputStream().use { it.copyTo(out) }
                    }
                }
                onBackupDone("انحفظت النسخة الاحتياطية ملفاً واحداً: شخصيات وأماكن ومشاريع وصور.")
            } catch (e: Exception) { onMessage("تعذّر النسخ الاحتياطي: ${e.message}") }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                val msg = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        StudioStore.importBackup(context, input)
                    } ?: "تعذّرت قراءة الملف."
                }
                onImported(); onBackupDone(msg)
            } catch (e: Exception) { onMessage("تعذّر الاستيراد: ${e.message}") }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Text("📺 استوديو القصص", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("منظومة متكاملة: مسلسل بحلقات، فيلم قصير، أو دعاية، " +
            "بمشاهد وأماكن وشخصيات وحوار وكاميرا وموسيقى، وكلها تنحفظ تلقائياً.",
            fontSize = 14.sp)
        SectionTitle("مشروع جديد")
        ChipRow(ProjectKind.values().map { it.label }, newKind.ordinal) {
            newKind = ProjectKind.values()[it]
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(newName, { newName = it },
            label = { Text("اسم المشروع") }, modifier = Modifier.fillMaxWidth(),
            singleLine = true)
        Spacer(Modifier.height(6.dp))
        Button(onClick = {
            onCreate(newKind, newName.ifBlank { "مشروعي الجديد" }); newName = ""
        }, modifier = Modifier.fillMaxWidth()) {
            Text("＋ أنشئ ${newKind.label}")
        }
        SectionTitle("قوالب قصص جاهزة (قابلة للتعديل)")
        storyTemplates().forEach { template ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(template.name, fontWeight = FontWeight.Bold)
                        Text("${template.kind.label} • ${template.episodes.size} حلقة • " +
                            "${template.episodes.sumOf { it.scenes.size }} مشاهد جاهزة بالحوار",
                            fontSize = 12.sp)
                    }
                    Button(onClick = { onTemplate(template) }) { Text("افتحه") }
                }
            }
        }
        SectionTitle("مشاريعي (${projects.size})")
        if (projects.isEmpty())
            Text("ما عندك مشاريع بعد، أنشئ واحداً أو افتح قالباً جاهزاً.", fontSize = 13.sp)
        projects.forEach { project ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp)) {
                    Text(project.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("${project.kind.label} • ${project.episodes.size} حلقة • " +
                        "${project.episodes.sumOf { it.scenes.size }} مشهد • محفوظ تلقائياً",
                        fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { onOpen(project) }) { Text("افتح واستكمل") }
                        OutlinedButton(onClick = { onDelete(project) }) { Text("حذف") }
                    }
                }
            }
        }
        SectionTitle("نسخ احتياطي")
        Text("شخصياتك وأماكنك ومشاريعك وصورها في ملف واحد، احفظه عندك واسترجعه متى بدك.",
            fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                exportLauncher.launch("نسخة-استوديو-القصص-الاحتياطية.zip")
            }) { Text("⬇ تصدير نسخة") }
            OutlinedButton(onClick = {
                importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
            }) { Text("⬆ استيراد نسخة") }
        }
        LimitsCard()
    }
}

@Composable
private fun ProjectScreen(
    project: StoryProject, characters: List<CharacterDef>, places: List<PlaceDef>,
    onBack: () -> Unit, onChange: (StoryProject) -> Unit,
    onEditScene: (Int, Int) -> Unit,
    onRenderEpisode: (EpisodeDef) -> Unit, rendering: Boolean
) {
    var epIdx by remember(project.id) { mutableIntStateOf(0) }
    var previewing by remember { mutableStateOf(false) }
    val episode = project.episodes.getOrNull(epIdx)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("رجوع") }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(project.name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${project.kind.label} • ينحفظ تلقائياً مع كل تعديل", fontSize = 12.sp)
            }
        }
        SectionTitle("عنوان البداية والنهاية")
        OutlinedTextField(project.openingTitle,
            { onChange(project.copy(openingTitle = it)) },
            label = { Text("عنوان البداية") }, modifier = Modifier.fillMaxWidth(),
            singleLine = true)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(project.endingTitle,
            { onChange(project.copy(endingTitle = it)) },
            label = { Text("عنوان النهاية") }, modifier = Modifier.fillMaxWidth(),
            singleLine = true)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(project.credits, { onChange(project.copy(credits = it)) },
            label = { Text("اعتمادات النهاية") }, modifier = Modifier.fillMaxWidth(),
            singleLine = true)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(project.logoText, { onChange(project.copy(logoText = it)) },
            label = { Text("شعار / اسم المحل (للدعاية)") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(project.music, { onChange(project.copy(music = it)) })
            Text("موسيقى مزاجية", fontSize = 13.sp)
            Spacer(Modifier.width(14.dp))
            Switch(project.sfx, { onChange(project.copy(sfx = it)) })
            Text("مؤثرات صوتية", fontSize = 13.sp)
        }
        SectionTitle(if (project.kind == ProjectKind.SERIES) "الحلقات" else "الأجزاء")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            project.episodes.forEachIndexed { i, ep ->
                FilterChip(selected = epIdx == i, onClick = { epIdx = i },
                    label = { Text(ep.title, fontSize = 13.sp) })
            }
            OutlinedButton(onClick = {
                val n = project.episodes.size + 1
                val ep = EpisodeDef(newId("ep"),
                    if (project.kind == ProjectKind.SERIES) "الحلقة $n" else "جزء $n",
                    listOf(SceneDef(newId("sc"), "المشهد 1", "place-nature", 8f,
                        listOf(ActorScene("builtin-cat", 0.5f, dialogue = "مرحباً!")))))
                onChange(project.copy(episodes = project.episodes + ep))
                epIdx = project.episodes.size
            }) { Text("＋ حلقة جديدة") }
        }
        if (episode != null) {
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(episode.title, { title ->
                onChange(project.copy(episodes = project.episodes.mapIndexed { i, ep ->
                    if (i == epIdx) ep.copy(title = title) else ep
                }))
            }, label = { Text("اسم الحلقة") }, modifier = Modifier.fillMaxWidth(),
                singleLine = true)
            if (project.episodes.size > 1) {
                OutlinedButton(onClick = {
                    onChange(project.copy(episodes =
                        project.episodes.filterIndexed { i, _ -> i != epIdx }))
                    epIdx = 0
                }) { Text("حذف هذه الحلقة") }
            }
            SectionTitle("الخط الزمني للمشاهد (${episode.scenes.size})")
            Text("المدة الكلية تقريباً ${project.totalDuration(episode).toInt()} ثانية مع العناوين. " +
                "مشاهد قصيرة = رندر أسرع على تلفونك.", fontSize = 12.sp)
            episode.scenes.forEachIndexed { si, scene ->
                val place = places.firstOrNull { it.id == scene.placeId }
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(10.dp)) {
                        Text("${si + 1}. ${scene.title} • ${place?.name ?: ""} • " +
                            "${scene.durationSec.toInt()}ث • ${scene.actors.size} شخصية",
                            fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        val dialogue = scene.actors.mapNotNull { a ->
                            val def = characters.firstOrNull { it.id == a.charId }
                            if (a.dialogue.isBlank()) null
                            else "${def?.name ?: ""}: ${a.dialogue}"
                        }.joinToString("\n")
                        if (dialogue.isNotEmpty()) Text(dialogue, fontSize = 12.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { onEditScene(epIdx, si) }) { Text("حرّك وعدّل") }
                            OutlinedButton(onClick = {
                                if (si > 0) {
                                    val list = episode.scenes.toMutableList()
                                    val tmp = list[si - 1]; list[si - 1] = list[si]; list[si] = tmp
                                    onChange(project.copy(episodes =
                                        project.episodes.mapIndexed { i, ep ->
                                            if (i == epIdx) ep.copy(scenes = list) else ep
                                        }))
                                }
                            }, enabled = si > 0) { Text("⬆ قبل") }
                            OutlinedButton(onClick = {
                                if (si < episode.scenes.size - 1) {
                                    val list = episode.scenes.toMutableList()
                                    val tmp = list[si + 1]; list[si + 1] = list[si]; list[si] = tmp
                                    onChange(project.copy(episodes =
                                        project.episodes.mapIndexed { i, ep ->
                                            if (i == epIdx) ep.copy(scenes = list) else ep
                                        }))
                                }
                            }, enabled = si < episode.scenes.size - 1) { Text("⬇ بعد") }
                            OutlinedButton(onClick = {
                                val copy = scene.copy(id = newId("sc"),
                                    title = scene.title + " (نسخة)")
                                val list = episode.scenes.toMutableList()
                                list.add(si + 1, copy)
                                onChange(project.copy(episodes =
                                    project.episodes.mapIndexed { i, ep ->
                                        if (i == epIdx) ep.copy(scenes = list) else ep
                                    }))
                            }) { Text("نسخ") }
                            OutlinedButton(onClick = {
                                onChange(project.copy(episodes =
                                    project.episodes.mapIndexed { i, ep ->
                                        if (i == epIdx) ep.copy(scenes =
                                            ep.scenes.filterIndexed { j, _ -> j != si })
                                        else ep
                                    }))
                            }) { Text("حذف") }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                val n = episode.scenes.size + 1
                val scene = SceneDef(newId("sc"), "المشهد $n", "place-nature", 8f,
                    listOf(ActorScene("builtin-cat", 0.5f, dialogue = "")))
                onChange(project.copy(episodes = project.episodes.mapIndexed { i, ep ->
                    if (i == epIdx) ep.copy(scenes = ep.scenes + scene) else ep
                }))
                onEditScene(epIdx, episode.scenes.size)
            }, modifier = Modifier.fillMaxWidth()) {
                Text("＋ أضف مشهداً جديداً")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { previewing = !previewing },
                modifier = Modifier.fillMaxWidth()) {
                Text(if (previewing) "إخفاء المعاينة" else "▶ عاين الحلقة كاملة")
            }
            if (previewing && episode.scenes.isNotEmpty()) {
                ProjectPreview(episode = episode, characters = characters, places = places)
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { onRenderEpisode(episode) },
                modifier = Modifier.fillMaxWidth(), enabled = !rendering) {
                Text("🎥 أخرج ${if (project.kind == ProjectKind.SERIES) "الحلقة" else "العمل"} " +
                    "فيديو MP4 واحداً بترتيب المشاهد")
            }
        }
        LimitsCard()
    }
}

@Composable
private fun ProjectPreview(
    episode: EpisodeDef, characters: List<CharacterDef>, places: List<PlaceDef>
) {
    var sceneIdx by remember(episode.id) { mutableIntStateOf(0) }
    val scene = episode.scenes.getOrNull(sceneIdx) ?: return
    LaunchedEffect(sceneIdx, episode.id) {
        kotlinx.coroutines.delay((scene.durationSec * 1000).toLong().coerceIn(2000, 12000))
        sceneIdx = (sceneIdx + 1) % episode.scenes.size
    }
    Column {
        Text("معاينة: المشهد ${sceneIdx + 1} من ${episode.scenes.size} — ${scene.title}",
            fontSize = 13.sp, fontWeight = FontWeight.Bold)
        ScenePreview(scene = scene, characters = characters, places = places, playing = true)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = {
                sceneIdx = (sceneIdx - 1 + episode.scenes.size) % episode.scenes.size
            }) { Text("المشهد السابق") }
            OutlinedButton(onClick = {
                sceneIdx = (sceneIdx + 1) % episode.scenes.size
            }) { Text("المشهد التالي") }
        }
    }
}

@Composable
private fun GuideTab() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Text("📖 دليل استوديو القصص", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        val steps = listOf(
            "1) شخصيتك أولاً" to "من «شخصياتي»: اضغط «ضع شخصيتك» واختر صورة جسم كامل، خلّي القص الذكي يشتغل وصلّح بالفرشاة إذا لزم، وبعدها حرّك نقاط المفاصل الحمراء على الرقبة والكتفين والمرفقين والمعصمين والوركين والركبتين والكاحلين، واحفظ. أو «صمّم شخصية» واختار النوع والألوان والملابس والقبعة.",
            "2) صمّم المكان" to "من «أماكني»: اختر طبيعة أو متجر أو منزل أو ورشة أو مقهى أو مكتب أو شارع أو بحر، وبدّل وقت اليوم والألوان والعناصر، أو ارفع صورة مكان من عندك، واحفظه باسمك.",
            "3) مشهد سريع" to "من «مشهد سريع» عدّل المشهد: ضيف حتى 4 شخصيات، لكل وحدة موضع وحجم وحركات بالتسلسل وتعبير وحوار بصوت مختلف، واختار الكاميرا والطقس والعناصر والمؤثرات، وعاين مباشرة، وبعدها أخرج MP4.",
            "4) مسلسل أو فيلم أو دعاية" to "من «استوديو القصص» أنشئ مشروعاً أو افتح قالباً جاهزاً (قصة أطفال، إعلان حدادة، درس، كوميديا). ضيف حلقات، وبكل حلقة مشاهد مرتبة بالخط الزمني: رتّبها وانسخها واحذفها وعدّل مدتها، واكتب عنوان البداية والنهاية والاعتمادات وشعار الدعاية.",
            "5) الحوار والأصوات" to "اكتب حوار كل شخصية بمشهدها، وبدّل حدة صوتها حتى يتميّزوا. وقت الإخراج بيحكوا بالتناوب وفم المتكلمة بس بيتحرك مع فقاعة كلام. بالمشهد السريع فيك تسجّل صوتك أو تستورد ملفاً صوتياً.",
            "6) الإخراج" to "اضغط إخراج الحلقة، بيطلع فيديو MP4 واحد بترتيب المشاهد مع العناوين والموسيقى، وبيوصلك للمشغّل وينحفظ بفيديوهاتي وبمجلد الأفلام للمشاركة.",
            "7) الحفظ والنسخ الاحتياطي" to "كل شي ينحفظ تلقائياً على تلفونك وتكمل لاحقاً من «مشاريعي». ومن استوديو القصص صدّر نسخة احتياطية ملفاً واحداً فيه شخصياتك وأماكنك ومشاريعك وصورها.",
            "نصيحة للرندر" to "الرندر على التلفون بياخد وقت بيزيد مع طول العمل وعدد الشخصيات. قسّم الحلقة مشاهد قصيرة (5-10 ثواني)، وخلّي الجودة 720، وخلّي التطبيق مفتوح وقت الإخراج."
        )
        steps.forEach { (title, body) ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp)) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(body, fontSize = 14.sp)
                }
            }
        }
        LimitsCard()
    }
}
