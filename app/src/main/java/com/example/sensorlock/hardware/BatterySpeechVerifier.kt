package com.example.sensorlock.hardware

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import com.example.sensorlock.auth.ChallengeFeedback
import com.example.sensorlock.auth.ChallengeStatus
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer

class BatterySpeechVerifier(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private var job: Job? = null

    @MainThread
    fun start(
        expected: Int,
        attemptId: Long,
        onFeedback: (ChallengeFeedback) -> Unit,
        onMatch: () -> Unit
    ) {
        stop("new_attempt")
        Log.i(LOG_TAG, "vosk_start attempt=$attemptId microphoneGranted=${microphoneGranted()}")
        if (!microphoneGranted()) {
            onFeedback(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, PERMISSION_MESSAGE))
            return
        }

        onFeedback(ChallengeFeedback(
            ChallengeStatus.IN_PROGRESS, "Loading the offline English model…", loadingModel = true
        ))
        job = scope.launch {
            var initializing = true
            try {
                val result = withContext(Dispatchers.IO) {
                    // A retry or configuration change can overlap cleanup of the last attempt.
                    sessionLock.withLock {
                        val directory = modelDirectory()
                        Log.i(LOG_TAG, "model_loading attempt=$attemptId model=$MODEL_NAME")
                        val model = try {
                            Model(directory.absolutePath)
                        } catch (error: IOException) {
                            File(directory, READY_MARKER).delete()
                            throw error
                        }
                        model.use {
                            currentCoroutineContext().ensureActive()
                            val grammar = JSONArray(SpokenNumberParser.recognitionPhrases).toString()
                            Recognizer(model, SAMPLE_RATE.toFloat(), grammar).use { recognizer ->
                                recognizer.setMaxAlternatives(3)
                                Log.i(LOG_TAG, "model_ready attempt=$attemptId sampleRate=$SAMPLE_RATE")
                                initializing = false
                                listen(recognizer, attemptId, onFeedback)
                            }
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                evaluate(result, expected, attemptId, onFeedback, onMatch)
            } catch (cancelled: CancellationException) {
                Log.i(LOG_TAG, "vosk_cancelled attempt=$attemptId")
                throw cancelled
            } catch (error: SecurityException) {
                Log.w(LOG_TAG, "microphone_permission_error attempt=$attemptId", error)
                onFeedback(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, PERMISSION_MESSAGE))
            } catch (error: LinkageError) {
                Log.e(LOG_TAG, "vosk_native_error attempt=$attemptId", error)
                onFeedback(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, "Vosk could not load on this device."))
            } catch (error: Exception) {
                Log.e(LOG_TAG, "vosk_error attempt=$attemptId initializing=$initializing", error)
                val message = if (initializing) {
                    "Could not load the offline model. Check available storage and retry."
                } else {
                    "Could not recognize speech. Check microphone access and try again."
                }
                onFeedback(ChallengeFeedback(ChallengeStatus.FAILED, message))
            } finally {
                Log.i(LOG_TAG, "vosk_finished attempt=$attemptId")
            }
        }
    }

    @MainThread
    fun stop(reason: String) {
        val active = job ?: return
        Log.i(LOG_TAG, "vosk_stop reason=$reason active=${active.isActive}")
        active.cancel()
        job = null
    }

    private suspend fun modelDirectory(): File {
        val directory = File(context.noBackupFilesDir, MODEL_NAME)
        val marker = File(directory, READY_MARKER)
        if (marker.isFile) {
            Log.d(LOG_TAG, "model_cache_hit model=$MODEL_NAME")
            return directory
        }
        Log.i(LOG_TAG, "model_unpack_begin model=$MODEL_NAME")
        copyAssets(MODEL_NAME, directory)
        currentCoroutineContext().ensureActive()
        marker.writeText(MODEL_NAME)
        Log.i(LOG_TAG, "model_unpack_complete model=$MODEL_NAME")
        return directory
    }

    private suspend fun copyAssets(path: String, destination: File) {
        currentCoroutineContext().ensureActive()
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(path).use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
        } else {
            if (!destination.isDirectory && !destination.mkdirs()) {
                throw IOException("Cannot create model directory $path")
            }
            for (child in children) copyAssets("$path/$child", File(destination, child))
        }
    }

    private suspend fun listen(
        recognizer: Recognizer,
        attemptId: Long,
        onFeedback: (ChallengeFeedback) -> Unit
    ): String {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, encoding)
        if (minimum <= 0) throw IOException("Unsupported recording format: $minimum")
        currentCoroutineContext().ensureActive()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Microphone permission revoked")
        }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, channel, encoding,
            maxOf(minimum, SAMPLE_RATE / 2)
        )
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IOException("Microphone initialization failed")
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IOException("Microphone did not start")
            }
            Log.i(LOG_TAG, "microphone_started attempt=$attemptId")
            withContext(Dispatchers.Main.immediate) {
                onFeedback(ChallengeFeedback(
                    ChallengeStatus.IN_PROGRESS, "Listening offline. Say one battery percentage in English."
                ))
            }
            val buffer = ShortArray(SAMPLE_RATE / 10)
            val deadline = SystemClock.elapsedRealtime() + LISTEN_MS
            var samples = 0
            while (SystemClock.elapsedRealtime() < deadline) {
                currentCoroutineContext().ensureActive()
                val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (count < 0) throw IOException("Microphone read failed: $count")
                if (count == 0) continue
                currentCoroutineContext().ensureActive()
                samples += count
                if (recognizer.acceptWaveForm(buffer, count)) {
                    Log.i(LOG_TAG, "speech_endpoint attempt=$attemptId samples=$samples")
                    return recognizer.result
                }
            }
            Log.i(LOG_TAG, "listening_timeout attempt=$attemptId samples=$samples")
            return recognizer.finalResult
        } finally {
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            } finally {
                recorder.release()
                Log.i(LOG_TAG, "microphone_released attempt=$attemptId")
            }
        }
    }

    private fun evaluate(
        result: String,
        expected: Int,
        attemptId: Long,
        onFeedback: (ChallengeFeedback) -> Unit,
        onMatch: () -> Unit
    ) {
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            Log.d(LOG_TAG, "vosk_result attempt=$attemptId $result")
        }
        if (!microphoneGranted()) {
            onFeedback(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, PERMISSION_MESSAGE))
            return
        }
        val candidates = hypotheses(JSONObject(result))
        val match = BatterySpeechComparison.compare(expected, candidates)
        Log.i(LOG_TAG, "comparison attempt=$attemptId candidates=${candidates.size} outcome=$match")
        val message = when (match) {
            SpeechMatch.MATCH -> {
                onMatch()
                return
            }
            SpeechMatch.WRONG_NUMBER -> {
                val number = SpokenNumberParser.parse(candidates.first())
                "Recognized $number%. That number did not match the battery level. Try again."
            }
            SpeechMatch.AMBIGUOUS -> "The speech was ambiguous. Say one percentage clearly and retry."
            SpeechMatch.NO_NUMBER -> "No clear number was recognized. Say one number from 0 to 100 and retry."
        }
        onFeedback(ChallengeFeedback(ChallengeStatus.FAILED, message))
    }

    private fun hypotheses(result: JSONObject): List<String> {
        val alternatives = result.optJSONArray("alternatives") ?: return listOf(result.optString("text"))
        if (alternatives.length() == 0) return emptyList()
        // Vosk returns log likelihoods here. Only near-ties compete with the best transcript.
        val best = alternatives.getJSONObject(0).optDouble("confidence")
        return buildList {
            for (index in 0 until alternatives.length()) {
                val entry = alternatives.getJSONObject(index)
                val score = entry.optDouble("confidence")
                if (index == 0 || !best.isFinite() || !score.isFinite() || best - score <= AMBIGUITY_MARGIN) {
                    add(entry.optString("text"))
                }
            }
        }
    }

    private fun microphoneGranted(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val LOG_TAG = "SensorLockSpeech"
        private const val MODEL_NAME = "vosk-model-small-en-us-0.15"
        private const val READY_MARKER = ".unpacked"
        private const val SAMPLE_RATE = 16_000
        private const val LISTEN_MS = 10_000L
        private const val AMBIGUITY_MARGIN = 1.5
        private const val PERMISSION_MESSAGE = "Allow microphone access for SensorLock and check the phone’s microphone privacy switch."
        private val sessionLock = Mutex()
    }
}
