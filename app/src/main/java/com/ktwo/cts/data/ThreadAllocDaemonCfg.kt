package com.ktwo.cts.data

import android.content.Context

/** App adapter for the daemon's game-affinity protocol; does not drive the legacy rule engine. */
internal object ThreadAllocDaemonCfg {
    sealed interface Result {
        data object Unsupported : Result
        data class Ready(val state: GameAffinityConfig.State, val warning: String? = null) : Result
        data class Error(val message: String) : Result
    }

    suspend fun load(ctx: Context): Result = KinSettings.gameAffinity(ctx)
    suspend fun save(ctx: Context, edit: GameAffinityConfig.Edit): Result = KinSettings.gameAffinity(ctx, edit)
}
