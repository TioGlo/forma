@file:OptIn(ExperimentalLayoutApi::class)

package app.forma.coach.ui.meals

import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.Days
import app.forma.coach.data.MealAnalysis
import app.forma.coach.data.MealItem
import app.forma.coach.data.MealType
import app.forma.coach.data.Nutrient
import app.forma.coach.data.NutrientValues
import app.forma.coach.data.PreparedPhoto
import app.forma.coach.data.Targets
import app.forma.coach.data.autoTargets
import app.forma.coach.data.of
import app.forma.coach.data.scaled
import app.forma.coach.data.total
import app.forma.coach.data.Profile
import app.forma.coach.ui.components.ApiKeyNotice
import app.forma.coach.ui.components.ErrorNotice
import app.forma.coach.ui.components.FormaTopBar
import app.forma.coach.ui.components.SectionCard
import app.forma.coach.ui.components.SectionLabel
import app.forma.coach.ui.components.ThinkingIndicator
import app.forma.coach.ui.nav.appContainer
import app.forma.coach.ui.nav.appViewModel
import app.forma.coach.ui.theme.LocalDataColors
import app.forma.coach.ui.theme.NumberStyle
import coil3.compose.AsyncImage
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AddStage { COMPOSE, ANALYZING, REVIEW, SAVING }

data class AddMealState(
    val hasKey: Boolean = true,
    val photo: PreparedPhoto? = null,
    val photoLoading: Boolean = false,
    /** Said next to the photo box when a photo was expected and none arrived. */
    val photoNotice: String? = null,
    /** Whether the estimate on screen was made with a photo, which the review states plainly. */
    val analyzedWithPhoto: Boolean = false,
    val description: String = "",
    val mealType: MealType = MealType.forHour(LocalTime.now().hour),
    val stage: AddStage = AddStage.COMPOSE,
    val analysis: MealAnalysis? = null,
    val items: List<MealItem> = emptyList(),
    val name: String = "",
    val portion: Double = 1.0,
    val targets: Targets = Profile().autoTargets(),
    val error: String? = null,
    val saved: Boolean = false,
) {
    val totals: NutrientValues get() = items.map { it.nutrients }.total().scaled(portion)
    val canAnalyze: Boolean get() = hasKey && (photo != null || description.isNotBlank())
}

class AddMealViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val day: String = handle.get<String>("day").orEmpty()
    private val _state = MutableStateFlow(AddMealState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch { c.ai.ready.collect { has -> _state.update { it.copy(hasKey = has) } } }
        viewModelScope.launch { c.settings.profile.collect { p -> _state.update { it.copy(targets = p.targets) } } }
    }

    fun onPhotoPicked(uri: Uri) {
        _state.update { it.copy(photoLoading = true, photoNotice = null, error = null) }
        viewModelScope.launch {
            val photo = c.photos.prepare(uri)
            _state.update {
                it.copy(
                    photo = photo ?: it.photo,
                    photoLoading = false,
                    photoNotice = if (photo == null) "That image couldn't be opened. Try taking it again, or pick another." else null,
                )
            }
        }
    }

    /**
     * The camera app closed without handing a picture back. Most camera apps only do that after
     * the shot is confirmed, so leaving with Back or Close throws the picture away without a word.
     */
    fun onCameraReturnedNothing() = _state.update {
        it.copy(photoNotice = "No photo came back from the camera. After taking the picture, confirm it there (Done, OK or the tick) and it will appear here.")
    }

    fun onCameraOpened() = _state.update { it.copy(photoNotice = null) }

    fun onCameraUnavailable() = _state.update {
        it.copy(photoNotice = "No camera app could be opened. Pick a photo from the gallery instead.")
    }

    fun clearPhoto() = _state.update { it.copy(photo = null, photoNotice = null) }
    fun setDescription(text: String) = _state.update { it.copy(description = text.take(600)) }
    fun setMealType(type: MealType) = _state.update { it.copy(mealType = type) }
    fun setName(name: String) = _state.update { it.copy(name = name.take(80)) }
    fun setPortion(portion: Double) = _state.update { it.copy(portion = portion) }
    fun removeItem(index: Int) = _state.update { it.copy(items = it.items.filterIndexed { i, _ -> i != index }) }
    fun backToCompose() = _state.update { it.copy(stage = AddStage.COMPOSE, error = null) }
    fun dismissError() = _state.update { it.copy(error = null) }

    fun analyze() {
        val current = _state.value
        if (!current.canAnalyze || current.stage == AddStage.ANALYZING) return
        _state.update { it.copy(stage = AddStage.ANALYZING, error = null, photoNotice = null, analyzedWithPhoto = current.photo != null) }
        viewModelScope.launch {
            runCatching {
                c.ai.analyzeMeal(
                    photoJpeg = current.photo?.jpeg,
                    description = current.description,
                    mealType = current.mealType,
                    timeLabel = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")),
                )
            }.onSuccess { analysis ->
                if (!analysis.isFood || analysis.items.isEmpty()) {
                    _state.update {
                        it.copy(
                            stage = AddStage.COMPOSE,
                            error = analysis.summary.ifBlank { "No food found in that. Try another photo or add a description." },
                        )
                    }
                } else {
                    _state.update {
                        it.copy(stage = AddStage.REVIEW, analysis = analysis, items = analysis.items, name = analysis.mealName, portion = 1.0)
                    }
                }
            }.onFailure { e ->
                _state.update { it.copy(stage = AddStage.COMPOSE, error = e.message ?: "Analysis failed. Try again.") }
            }
        }
    }

    fun save() {
        val current = _state.value
        val analysis = current.analysis ?: return
        if (current.items.isEmpty() || current.stage == AddStage.SAVING) return
        _state.update { it.copy(stage = AddStage.SAVING) }
        viewModelScope.launch {
            runCatching {
                c.saveMeal(
                    analysis = analysis,
                    items = current.items,
                    name = current.name,
                    mealType = current.mealType,
                    portion = current.portion,
                    photo = current.photo,
                    userNote = current.description,
                    timestamp = timestampForDay(),
                )
                // A new meal changes the picture of the day, so yesterday's-style insight is stale.
                if (c.settings.insight.first()?.dayKey == Days.todayKey()) c.settings.setInsight(null)
            }.onSuccess {
                _state.update { it.copy(saved = true) }
            }.onFailure { e ->
                _state.update { it.copy(stage = AddStage.REVIEW, error = e.message ?: "Couldn't save the meal.") }
            }
        }
    }

    /** Now for today; the same clock time on the chosen day when back-filling an earlier date. */
    private fun timestampForDay(): Long {
        val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return System.currentTimeMillis()
        if (date == Days.today()) return System.currentTimeMillis()
        return date.atTime(LocalTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}

@Composable
fun AddMealScreen(onBack: () -> Unit, onSaved: () -> Unit, onOpenSettings: () -> Unit) {
    val vm = appViewModel { c, handle -> AddMealViewModel(c, handle) }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) { if (state.saved) onSaved() }
    BackHandler(enabled = state.stage == AddStage.REVIEW) { vm.backToCompose() }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        FormaTopBar(
            title = when (state.stage) {
                AddStage.REVIEW, AddStage.SAVING -> "Check the estimate"
                else -> "Log a meal"
            },
            onBack = { if (state.stage == AddStage.REVIEW) vm.backToCompose() else onBack() },
        )
        when (state.stage) {
            AddStage.COMPOSE -> ComposeStage(state, vm, onOpenSettings)
            AddStage.ANALYZING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ThinkingIndicator(
                    listOf(
                        "Looking at what's on the plate…",
                        "Estimating portions…",
                        "Working out macros…",
                        "Adding up vitamins and minerals…",
                        "Checking it against your day…",
                    ),
                    Modifier.padding(32.dp),
                )
            }
            AddStage.REVIEW, AddStage.SAVING -> ReviewStage(state, vm)
        }
    }
}

@Composable
private fun ComposeStage(state: AddMealState, vm: AddMealViewModel, onOpenSettings: () -> Unit) {
    val container = appContainer()
    var captureUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = captureUri
        Log.i("FormaPhotos", "Camera returned: saved=$ok, uri=$uri")
        if (ok && uri != null) vm.onPhotoPicked(uri) else vm.onCameraReturnedNothing()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.onPhotoPicked(uri)
    }
    val takePhoto = {
        runCatching {
            val uri = container.photos.newCaptureUri()
            captureUri = uri
            vm.onCameraOpened()
            camera.launch(uri)
        }.onFailure {
            Log.w("FormaPhotos", "Couldn't open a camera app", it)
            vm.onCameraUnavailable()
        }
        Unit
    }
    val pickPhoto = {
        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!state.hasKey) ApiKeyNotice(onOpenSettings)

        val shape = MaterialTheme.shapes.large
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
            contentAlignment = Alignment.Center,
        ) {
            val photo = state.photo
            when {
                state.photoLoading -> CircularProgressIndicator()
                photo != null -> {
                    AsyncImage(
                        model = photo.jpeg,
                        contentDescription = "Meal photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    IconButton(
                        onClick = vm::clearPhoto,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(36.dp)
                            .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                    ) { Icon(Icons.Rounded.Close, "Remove photo", tint = Color.White) }
                }
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.PhotoCamera, null, Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Show your coach the plate", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = takePhoto) {
                            Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Take photo")
                        }
                        FilledTonalButton(onClick = pickPhoto) {
                            Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Gallery")
                        }
                    }
                }
            }
        }

        state.photoNotice?.let { ErrorNotice(it) }

        OutlinedTextField(
            value = state.description,
            onValueChange = vm::setDescription,
            label = { Text(if (state.photo == null) "Describe the meal" else "Add a sentence (optional)") },
            placeholder = { Text("e.g. chicken stir-fry with rice, cooked in sesame oil. I ate about half.") },
            minLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "A photo, a description, or both. Details like cooking fat, sauces and how much you ate make the estimate much better.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MealType.entries.forEach { type ->
                FilterChip(
                    selected = state.mealType == type,
                    onClick = { vm.setMealType(type) },
                    label = { Text(type.label) },
                )
            }
        }

        state.error?.let { ErrorNotice(it) }

        Button(
            onClick = vm::analyze,
            enabled = state.canAnalyze && !state.photoLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Analyze meal")
        }
    }
}

private val portionOptions = listOf(0.25 to "¼", 0.5 to "½", 0.75 to "¾", 1.0 to "All of it", 1.5 to "1½×", 2.0 to "2×")

@Composable
private fun ReviewStage(state: AddMealState, vm: AddMealViewModel) {
    val analysis = state.analysis ?: return
    val saving = state.stage == AddStage.SAVING
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        state.photo?.let { photo ->
            AsyncImage(
                model = photo.jpeg,
                contentDescription = "Meal photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(MaterialTheme.shapes.large),
            )
        }

        OutlinedTextField(
            value = state.name,
            onValueChange = vm::setName,
            label = { Text("Meal name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (state.analyzedWithPhoto) Icons.Rounded.PhotoCamera else Icons.AutoMirrored.Rounded.Notes, null,
                Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    !state.analyzedWithPhoto -> "Estimated from your description only. No photo was attached."
                    state.description.isBlank() -> "Estimated from your photo."
                    else -> "Estimated from your photo and your description."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        MealTotalsCard(state.totals, analysis.confidence)

        if (analysis.summary.isNotBlank()) {
            Text(analysis.summary, style = MaterialTheme.typography.bodyLarge)
        }

        SectionCard {
            SectionLabel("How much of it did you eat?")
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                portionOptions.forEach { (value, label) ->
                    FilterChip(selected = state.portion == value, onClick = { vm.setPortion(value) }, label = { Text(label) })
                }
            }
        }

        ItemsCard(state.items, state.portion, onRemove = if (state.items.size > 1) vm::removeItem else null)

        NutrientBreakdown(state.totals, state.targets, "Full nutrient breakdown")

        if (analysis.assumptions.isNotBlank()) {
            SectionCard {
                SectionLabel("Assumed")
                Spacer(Modifier.height(6.dp))
                Text(analysis.assumptions, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (analysis.coachNote.isNotBlank()) CoachNote(analysis.coachNote)

        state.error?.let { ErrorNotice(it) }

        Button(
            onClick = vm::save,
            enabled = !saving && state.items.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
        ) {
            if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Text("Save to log")
        }
        TextButton(onClick = vm::backToCompose, enabled = !saving, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Not right? Add detail and re-analyze")
        }
    }
}

@Composable
fun MealTotalsCard(totals: NutrientValues, confidence: String?) {
    val colors = LocalDataColors.current
    SectionCard(color = MaterialTheme.colorScheme.primaryContainer) {
        val on = MaterialTheme.colorScheme.onPrimaryContainer
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${totals.of(Nutrient.CALORIES).roundToInt()}", style = NumberStyle.copy(fontSize = 44.sp), color = on)
            Spacer(Modifier.width(6.dp))
            Text("kcal", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium, color = on)
            Spacer(Modifier.weight(1f))
            if (!confidence.isNullOrBlank()) {
                Surface(color = on.copy(alpha = 0.12f), shape = CircleShape, modifier = Modifier.padding(bottom = 8.dp)) {
                    Text(
                        "${confidence.replaceFirstChar { it.uppercase() }} confidence",
                        Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = on,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MacroPill("Protein", totals.of(Nutrient.PROTEIN), colors.protein, Modifier.weight(1f))
            MacroPill("Carbs", totals.of(Nutrient.CARBS), colors.carbs, Modifier.weight(1f))
            MacroPill("Fat", totals.of(Nutrient.FAT), colors.fat, Modifier.weight(1f))
            MacroPill("Fiber", totals.of(Nutrient.FIBER), colors.good, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MacroPill(label: String, grams: Double, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Text("${grams.roundToInt()} g", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun ItemsCard(items: List<MealItem>, portion: Double, onRemove: ((Int) -> Unit)?) {
    SectionCard {
        SectionLabel("What's in it")
        items.forEachIndexed { index, item ->
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        item.portion.ifBlank { "${item.grams.roundToInt()} g" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${(item.nutrients.of(Nutrient.CALORIES) * portion).roundToInt()} kcal",
                    style = MaterialTheme.typography.labelLarge,
                )
                if (onRemove != null) {
                    IconButton(onClick = { onRemove(index) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, "Remove ${item.name}", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun CoachNote(text: String, label: String = "Coach") {
    SectionCard(color = MaterialTheme.colorScheme.tertiaryContainer) {
        val on = MaterialTheme.colorScheme.onTertiaryContainer
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = on)
            Spacer(Modifier.width(8.dp))
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = on)
        }
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = on)
    }
}
