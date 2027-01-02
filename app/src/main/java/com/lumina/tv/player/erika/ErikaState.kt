package com.lumina.tv.player.erika

sealed interface ErikaState {
    data object Idle : ErikaState
    data object Opening : ErikaState
    data object Playing : ErikaState
    data object Paused : ErikaState
    data object Ended : ErikaState
    data class Error(
        val message: String,
        val status: Int? = null,
        val operation: String? = null,
        val rawMessage: String? = null, // Sanitized before crossing the worker boundary.
        val httpStatus: Int? = null,
        val exception: ErikaExceptionSnapshot? = null,
    ) : ErikaState
}
