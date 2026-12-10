package com.ktwo.cts.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ktwo.cts.data.UiLanguagePreference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KinLanguageTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun `missing invalid and future preference keys use standard copy`() {
        listOf(null, "", "zh-CN", "未来版本", "ANIME", " anime ").forEach {
            assertEquals(KinLanguage.STANDARD, KinLanguage.fromKey(it))
        }
        assertEquals("简体中文", KinLanguage.fromKey("standard").label)
        assertEquals("二次元", KinLanguage.fromKey("anime").label)
    }

    @Test fun `copy selection leaves exact standard text and optional empty text unchanged`() {
        val original = "读取配置…\n温度 42℃，1200 MHz"
        val variant = "在读了，再等我一会儿～"
        assertEquals(original, KinLanguage.STANDARD.pick(original, variant))
        assertEquals(variant, KinLanguage.ANIME.pick(original, variant))
        assertEquals("", KinLanguage.STANDARD.pick("", "K2娘：今天也一起加油吧～"))
    }

    @Test fun `real local preferences publish both switches and preserve unrelated keys after reopen`() = runBlocking {
        withTimeout(8_000) {
            val file = directory.root.resolve("language.preferences_pb")
            val scope = SupervisorJob()
            val visual = stringPreferencesKey("visual_theme")
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + scope)) { file }
                store.edit { it[visual] = "default" }
                val initial = CompletableDeferred<Unit>()
                val states = mutableListOf<KinLanguage>()
                val listener = launch {
                    UiLanguagePreference.observe(store).onEach { initial.complete(Unit) }.take(2)
                        .toList().mapTo(states) { KinLanguage.fromKey(it) }
                }
                initial.await()
                UiLanguagePreference.save(store, KinLanguage.ANIME.key)
                listener.join()
                assertEquals(listOf(KinLanguage.STANDARD, KinLanguage.ANIME), states)
            } finally {
                scope.cancelAndJoin()
            }
            val reopenedScope = SupervisorJob()
            try {
                val reopened = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + reopenedScope)) { file }
                assertEquals(KinLanguage.ANIME.key, UiLanguagePreference.observe(reopened).first())
                assertEquals("default", reopened.data.first()[visual])
                UiLanguagePreference.save(reopened, KinLanguage.STANDARD.key)
                assertEquals(KinLanguage.STANDARD.key, UiLanguagePreference.observe(reopened).first())
                assertEquals("default", reopened.data.first()[visual])
            } finally {
                reopenedScope.cancelAndJoin()
            }
        }
    }

    @Test fun `unexpected stored type is ignored and can be replaced`() = runBlocking {
        withTimeout(8_000) {
            val file = directory.root.resolve("invalid-language.preferences_pb")
            val scope = SupervisorJob()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + scope)) { file }
                store.edit { it[intPreferencesKey("ui_language")] = 42 }
                assertNull(UiLanguagePreference.observe(store).first())
                UiLanguagePreference.save(store, KinLanguage.ANIME.key)
                assertEquals(KinLanguage.ANIME.key, UiLanguagePreference.observe(store).first())
            } finally {
                scope.cancelAndJoin()
            }
        }
    }
}
