package com.gefuhlskarte.citymood.ui_screens.gdpr

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Privacy Policy (GDPR)") },
        text = {
            Text(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                text = """
                    1. Data Collected by CityMood:
                        • Account: Email address (securely managed via Firebase Authentication).
                        • Emotional State: Mood, Valence, Arousal, and social context.
                        • Travel Journal: Descriptions, local photos, and emotion analysis results.
                        • Context & Location: GPS coordinates, place name, and associated weather data.

                    2. Camera Processing (ML Kit Face Detection):
                        • Images analyzed for facial expression detection are processed exclusively on-device and are NOT sent to external servers.

                    3. Storage and Data Minimization:
                        • Data is stored locally (Room Database) and synchronized to the cloud (Firebase Firestore) under a pseudonymized identifier (without exposing your email address on the public map).

                    4. Your GDPR Rights:
                        • Right to be informed (this document).
                        • Right to data portability: You can export your data in JSON format at any time.
                        • Right to be forgotten: You can permanently delete your account, local journal, and all cloud records.
                """.trimIndent()
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("I understand")
            }
        }
    )
}