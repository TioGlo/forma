@file:OptIn(ExperimentalLayoutApi::class)

package app.forma.coach.ui.coach

import app.forma.coach.ui.components.CoachNote
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.ai.ChatTurn
import app.forma.coach.data.ChatMessage
import app.forma.coach.ui.components.ApiKeyNotice
import app.forma.coach.ui.components.CoachBubble
import app.forma.coach.ui.components.MarkdownText
import app.forma.coach.ui.components.UserBubble
import app.forma.coach.ui.nav.appViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CoachState(
    val loaded: Boolean = false,
    val hasKey: Boolean = true,
    val messages: List<ChatMessage> = emptyList(),
    /** The reply being written, or null when the coach is idle. Empty while it is still thinking. */
    val streaming: String? = null,
)

class CoachViewModel(private val c: AppContainer) : ViewModel() {
    private val streaming = MutableStateFlow<String?>(null)
    private var job: Job? = null

    val state = combine(c.chat.observe(), c.ai.ready, streaming) { messages, hasKey, stream ->
        CoachState(loaded = true, hasKey = hasKey, messages = messages, streaming = stream)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CoachState())

    fun send(text: String) {
        val message = text.trim()
        if (message.isEmpty() || streaming.value != null) return
        streaming.value = ""
        lateinit var turn: Job
        turn = viewModelScope.launch(start = CoroutineStart.LAZY) {
            c.chat.add(fromUser = true, text = message)
            val reply = StringBuilder()
            try {
                // Failed turns stay on screen but are not replayed to the model.
                val history = c.chat.all()
                    .filter { !it.isError }
                    .takeLast(HISTORY_LIMIT)
                    .dropWhile { !it.fromUser }
                    .map { ChatTurn(it.fromUser, it.text) }
                c.ai.chat(history).collect { chunk ->
                    reply.append(chunk)
                    streaming.value = reply.toString()
                }
                if (reply.isNotBlank()) c.chat.add(fromUser = false, text = reply.toString().trim())
            } catch (e: CancellationException) {
                // Stopped or cleared: whoever cancelled has already dealt with the partial reply.
                throw e
            } catch (e: Exception) {
                if (reply.isNotBlank()) c.chat.add(fromUser = false, text = reply.toString().trim())
                c.chat.add(fromUser = false, text = e.message ?: "Something went wrong.", isError = true)
            } finally {
                // A stopped turn can still be winding down after the next one has started.
                if (job === turn) {
                    job = null
                    streaming.value = null
                }
            }
        }
        job = turn
        turn.start()
    }

    /** Ends the reply now, keeping what has arrived. Does not wait for the connection to close. */
    fun stop() {
        val partial = detach() ?: return
        if (partial.isNotBlank()) viewModelScope.launch { c.chat.add(fromUser = false, text = partial.trim()) }
    }

    fun clear() {
        detach()
        viewModelScope.launch { c.chat.clear() }
    }

    /** Cancels the reply in progress and frees the screen at once. Returns the text it had reached. */
    private fun detach(): String? {
        val turn = job ?: return null
        job = null
        val partial = streaming.value
        streaming.value = null
        turn.cancel()
        return partial
    }

    private companion object {
        const val HISTORY_LIMIT = 40
    }
}

private val starters = listOf(
    "How is my week going?",
    "What should I eat next to hit my protein target?",
    "Give me a 5-minute stretch for a stiff back",
    "Which nutrients am I low on, and what foods fix that?",
    "I only have 10 minutes today. What's worth doing?",
)

@Composable
fun CoachScreen(onOpenSettings: () -> Unit) {
    val vm = appViewModel { c, _ -> CoachViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val busy = state.streaming != null

    // Keep the newest text in view as messages arrive and as the reply grows.
    val itemCount = state.messages.size + if (busy) 1 else 0
    LaunchedEffect(itemCount, state.streaming?.length) {
        if (itemCount > 0) listState.scrollToItem(itemCount - 1, scrollOffset = Int.MAX_VALUE / 2)
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding(),
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Coach",
                Modifier
                    .weight(1f)
                    .semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
            )
            if (state.messages.isNotEmpty()) {
                IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteSweep, "Clear conversation") }
            }
        }

        if (state.loaded && !state.hasKey) ApiKeyNotice(onOpenSettings, Modifier.padding(horizontal = 20.dp, vertical = 12.dp))

        if (state.messages.isEmpty() && !busy) {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                CoachNote("I can see your meals, your training and your goals. What do you want to know?", Modifier.padding(end = 40.dp))
                Spacer(Modifier.height(20.dp))
                // Things you might say, on your side of the conversation. Tapping one says it.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 40.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    starters.forEach { starter ->
                        Surface(
                            onClick = { vm.send(starter) },
                            enabled = state.hasKey,
                            color = MaterialTheme.colorScheme.background,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = UserBubble,
                        ) { Text(starter, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.messages, key = { it.id }) { message -> Bubble(message.text, message.fromUser, message.isError) }
                state.streaming?.let { partial ->
                    item(key = "streaming") {
                        Bubble(partial.ifEmpty { "Thinking…" }, fromUser = false, isError = false)
                    }
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(2000) },
                placeholder = { Text("Ask your coach") },
                maxLines = 5,
                shape = MaterialTheme.shapes.large,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            if (busy) {
                FilledIconButton(onClick = vm::stop, modifier = Modifier.size(56.dp), shape = MaterialTheme.shapes.large) { Icon(Icons.Rounded.Stop, "Stop") }
            } else {
                FilledIconButton(
                    onClick = {
                        vm.send(input)
                        input = ""
                    },
                    enabled = state.hasKey && input.isNotBlank(),
                    modifier = Modifier.size(56.dp),
                    shape = MaterialTheme.shapes.large,
                ) { Icon(Icons.AutoMirrored.Rounded.Send, "Send") }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear this conversation?") },
            text = { Text("Your meals, sessions and profile are kept. Only the chat is removed.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clear() }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Bubble(text: String, fromUser: Boolean, isError: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when {
        isError -> scheme.errorContainer to scheme.onErrorContainer
        fromUser -> scheme.primary to scheme.onPrimary
        else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (fromUser) Arrangement.End else Arrangement.Start) {
        Surface(
            color = container,
            shape = if (fromUser) UserBubble else CoachBubble,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            if (fromUser || isError) {
                Text(text, Modifier.padding(horizontal = 16.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyLarge, color = content)
            } else {
                MarkdownText(text, Modifier.padding(horizontal = 16.dp, vertical = 11.dp), color = content)
            }
        }
    }
}
