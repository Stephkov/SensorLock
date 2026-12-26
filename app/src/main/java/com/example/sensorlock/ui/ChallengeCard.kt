package com.example.sensorlock.ui

import android.util.Log
import androidx.annotation.DrawableRes
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.sensorlock.R
import com.example.sensorlock.auth.Challenge
import com.example.sensorlock.auth.ChallengeAttempt
import com.example.sensorlock.auth.ChallengeFeedback
import com.example.sensorlock.auth.ChallengeStatus
import com.example.sensorlock.hardware.BatterySpeechVerifier

internal data class ChallengeCopy(
    val title: String,
    val description: String,
    val action: String,
    @param:DrawableRes val icon: Int
)

internal fun Challenge.copy() = when (this) {
    Challenge.EYEBROWS -> ChallengeCopy(
        "Raise both eyebrows", "Look into the front camera and hold both eyebrows up.", "Start camera", R.drawable.ic_face
    )
    Challenge.BATTERY_SPEECH -> ChallengeCopy(
        "Speak your battery level", "Say your current battery percentage in English.", "Start microphone", R.drawable.ic_mic
    )
    Challenge.SHAKE -> ChallengeCopy(
        "Shake your phone", "Make three distinct shakes within five seconds.", "Start shake check", R.drawable.ic_shake
    )
    Challenge.BATTERY_SAVER -> ChallengeCopy(
        "Enable Battery Saver", "Turn it on in Android settings and leave it on through login.", "Open settings", R.drawable.ic_battery
    )
    Challenge.CAMERA_COVER -> ChallengeCopy(
        "Cover the rear camera", "Start with the lens uncovered in good light, then cover it with a finger.", "Start rear camera", R.drawable.ic_camera
    )
}

private val ChallengeStatus.label: String
    get() = when (this) {
        ChallengeStatus.PENDING -> "Pending"
        ChallengeStatus.IN_PROGRESS -> "In Progress"
        ChallengeStatus.VERIFIED -> "Verified"
        ChallengeStatus.FAILED -> "Failed"
        ChallengeStatus.UNAVAILABLE -> "Unavailable"
    }

@Composable
internal fun ChallengeCard(
    challenge: Challenge,
    feedback: ChallengeFeedback,
    active: ChallengeAttempt?,
    onChallenge: () -> Unit,
    onCancel: () -> Unit,
    onCameraStart: (ChallengeAttempt, PreviewView?) -> Unit,
    onCameraStop: (ChallengeAttempt) -> Unit
) {
    val copy = challenge.copy()
    val color = statusColor(feedback.status)
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(active) {
        if (active != null) bringIntoView.bringIntoView()
    }
    if (challenge == Challenge.BATTERY_SPEECH) {
        LaunchedEffect(feedback.status, active?.id) {
            Log.i(BatterySpeechVerifier.LOG_TAG, "ui_speech_state status=${feedback.status} attempt=${active?.id}")
        }
        DisposableEffect(Unit) {
            Log.d(BatterySpeechVerifier.LOG_TAG, "ui_speech_card_enter")
            onDispose { Log.d(BatterySpeechVerifier.LOG_TAG, "ui_speech_card_dispose") }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp, if (active != null) color.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painterResource(copy.icon), null, Modifier.size(22.dp), MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(copy.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(copy.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (active != null && (challenge == Challenge.EYEBROWS || challenge == Challenge.CAMERA_COVER)) {
                ChallengeCamera(active, onCameraStart, onCameraStop)
            }

            feedback.message?.let {
                Text(it, color = if (active == null) color else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (challenge == Challenge.BATTERY_SPEECH && feedback.loadingModel) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Loading English speech model" }
                )
            }
            if (challenge == Challenge.BATTERY_SPEECH && feedback.status != ChallengeStatus.VERIFIED) {
                Text("Speech recognition runs offline on this device.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (challenge == Challenge.SHAKE) {
                val count = feedback.shakes ?: 0
                Text("$count/3 shakes", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            feedback.brightness?.takeIf { active != null }?.let {
                Text("Brightness $it / 255", style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(
                    progress = { it / 255f }, modifier = Modifier.fillMaxWidth()
                        .semantics { contentDescription = "Camera brightness" }
                )
            }
            feedback.progress?.let {
                LinearProgressIndicator(
                    progress = { it }, modifier = Modifier.fillMaxWidth()
                        .semantics { contentDescription = "Challenge progress" }, color = color
                )
            }

            StatusLabel(feedback.status)
            if (active != null) {
                TextButton(onClick = onCancel) { Text("Cancel") }
            } else {
                val buttonLabel = when {
                    challenge == Challenge.BATTERY_SAVER -> copy.action
                    feedback.status == ChallengeStatus.VERIFIED -> "Completed"
                    feedback.needsPermissionSettings -> "Open app settings"
                    feedback.status == ChallengeStatus.FAILED || feedback.status == ChallengeStatus.UNAVAILABLE ->
                        if (challenge == Challenge.BATTERY_SPEECH) "Retry microphone" else "Retry"
                    else -> copy.action
                }
                FilledTonalButton(
                    onClick = {
                        if (challenge == Challenge.BATTERY_SPEECH) {
                            Log.i(BatterySpeechVerifier.LOG_TAG, "ui_mic_click label=$buttonLabel status=${feedback.status}")
                        }
                        onChallenge()
                    },
                    enabled = challenge == Challenge.BATTERY_SAVER || feedback.status != ChallengeStatus.VERIFIED
                ) {
                    if (challenge == Challenge.BATTERY_SPEECH && feedback.status != ChallengeStatus.VERIFIED) {
                        Icon(painterResource(R.drawable.ic_mic), null, Modifier.padding(end = 8.dp).size(17.dp))
                    }
                    Text(buttonLabel)
                }
            }
        }
    }
}

@Composable
private fun StatusLabel(status: ChallengeStatus) {
    val color = statusColor(status)
    Row(
        modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(color.copy(alpha = 0.11f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (status == ChallengeStatus.VERIFIED) {
            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(14.dp), color)
        } else {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        }
        Text(status.label, color = color, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun ChallengeCamera(
    attempt: ChallengeAttempt,
    onStart: (ChallengeAttempt, PreviewView?) -> Unit,
    onStop: (ChallengeAttempt) -> Unit
) {
    val context = LocalContext.current
    val view = remember(context, attempt) {
        if (attempt.challenge == Challenge.EYEBROWS) PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            contentDescription = "Live front camera preview"
        } else null
    }
    if (view != null) {
        AndroidView(
            factory = { view },
            modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
    }
    DisposableEffect(attempt, view) {
        onStart(attempt, view)
        onDispose { onStop(attempt) }
    }
}
