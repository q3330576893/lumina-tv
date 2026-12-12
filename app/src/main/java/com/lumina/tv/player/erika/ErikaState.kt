package com.lumina.tv.player.erika

sealed interface ErikaState {
    data object Idle : ErikaState
    data object Opening : ErikaState
    data object Playing : ErikaState
    data object Paused : ErikaState
    data object Ended : ErikaState
    data class Error(val message: String) : ErikaState
}
