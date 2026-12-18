package com.sysadmindoc.alarmclock.ui.navigation

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The `acx://navigate` link MainActivity was handed last, waiting for
 * AppNavigation to act on it.
 *
 * Each link gets its own sequence number, so the same link sent twice (a
 * launcher shortcut tapped while the app is already open on top, arriving
 * through onNewIntent) still changes the effect's key and navigates again.
 * Consuming by number means an old request finishing late can't drop a
 * newer one.
 */
internal class DeepLinkRequests {
    private var seq = 0L

    var pending by mutableStateOf<Pair<Long, Uri>?>(null)
        private set

    /** Queues [uri] when it is an `acx://navigate` link; anything else is ignored. */
    fun offer(uri: Uri?): Boolean {
        if (uri == null || uri.scheme != "acx" || uri.host != "navigate") return false
        seq += 1L
        pending = seq to uri
        return true
    }

    fun consumed(requestSeq: Long) {
        if (pending?.first == requestSeq) pending = null
    }
}
