package com.sysadmindoc.alarmclock.ui.components

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.ui.platform.LocalResources
import androidx.annotation.StringRes
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sysadmindoc.alarmclock.service.YouTubeAudioDownloader
import com.sysadmindoc.alarmclock.service.YouTubeEngineUpdateResult
import com.sysadmindoc.alarmclock.service.YouTubeSearchHit
import com.sysadmindoc.alarmclock.ui.theme.AccentRed
import com.sysadmindoc.alarmclock.ui.theme.DismissGreen
import com.sysadmindoc.alarmclock.ui.theme.SurfaceLight
import com.sysadmindoc.alarmclock.ui.theme.SurfaceMedium
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.ui.theme.TextSecondary
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import com.sysadmindoc.alarmclock.R
import androidx.compose.ui.res.stringResource

private enum class DownloadMode { Search, PasteUrl }

internal enum class YouTubeDialogAction {
    Preview,
    Search,
    Download,
    EngineUpdate
}

/**
 * Reusable YouTube → alarm-sound download dialog. Two modes:
 *  - **Search** (default): NewPipe-backed text search ("rooster crowing
 *    alarm" → list of short clips). Each result has a preview button that
 *    streams the lowest-bitrate audio so the user can audition before
 *    committing to the download.
 *  - **Paste URL**: classic URL-paste flow.
 *
 * Mirrors the dual-input pattern in the Aura/FreeVibe app's YouTube tab.
 */
/**
 * Flattens the search results into the four strings each hit is made of, so
 * they can ride through a configuration change in the saved-state bundle.
 */
private val youTubeHitsSaver: Saver<List<YouTubeSearchHit>, Any> =
    listSaver<List<YouTubeSearchHit>, String>(
        save = { hits ->
            hits.flatMap {
                listOf(it.videoUrl, it.title, it.uploader, it.durationSeconds.toString())
            }
        },
        restore = { flat ->
            flat.chunked(4).mapNotNull { row ->
                if (row.size < 4) {
                    null
                } else {
                    YouTubeSearchHit(
                        videoUrl = row[0],
                        title = row[1],
                        uploader = row[2],
                        durationSeconds = row[3].toLongOrNull() ?: 0L
                    )
                }
            }
        }
    )

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun YouTubeDownloadResults(
    onDownloaded: (savedTitle: String) -> Unit,
    onError: (message: String) -> Unit
) {
    val viewModel: YouTubeDownloadViewModel = hiltViewModel()
    val outcome by viewModel.outcome.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    LaunchedEffect(outcome) {
        when (val finished = outcome) {
            null -> Unit
            is YouTubeDownloadViewModel.Outcome.Downloaded -> {
                viewModel.consumeOutcome()
                onDownloaded(finished.savedTitle)
            }
            is YouTubeDownloadViewModel.Outcome.Failed -> {
                viewModel.consumeOutcome()
                onError(
                    resources.getString(
                        youTubeDialogErrorMessage(finished.error, finished.action)
                    )
                )
            }
        }
    }
}

@Composable
fun YouTubeDownloadDialog(
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // The error copy is resolved inside coroutines, outside composition.
    val resources = LocalResources.current
    val downloader = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            YouTubeDialogEntryPoint::class.java
        ).youTubeAudioDownloader()
    }

    var mode by rememberSaveable { mutableStateOf(DownloadMode.Search) }
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    // Searching costs a network round trip, so the results are worth keeping
    // across a rotation rather than making the user run the search again.
    var hits by rememberSaveable(stateSaver = youTubeHitsSaver) {
        mutableStateOf<List<YouTubeSearchHit>>(emptyList())
    }
    var hasSearched by rememberSaveable { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    // The download and the engine update outlive this composition, so they
    // belong to a ViewModel; a rotation used to cancel both.
    val downloadViewModel: YouTubeDownloadViewModel = hiltViewModel()
    val inFlight by downloadViewModel.downloading.collectAsStateWithLifecycle()
    val updatingEngine by downloadViewModel.updatingEngine.collectAsStateWithLifecycle()
    val engineVersion by downloadViewModel.engineVersion.collectAsStateWithLifecycle()
    val engineUpdate by downloadViewModel.engineUpdate.collectAsStateWithLifecycle()
    val downloadingTemplate = stringResource(R.string.youtube_downloading)
    val downloadingMessage = { title: String -> downloadingTemplate.format(title) }
    val fallbackSoundName = stringResource(R.string.youtube_fallback_sound_name)
    val stringResourceUpdatingEngine = stringResource(R.string.youtube_updating_engine)
    val previewPlayFailed = stringResource(R.string.youtube_preview_play_failed)
    val previewStartFailed = stringResource(R.string.youtube_preview_start_failed)
    var statusMessage by rememberSaveable { mutableStateOf("") }
    var statusIsError by rememberSaveable { mutableStateOf(false) }
    // The engine result is kept as its resource id and argument rather
    // than as a rendered sentence. statusMessage survives the activity
    // recreation a language change causes, so a sentence resolved once in
    // an effect would still be in the old language afterwards. Resolving
    // it during composition also keeps LocalContext.current out of a
    // resource lookup, which compose-ui lint rejects outright.
    var engineStatusRes by rememberSaveable { mutableIntStateOf(0) }
    var engineStatusArg by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(engineUpdate) {
        engineUpdate?.let { update ->
            downloadViewModel.consumeEngineUpdateMessage()
            engineStatusRes = update.userMessageRes
            engineStatusArg = update.afterVersionName
            statusMessage = ""
            statusIsError = false
        }
    }

    // Preview machinery — the URL currently resolving (loading) or playing.
    // Owns a single MediaPlayer so a second preview tap stops the first.
    var loadingPreviewUrl by remember { mutableStateOf<String?>(null) }
    var playingPreviewUrl by remember { mutableStateOf<String?>(null) }
    val mediaPlayerHolder = remember { mutableStateOf<MediaPlayer?>(null) }
    var previewJob by remember { mutableStateOf<Job?>(null) }

    val scope = rememberCoroutineScope()

    fun setStatus(message: String, isError: Boolean = false) {
        statusMessage = message
        engineStatusRes = 0
        engineStatusArg = null
        statusIsError = isError
    }

    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        loadingPreviewUrl = null
        playingPreviewUrl = null
        mediaPlayerHolder.value?.let { player ->
            try { if (player.isPlaying) player.stop() } catch (_: Exception) {}
            try { player.release() } catch (_: Exception) {}
        }
        mediaPlayerHolder.value = null
    }

    fun togglePreview(hit: YouTubeSearchHit) {
        if (playingPreviewUrl == hit.videoUrl || loadingPreviewUrl == hit.videoUrl) {
            stopPreview()
            return
        }
        // Switching previews — kill any in-flight first.
        stopPreview()
        loadingPreviewUrl = hit.videoUrl
        previewJob = scope.launch {
            val resolved = downloader.getPreviewStreamUrl(hit.videoUrl)
            resolved.fold(
                onSuccess = { streamUrl ->
                    if (loadingPreviewUrl != hit.videoUrl) return@fold // stale (user tapped another)
                    try {
                        val player = MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build()
                            )
                            setDataSource(streamUrl)
                            setOnPreparedListener {
                                if (loadingPreviewUrl != hit.videoUrl) {
                                    try { release() } catch (_: Exception) {}
                                    return@setOnPreparedListener
                                }
                                loadingPreviewUrl = null
                                playingPreviewUrl = hit.videoUrl
                                start()
                            }
                            setOnCompletionListener { stopPreview() }
                            setOnErrorListener { _, _, _ ->
                                setStatus(previewPlayFailed, isError = true)
                                stopPreview()
                                true
                            }
                            prepareAsync()
                        }
                        mediaPlayerHolder.value = player
                    } catch (_: Exception) {
                        setStatus(previewStartFailed, isError = true)
                        stopPreview()
                    }
                },
                onFailure = { e ->
                    if (loadingPreviewUrl == hit.videoUrl) {
                        setStatus(resources.getString(youTubeDialogErrorMessage(e, YouTubeDialogAction.Preview)), isError = true)
                    }
                    loadingPreviewUrl = null
                }
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopPreview() }
    }

    AlertDialog(
        onDismissRequest = {
            if (!inFlight && !searching && !updatingEngine) {
                stopPreview()
                onDismiss()
            }
        },
        icon = {
            Icon(
                Icons.Default.CloudDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(stringResource(R.string.youtube_download_alarm_sound),
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EngineUpdatePanel(
                    versionName = engineVersion,
                    updating = updatingEngine,
                    enabled = !inFlight && !searching,
                    onUpdate = {
                        stopPreview()
                        setStatus(stringResourceUpdatingEngine)
                        downloadViewModel.updateEngine()
                    }
                )

                val shownStatus = when {
                    engineStatusRes == 0 -> statusMessage
                    engineStatusArg != null ->
                        stringResource(engineStatusRes, engineStatusArg!!)
                    else -> stringResource(engineStatusRes)
                }
                if (shownStatus.isNotBlank()) {
                    AppFeedbackCard(
                        title = if (statusIsError) stringResource(R.string.components_action_needed) else stringResource(R.string.components_downloader_status),
                        message = shownStatus,
                        icon = if (statusIsError) Icons.Default.Warning else Icons.Default.CheckCircle,
                        color = if (statusIsError) AccentRed else MaterialTheme.colorScheme.primary
                    )
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = mode == DownloadMode.Search,
                        onClick = {
                            stopPreview()
                            mode = DownloadMode.Search
                        },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        enabled = !inFlight && !searching && !updatingEngine,
                        label = { Text(stringResource(R.string.youtube_search_youtube)) }
                    )
                    SegmentedButton(
                        selected = mode == DownloadMode.PasteUrl,
                        onClick = {
                            stopPreview()
                            mode = DownloadMode.PasteUrl
                        },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        enabled = !inFlight && !searching && !updatingEngine,
                        label = { Text(stringResource(R.string.youtube_paste_url)) }
                    )
                }

                when (mode) {
                    DownloadMode.Search -> SearchBody(
                        query = query,
                        onQueryChange = { value ->
                            if (value != query) {
                                stopPreview()
                                hits = emptyList()
                                if (statusIsError) setStatus("")
                            }
                            query = value
                            hasSearched = false
                        },
                        searching = searching,
                        hasSearched = hasSearched,
                        results = hits,
                        canSubmit = !inFlight && !updatingEngine,
                        controlsEnabled = !inFlight && !updatingEngine,
                        loadingPreviewUrl = loadingPreviewUrl,
                        playingPreviewUrl = playingPreviewUrl,
                        onTogglePreview = ::togglePreview,
                        onSearch = {
                            if (query.isBlank()) return@SearchBody
                            stopPreview()
                            searching = true
                            hasSearched = true
                            setStatus("")
                            hits = emptyList()
                            scope.launch {
                                val r = downloader.searchAlarmSounds(query.trim())
                                searching = false
                                r.fold(
                                    onSuccess = { found ->
                                        hits = found
                                        if (found.isEmpty()) {
                                            setStatus("")
                                        }
                                    },
                                    onFailure = { e ->
                                        setStatus(resources.getString(youTubeDialogErrorMessage(e, YouTubeDialogAction.Search)), isError = true)
                                    }
                                )
                            }
                        },
                        onPick = { hit ->
                            stopPreview()
                            setStatus(downloadingMessage(hit.title.take(40)))
                            downloadViewModel.download(hit.videoUrl, hit.title)
                        },
                        inFlight = inFlight,
                    )

                    DownloadMode.PasteUrl -> PasteBody(
                        url = url,
                        onUrlChange = { url = it },
                        name = name,
                        onNameChange = { name = it },
                        inFlight = inFlight,
                        controlsEnabled = !inFlight && !updatingEngine,
                    )
                }
            }
        },
        confirmButton = {
            if (mode == DownloadMode.PasteUrl) {
                Button(
                    enabled = !inFlight && !updatingEngine && url.isNotBlank(),
                    onClick = {
                        stopPreview()
                        val labelGuess = name.ifBlank { url.substringAfter("v=").substringBefore('&').take(11) }
                        setStatus(downloadingMessage(labelGuess.ifBlank { fallbackSoundName }))
                        downloadViewModel.download(url.trim(), labelGuess)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = AppButtonShape
                ) {
                    Text(stringResource(R.string.youtube_download))
                }
            }
        },
        dismissButton = {
            AppTextButton(
                onClick = {
                    stopPreview()
                    onDismiss()
                },
                enabled = !inFlight && !searching && !updatingEngine
            ) {
                Text(stringResource(R.string.cancel), color = TextSecondary)
            }
        },
        containerColor = SurfaceMedium,
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
private fun EngineUpdatePanel(
    versionName: String?,
    updating: Boolean,
    enabled: Boolean,
    onUpdate: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceLight)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.youtube_downloader_engine),
                color = TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = versionName
                    ?.let { stringResource(R.string.youtube_engine_version_hint, it) }
                    ?: stringResource(R.string.components_update_yt_dlp_only_if_youtube),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
        }
        AppTextButton(
            onClick = onUpdate,
            enabled = enabled && !updating
        ) {
            if (updating) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Text(stringResource(R.string.youtube_update), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PasteBody(
    url: String,
    onUrlChange: (String) -> Unit,
    name: String,
    onNameChange: (String) -> Unit,
    inFlight: Boolean,
    controlsEnabled: Boolean,
) {
    val focusManager = LocalFocusManager.current
    Text(stringResource(R.string.youtube_paste_youtube_url_audio_saved),
        color = TextSecondary,
        style = MaterialTheme.typography.bodySmall
    )
    OutlinedTextField(
        value = url,
        onValueChange = onUrlChange,
        placeholder = { Text(stringResource(R.string.youtube_https_youtube_com_watch_v)) },
        singleLine = true,
        enabled = controlsEnabled,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Next
        ),
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = name,
        onValueChange = onNameChange,
        placeholder = { Text(stringResource(R.string.youtube_name_sound_optional)) },
        singleLine = true,
        enabled = controlsEnabled,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        modifier = Modifier.fillMaxWidth()
    )
    if (inFlight) DownloadingHint()
}

@Composable
private fun SearchBody(
    query: String,
    onQueryChange: (String) -> Unit,
    searching: Boolean,
    hasSearched: Boolean,
    results: List<YouTubeSearchHit>,
    canSubmit: Boolean,
    controlsEnabled: Boolean,
    loadingPreviewUrl: String?,
    playingPreviewUrl: String?,
    onTogglePreview: (YouTubeSearchHit) -> Unit,
    onSearch: () -> Unit,
    onPick: (YouTubeSearchHit) -> Unit,
    inFlight: Boolean,
) {
    val canSearch = canSubmit && !searching && query.isNotBlank()
    Text(
        stringResource(R.string.youtube_search_hint),
        color = TextSecondary,
        style = MaterialTheme.typography.bodySmall
    )
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(stringResource(R.string.youtube_rooster_crow_alarm)) },
        singleLine = true,
        enabled = controlsEnabled && !searching,
        leadingIcon = { Icon(Icons.Default.Search, null, tint = TextMuted) },
        trailingIcon = {
            AppTextButton(onClick = onSearch, enabled = canSearch) {
                Text(stringResource(R.string.youtube_search), fontWeight = FontWeight.SemiBold)
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (canSearch) onSearch() }),
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        modifier = Modifier.fillMaxWidth()
    )

    if (searching) {
        AppSurfaceCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(stringResource(R.string.youtube_searching_youtube),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (results.isNotEmpty() && !searching) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(results, key = { it.videoUrl }) { hit ->
                SearchResultRow(
                    hit = hit,
                    isLoadingPreview = loadingPreviewUrl == hit.videoUrl,
                    isPlayingPreview = playingPreviewUrl == hit.videoUrl,
                    enabled = controlsEnabled && !inFlight,
                    onTogglePreview = { onTogglePreview(hit) },
                    onPick = { onPick(hit) }
                )
            }
        }
    } else if (hasSearched && !searching && query.isNotBlank()) {
        AppSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            AppEmptyState(
                icon = Icons.Default.Search,
                title = stringResource(R.string.youtube_no_matching_clips),
                description = stringResource(R.string.youtube_try_shorter_phrase_different_sound),
                footer = {
                    OutlinedButton(
                        onClick = onSearch,
                        enabled = canSubmit && query.isNotBlank(),
                        shape = AppButtonShape
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(stringResource(R.string.youtube_search_again))
                    }
                }
            )
        }
    }

    if (inFlight) DownloadingHint()
}

@Composable
private fun SearchResultRow(
    hit: YouTubeSearchHit,
    isLoadingPreview: Boolean,
    isPlayingPreview: Boolean,
    enabled: Boolean,
    onTogglePreview: () -> Unit,
    onPick: () -> Unit,
) {
    val highlight = isPlayingPreview || isLoadingPreview
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (highlight) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else SurfaceLight
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isLoadingPreview) {
                    // The spinner replaces the play button, and an IconButton
                    // wrapping only a progress indicator has nothing for a
                    // screen reader to read. Resolved here because the
                    // semantics lambda is not a composable scope.
                    val loadingLabel = stringResource(R.string.youtube_loading_preview_tap_cancel)
                    IconButton(
                        onClick = onTogglePreview,
                        modifier = Modifier
                            .size(40.dp)
                            .semantics { contentDescription = loadingLabel }
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 3.dp,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                } else {
                    IconButton(
                        onClick = onTogglePreview,
                        enabled = enabled,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlayingPreview) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = if (isPlayingPreview) stringResource(R.string.components_stop_preview) else stringResource(R.string.components_preview_sound),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // Title + meta — the entire row (minus the preview button) is the
            // tap target for "save this sound." Splitting tap zones makes
            // both gestures deliberate: ▶ to listen, body to save.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onPick)
                    .padding(vertical = 4.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = hit.title,
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hit.uploader.isNotBlank()) {
                        Text(
                            text = hit.uploader,
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text("-", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = formatDuration(hit.durationSeconds),
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (isLoadingPreview) {
                        Text("-", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.youtube_loading_preview),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else if (isPlayingPreview) {
                        Text("-", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.youtube_previewing),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                AppStatusChip(
                    label = if (highlight) stringResource(R.string.components_tap_row_to_save_this_preview) else stringResource(R.string.components_tap_row_to_save),
                    icon = Icons.Default.CloudDownload,
                    color = if (highlight) MaterialTheme.colorScheme.primary else DismissGreen
                )
            }
        }
    }
}

private fun formatDuration(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return "%d:%02d".format(m, s)
}

/**
 * The message id for [error]. An id rather than the text because every
 * caller is inside a coroutine, where there is no composition to read from.
 */
@StringRes
internal fun youTubeDialogErrorMessage(
    error: Throwable,
    action: YouTubeDialogAction
): Int {
    val message = error.message.orEmpty()
    return when {
        message.contains("not available in this build", ignoreCase = true) ->
            R.string.youtube_error_unavailable_build
        error is UnknownHostException ->
            R.string.youtube_error_no_connection
        error is SocketTimeoutException ->
            R.string.youtube_error_timeout
        error is SSLException ->
            R.string.youtube_error_tls
        message.contains("HTTP 403") || message.contains("HTTP 429") ->
            R.string.youtube_error_blocked
        message.contains("HTTP", ignoreCase = true) ->
            R.string.youtube_error_no_audio_stream
        message.contains("extractor", ignoreCase = true) ||
            message.contains("signature", ignoreCase = true) ||
            message.contains("player response", ignoreCase = true) ->
            R.string.youtube_error_extractor
        message.contains("invalid", ignoreCase = true) ||
            message.contains("unsupported", ignoreCase = true) ->
            R.string.youtube_error_invalid_link
        error is IOException ->
            R.string.youtube_error_io
        else -> when (action) {
            YouTubeDialogAction.Preview ->
                R.string.youtube_error_preview
            YouTubeDialogAction.Search ->
                R.string.youtube_error_search
            YouTubeDialogAction.Download ->
                R.string.youtube_error_download
            YouTubeDialogAction.EngineUpdate ->
                R.string.youtube_error_engine_update
        }
    }
}

/**
 * v1.7.3: Faux-progress download hint.
 *
 * Real progress is hard to surface here because yt-dlp's `--get-url` resolve step
 * has no progress signal, and OkHttp byte-counting only kicks in once the
 * stream resolves. A static spinner read as "stuck" in user testing.
 *
 * The faux-progress curve is `1 - e^(-3t) * 0.92` over 30 s: fast off the
 * line, slows asymptotically toward 92% so completion (which jumps it to
 * 100% instantly) still feels like a finish, not a fast-forward. The status
 * label rotates through phases on the same timer so the user sees something
 * change every few seconds.
 */
@Composable
private fun DownloadingHint() {
    val phases = listOf(
        stringResource(R.string.youtube_phase_finding),
        stringResource(R.string.youtube_phase_connecting),
        stringResource(R.string.youtube_phase_downloading),
        stringResource(R.string.youtube_phase_almost_there),
        stringResource(R.string.youtube_phase_saving)
    )
    var progress by remember { mutableStateOf(0f) }
    var phaseIndex by remember { mutableStateOf(0) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        val totalMs = 30_000L
        val ticks = 60
        repeat(ticks) { i ->
            kotlinx.coroutines.delay(totalMs / ticks)
            val t = (i + 1).toFloat() / ticks
            // Asymptotic curve: leaps to ~30% in the first 4s, then crawls.
            progress = (1f - kotlin.math.exp(-3f * t)) * 0.92f
            phaseIndex = (i * phases.size / ticks).coerceIn(0, phases.lastIndex)
        }
    }

    val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = progress,
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 450),
        label = stringResource(R.string.youtube_download_progress)
    )

    Column(
        modifier = Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            stateDescription = phases[phaseIndex]
        },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = phases[phaseIndex],
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${(animatedProgress * 100).toInt()}%",
                color = TextMuted,
                style = MaterialTheme.typography.labelMedium
            )
        }
        AppProgressBar(
            progress = { animatedProgress },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(R.string.youtube_take_10_60_seconds_depending),
            color = TextMuted,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/**
 * Reactive probe — re-emits true once yt-dlp finishes unpacking its native
 * binaries on first launch. Without this the card / picker entry point
 * appears only after a tab switch, because the underlying state is an
 * AtomicBoolean and Compose doesn't observe it.
 */
@Composable
fun isYouTubeDownloaderAvailable(): Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    if (!com.sysadmindoc.alarmclock.util.AdvancedProtectionPolicy.allowsExternalRingtoneImport(context)) {
        return false
    }
    val downloader = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            YouTubeDialogEntryPoint::class.java
        ).youTubeAudioDownloader()
    }
    var available by remember(downloader) { mutableStateOf(downloader.isAvailable()) }
    LaunchedEffect(downloader) {
        // Poll until ready or until we leave composition. yt-dlp init takes
        // a few seconds on cold start; once true it never flips back, so we
        // can stop polling.
        while (!available) {
            kotlinx.coroutines.delay(400)
            available = downloader.isAvailable()
        }
    }
    return available
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface YouTubeDialogEntryPoint {
    fun youTubeAudioDownloader(): YouTubeAudioDownloader
}
