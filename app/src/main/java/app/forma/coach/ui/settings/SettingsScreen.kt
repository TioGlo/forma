package app.forma.coach.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.room.Update
import app.forma.coach.AppContainer
import app.forma.coach.ai.AiModels
import app.forma.coach.ai.AiProvider
import app.forma.coach.ai.GeminiModels
import app.forma.coach.ai.ModelDownload
import app.forma.coach.ai.OnDeviceStatus
import app.forma.coach.ai.aiModel
import app.forma.coach.ai.geminiModel
import app.forma.coach.data.Nutrient
import app.forma.coach.data.Profile
import app.forma.coach.data.Targets
import app.forma.coach.data.Workout
import app.forma.coach.health.HealthAvailability
import app.forma.coach.ui.components.FormaTopBar
import app.forma.coach.ui.components.NumberField
import app.forma.coach.ui.components.PrimaryButton
import app.forma.coach.ui.components.DietEditor
import app.forma.coach.ui.components.ProfileEditor
import app.forma.coach.ui.components.SecondaryButton
import app.forma.coach.ui.components.Section
import app.forma.coach.ui.nav.appContainer
import app.forma.coach.ui.nav.appViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How the AI is set up: the chosen provider and what each one has. */
data class AiSetup(
    val provider: AiProvider = AiProvider.CLAUDE,
    val claudeModelId: String = AiModels.first().id,
    val claudeKey: String? = null,
    val geminiModelId: String = GeminiModels.first().id,
    val geminiKey: String? = null,
    val device: OnDeviceStatus = OnDeviceStatus.CHECKING,
    val deviceDetail: String? = null,
    val download: ModelDownload = ModelDownload(),
) {
    /** Whether the chosen provider can be used as it stands. */
    val ready: Boolean
        get() = when (provider) {
            AiProvider.CLAUDE -> claudeKey != null
            AiProvider.GEMINI -> geminiKey != null
            AiProvider.ON_DEVICE -> device == OnDeviceStatus.READY
        }
}

data class SettingsState(
    val loaded: Boolean = false,
    val profile: Profile = Profile(),
    val ai: AiSetup = AiSetup(),
    val healthSync: Boolean = true,
    val sounds: Boolean = true,
    val health: HealthAvailability = HealthAvailability.UNAVAILABLE,
    val grantedPermissions: Int = 0,
    val totalPermissions: Int = 0,
    val testing: Boolean = false,
    val testMessage: String? = null,
    val testOk: Boolean = false,
)

private data class SettingsLocal(
    val profile: Profile? = null,
    val health: HealthAvailability = HealthAvailability.UNAVAILABLE,
    val granted: Int = 0,
    val testing: Boolean = false,
    val testMessage: String? = null,
    val testOk: Boolean = false,
)

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    // The profile is edited locally and written through so text fields never lag behind disk.
    private val local = MutableStateFlow(SettingsLocal())

    init {
        viewModelScope.launch {
            val stored = c.settings.profile.first()
            local.update { it.copy(profile = stored) }
        }
        refreshHealth()
        refreshDevice()
    }

    private val keys = combine(c.secure.claude.has, c.secure.gemini.has) { claude, gemini ->
        (if (claude) c.secure.claude.masked() else null) to (if (gemini) c.secure.gemini.masked() else null)
    }

    private val ai = combine(
        c.ai.provider,
        c.settings.modelId,
        c.settings.geminiModelId,
        keys,
        combine(c.ai.onDevice.status, c.ai.onDevice.detail, c.ai.onDevice.download, ::Triple),
    ) { provider, claudeModel, geminiModelId, (claudeKey, geminiKey), (device, detail, download) ->
        AiSetup(provider, aiModel(claudeModel).id, claudeKey, geminiModel(geminiModelId).id, geminiKey, device, detail, download)
    }

    val state = combine(local, ai, c.settings.healthSync, c.settings.sounds) { l, setup, healthSync, sounds ->
        SettingsState(
            loaded = l.profile != null,
            profile = l.profile ?: Profile(),
            ai = setup,
            healthSync = healthSync,
            sounds = sounds,
            health = l.health,
            grantedPermissions = l.granted,
            totalPermissions = c.health.allPermissions.size,
            testing = l.testing,
            testMessage = l.testMessage,
            testOk = l.testOk,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    fun setProfile(profile: Profile) {
        local.update { it.copy(profile = profile) }
        viewModelScope.launch { c.settings.setProfile(profile) }
    }

    fun setProvider(provider: AiProvider) {
        local.update { it.copy(testMessage = null) }
        viewModelScope.launch { c.settings.setProvider(provider.id) }
        if (provider == AiProvider.ON_DEVICE) refreshDevice()
    }

    fun setModel(id: String) {
        local.update { it.copy(testMessage = null) }
        viewModelScope.launch { c.settings.setModel(id) }
    }

    fun setGeminiModel(id: String) {
        local.update { it.copy(testMessage = null) }
        viewModelScope.launch { c.settings.setGeminiModel(id) }
    }

    fun setApiKey(provider: AiProvider, key: String?) {
        val slot = if (provider == AiProvider.GEMINI) c.secure.gemini else c.secure.claude
        local.update { it.copy(testMessage = null) }
        viewModelScope.launch {
            val saved = withContext(Dispatchers.Default) { slot.set(key) }
            if (!saved) {
                local.update {
                    it.copy(testOk = false, testMessage = "This phone couldn't store the key securely. Try again, or restart the phone first.")
                }
            }
        }
    }

    fun setHealthSync(enabled: Boolean) {
        viewModelScope.launch { c.settings.setHealthSync(enabled) }
    }

    fun setSounds(enabled: Boolean) {
        viewModelScope.launch { c.settings.setSounds(enabled) }
    }

    fun refreshHealth() {
        viewModelScope.launch {
            val availability = c.health.availability()
            val granted = c.health.grantedPermissions().count { it in c.health.allPermissions }
            local.update { it.copy(health = availability, granted = granted) }
        }
    }

    /** Asks the phone whether it offers Gemini Nano, and whether the model is downloaded. */
    fun refreshDevice() {
        viewModelScope.launch { c.ai.onDevice.refresh() }
    }

    fun downloadModel() {
        local.update { it.copy(testMessage = null) }
        // On the app's scope: a download of this size should carry on if the screen is left.
        c.appScope.launch {
            runCatching { c.ai.onDevice.downloadModel() }
                .onFailure { e -> local.update { it.copy(testOk = false, testMessage = e.message ?: "The download failed.") } }
        }
    }

    fun testConnection() {
        if (local.value.testing) return
        local.update { it.copy(testing = true, testMessage = null) }
        viewModelScope.launch {
            runCatching { c.ai.testConnection() }
                .onSuccess { message -> local.update { it.copy(testing = false, testOk = true, testMessage = message) } }
                .onFailure { e -> local.update { it.copy(testing = false, testOk = false, testMessage = e.message ?: "Connection failed.") } }
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val vm = appViewModel { c, _ -> SettingsViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    val container = appContainer()
    val context = LocalContext.current
    var editKeyFor by remember { mutableStateOf<AiProvider?>(null) }
    var editGeminiModel by remember { mutableStateOf(false) }
    var editTargets by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(container.health.permissionContract()) { vm.refreshHealth() }
    LifecycleResumeEffect(Unit) {
        vm.refreshHealth()
        onPauseOrDispose { }
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        FormaTopBar("Settings", onBack = onBack)
        if (!state.loaded) return@Column
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            // --- AI provider ----------------------------------------------------------------
            Section("Your AI coach") {
                Text(
                    "Choose where the coach's AI runs. You can switch at any time; your meals and sessions stay as they are.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                ChoiceRow(
                    selected = state.ai.provider == AiProvider.CLAUDE,
                    title = "Claude, by Anthropic",
                    detail = "The best estimates and plans. Paid by use; the Haiku model costs cents a month.",
                ) { vm.setProvider(AiProvider.CLAUDE) }
                ChoiceRow(
                    selected = state.ai.provider == AiProvider.GEMINI,
                    title = "Gemini, by Google",
                    detail = "Has a free tier, with a key from Google AI Studio.",
                ) { vm.setProvider(AiProvider.GEMINI) }
                ChoiceRow(
                    selected = state.ai.provider == AiProvider.ON_DEVICE,
                    title = "Gemini Nano, on this phone",
                    detail = "Free and private, on phones that have it. Experimental.",
                ) { vm.setProvider(AiProvider.ON_DEVICE) }

                HorizontalDivider(Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

                when (state.ai.provider) {
                    AiProvider.CLAUDE -> {
                        Text(
                            state.ai.claudeKey?.let { "Claude API key: $it" } ?: "No Claude API key yet",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Forma talks to Claude directly with your own key from platform.claude.com. The key is encrypted on this phone and usage is billed to your Anthropic account.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        KeyButtons(state.ai.claudeKey != null, state.testing, { editKeyFor = AiProvider.CLAUDE }, vm::testConnection) {
                            vm.setApiKey(AiProvider.CLAUDE, null)
                        }
                        TestResult(state)
                        Spacer(Modifier.height(16.dp))
                        Text("Model", style = MaterialTheme.typography.titleSmall)
                        AiModels.forEach { model ->
                            ChoiceRow(state.ai.claudeModelId == model.id, model.label, model.blurb) { vm.setModel(model.id) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "On a Claude Max, Ultra or Team plan? It includes monthly API credit. Claim it at claude.ai under Settings, then Billing, and create your key in the Console organization you link there.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    AiProvider.GEMINI -> {
                        Text(
                            state.ai.geminiKey?.let { "Gemini API key: $it" } ?: "No Gemini API key yet",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Create a key at aistudio.google.com. The free tier allows a limited number of requests a minute and a day, and Google may use what you send on it to improve its products. That includes your meal photos and coaching summary.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        KeyButtons(state.ai.geminiKey != null, state.testing, { editKeyFor = AiProvider.GEMINI }, vm::testConnection) {
                            vm.setApiKey(AiProvider.GEMINI, null)
                        }
                        TestResult(state)
                        Spacer(Modifier.height(16.dp))
                        Text("Model", style = MaterialTheme.typography.titleSmall)
                        GeminiModels.forEach { model ->
                            ChoiceRow(state.ai.geminiModelId == model.id, model.label, model.blurb) { vm.setGeminiModel(model.id) }
                        }
                        val custom = GeminiModels.none { it.id == state.ai.geminiModelId }
                        ChoiceRow(
                            selected = custom,
                            title = if (custom) "Other: ${state.ai.geminiModelId}" else "Another model",
                            detail = "Type any model ID from Google's list.",
                        ) { editGeminiModel = true }
                    }

                    AiProvider.ON_DEVICE -> {
                        val megabytes = { bytes: Long -> "${bytes / 1_000_000} MB" }
                        Text(
                            when (state.ai.device) {
                                OnDeviceStatus.CHECKING -> "Checking this phone…"
                                OnDeviceStatus.UNAVAILABLE -> "Not available on this phone"
                                OnDeviceStatus.DOWNLOADABLE -> "Available. The model needs downloading first."
                                OnDeviceStatus.DOWNLOADING ->
                                    if (state.ai.download.total > 0) {
                                        "Downloading: ${megabytes(state.ai.download.done)} of ${megabytes(state.ai.download.total)}"
                                    } else {
                                        "Downloading the model…"
                                    }
                                OnDeviceStatus.READY -> "Ready on this phone"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Gemini Nano runs on the phone itself, so nothing is sent anywhere and nothing is billed. It needs a recent flagship phone that ships it, such as a Pixel 9 or newer or a Galaxy S25 or newer. It is a far smaller model than the cloud ones: expect rougher nutrient estimates and simpler plans.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.ai.device == OnDeviceStatus.UNAVAILABLE && state.ai.deviceDetail != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "What the phone said: ${state.ai.deviceDetail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            when (state.ai.device) {
                                OnDeviceStatus.DOWNLOADABLE -> PrimaryButton(onClick = vm::downloadModel) { Text("Download model") }
                                OnDeviceStatus.DOWNLOADING -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                                OnDeviceStatus.READY -> SecondaryButton(onClick = vm::testConnection, busy = state.testing) {
                Text("Test")
                                }
                                else -> Unit
                            }
                            if (state.ai.device != OnDeviceStatus.DOWNLOADING) {
                                TextButton(onClick = vm::refreshDevice) { Text("Check again") }
                            }
                        }
                        TestResult(state)
                    }
                }
            }

            // --- Health Connect -------------------------------------------------------------
            Section("Samsung Health and Health Connect") {
                when (state.health) {
                    HealthAvailability.AVAILABLE -> {
                        val connected = state.grantedPermissions > 0
                        Text(
                            if (connected) "Connected (${state.grantedPermissions} of ${state.totalPermissions} permissions)" else "Not connected",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Forma reads steps, sleep, weight, resting heart rate and other workouts so your coach sees the whole picture, and writes your meals (with nutrients) and finished sessions back.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(onClick = { runCatching { permissionLauncher.launch(container.health.allPermissions) } }) {
                                Text(if (connected) "Review permissions" else "Connect")
                            }
                            SecondaryButton(onClick = { runCatching { context.startActivity(container.health.settingsIntent()) } }) {
                                Text("Open Health Connect")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        ToggleRow("Send meals and sessions to Health Connect", state.healthSync, vm::setHealthSync)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "To include Samsung Health: open Samsung Health, go to Settings, then Health Connect, and allow it to share data. Its steps, sleep and workouts then appear here, and what you log in Forma appears there.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HealthAvailability.NEEDS_UPDATE -> {
                        Text("Health Connect needs an update", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton(onClick = { runCatching { context.startActivity(container.health.settingsIntent()) } }) {
                            Text("Update Health Connect")
                        }
                    }
                    HealthAvailability.UNAVAILABLE -> {
                        Text("Health Connect isn't available on this device", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Everything else in Forma works without it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // --- Targets --------------------------------------------------------------------
            val targets = state.profile.targets
            Section("Daily targets") {
                Text(
                    "${"%,d".format(targets.calories)} kcal with ${targets.proteinG} g protein, ${targets.carbsG} g carbs and ${targets.fatG} g fat",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (state.profile.customTargets == null) "Calculated from your profile and goal. They update when you change either."
                    else "Set by you.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(onClick = { editTargets = true }) { Text("Set my own") }
                    if (state.profile.customTargets != null) {
                        TextButton(onClick = { vm.setProfile(state.profile.copy(customTargets = null)) }) { Text("Back to automatic") }
                    }
                }
            }

            // --- Food -----------------------------------------------------------------------
            Section("How you eat") {
                Text(
                    "Your coach is told this with every request and only suggests food that fits.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                DietEditor(state.profile, vm::setProfile)
            }

            // --- Profile --------------------------------------------------------------------
            Section("About you") {
                ProfileEditor(state.profile, vm::setProfile, full = true)
            }

            Section("Workout player") {
                ToggleRow("Countdown beeps", state.sounds, vm::setSounds)
            }

            Text(
                "Forma gives general fitness and nutrition guidance, not medical advice. Nutrient values estimated from photos are approximate. Your data stays on this phone. A meal photo or your coaching summary is sent to the AI provider chosen above (Anthropic or Google) only when you ask the AI for something, and with the on-device model it is not sent at all.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    editKeyFor?.let { provider ->
        ApiKeyDialog(provider, onDismiss = { editKeyFor = null }) { key ->
            vm.setApiKey(provider, key)
            editKeyFor = null
        }
    }
    if (editGeminiModel) {
        ModelIdDialog(
            initial = state.ai.geminiModelId.takeIf { id -> GeminiModels.none { it.id == id } }.orEmpty(),
            onDismiss = { editGeminiModel = false },
        ) { id ->
            vm.setGeminiModel(id)
            editGeminiModel = false
        }
    }
    if (editTargets) {
        TargetsDialog(
            initial = state.profile.targets,
            onDismiss = { editTargets = false },
            onSave = { targets ->
                vm.setProfile(state.profile.copy(customTargets = targets))
                editTargets = false
            },
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A radio row with a title and a line of explanation. */
@Composable
private fun ChoiceRow(selected: Boolean, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun KeyButtons(hasKey: Boolean, testing: Boolean, onEdit: () -> Unit, onTest: () -> Unit, onRemove: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton(onClick = onEdit) { Text(if (hasKey) "Change key" else "Add key") }
        if (hasKey) {
            SecondaryButton(onClick = onTest, busy = testing) {
                Text("Test")
            }
            TextButton(onClick = onRemove) { Text("Remove") }
        }
    }
}

@Composable
private fun TestResult(state: SettingsState) {
    val message = state.testMessage ?: return
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (state.testOk) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null,
            Modifier.size(18.dp),
            tint = if (state.testOk) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.width(8.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ApiKeyDialog(provider: AiProvider, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val gemini = provider == AiProvider.GEMINI
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (gemini) "Gemini API key" else "Claude API key") },
        text = {
            Column {
                Text(
                    if (gemini) "Paste a key from aistudio.google.com (Get API key)." else "Paste a key from platform.claude.com (API keys).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it.trim() },
                    placeholder = { Text(if (gemini) "API key" else "sk-ant-…") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                if (visible) "Hide key" else "Show key",
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(key) }, enabled = key.length > 10) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ModelIdDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var id by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gemini model ID") },
        text = {
            Column {
                Text(
                    "The ID exactly as Google lists it, for example gemini-3.8-flash. Use Test afterwards to check that your key can reach it.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = id,
                    onValueChange = { id = it.trim().take(80) },
                    placeholder = { Text("gemini-…") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(id) }, enabled = id.length > 3) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TargetsDialog(initial: Targets, onDismiss: () -> Unit, onSave: (Targets) -> Unit) {
    var calories by remember { mutableStateOf(initial.calories.toDouble()) }
    var protein by remember { mutableStateOf(initial.proteinG.toDouble()) }
    var carbs by remember { mutableStateOf(initial.carbsG.toDouble()) }
    var fat by remember { mutableStateOf(initial.fatG.toDouble()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily targets") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(calories, { calories = it }, "Calories (kcal)", Modifier.fillMaxWidth())
                NumberField(protein, { protein = it }, "Protein (g)", Modifier.fillMaxWidth())
                NumberField(carbs, { carbs = it }, "Carbs (g)", Modifier.fillMaxWidth())
                NumberField(fat, { fat = it }, "Fat (g)", Modifier.fillMaxWidth())
                val fromMacros = (protein * 4 + carbs * 4 + fat * 9).roundToInt()
                Text(
                    "These macros add up to $fromMacros kcal.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        Targets(
                            calories = calories.roundToInt().coerceIn(800, 6000),
                            proteinG = protein.roundToInt().coerceIn(10, 400),
                            carbsG = carbs.roundToInt().coerceIn(10, 900),
                            fatG = fat.roundToInt().coerceIn(10, 300),
                        ),
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
