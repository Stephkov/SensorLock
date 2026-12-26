package com.example.sensorlock

import com.example.sensorlock.auth.AuthenticationViewModel
import com.example.sensorlock.auth.Challenge
import com.example.sensorlock.auth.ChallengeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthenticationViewModelTest {
    @Test
    fun everyChallengeIsRequiredAndAnyOrderWorks() {
        for (omitted in Challenge.entries) {
            val model = AuthenticationViewModel()
            val saver = omitted != Challenge.BATTERY_SAVER
            completeActions(model, except = omitted)
            model.refreshLiveState(saver)
            assertEquals(4, model.state.value.completedCount)
            assertFalse(model.state.value.canLogin)
            assertFalse(model.login(saver))
            assertFalse(model.state.value.accessGranted)
        }
        val model = fullyVerified()
        assertEquals(5, model.state.value.completedCount)
        assertTrue(model.state.value.canLogin)
        assertTrue(model.login(true))
        assertTrue(model.state.value.accessGranted)
    }

    @Test
    fun loginRechecksSaverEvenWhenUiWasReady() {
        val model = fullyVerified()
        assertFalse(model.login(false))
        assertFalse(model.state.value.batterySaverEnabled)
        assertTrue(model.login(true))
    }

    @Test
    fun verifiedSpeechSurvivesLiveStateRefreshAndLogin() {
        val model = fullyVerified()
        model.refreshLiveState(false)
        assertEquals(ChallengeStatus.VERIFIED, model.state.value[Challenge.BATTERY_SPEECH].status)
        assertEquals(75, model.state.value.spokenBatteryPercent)
        assertFalse(model.state.value.canLogin)
        model.refreshLiveState(true)
        assertEquals(ChallengeStatus.VERIFIED, model.state.value[Challenge.BATTERY_SPEECH].status)
        assertTrue(model.login(true))
        assertEquals(ChallengeStatus.VERIFIED, model.state.value[Challenge.BATTERY_SPEECH].status)
    }

    @Test
    fun changedOrUnreadableBatteryRejectsSpeechDuringRecognition() {
        for (currentBattery in listOf(74, null)) {
            val model = AuthenticationViewModel()
            val attempt = checkNotNull(model.start(Challenge.BATTERY_SPEECH))
            model.verifySpeech(attempt, 75, currentBattery)
            assertEquals(ChallengeStatus.FAILED, model.state.value[Challenge.BATTERY_SPEECH].status)
        }
    }

    @Test
    fun cancelledSpeechResultCannotVerifyANewerAttempt() {
        val model = AuthenticationViewModel()
        val cancelled = checkNotNull(model.start(Challenge.BATTERY_SPEECH))
        model.cancel(cancelled)
        val retry = checkNotNull(model.start(Challenge.BATTERY_SPEECH))

        model.verifySpeech(cancelled, 75, 75)
        assertEquals(retry, model.state.value.active)
        assertEquals(ChallengeStatus.IN_PROGRESS, model.state.value[Challenge.BATTERY_SPEECH].status)
        assertNull(model.state.value.spokenBatteryPercent)

        model.verifySpeech(retry, 75, 75)
        assertEquals(ChallengeStatus.VERIFIED, model.state.value[Challenge.BATTERY_SPEECH].status)
    }

    @Test
    fun switchingAndResetIgnoreOldHardwareCallbacks() {
        val model = AuthenticationViewModel()
        val front = checkNotNull(model.start(Challenge.EYEBROWS))
        val rear = checkNotNull(model.start(Challenge.CAMERA_COVER))
        model.verifyAction(front)
        assertEquals(ChallengeStatus.PENDING, model.state.value[Challenge.EYEBROWS].status)
        assertEquals(rear, model.state.value.active)
        model.reset(false)
        model.verifyAction(rear)
        assertEquals(0, model.state.value.completedCount)
        assertNull(model.state.value.active)
    }

    @Test
    fun resetClearsEarnedChecksAndReReadsSystemSaver() {
        val model = fullyVerified()
        assertTrue(model.login(true))
        model.reset(true)
        assertFalse(model.state.value.accessGranted)
        assertFalse(model.state.value.canLogin)
        assertNull(model.state.value.spokenBatteryPercent)
        assertEquals(1, model.state.value.completedCount)
        assertEquals(ChallengeStatus.VERIFIED, model.state.value[Challenge.BATTERY_SAVER].status)
        assertEquals(ChallengeStatus.PENDING, model.state.value[Challenge.EYEBROWS].status)
        assertEquals(ChallengeStatus.PENDING, model.state.value[Challenge.BATTERY_SPEECH].status)
        model.reset(false)
        assertEquals(0, model.state.value.completedCount)
    }

    @Test
    fun permissionDenialDoesNotVerifyAndCanBeRetried() {
        val model = AuthenticationViewModel()
        model.permissionDenied(Challenge.EYEBROWS, true, "camera")
        assertEquals(ChallengeStatus.UNAVAILABLE, model.state.value[Challenge.EYEBROWS].status)
        assertTrue(model.state.value[Challenge.EYEBROWS].needsPermissionSettings)
        assertFalse(model.state.value.canLogin)
        assertEquals(ChallengeStatus.IN_PROGRESS, model.start(Challenge.EYEBROWS)?.let {
            model.state.value[it.challenge].status
        })
    }

    private fun fullyVerified() = AuthenticationViewModel().apply {
        refreshLiveState(true)
        completeActions(this)
    }

    private fun completeActions(model: AuthenticationViewModel, except: Challenge? = null) {
        for (challenge in listOf(Challenge.SHAKE, Challenge.CAMERA_COVER, Challenge.BATTERY_SPEECH, Challenge.EYEBROWS)) {
            if (challenge == except) continue
            val attempt = checkNotNull(model.start(challenge))
            if (challenge == Challenge.BATTERY_SPEECH) model.verifySpeech(attempt, 75, 75)
            else model.verifyAction(attempt)
        }
    }
}
