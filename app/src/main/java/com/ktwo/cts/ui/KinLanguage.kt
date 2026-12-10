package com.ktwo.cts.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.ktwo.cts.data.Prefs
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen

/** An in-app copy preference, not a system locale or a theme. */
internal enum class KinLanguage(val key: String, val label: String) {
    STANDARD("standard", "简体中文"),
    ANIME("anime", "二次元");

    fun pick(plain: String, anime: String): String = if (this == ANIME) anime else plain

    companion object {
        fun fromKey(key: String?): KinLanguage = entries.firstOrNull { it.key == key } ?: STANDARD
    }
}

internal val LocalKinLanguage = compositionLocalOf { KinLanguage.STANDARD }

@Composable
internal fun kinText(plain: String, anime: String): String = LocalKinLanguage.current.pick(plain, anime)

@Composable
internal fun ProvideKinLanguage(content: @Composable () -> Unit) {
    val app = LocalContext.current.applicationContext
    val language by remember(app) {
        Prefs.uiLanguageKeyFlow(app).map { KinLanguage.fromKey(it) }.retryWhen { failure, _ ->
            if (failure !is IOException) return@retryWhen false
            emit(KinLanguage.STANDARD)
            delay(2_000)
            true
        }.distinctUntilChanged()
    }.collectAsState(initial = null as KinLanguage?)
    // Wait for the first local read, so a returning user never sees the other copy first.
    language?.let { CompositionLocalProvider(LocalKinLanguage provides it, content = content) }
}
