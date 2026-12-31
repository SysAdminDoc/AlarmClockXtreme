package com.sysadmindoc.alarmclock.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/** The row a search result opened, named by its label. [found] turns true once the row is on screen. */
class SearchTarget(val label: String) {
    var found by mutableStateOf(false)
        internal set
}

val LocalSearchTarget = compositionLocalOf<SearchTarget?> { null }

/** Scrolls the row to view and tints it while it is what the search result pointed at. */
@Composable
fun Modifier.searchTarget(label: String): Modifier {
    val target = LocalSearchTarget.current?.takeIf { it.label == label } ?: return this
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(target) {
        target.found = true
        requester.bringIntoView()
    }
    return bringIntoViewRequester(requester)
        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), AppTileShape)
}
