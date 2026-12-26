package com.example.sensorlock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.example.sensorlock.auth.ChallengeStatus

private val Light = lightColorScheme(
    primary = Color(0xFF145B51),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4EEE7),
    onPrimaryContainer = Color(0xFF113F36),
    background = Color(0xFFF4F7F6),
    onBackground = Color(0xFF142522),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF142522),
    surfaceVariant = Color(0xFFE8EFEC),
    onSurfaceVariant = Color(0xFF465B56),
    outline = Color(0xFF70847F),
    outlineVariant = Color(0xFFD5E2DE)
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA4E3D1),
    onPrimary = Color(0xFF07382F),
    primaryContainer = Color(0xFF214B42),
    onPrimaryContainer = Color(0xFFC1F3E5),
    background = Color(0xFF121F1C),
    onBackground = Color(0xFFE2EFEB),
    surface = Color(0xFF1A2A25),
    onSurface = Color(0xFFE2EFEB),
    surfaceVariant = Color(0xFF2C3D36),
    onSurfaceVariant = Color(0xFFC1D2CC),
    outline = Color(0xFF91A39B),
    outlineVariant = Color(0xFF40554C)
)

@Composable
fun SensorLockTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

@Composable
internal fun statusColor(status: ChallengeStatus): Color {
    val dark = isSystemInDarkTheme()
    return when (status) {
        ChallengeStatus.PENDING -> if (dark) Color(0xFFB9C5C1) else Color(0xFF52605D)
        ChallengeStatus.IN_PROGRESS -> if (dark) Color(0xFFAECFFF) else Color(0xFF1C54A2)
        ChallengeStatus.VERIFIED -> if (dark) Color(0xFF99E2AF) else Color(0xFF20623C)
        ChallengeStatus.FAILED -> if (dark) Color(0xFFFFB4AE) else Color(0xFF9E302B)
        ChallengeStatus.UNAVAILABLE -> if (dark) Color(0xFFFFC47D) else Color(0xFF8A4820)
    }
}
