package com.example.sensorlock.ui

import android.util.Log
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sensorlock.R
import com.example.sensorlock.auth.AuthenticationState
import com.example.sensorlock.auth.Challenge
import com.example.sensorlock.auth.ChallengeAttempt
import com.example.sensorlock.hardware.BatterySpeechVerifier

@Composable
internal fun LoginScreen(
    state: AuthenticationState,
    onChallenge: (Challenge) -> Unit,
    onCancel: () -> Unit,
    onLogin: () -> Unit,
    onReset: () -> Unit,
    onCameraStart: (ChallengeAttempt, PreviewView?) -> Unit,
    onCameraStop: (ChallengeAttempt) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            modifier = Modifier.weight(1f).widthIn(max = 620.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                Surface(shape = RoundedCornerShape(17.dp), color = MaterialTheme.colorScheme.primary) {
                    Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(28.dp))
                    }
                }
                Column {
                    Text(
                        "SensorLock", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        "Smart Sensor Authentication", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${state.completedCount} of ${Challenge.entries.size} challenges completed",
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    LinearProgressIndicator(
                        progress = { state.completedCount.toFloat() / Challenge.entries.size },
                        modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surface
                    )
                }
            }

            for (challenge in Challenge.entries) {
                ChallengeCard(
                    challenge, state[challenge], state.active?.takeIf { it.challenge == challenge },
                    {
                        if (challenge == Challenge.BATTERY_SPEECH) {
                            Log.i(BatterySpeechVerifier.LOG_TAG, "ui_forward_challenge challenge=$challenge")
                        }
                        onChallenge(challenge)
                    }, onCancel, onCameraStart, onCameraStop
                )
            }
            Spacer(Modifier.height(2.dp))
        }
        Surface(modifier = Modifier.fillMaxWidth(), shadowElevation = 6.dp) {
            Box(contentAlignment = Alignment.Center) {
                Column(
                    Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Button(onClick = onLogin, enabled = state.canLogin, modifier = Modifier.fillMaxWidth()) {
                        Text("Login")
                    }
                    TextButton(onClick = onReset) { Text("Reset Challenges") }
                }
            }
        }
    }
}
