package com.sysadmindoc.alarmclock.service

import android.app.Notification
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import androidx.annotation.RequiresApi

/**
 * Wraps notification labels with Android 17 semantic style annotations
 * (`SEMANTIC_STYLE_SAFE`, `SEMANTIC_STYLE_CAUTION`, `SEMANTIC_STYLE_DANGER`)
 * so SystemUI can convey alarm urgency consistently across themes.
 *
 * No-ops below API 37.
 */
object AlarmNotificationSemantics {
    const val ANDROID_17_API = 37

    enum class Urgency {
        SAFE,
        CAUTION,
        DANGER
    }

    fun styled(
        text: CharSequence,
        urgency: Urgency,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): CharSequence {
        if (sdkInt < ANDROID_17_API || text.isEmpty()) return text
        return applySemanticAnnotation(text, semanticStyleFor(urgency))
    }

    @RequiresApi(ANDROID_17_API)
    internal fun semanticStyleFor(urgency: Urgency): Int = when (urgency) {
        Urgency.SAFE -> Notification.SEMANTIC_STYLE_SAFE
        Urgency.CAUTION -> Notification.SEMANTIC_STYLE_CAUTION
        Urgency.DANGER -> Notification.SEMANTIC_STYLE_DANGER
    }

    @RequiresApi(ANDROID_17_API)
    internal fun applySemanticAnnotation(text: CharSequence, semanticStyle: Int): CharSequence {
        val annotation = runCatching {
            Notification.createSemanticStyleAnnotation(semanticStyle)
        }.getOrNull() ?: return text
        return SpannableString(text).apply {
            setSpan(annotation, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
