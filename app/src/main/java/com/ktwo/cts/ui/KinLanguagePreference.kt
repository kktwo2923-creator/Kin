package com.ktwo.cts.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.Prefs
import java.io.IOException
import kotlinx.coroutines.launch

@Composable
internal fun KinLanguagePreference() {
    val context = LocalContext.current.applicationContext
    val language = LocalKinLanguage.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Column {
        PrefChipsRow(title = "界面语言", desc = "只切换 App 文案，不改变视觉主题或设备设置。") {
            KinLanguage.entries.forEach { choice ->
                FilterChip(
                    modifier = Modifier.heightIn(min = 48.dp),
                    selected = choice == language,
                    enabled = !saving,
                    onClick = {
                        if (!saving && choice != language) {
                            saving = true
                            failed = false
                            scope.launch {
                                try {
                                    Prefs.setUiLanguageKey(context, choice.key)
                                } catch (_: IOException) {
                                    failed = true
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    },
                    label = { Text(choice.label) },
                )
            }
        }
        if (failed) {
            Text(
                "界面语言未保存，请重试。",
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
