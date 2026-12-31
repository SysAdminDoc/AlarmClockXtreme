package com.sysadmindoc.alarmclock.ui.alarmfiring.challenges

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.annotation.StringRes
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.permissions.rememberPermissionRequest
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.SurfaceCard
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.accentForeground
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import com.sysadmindoc.alarmclock.R
import androidx.compose.ui.res.stringResource

@Composable
fun MathChallengeView(
    challenge: Challenge.MathChallenge,
    onCorrect: () -> Unit,
    onWrong: () -> Unit
) {
    var wrongFlash by remember { mutableStateOf(false) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_choose_correct_answer_unlock_dismiss))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (wrongFlash) AccentRed.copy(alpha = 0.14f) else SurfaceCard
            )
        ) {
            Text(
                text = challenge.expression,
                color = if (wrongFlash) AccentRed else TextPrimary,
                fontSize = 36.sp,
                lineHeight = 44.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp)
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            challenge.choices.chunked(2).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { choice ->
                        // Resolved before the semantics lambda, which is not a
                        // composable scope.
                        val answerLabel =
                            stringResource(R.string.challenge_answer_choice, choice)
                        OutlinedButton(
                            onClick = {
                                if (choice == challenge.answer) {
                                    onCorrect()
                                } else {
                                    wrongFlash = true
                                    onWrong()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(68.dp)
                                .semantics { contentDescription = answerLabel },
                            shape = AppButtonShape,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = SurfaceCard.copy(alpha = 0.82f),
                                contentColor = TextPrimary
                            )
                        ) {
                            Text(
                                text = choice.toString(),
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        if (wrongFlash) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_one_was_off_try_next),
                accent = AccentRed,
                icon = Icons.Default.WarningAmber
            )
        }
    }

    LaunchedEffect(wrongFlash) {
        if (wrongFlash) {
            delay(1_200)
            wrongFlash = false
        }
    }
}


@Composable
fun TypingChallengeView(
    challenge: Challenge.TypingChallenge,
    currentInput: String,
    onInputChanged: (String) -> Unit,
    onSubmit: () -> Unit,
    wrongAttempts: Int
) {
    var wrongFlash by remember { mutableStateOf(false) }

    LaunchedEffect(wrongAttempts) {
        if (wrongAttempts > 0) {
            wrongFlash = true
            delay(400)
            wrongFlash = false
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_type_same_words_punctuation_letter))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (wrongFlash) AccentRed.copy(alpha = 0.15f) else SurfaceCard
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = challenge.phrase,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(18.dp)
            )
        }

        OutlinedTextField(
            value = currentInput,
            onValueChange = onInputChanged,
            placeholder = { Text(stringResource(R.string.challenge_type_phrase_above), color = TextMuted) },
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() })
        )

        if (wrongAttempts > 0) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_not_quite_match_phrase_exactly),
                accent = AccentRed,
                icon = Icons.Default.WarningAmber
            )
        }

        Button(
            onClick = onSubmit,
            enabled = currentInput.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = accentForeground(MaterialTheme.colorScheme.primary)),
            shape = AppButtonShape
        ) {
            Text(stringResource(R.string.challenge_check_phrase), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The app's own phrases are English whatever the phone speaks, so the recognizer has to be told. */
internal fun voicePhraseIntent(phrase: String): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        builtInPhraseLanguage(phrase)?.let { putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }
        putExtra(RecognizerIntent.EXTRA_PROMPT, phrase)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
    }

@Composable
fun VoicePhraseChallengeView(
    challenge: Challenge.VoicePhraseChallenge,
    transcript: String,
    status: String,
    statusTone: ChallengeNoticeTone,
    wrongAttempts: Int,
    onRecognized: (String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // The recogniser listener below is a plain callback, so it needs its own handle.
    val resources = LocalResources.current
    val speechAvailable = remember(context) { SpeechRecognizer.isRecognitionAvailable(context) }
    fun micAllowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    var hasRecordPermission by remember { mutableStateOf(micAllowed()) }
    var isListening by remember { mutableStateOf(false) }
    var localStatus by remember(challenge.phrase) { mutableStateOf("") }
    var typedFallback by remember(challenge.phrase) { mutableStateOf("") }
    var wrongFlash by remember { mutableStateOf(false) }
    val latestOnRecognized by rememberUpdatedState(onRecognized)

    val readMicPermission = {
        hasRecordPermission = micAllowed()
        localStatus = resources.getString(
            if (hasRecordPermission) {
                R.string.alarmfiring_voice_mic_ready
            } else {
                R.string.alarmfiring_voice_mic_denied
            }
        )
    }
    val micRequest = rememberPermissionRequest(
        Manifest.permission.RECORD_AUDIO,
        onAllowedInSettings = readMicPermission,
        onAnswer = readMicPermission
    )

    val speechRecognizer = remember(speechAvailable) {
        if (speechAvailable) SpeechRecognizer.createSpeechRecognizer(context) else null
    }
    val listenIntent = remember(challenge.phrase) { voicePhraseIntent(challenge.phrase) }

    DisposableEffect(speechRecognizer, listenIntent) {
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                localStatus = resources.getString(R.string.alarmfiring_voice_listening)
            }

            override fun onBeginningOfSpeech() {
                localStatus = resources.getString(R.string.alarmfiring_voice_speech_detected)
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                localStatus = resources.getString(R.string.alarmfiring_voice_checking)
            }

            override fun onError(error: Int) {
                isListening = false
                localStatus = resources.getString(speechErrorMessage(error))
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val recognized = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                latestOnRecognized(recognized)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    localStatus = resources.getString(R.string.alarmfiring_voice_hearing, partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
        speechRecognizer?.setRecognitionListener(listener)
        onDispose {
            runCatching { speechRecognizer?.cancel() }
            runCatching { speechRecognizer?.destroy() }
        }
    }

    LaunchedEffect(wrongAttempts) {
        if (wrongAttempts > 0) {
            wrongFlash = true
            delay(400)
            wrongFlash = false
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(stringResource(R.string.challenge_say_phrase_clearly_offline_recognition)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (wrongFlash) AccentRed.copy(alpha = 0.15f) else SurfaceCard
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = challenge.phrase,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(18.dp)
            )
        }

        Button(
            onClick = {
                when {
                    !speechAvailable -> {
                        localStatus = resources.getString(R.string.alarmfiring_voice_recognition_unavailable)
                    }
                    !hasRecordPermission -> micRequest()
                    else -> {
                        runCatching {
                            isListening = true
                            localStatus = resources.getString(R.string.alarmfiring_voice_starting_mic)
                            speechRecognizer?.startListening(listenIntent)
                        }.onFailure {
                            isListening = false
                            localStatus = resources.getString(R.string.alarmfiring_voice_could_not_start)
                        }
                    }
                }
            },
            enabled = !isListening,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = accentForeground(MaterialTheme.colorScheme.primary)),
            shape = AppButtonShape
        ) {
            Text(
                text = if (isListening) stringResource(R.string.alarmfiring_listening) else stringResource(R.string.alarmfiring_start_listening),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (isListening) {
            OutlinedButton(
                onClick = {
                    runCatching { speechRecognizer?.stopListening() }
                    isListening = false
                    localStatus = resources.getString(R.string.alarmfiring_voice_stopped)
                },
                modifier = Modifier.fillMaxWidth(),
                shape = AppButtonShape
            ) {
                Text(stringResource(R.string.challenge_stop_listening))
            }
        }

        val visibleStatus = status.ifBlank { localStatus }
        if (visibleStatus.isNotBlank()) {
            ChallengeNotice(
                text = visibleStatus,
                accent = challengeNoticeAccent(if (status.isBlank()) ChallengeNoticeTone.PROGRESS else statusTone),
                icon = Icons.Default.WarningAmber
            )
        } else if (transcript.isNotBlank()) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_heard_transcript, transcript),
                accent = TextSecondary,
                icon = Icons.Default.PhoneAndroid
            )
        }

        OutlinedTextField(
            value = typedFallback,
            onValueChange = { typedFallback = it },
            placeholder = { Text(stringResource(R.string.challenge_typed_fallback_phrase), color = TextMuted) },
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (typedFallback.isNotBlank()) onRecognized(typedFallback)
            })
        )

        OutlinedButton(
            onClick = { onRecognized(typedFallback) },
            enabled = typedFallback.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            shape = AppButtonShape
        ) {
            Text(stringResource(R.string.challenge_check_typed_phrase))
        }
    }
}

@StringRes
private fun speechErrorMessage(error: Int): Int = when (error) {
    SpeechRecognizer.ERROR_AUDIO -> R.string.alarmfiring_the_microphone_had_an_audio_error
    SpeechRecognizer.ERROR_CLIENT -> R.string.alarmfiring_speech_recognition_stopped_try_again_or
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
        R.string.alarmfiring_microphone_permission_is_missing_grant_it
    SpeechRecognizer.ERROR_NETWORK -> R.string.alarmfiring_speech_recognition_network_error_offline_fallback
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.alarmfiring_speech_recognition_timed_out_try_again
    SpeechRecognizer.ERROR_NO_MATCH -> R.string.alarmfiring_no_matching_speech_was_detected_say
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> R.string.alarmfiring_speech_recognition_is_busy_wait_a
    SpeechRecognizer.ERROR_SERVER -> R.string.alarmfiring_speech_service_error_type_the_phrase
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.alarmfiring_no_speech_was_heard_try_again
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
        R.string.alarmfiring_speech_language_missing
    else -> R.string.alarmfiring_speech_recognition_failed_try_again_or
}


// ─────────────────────────────────────────────────────────────────────────────
// v1.6.0: Typing Speed
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun TypingSpeedChallengeView(
    challenge: Challenge.TypingSpeedChallenge,
    currentInput: String,
    onInputChanged: (String) -> Unit,
    onSubmit: () -> Unit,
    wrongAttempts: Int
) {
    var wrongFlash by remember { mutableStateOf(false) }
    LaunchedEffect(wrongAttempts) {
        if (wrongAttempts > 0) {
            wrongFlash = true
            delay(400)
            wrongFlash = false
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp)
    ) {
        ChallengeSupportText(
            stringResource(
                R.string.challenge_typing_speed_instructions,
                challenge.minWpm,
                challenge.maxErrors
            )
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceCard)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "\u201C${challenge.phrase}\u201D",
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (wrongAttempts > 0) {
            ChallengeNotice(
                text = stringResource(R.string.challenge_too_slow_too_many_word),
                accent = if (wrongFlash) AccentRed else AccentRed.copy(alpha = 0.75f),
                icon = Icons.Default.WarningAmber
            )
        }

        OutlinedTextField(
            value = currentInput,
            onValueChange = onInputChanged,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.challenge_type_phrase)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            singleLine = false,
            maxLines = 3
        )

        Button(
            onClick = onSubmit,
            modifier = Modifier.fillMaxWidth(),
            enabled = currentInput.isNotBlank(),
            shape = AppButtonShape,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = accentForeground(MaterialTheme.colorScheme.primary))
        ) {
            Text(stringResource(R.string.challenge_check_speed), fontWeight = FontWeight.Bold)
        }
    }
}

