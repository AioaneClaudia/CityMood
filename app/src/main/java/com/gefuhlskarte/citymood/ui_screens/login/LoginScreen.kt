package com.gefuhlskarte.citymood.ui_screens.login

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.gefuhlskarte.citymood.repository.AuthManager
import com.gefuhlskarte.citymood.ui_screens.gdpr.PrivacyPolicyDialog

@Composable
fun LoginScreen(
    authManager: AuthManager = remember { AuthManager() },
    onLoginSuccess: () -> Unit
) {
    val context = LocalContext.current
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isRegisterMode by remember { mutableStateOf(false) }
    var gdprAccepted by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = if (isRegisterMode) "Create Account CityMood" else "Authentication CityMood",
            style = MaterialTheme.typography.headlineMedium
        )

        Spacer(modifier = Modifier.height(24.dp))

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )

        if (isRegisterMode) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = gdprAccepted,
                    onCheckedChange = { gdprAccepted = it }
                )
                Column(modifier = Modifier.padding(start = 4.dp)) {
                    Text(
                        text = "I agree to the processing of personal data (GPS location, emotional state, and local facial analysis).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(
                        onClick = { showPrivacyDialog = true },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            text = "Read Privacy Policy (GDPR)",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                if (isRegisterMode) {
                    authManager.register(
                        email = email,
                        pass = password,
                        onSuccess = { onLoginSuccess() },
                        onError = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                    )
                } else {
                    authManager.login(
                        email = email,
                        pass = password,
                        onSuccess = { onLoginSuccess() },
                        onError = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                    )
                }
            },
            enabled = !isRegisterMode || gdprAccepted,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isRegisterMode) "Create new account" else "Log in")
        }

        Spacer(modifier = Modifier.height(8.dp))

        TextButton(onClick = {
            isRegisterMode = !isRegisterMode
            gdprAccepted = false
        }) {
            Text(
                if (isRegisterMode) "Already have an account? Log in."
                else "Don't have an account? Create a new account."
            )
        }
    }

    if (showPrivacyDialog) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyDialog = false })
    }
}