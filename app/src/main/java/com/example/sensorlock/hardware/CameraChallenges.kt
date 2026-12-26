package com.example.sensorlock.hardware

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.example.sensorlock.auth.ChallengeFeedback
import com.example.sensorlock.auth.ChallengeStatus
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class CameraChallenges(private val context: Context, private val owner: LifecycleOwner) {
    private val main = Handler(Looper.getMainLooper())
    private var active: CameraRun? = null

    fun start(
        front: Boolean,
        rotation: Int,
        previewView: PreviewView?,
        onFeedback: (ChallengeFeedback) -> Unit
    ) {
        stop()
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            onFeedback(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, "Allow camera access and retry."))
            return
        }
        val run = CameraRun(front, onFeedback)
        active = run
        main.postDelayed(run.watchdog, CAMERA_TIMEOUT_MS)

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (active !== run) return@addListener
            try {
                val provider = future.get()
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                if (!provider.hasCamera(selector)) {
                    val lens = if (front) "front-facing" else "rear-facing"
                    run.deliver(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, "No $lens camera was found."))
                    return@addListener
                }

                run.provider = provider
                val format = if (front) ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
                else ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888
                val analysis = ImageAnalysis.Builder()
                    .setTargetRotation(rotation)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(format)
                    .build()
                run.analysis = analysis
                analysis.setAnalyzer(run.worker, run::analyze)
                val preview = previewView?.let {
                    Preview.Builder().setTargetRotation(rotation).build().apply {
                        setSurfaceProvider(it.surfaceProvider)
                    }
                }
                run.preview = preview
                val camera = if (preview == null) provider.bindToLifecycle(owner, selector, analysis)
                else provider.bindToLifecycle(owner, selector, preview, analysis)
                val states = camera.cameraInfo.cameraState
                val observer = Observer<CameraState> { state ->
                    if (state.error != null && active === run) {
                        run.deliver(ChallengeFeedback(
                            ChallengeStatus.FAILED,
                            "The camera is unavailable. Check the camera privacy switch and close other camera apps."
                        ))
                    }
                }
                run.cameraState = states
                run.observer = observer
                states.observe(owner, observer)
            } catch (_: SecurityException) {
                run.deliver(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, "Allow camera access and retry."))
            } catch (_: Exception) {
                run.deliver(ChallengeFeedback(ChallengeStatus.FAILED, "Could not open the camera. Try again."))
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        val run = active ?: return
        active = null
        run.closed = true
        main.removeCallbacks(run.watchdog)
        run.observer?.let { run.cameraState?.removeObserver(it) }
        run.analysis?.clearAnalyzer()
        run.preview?.setSurfaceProvider(null)
        run.provider?.unbind(*listOfNotNull(run.analysis, run.preview).toTypedArray())
        run.worker.execute { run.landmarker?.close() }
        run.worker.shutdown()
    }

    private inner class CameraRun(val front: Boolean, val onFeedback: (ChallengeFeedback) -> Unit) {
        val worker = Executors.newSingleThreadExecutor()
        var provider: ProcessCameraProvider? = null
        var analysis: ImageAnalysis? = null
        var preview: Preview? = null
        var cameraState: LiveData<CameraState>? = null
        var observer: Observer<CameraState>? = null
        var landmarker: FaceLandmarker? = null
        private var lastTimestampMs: Long? = null
        private var terminal = false
        private val eyebrowDetector = EyebrowDetector()
        private val coverDetector = CameraCoverDetector()
        @Volatile var closed = false
        @Volatile private var lastAnalysisAtMs = SystemClock.elapsedRealtime()

        val watchdog: Runnable = object : Runnable {
            override fun run() {
                if (closed) return
                val remaining = CAMERA_TIMEOUT_MS - (SystemClock.elapsedRealtime() - lastAnalysisAtMs)
                if (remaining > 0) main.postDelayed(this, remaining)
                else deliver(ChallengeFeedback(ChallengeStatus.FAILED, "The camera stopped sending video. Retry the challenge."))
            }
        }

        fun deliver(feedback: ChallengeFeedback) {
            if (active !== this) return
            if (feedback.status != ChallengeStatus.IN_PROGRESS) stop()
            onFeedback(feedback)
        }

        fun analyze(image: ImageProxy) {
            try {
                if (closed || terminal) return
                val timestamp = image.imageInfo.timestamp / 1_000_000
                if (lastTimestampMs?.let { timestamp - it < MIN_FRAME_INTERVAL_MS } == true) return
                lastTimestampMs = timestamp
                val feedback = if (front) analyzeEyebrows(image, timestamp) else analyzeCover(image, timestamp)
                lastAnalysisAtMs = SystemClock.elapsedRealtime()
                post(feedback)
            } catch (_: IOException) {
                post(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, "The bundled Face Landmarker model is missing or unreadable."))
            } catch (_: LinkageError) {
                post(ChallengeFeedback(ChallengeStatus.UNAVAILABLE, "MediaPipe is unavailable on this device."))
            } catch (_: RuntimeException) {
                val message = if (front && landmarker == null) {
                    "Face Landmarker could not initialize. Check the bundled model and retry."
                } else {
                    "The camera image could not be analyzed. Restart the challenge."
                }
                post(ChallengeFeedback(ChallengeStatus.FAILED, message))
            } finally {
                image.close()
            }
        }

        private fun post(feedback: ChallengeFeedback) {
            terminal = feedback.status != ChallengeStatus.IN_PROGRESS
            main.post { deliver(feedback) }
        }

        private fun analyzeEyebrows(image: ImageProxy, timestamp: Long): ChallengeFeedback {
            val task = landmarker ?: createFaceLandmarker().also { landmarker = it }
            val bitmap = image.toBitmap()
            val input = BitmapImageBuilder(bitmap).build()
            val result = try {
                val processing = ImageProcessingOptions.builder()
                    .setRotationDegrees(image.imageInfo.rotationDegrees)
                    .build()
                task.detectForVideo(input, processing, timestamp)
            } finally {
                input.close()
                bitmap.recycle()
            }
            val count = result.faceLandmarks().size
            val blendshapes = result.faceBlendshapes().orElse(emptyList()).singleOrNull()
            val inner = blendshapes?.firstOrNull { it.categoryName() == "browInnerUp" }?.score()
            val left = blendshapes?.firstOrNull { it.categoryName() == "browOuterUpLeft" }?.score()
            val right = blendshapes?.firstOrNull { it.categoryName() == "browOuterUpRight" }?.score()
            val scores = if (inner != null && left != null && right != null) BrowScores(inner, left, right) else null
            val reading = eyebrowDetector.update(timestamp, count, scores)
            val message = when (reading.phase) {
                EyebrowPhase.NO_FACE -> "No face detected. Look into the front camera."
                EyebrowPhase.MULTIPLE_FACES -> "More than one face detected. Move until only you are in view."
                EyebrowPhase.ALIGN_FACE -> "Face the camera directly in even light."
                EyebrowPhase.CALIBRATING -> "Relax both eyebrows and hold still to calibrate."
                EyebrowPhase.READY -> "Raise both eyebrows and hold for one second."
                EyebrowPhase.PARTIAL_RAISE -> "Lift both eyebrows together."
                EyebrowPhase.HOLDING -> "Keep both eyebrows raised…"
                EyebrowPhase.VERIFIED -> "Both eyebrows held."
            }
            val status = if (reading.phase == EyebrowPhase.VERIFIED) ChallengeStatus.VERIFIED
            else ChallengeStatus.IN_PROGRESS
            return ChallengeFeedback(status, message, reading.progress)
        }

        private fun analyzeCover(image: ImageProxy, timestamp: Long): ChallengeFeedback {
            val y = image.planes.first()
            val crop = image.cropRect
            val luminance = CameraLuminance.average(
                y.buffer, y.rowStride, y.pixelStride, crop.left, crop.top, crop.width(), crop.height()
            )
            val reading = coverDetector.update(timestamp, luminance)
            val message = when (reading.phase) {
                CameraCoverPhase.TOO_DARK -> "Uncover the rear camera and point it at a well-lit surface."
                CameraCoverPhase.CALIBRATING -> "Keep the rear camera uncovered while brightness calibrates."
                CameraCoverPhase.READY -> "Cover the main rear camera with a finger for two seconds."
                CameraCoverPhase.HOLDING -> "Keep the rear camera covered…"
                CameraCoverPhase.VERIFIED -> "Rear camera stayed dark for two seconds."
            }
            val status = if (reading.phase == CameraCoverPhase.VERIFIED) ChallengeStatus.VERIFIED
            else ChallengeStatus.IN_PROGRESS
            return ChallengeFeedback(status, message, reading.progress, brightness = luminance.roundToInt())
        }
    }

    private fun createFaceLandmarker(): FaceLandmarker {
        context.assets.openFd(FACE_MODEL).use { /* Verify that the bundled model is available. */ }
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(FACE_MODEL).build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumFaces(2)
            .setOutputFaceBlendshapes(true)
            .build()
        return FaceLandmarker.createFromOptions(context, options)
    }

    private companion object {
        const val FACE_MODEL = "face_landmarker.task"
        const val MIN_FRAME_INTERVAL_MS = 60L
        const val CAMERA_TIMEOUT_MS = 10_000L
    }
}
