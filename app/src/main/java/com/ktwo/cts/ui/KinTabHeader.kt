package com.ktwo.cts.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** No opaque layer or expanded space between the status bar, title and scrollable content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KinTabHeader(
    title: String,
    insets: WindowInsets? = null,
) {
    TopAppBar(
        title = { Text(title, Modifier.semantics { heading() }, fontWeight = FontWeight.Bold) },
        expandedHeight = 64.dp,
        windowInsets = insets ?: WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
        ),
    )
}
