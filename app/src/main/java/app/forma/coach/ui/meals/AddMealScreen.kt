@file:OptIn(ExperimentalLayoutApi::class)

package app.forma.coach.ui.meals

import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.Days
import app.forma.coach.data.Meal
import app.forma.coach.data.MealAnalysis
import app.forma.coach.data.MealItem
import app.forma.coach.data.MealType
import app.forma.coach.data.Nutrient
import app.forma.coach.data.NutrientValues
import app.forma.coach.data.PreparedPhoto
import app.forma.coach.data.Profile
import app.forma.coach.data.Targets
import app.forma.coach.data.autoTargets
import app.forma.coach.data.of
import app.forma.coach.data.scaled
import app.forma.coach.data.total
import app.forma.coach.ui.components.ApiKeyNotice
import app.forma.coach.ui.components.Choice
import app.forma.coach.ui.components.CoachNote
import app.forma.coach.ui.components.ErrorNotice
import app.forma.coach.ui.components.FormaTopBar
import app.forma.coach.ui.components.Plate
import app.forma.coach.ui.components.PrimaryButton
import app.forma.coach.ui.components.SecondaryButton
import app.forma.coach.ui.components.Section
import app.forma.coach.ui.components.Stat
import app.forma.coach.ui.components.ThinkingIndicator
import app.forma.coach.ui.nav.appContainer
import app.forma.coach.ui.nav.appViewModel
import app.forma.coach.ui.theme.PlateColor
import coil3.compose.AsyncImage
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
            AddStage.ANALYZING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                ThinkingIndicator(
                    listOf(
                        "Looking at what's on the plate…",
                        "Estimating portions…",
                        "Working out macros…",
                        "Adding up vitamins and minerals…",
                        "Checking it against your day…",
                    ),
                    Modifier.padding(horizontal = 28.dp),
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

        val photo = state.photo
        if (photo != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(MaterialTheme.shapes.large),
            ) {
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
                        .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.medium),
                ) { Icon(Icons.Rounded.Close, "Remove photo", tint = Color.White) }
            }
        } else {
            val china = PlateColor(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface)
            Plate(china, 230.dp, Modifier.align(Alignment.CenterHorizontally)) {
                if (state.photoLoading) CircularProgressIndicator()
                else Text("What are\nyou eating?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(onClick = takePhoto, enabled = !state.photoLoading, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Take photo")
                }
                SecondaryButton(onClick = pickPhoto, enabled = !state.photoLoading, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Gallery")
                }
            }
        }

        state.photoNotice?.let { ErrorNotice(it) }

        OutlinedTextField(
            value = state.description,
            onValueChange = vm::setDescription,
            label = { Text(if (state.photo == null) "Describe the meal" else "Add a sentence (optional)") },
            placeholder = { Text("e.g. vegetable stir-fry with rice, cooked in sesame oil. I ate about half.") },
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
                Choice(state.mealType == type, { vm.setMealType(type) }, type.label)
            }
        }

        state.error?.let { ErrorNotice(it) }

        PrimaryButton(
            onClick = vm::analyze,
            enabled = state.canAnalyze && !state.photoLoading,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Estimate this meal") }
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
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        state.photo?.let { photo ->
            AsyncImage(
                model = photo.jpeg,
                contentDescription = "Meal photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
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

        MealTotals(state.totals, analysis.confidence)

        if (analysis.summary.isNotBlank()) Text(analysis.summary, style = MaterialTheme.typography.bodyLarge)
        Text(
            when {
                !state.analyzedWithPhoto -> "Estimated from your description only. No photo was attached."
                state.description.isBlank() -> "Estimated from your photo."
                else -> "Estimated from your photo and your description."
            } + if (analysis.assumptions.isBlank()) "" else " ${analysis.assumptions}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Section("How much did you eat?") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                portionOptions.forEach { (value, label) -> Choice(state.portion == value, { vm.setPortion(value) }, label) }
            }
        }

        MealItems(state.items, state.portion, onRemove = if (state.items.size > 1) vm::removeItem else null)

        NutrientBreakdown(state.totals, state.targets, "All nutrients")

        if (analysis.coachNote.isNotBlank()) CoachNote(analysis.coachNote)

        state.error?.let { ErrorNotice(it) }

        Column {
            PrimaryButton(
                onClick = vm::save,
                enabled = state.items.isNotEmpty(),
                busy = saving,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save meal") }
            TextButton(onClick = vm::backToCompose, enabled = !saving, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Not right? Add detail and estimate again")
            }
        }
    }
}

/** What a meal comes to: calories as the headline, the rest in a line of its own. */
@Composable
fun MealTotals(totals: NutrientValues, confidence: String?) {
    Column {
        Text("%,d kcal".format(totals.of(Nutrient.CALORIES).roundToInt()), style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                "protein" to Nutrient.PROTEIN,
                "carbs" to Nutrient.CARBS,
                "fat" to Nutrient.FAT,
                "fiber" to Nutrient.FIBER,
            ).forEach { (label, nutrient) -> Stat("${totals.of(nutrient).roundToInt()} g", label, Modifier.weight(1f)) }
        }
        val caution = when (confidence?.lowercase()) {
            "low" -> "Treat this as a rough guess."
            "medium" -> "A fair estimate. Hidden fats and sauces could move it a little."
            else -> null
        }
        if (caution != null) {
            Spacer(Modifier.height(12.dp))
            Text(caution, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MealItems(items: List<MealItem>, portion: Double, onRemove: ((Int) -> Unit)?) {
    Section("On the plate") {
        items.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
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
                    IconButton(onClick = { onRemove(index) }) {
                        Icon(Icons.Rounded.Close, "Remove ${item.name}", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
