package app.forma.coach

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.forma.coach.ui.components.PrimaryButton
import app.forma.coach.ui.theme.FormaTheme

/**
 * Health Connect opens this screen when the user taps the app's privacy policy link in the
 * permissions dialog. It explains what health data Forma uses and why.
 */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FormaTheme {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .systemBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("How Forma uses your health data", style = MaterialTheme.typography.headlineMedium)
                    Paragraph(
                        "What Forma reads",
                        "Steps, active calories, sleep, weight, resting heart rate and exercise sessions from Health Connect, which includes data synced from Samsung Health. Forma uses these to show your day and to give your AI coach context, for example easing a session after a short night's sleep.",
                    )
                    Paragraph(
                        "What Forma writes",
                        "Meals you log, with their calories, macronutrients, vitamins and minerals, and the training sessions you finish. This lets Samsung Health and other apps you choose see them.",
                    )
                    Paragraph(
                        "Where it goes",
                        "Health data is stored only on this phone. When you ask the AI for something, a short text summary of the relevant numbers is sent, together with your request, to the AI provider you chose (Anthropic or Google) using your own key. With the on-device model it never leaves the phone. It is not sold, not used for advertising, and not shared with anyone else.",
                    )
                    Paragraph(
                        "Your control",
                        "You can change or remove any permission at any time in Health Connect, and turn off writing in Forma's Settings. Forma keeps working without Health Connect.",
                    )
                    PrimaryButton(onClick = { finish() }) { Text("Close") }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun Paragraph(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
