package com.example.sensorlock.auth

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Entry points are called on the main thread by the activity and hardware adapters. */
class AuthenticationViewModel : ViewModel() {
    private val current = MutableStateFlow(AuthenticationState())
    val state = current.asStateFlow()
    private var nextAttemptId = 0L

    fun start(challenge: Challenge): ChallengeAttempt? {
        val state = current.value
        if (state.accessGranted || challenge == Challenge.BATTERY_SAVER ||
            state[challenge].status == ChallengeStatus.VERIFIED
        ) return null

        cancel()
        val attempt = ChallengeAttempt(challenge, ++nextAttemptId)
        current.value = current.value.withFeedback(
            challenge, ChallengeFeedback(ChallengeStatus.IN_PROGRESS, "Starting…")
        ).copy(active = attempt)
        return attempt
    }

    fun cancel(attempt: ChallengeAttempt? = current.value.active) {
        val state = current.value
        if (attempt != null && state.active == attempt) {
            current.value = state.withFeedback(attempt.challenge, ChallengeFeedback())
                .copy(active = null)
        }
    }

    fun report(attempt: ChallengeAttempt, feedback: ChallengeFeedback) {
        val state = current.value
        if (state.active != attempt || feedback.status == ChallengeStatus.VERIFIED) return
        current.value = state.withFeedback(attempt.challenge, feedback)
            .copy(active = attempt.takeIf { feedback.status == ChallengeStatus.IN_PROGRESS })
    }

    fun permissionDenied(challenge: Challenge, blocked: Boolean, permissionName: String) {
        val state = current.value
        if (state.accessGranted || state[challenge].status == ChallengeStatus.VERIFIED) return
        val message = if (blocked) {
            "Allow $permissionName access in app settings, then retry."
        } else {
            "This challenge needs $permissionName access. Grant permission to try again."
        }
        current.value = state.withFeedback(
            challenge,
            ChallengeFeedback(
                status = ChallengeStatus.UNAVAILABLE,
                message = message,
                needsPermissionSettings = blocked
            )
        )
    }

    fun verifyAction(attempt: ChallengeAttempt, feedback: ChallengeFeedback = ChallengeFeedback()) {
        if (attempt.challenge != Challenge.BATTERY_SPEECH) complete(attempt, feedback)
    }

    fun verifySpeech(attempt: ChallengeAttempt, capturedPercent: Int, currentPercent: Int?) {
        if (attempt.challenge != Challenge.BATTERY_SPEECH || current.value.active != attempt) return
        if (capturedPercent !in 0..100 || currentPercent != capturedPercent) {
            report(attempt, ChallengeFeedback(ChallengeStatus.FAILED, BATTERY_CHANGED))
            return
        }
        complete(attempt, ChallengeFeedback(message = "Recognized $capturedPercent%. Spoken percentage matched."), capturedPercent)
    }

    private fun complete(
        attempt: ChallengeAttempt,
        feedback: ChallengeFeedback,
        spokenBatteryPercent: Int? = current.value.spokenBatteryPercent
    ) {
        val state = current.value
        if (state.active != attempt) return
        current.value = state.withFeedback(
            attempt.challenge, feedback.copy(status = ChallengeStatus.VERIFIED, progress = null)
        ).copy(active = null, spokenBatteryPercent = spokenBatteryPercent)
    }

    fun refreshLiveState(batterySaverEnabled: Boolean) {
        val state = current.value
        if (state.accessGranted) return
        val saver = if (batterySaverEnabled) {
            ChallengeFeedback(ChallengeStatus.VERIFIED, "Battery Saver is on.")
        } else {
            ChallengeFeedback(message = "Battery Saver is off.")
        }
        current.value = state.withFeedback(Challenge.BATTERY_SAVER, saver)
            .copy(batterySaverEnabled = batterySaverEnabled)
    }

    fun login(batterySaverEnabled: Boolean): Boolean {
        refreshLiveState(batterySaverEnabled)
        val state = current.value
        if (state.accessGranted || !state.canLogin) return false
        current.value = state.copy(accessGranted = true)
        return true
    }

    fun reset(batterySaverEnabled: Boolean) {
        current.value = AuthenticationState()
        refreshLiveState(batterySaverEnabled)
    }

    private companion object {
        const val BATTERY_CHANGED = "Battery level changed or is unavailable. Verify your speech again."
    }
}
