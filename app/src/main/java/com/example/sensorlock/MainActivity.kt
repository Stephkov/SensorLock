package com.example.sensorlock

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.Surface
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.sensorlock.auth.AuthenticationViewModel
import com.example.sensorlock.auth.Challenge
import com.example.sensorlock.auth.ChallengeAttempt
import com.example.sensorlock.auth.ChallengeFeedback
import com.example.sensorlock.auth.ChallengeStatus
import com.example.sensorlock.hardware.BatterySaverMonitor
import com.example.sensorlock.hardware.BatterySpeechVerifier
import com.example.sensorlock.hardware.CameraChallenges
import com.example.sensorlock.hardware.ShakeDetector
import com.example.sensorlock.hardware.ShakeSensor
import com.example.sensorlock.ui.SensorLockApp

class MainActivity : ComponentActivity() {
    private val authentication by viewModels<AuthenticationViewModel>()
    private val battery by lazy {
        BatterySaverMonitor(this) { saverEnabled ->
            authentication.refreshLiveState(saverEnabled)
        }
    }
    private val speechDelegate = lazy { BatterySpeechVerifier(applicationContext, lifecycleScope) }
    private val speech by speechDelegate
    private val shake by lazy { ShakeSensor(this) }
    private val camera by lazy { CameraChallenges(this, this) }
    private var cameraAttempt: ChallengeAttempt? = null
    private var permissionChallenge: Challenge? = null
    private var activityResumed = false
    private var speechStartPending = false
    private val requestPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val challenge = permissionChallenge
        permissionChallenge = null
        if (challenge == Challenge.BATTERY_SPEECH) {
            val actualGranted = microphoneGranted()
            Log.i(BatterySpeechVerifier.LOG_TAG,
                "permission_result callbackGranted=$granted microphoneGranted=$actualGranted resumed=$activityResumed")
            if (actualGranted) {
                requestSpeechStart("permission_result")
            } else {
                val blocked = !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
                Log.w(BatterySpeechVerifier.LOG_TAG, "permission_denied blocked=$blocked")
                authentication.permissionDenied(challenge, blocked, "microphone")
            }
            return@registerForActivityResult
        }
        if (challenge == null) {
            Log.w(BatterySpeechVerifier.LOG_TAG, "permission_result_ignored no pending challenge callbackGranted=$granted")
        }
        if (challenge != null) {
            val permission = permissionFor(challenge) ?: return@registerForActivityResult
            if (granted) {
                startChallenge(challenge)
            } else {
                authentication.permissionDenied(
                    challenge, !shouldShowRequestPermissionRationale(permission),
                    if (permission == Manifest.permission.CAMERA) "camera" else "microphone"
                )
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requested = savedInstanceState?.getString(PENDING_PERMISSION)
        permissionChallenge = Challenge.entries.firstOrNull { it.name == requested }
        speechStartPending = savedInstanceState?.getBoolean(PENDING_SPEECH_START) == true
        Log.i(BatterySpeechVerifier.LOG_TAG,
            "activity_onCreate vosk_offline package=$packageName api=${Build.VERSION.SDK_INT} " +
                "microphoneGranted=${microphoneGranted()} restored=${savedInstanceState != null} " +
                "pendingPermission=$permissionChallenge pendingSpeechStart=$speechStartPending")
        enableEdgeToEdge()
        setContent {
            SensorLockApp(
                authentication = authentication,
                onChallenge = ::selectChallenge,
                onCancel = { cancelActive("user_cancel") },
                onLogin = ::login,
                onReset = ::reset,
                onCameraStart = ::startCamera,
                onCameraStop = ::stopCamera
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(PENDING_PERMISSION, permissionChallenge?.name)
        outState.putBoolean(PENDING_SPEECH_START, speechStartPending)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        Log.i(BatterySpeechVerifier.LOG_TAG, "activity_onStart pendingSpeechStart=$speechStartPending")
        if (!authentication.state.value.accessGranted) battery.start()
    }

    override fun onResume() {
        super.onResume()
        Log.i(BatterySpeechVerifier.LOG_TAG, "activity_onResume microphoneGranted=${microphoneGranted()}")
        authentication.refreshLiveState(battery.isEnabled())
    }

    override fun onPostResume() {
        super.onPostResume()
        activityResumed = true
        Log.i(BatterySpeechVerifier.LOG_TAG, "activity_onPostResume pendingSpeechStart=$speechStartPending")
        if (speechStartPending) requestSpeechStart("activity_resumed")
    }

    override fun onPause() {
        activityResumed = false
        Log.i(BatterySpeechVerifier.LOG_TAG, "activity_onPause active=${authentication.state.value.active?.challenge}")
        super.onPause()
    }

    override fun onStop() {
        val active = authentication.state.value.active
        Log.i(BatterySpeechVerifier.LOG_TAG,
            "activity_onStop active=${active?.challenge} attempt=${active?.id} changingConfigurations=$isChangingConfigurations")
        if (active?.challenge == Challenge.BATTERY_SPEECH) {
            speech.stop("activity_stopped attempt=${active.id}")
            reportSpeech(active, ChallengeFeedback(
                ChallengeStatus.FAILED, "Speech recognition was interrupted when SensorLock left the foreground. Tap to retry."
            ))
        } else if (active != null) {
            cancelActive("activity_stopped")
        }
        battery.stop()
        super.onStop()
    }

    override fun onDestroy() {
        Log.i(BatterySpeechVerifier.LOG_TAG, "activity_onDestroy changingConfigurations=$isChangingConfigurations")
        if (speechDelegate.isInitialized()) speech.stop("activity_destroyed")
        super.onDestroy()
    }

    private fun selectChallenge(challenge: Challenge) {
        val isSpeech = challenge == Challenge.BATTERY_SPEECH
        if (isSpeech) {
            Log.i(BatterySpeechVerifier.LOG_TAG,
                "activity_select_challenge challenge=$challenge status=${authentication.state.value[challenge].status} " +
                    "pendingPermission=$permissionChallenge resumed=$activityResumed")
        }
        if (permissionChallenge != null) {
            // A restored permission marker can outlive its ActivityResult. A new tap with
            // permission already granted can safely recover this speech request.
            if (isSpeech && permissionChallenge == Challenge.BATTERY_SPEECH &&
                activityResumed && microphoneGranted()
            ) {
                Log.w(BatterySpeechVerifier.LOG_TAG, "permission_pending_recovered microphoneGranted=true")
                permissionChallenge = null
            } else {
                if (isSpeech) Log.w(BatterySpeechVerifier.LOG_TAG, "activity_select_blocked pendingPermission=$permissionChallenge")
                return
            }
        }
        if (!isSpeech && speechStartPending) {
            speechStartPending = false
            Log.i(BatterySpeechVerifier.LOG_TAG, "deferred_start_cancelled reason=other_challenge")
        }
        if (challenge == Challenge.BATTERY_SAVER) {
            cancelActive("battery_saver_selected")
            openSettings(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            return
        }

        val permission = permissionFor(challenge)
        val granted = permission == null || ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        if (isSpeech) Log.i(BatterySpeechVerifier.LOG_TAG, "permission_check microphoneGranted=$granted")
        if (permission != null && !granted) {
            cancelActive("permission_request")
            if (authentication.state.value[challenge].needsPermissionSettings) {
                if (isSpeech) Log.i(BatterySpeechVerifier.LOG_TAG, "permission_open_app_settings")
                openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                return
            }
            permissionChallenge = challenge
            if (isSpeech) {
                Log.i(BatterySpeechVerifier.LOG_TAG, "permission_request_launch")
                try {
                    requestPermission.launch(permission)
                } catch (error: RuntimeException) {
                    permissionChallenge = null
                    Log.e(BatterySpeechVerifier.LOG_TAG, "permission_request_failed", error)
                    authentication.permissionDenied(challenge, false, "microphone")
                }
            } else {
                requestPermission.launch(permission)
            }
            return
        }
        if (isSpeech) requestSpeechStart("microphone_tap") else startChallenge(challenge)
    }

    private fun requestSpeechStart(source: String) {
        Log.i(BatterySpeechVerifier.LOG_TAG,
            "speech_start_requested source=$source resumed=$activityResumed pending=$speechStartPending")
        if (!activityResumed) {
            speechStartPending = true
            Log.i(BatterySpeechVerifier.LOG_TAG, "speech_start_deferred waiting_for_activity_resume")
            return
        }

        speechStartPending = false
        if (!microphoneGranted()) {
            Log.w(BatterySpeechVerifier.LOG_TAG, "speech_start_rejected microphoneGranted=false")
            authentication.permissionDenied(
                Challenge.BATTERY_SPEECH,
                !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO),
                "microphone"
            )
            return
        }
        startChallenge(Challenge.BATTERY_SPEECH)
    }

    private fun microphoneGranted(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun reportSpeech(attempt: ChallengeAttempt, feedback: ChallengeFeedback) {
        val accepted = authentication.state.value.active == attempt
        Log.i(BatterySpeechVerifier.LOG_TAG,
            "viewmodel_report attempt=${attempt.id} status=${feedback.status} accepted=$accepted message=${feedback.message}")
        authentication.report(attempt, feedback)
    }

    private fun startChallenge(challenge: Challenge) {
        if (challenge == Challenge.BATTERY_SPEECH) {
            val state = authentication.state.value
            if (state.active?.challenge == challenge) {
                Log.w(BatterySpeechVerifier.LOG_TAG, "viewmodel_start_ignored speech_already_active attempt=${state.active.id}")
                return
            }
            Log.i(BatterySpeechVerifier.LOG_TAG,
                "viewmodel_start challenge=$challenge previousStatus=${state[challenge].status} accessGranted=${state.accessGranted}")
        }
        cancelActive("start_${challenge.name}")
        val attempt = authentication.start(challenge)
        if (challenge == Challenge.BATTERY_SPEECH) {
            Log.i(BatterySpeechVerifier.LOG_TAG, "viewmodel_start_result attempt=${attempt?.id} accepted=${attempt != null}")
        }
        if (attempt == null) return
        when (challenge) {
            Challenge.BATTERY_SPEECH -> startSpeech(attempt)
            Challenge.SHAKE -> startShake(attempt)
            Challenge.EYEBROWS, Challenge.CAMERA_COVER -> Unit // Started when the camera card is composed.
            Challenge.BATTERY_SAVER -> Unit
        }
    }

    private fun startSpeech(attempt: ChallengeAttempt) {
        Log.i(BatterySpeechVerifier.LOG_TAG, "activity_startSpeech attempt=${attempt.id} microphoneGranted=${microphoneGranted()}")
        val expected = try {
            battery.readPercentage()
        } catch (error: RuntimeException) {
            Log.e(BatterySpeechVerifier.LOG_TAG, "battery_snapshot_failed", error)
            null
        }
        Log.i(BatterySpeechVerifier.LOG_TAG, "battery_snapshot available=${expected != null}")
        if (expected == null) {
            reportSpeech(attempt, ChallengeFeedback(
                ChallengeStatus.UNAVAILABLE, "The system battery percentage is unavailable."
            ))
            return
        }
        Log.i(BatterySpeechVerifier.LOG_TAG, "activity_call_verifier attempt=${attempt.id}")
        speech.start(
            expected,
            attemptId = attempt.id,
            onFeedback = { reportSpeech(attempt, it) },
            onMatch = { verifySpokenBattery(attempt, expected) }
        )
    }

    private fun verifySpokenBattery(attempt: ChallengeAttempt, expected: Int) {
        val current = try {
            battery.readPercentage()
        } catch (error: RuntimeException) {
            Log.e(BatterySpeechVerifier.LOG_TAG, "battery_recheck_failed", error)
            null
        }
        if (current != expected) {
            Log.i(BatterySpeechVerifier.LOG_TAG, "verification_rejected batteryChangedOrUnavailable=true")
        }
        authentication.verifySpeech(attempt, expected, current)
        Log.i(BatterySpeechVerifier.LOG_TAG,
            "viewmodel_verifySpeech attempt=${attempt.id} status=${authentication.state.value[Challenge.BATTERY_SPEECH].status}")
    }

    private fun startShake(attempt: ChallengeAttempt) {
        val listening = shake.start { count ->
            if (count == ShakeDetector.TARGET) {
                authentication.verifyAction(attempt, ChallengeFeedback(message = "Three shakes detected.", shakes = count))
            } else {
                val message = if (count == 0) "Shake briskly three times, with a short pause between shakes."
                else "Keep going. All three shakes must fit within five seconds."
                authentication.report(attempt, ChallengeFeedback(
                    ChallengeStatus.IN_PROGRESS, message, count.toFloat() / ShakeDetector.TARGET, shakes = count
                ))
            }
        }
        if (!listening) authentication.report(attempt, ChallengeFeedback(
            ChallengeStatus.UNAVAILABLE, "No usable accelerometer was found."
        ))
    }

    private fun startCamera(attempt: ChallengeAttempt, preview: PreviewView?) {
        if (authentication.state.value.active != attempt) return
        cameraAttempt = attempt
        val rotation = window.decorView.display?.rotation ?: Surface.ROTATION_0
        camera.start(attempt.challenge == Challenge.EYEBROWS, rotation, preview) { feedback ->
            if (feedback.status != ChallengeStatus.IN_PROGRESS) cameraAttempt = null
            if (feedback.status == ChallengeStatus.VERIFIED) authentication.verifyAction(attempt, feedback)
            else authentication.report(attempt, feedback)
        }
    }

    private fun stopCamera(attempt: ChallengeAttempt) {
        if (cameraAttempt != attempt) return
        cameraAttempt = null
        camera.stop()
    }

    private fun cancelActive(reason: String) {
        if (speechStartPending) {
            speechStartPending = false
            Log.i(BatterySpeechVerifier.LOG_TAG, "deferred_start_cancelled reason=$reason")
        }
        val attempt = authentication.state.value.active ?: return
        authentication.cancel(attempt)
        when (attempt.challenge) {
            Challenge.EYEBROWS, Challenge.CAMERA_COVER -> stopCamera(attempt)
            Challenge.BATTERY_SPEECH -> {
                Log.i(BatterySpeechVerifier.LOG_TAG, "viewmodel_cancel attempt=${attempt.id} reason=$reason")
                speech.stop("$reason attempt=${attempt.id}")
            }
            Challenge.SHAKE -> shake.stop()
            Challenge.BATTERY_SAVER -> Unit
        }
    }

    private fun login() {
        if (authentication.login(battery.isEnabled())) battery.stop()
    }

    private fun reset() {
        cancelActive("reset_challenges")
        authentication.reset(battery.isEnabled())
        battery.start()
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Open device Settings to make this change.", Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Open device Settings to make this change.", Toast.LENGTH_LONG).show()
        }
    }

    private fun permissionFor(challenge: Challenge): String? = when (challenge) {
        Challenge.EYEBROWS, Challenge.CAMERA_COVER -> Manifest.permission.CAMERA
        Challenge.BATTERY_SPEECH -> Manifest.permission.RECORD_AUDIO
        else -> null
    }

    private companion object {
        const val PENDING_PERMISSION = "pending_permission_challenge"
        const val PENDING_SPEECH_START = "pending_speech_start"
    }
}
