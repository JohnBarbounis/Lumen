package dev.odinportal.lumen.privileged

sealed interface ForceStopResult {
    data object Stopped : ForceStopResult
    data object Refused : ForceStopResult
    data object Unavailable : ForceStopResult
    data object Failed : ForceStopResult
}

internal object AppForceStopPolicy {
    const val STOPPED = 1
    const val REFUSED = -1
    const val FAILED = -2

    fun argv(packageName: String, userId: Int): List<String> {
        require(AppFreezePolicy.isValidPackageName(packageName))
        require(userId >= 0)
        return listOf(AppFreezePolicy.AM_BINARY, "force-stop", "--user", userId.toString(), packageName)
    }

    fun decode(reply: Int): ForceStopResult = when (reply) {
        STOPPED -> ForceStopResult.Stopped
        REFUSED -> ForceStopResult.Refused
        else -> ForceStopResult.Failed
    }
}
