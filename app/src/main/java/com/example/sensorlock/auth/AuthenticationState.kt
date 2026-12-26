package com.example.sensorlock.auth

enum class Challenge {
    EYEBROWS, BATTERY_SPEECH, SHAKE, BATTERY_SAVER, CAMERA_COVER
}

enum class ChallengeStatus {
    PENDING, IN_PROGRESS, VERIFIED, FAILED, UNAVAILABLE
}

data class ChallengeFeedback(
    val status: ChallengeStatus = ChallengeStatus.PENDING,
    val message: String? = null,
    val progress: Float? = null,
    val shakes: Int? = null,
    val brightness: Int? = null,
    val needsPermissionSettings: Boolean = false,
    val loadingModel: Boolean = false
)

data class ChallengeAttempt(val challenge: Challenge, val id: Long)

data class AuthenticationState(
    val challenges: Map<Challenge, ChallengeFeedback> =
        Challenge.entries.associateWith { ChallengeFeedback() },
    val active: ChallengeAttempt? = null,
    val spokenBatteryPercent: Int? = null,
    val batterySaverEnabled: Boolean = false,
    val accessGranted: Boolean = false
) {
    operator fun get(challenge: Challenge): ChallengeFeedback = challenges.getValue(challenge)

    val completedCount: Int
        get() = challenges.values.count { it.status == ChallengeStatus.VERIFIED }

    val canLogin: Boolean
        get() = this[Challenge.EYEBROWS].status == ChallengeStatus.VERIFIED &&
            this[Challenge.BATTERY_SPEECH].status == ChallengeStatus.VERIFIED &&
            spokenBatteryPercent != null &&
            this[Challenge.SHAKE].status == ChallengeStatus.VERIFIED &&
            batterySaverEnabled &&
            this[Challenge.CAMERA_COVER].status == ChallengeStatus.VERIFIED

    internal fun withFeedback(challenge: Challenge, feedback: ChallengeFeedback) =
        copy(challenges = challenges + (challenge to feedback))
}
