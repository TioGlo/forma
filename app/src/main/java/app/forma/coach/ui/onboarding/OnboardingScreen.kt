@file:OptIn(ExperimentalLayoutApi::class)

package app.forma.coach.ui.onboarding

import androidx.compose.ui.semantics.contentDescription
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.forma.coach.ai.AiProvider
import app.forma.coach.ai.OnDeviceStatus
import app.forma.coach.data.EquipmentItem
import app.forma.coach.data.EquipmentPresets
import app.forma.coach.data.Profile
import app.forma.coach.ui.components.BarPlate
import app.forma.coach.ui.components.Choice
import app.forma.coach.ui.components.DietEditor
import app.forma.coach.ui.components.LoadedBar
import app.forma.coach.ui.components.PrimaryButton
import app.forma.coach.ui.components.ProfileEditor
import app.forma.coach.ui.components.ProfileSaver
import app.forma.coach.ui.nav.appContainer
import app.forma.coach.ui.theme.LocalFormaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EquipmentSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })

/** The steps after the welcome page: about you, how you eat, what's at home, connect your coach. */
private const val STEPS = 4

class OnboardingKeyHolder : ViewModel() {
    val claudeKey = mutableStateOf("")
    val geminiKey = mutableStateOf("")
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    // Everything typed here has to survive rotation and the trip to the browser to create a key.
    var step by rememberSaveable { mutableIntStateOf(0) }
    var profile by rememberSaveable(stateSaver = ProfileSaver) { mutableStateOf(Profile()) }
    var equipment by rememberSaveable(stateSaver = EquipmentSaver) { mutableStateOf(setOf("yoga_mat")) }
    var providerId by rememberSaveable { mutableStateOf(AiProvider.CLAUDE.id) }
    val provider = AiProvider.from(providerId)
    // Keys are kept in memory only, never in saved instance state.
    val keyHolder: OnboardingKeyHolder = viewModel()
    var claudeKey by keyHolder.claudeKey
    var geminiKey by keyHolder.geminiKey
    val deviceStatus by container.ai.onDevice.status.collectAsStateWithLifecycle()
    // Asked once, so the on-device choice is only offered on a phone that has it.
    LaunchedEffect(Unit) { container.ai.onDevice.refresh() }
    val deviceOffered = deviceStatus != OnDeviceStatus.CHECKING && deviceStatus != OnDeviceStatus.UNAVAILABLE
    val chosen = if (provider == AiProvider.ON_DEVICE && !deviceOffered) AiProvider.CLAUDE else provider
    val connected = when (chosen) {
        AiProvider.CLAUDE -> claudeKey.isNotBlank()
        AiProvider.GEMINI -> geminiKey.isNotBlank()
        AiProvider.ON_DEVICE -> true
    }

    BackHandler(enabled = step > 0) { step-- }

    fun finish() {
        scope.launch {
            container.settings.setProfile(profile)
            container.settings.setEquipment(
                EquipmentPresets.filter { it.id in equipment }.map { EquipmentItem(it.id, it.name) },
            )
            container.settings.setProvider(chosen.id)
            // If a key can't be stored, the app still opens and asks for it again in Settings.
            withContext(Dispatchers.Default) {
                if (claudeKey.isNotBlank()) container.secure.claude.set(claudeKey)
                if (geminiKey.isNotBlank()) container.secure.gemini.set(geminiKey)
            }
            container.settings.setOnboarded(true)
            onDone()
        }
    }

    val colors = LocalFormaColors.current
    val background by animateColorAsState(if (step == 0) colors.field else MaterialTheme.colorScheme.background, label = "page")
    Column(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(background) }
            .systemBarsPadding()
            .imePadding(),
    ) {
        if (step > 0) {
            // Four steps, four plates.
            LoadedBar(
                plates = listOf(7, 4, 3, 1).mapIndexed { i, weight -> BarPlate(colors.weights[weight].fill, 1f - i * 0.15f) },
                loaded = step,
                modifier = Modifier
                    .padding(start = 20.dp, top = 20.dp)
                    .width(96.dp)
                    .clearAndSetSemantics { contentDescription = "Step $step of $STEPS" },
                height = 32.dp,
            )
        }

        AnimatedContent(targetState = step, modifier = Modifier.weight(1f), label = "step") { current ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            ) {
                when (current) {
                    0 -> Welcome()
                    1 -> {
                        Heading("About you", "Your coach uses this to set targets and pitch sessions at the right level.")
                        ProfileEditor(profile, { profile = it }, full = false)
                    }
                    2 -> {
                        Heading("How do you eat?", "Your coach only suggests food that fits. Skip anything that doesn't apply; you can change it in Settings.")
                        DietEditor(profile, { profile = it })
                    }
                    3 -> {
                        Heading("What's at home?", "Pick everything you can train with. Sessions are built only from this. Afterwards, add the weights you have under Train, in Your equipment, so your trainer can set real loads.")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EquipmentPresets.forEach { preset ->
                                Choice(
                                    selected = preset.id in equipment,
                                    onClick = {
                                        equipment = if (preset.id in equipment) equipment - preset.id else equipment + preset.id
                                    },
                                    label = preset.name,
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Nothing here? No problem. Bodyweight sessions and yoga need no equipment at all.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> ConnectCoach(
                        provider = chosen,
                        onProvider = { providerId = it.id },
                        deviceStatus = deviceStatus.takeIf { deviceOffered },
                        claudeKey = claudeKey,
                        onClaudeKey = { claudeKey = it },
                        geminiKey = geminiKey,
                        onGeminiKey = { geminiKey = it },
                    )
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0) {
                TextButton(onClick = { step-- }) { Text("Back") }
                Spacer(Modifier.weight(1f))
            }
            PrimaryButton(onClick = { if (step < STEPS) step++ else finish() }, modifier = if (step == 0) Modifier.weight(1f) else Modifier) {
                Text(
                    when {
                        step == 0 -> "Set me up"
                        step < STEPS -> "Continue"
                        !connected -> "Skip for now"
                        else -> "Start training"
                    },
                )
            }
        }
    }
}

@Composable
private fun Heading(title: String, body: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(8.dp))
    Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun Welcome() {
    val colors = LocalFormaColors.current
    CompositionLocalProvider(LocalContentColor provides colors.onField) {
        Text("Forma", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(28.dp))
        LoadedBar(
            plates = listOf(7, 4, 3, 1).mapIndexed { i, weight -> BarPlate(colors.weights[weight].fill, 1f - i * 0.17f) },
            loaded = 4,
            height = 132.dp,
            maxPlateWidth = 38.dp,
            arrive = true,
        )
        Spacer(Modifier.height(28.dp))
        Text(
            "What's on your plate, and what's on your bar",
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall,
        )
        Spacer(Modifier.height(22.dp))
        Promise("Photograph a meal", "Get calories, macros and 14 vitamins and minerals from a picture, a sentence, or both.")
        Promise("Train with what you own", "Strength, HIIT, yoga and mobility sessions built around your equipment, getting harder as you do.")
        Promise("Bring your health data", "Forma reads steps, sleep and weight from Samsung Health through Health Connect, and writes your meals and sessions back.")
    }
}

@Composable
private fun Promise(title: String, body: String) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = LocalFormaColors.current.onFieldMuted)
    }
}

@Composable
private fun ConnectCoach(
    provider: AiProvider,
    onProvider: (AiProvider) -> Unit,
    /** Null when this phone has no on-device model to offer. */
    deviceStatus: OnDeviceStatus?,
    claudeKey: String,
    onClaudeKey: (String) -> Unit,
    geminiKey: String,
    onGeminiKey: (String) -> Unit,
) {
    Heading(
        "Connect your coach",
        "Forma's coach is an AI model that you connect yourself, so nothing passes through anyone else's server. Pick one now; you can switch in Settings.",
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(provider == AiProvider.CLAUDE, { onProvider(AiProvider.CLAUDE) }, "Claude")
        Choice(provider == AiProvider.GEMINI, { onProvider(AiProvider.GEMINI) }, "Gemini")
        if (deviceStatus != null) {
            Choice(provider == AiProvider.ON_DEVICE, { onProvider(AiProvider.ON_DEVICE) }, "On this phone")
        }
    }
    Spacer(Modifier.height(20.dp))
    when (provider) {
        AiProvider.CLAUDE -> {
            KeyField("Claude API key", "sk-ant-…", claudeKey, onClaudeKey)
            Spacer(Modifier.height(16.dp))
            Note("Claude gives the best meal estimates and training plans. Create a key at platform.claude.com under API keys. You pay Anthropic for what you use: cents a month on the Haiku model, more on the larger ones.")
        }
        AiProvider.GEMINI -> {
            KeyField("Gemini API key", "API key", geminiKey, onGeminiKey)
            Spacer(Modifier.height(16.dp))
            Note("Gemini has a free tier. Create a key at aistudio.google.com. On the free tier Google limits how many requests you can make and may use what you send to improve its products.")
        }
        AiProvider.ON_DEVICE -> Note(
            if (deviceStatus == OnDeviceStatus.READY) {
                "Gemini Nano is ready on this phone. It is free and nothing leaves the phone, but it is a much smaller model: expect rougher estimates and simpler plans."
            } else {
                "This phone can run Gemini Nano, free and with nothing leaving the phone. The model needs downloading first: do that in Settings after this. It is a much smaller model, so expect rougher estimates and simpler plans."
            },
        )
    }
    Spacer(Modifier.height(12.dp))
    Note(
        if (provider == AiProvider.ON_DEVICE) "You can switch to Claude or Gemini at any time in Settings."
        else "Keys are encrypted with this phone's secure hardware and only ever sent to the provider they belong to. You can skip this and look around first.",
    )
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun KeyField(label: String, placeholder: String, value: String, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.trim()) },
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Show or hide key")
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
