package com.example.sensorlock.ui

import androidx.activity.compose.BackHandler
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.sensorlock.auth.AuthenticationViewModel
import com.example.sensorlock.auth.Challenge
import com.example.sensorlock.auth.ChallengeAttempt

@Composable
fun SensorLockApp(
    authentication: AuthenticationViewModel,
    onChallenge: (Challenge) -> Unit,
    onCancel: () -> Unit,
    onLogin: () -> Unit,
    onReset: () -> Unit,
    onCameraStart: (ChallengeAttempt, PreviewView?) -> Unit,
    onCameraStop: (ChallengeAttempt) -> Unit
) {
    val state by authentication.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.accessGranted || state.active != null) {
        if (state.accessGranted) onReset() else onCancel()
    }
    SensorLockTheme {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            val page = Modifier.fillMaxSize().safeDrawingPadding()
            if (state.accessGranted) {
                SuccessScreen(onLogout = onReset, modifier = page)
            } else {
                LoginScreen(
                    state, onChallenge, onCancel, onLogin, onReset, onCameraStart, onCameraStop, page
                )
            }
        }
    }
}
