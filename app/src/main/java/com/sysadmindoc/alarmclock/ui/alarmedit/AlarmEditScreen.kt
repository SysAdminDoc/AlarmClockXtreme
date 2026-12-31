package com.sysadmindoc.alarmclock.ui.alarmedit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.BuildConfig
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.model.ShiftPattern
import com.sysadmindoc.alarmclock.domain.LocationDismissPolicy
import com.sysadmindoc.alarmclock.domain.NextAlarmCalculator
import com.sysadmindoc.alarmclock.service.AlarmTestRun
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.AppFilterChip
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppStatusChip
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.components.appSwitchColors
import com.sysadmindoc.alarmclock.ui.permissions.rememberPermissionRequest
import com.sysadmindoc.alarmclock.ui.radio.RadioStationSearchSheet
import com.sysadmindoc.alarmclock.ui.radio.RadioStationViewModel
import com.sysadmindoc.alarmclock.ui.ringtone.RingtonePickerSheet
import com.sysadmindoc.alarmclock.ui.theme.*
import com.sysadmindoc.alarmclock.util.LocationHelper
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import com.sysadmindoc.alarmclock.worker.GuardianEscalationPolicy
import com.sysadmindoc.alarmclock.worker.GuardianReadiness
import com.sysadmindoc.alarmclock.worker.GuardianSmsPath
import java.time.DayOfWeek
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape

internal enum class AlarmEditorPage(
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int
) {
    OVERVIEW(R.string.alarm_edit_page_overview, R.string.alarm_edit_page_overview_subtitle),
    SOUND(R.string.alarm_edit_page_sound, R.string.alarm_edit_page_sound_subtitle),
    DISMISS(R.string.alarm_edit_page_dismiss, R.string.alarm_edit_page_dismiss_subtitle),
    SCHEDULE(R.string.alarm_edit_page_schedule, R.string.alarm_edit_page_schedule_subtitle),
    WAKE(R.string.alarm_edit_page_wake, R.string.alarm_edit_page_wake_subtitle),
    INTEGRATIONS(R.string.alarm_edit_page_integrations, R.string.alarm_edit_page_integrations_subtitle),
    ADVANCED(R.string.alarm_edit_page_advanced, R.string.alarm_edit_page_advanced_subtitle)
}

internal enum class AlarmEditorSection(
    val page: AlarmEditorPage,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int
) {
    LABEL(AlarmEditorPage.OVERVIEW, R.string.label, R.string.alarm_edit_section_label_description),
    GROUP(AlarmEditorPage.OVERVIEW, R.string.alarm_edit_group, R.string.alarm_edit_section_group_description),
    SOUND(AlarmEditorPage.SOUND, R.string.alarm_edit_sound, R.string.alarm_edit_section_sound_description),
    RADIO(AlarmEditorPage.SOUND, R.string.alarm_edit_internet_radio, R.string.alarm_edit_section_radio_description),
    VIBRATION(AlarmEditorPage.SOUND, R.string.vibration, R.string.alarm_edit_section_vibration_description),
    SNOOZE(AlarmEditorPage.DISMISS, R.string.alarm_edit_snooze, R.string.alarm_edit_section_snooze_description),
    // The backup sound escalation moved to SOUND, next to the volume and the
    // fade it raises (#74). The flashlight strobe stays here.
    ANTI_SNOOZE(AlarmEditorPage.DISMISS, R.string.alarm_edit_anti_snooze, R.string.alarm_edit_section_anti_snooze_description),
    // Monthly repeat and its notice and heads-up (#66).
    MONTHLY(AlarmEditorPage.SCHEDULE, R.string.alarm_edit_monthly, R.string.alarm_edit_section_monthly_description),
    UPCOMING(AlarmEditorPage.SCHEDULE, R.string.alarm_edit_upcoming_dates, R.string.alarm_edit_section_upcoming_description),
    // Holds the chain too: a chain replaces the single challenge, so both
    // sit in one card where neither can be missed.
    DISMISS_CHALLENGE(AlarmEditorPage.DISMISS, R.string.dismiss_challenge, R.string.alarm_edit_section_challenge_description),
    LOCATION(AlarmEditorPage.DISMISS, R.string.alarm_edit_location_lock, R.string.alarm_edit_section_location_description),
    WAKE_EFFECTS(AlarmEditorPage.WAKE, R.string.alarm_edit_wake_effects, R.string.alarm_edit_section_wake_effects_description),
    ANNOUNCEMENT(AlarmEditorPage.WAKE, R.string.alarm_edit_announcement, R.string.alarm_edit_section_announcement_description),
    WAKE_CONFIRM(AlarmEditorPage.WAKE, R.string.alarm_edit_wake_confirmation, R.string.alarm_edit_section_wake_confirmation_description),
    SMART_ALARM(AlarmEditorPage.SCHEDULE, R.string.alarm_edit_smart_alarm, R.string.alarm_edit_section_smart_alarm_description),
    HOLIDAYS(AlarmEditorPage.SCHEDULE, R.string.alarm_edit_holidays, R.string.alarm_edit_section_holidays_description),
    SKIP_PLACE(AlarmEditorPage.SCHEDULE, R.string.alarm_edit_skip_place, R.string.alarm_edit_section_skip_place_description),
    SPOTIFY(AlarmEditorPage.INTEGRATIONS, R.string.alarm_edit_spotify, R.string.alarm_edit_section_spotify_description),
    // Its own entry, never a reuse of SPOTIFY: the section name is the
    // LazyColumn key, and a repeated key crashed the whole page (#59).
    DISMISS_ACTION(AlarmEditorPage.INTEGRATIONS, R.string.alarm_edit_section_dismiss_action, R.string.alarm_edit_section_dismiss_action_description),
    HUE(AlarmEditorPage.INTEGRATIONS, R.string.alarm_edit_hue, R.string.alarm_edit_section_hue_description),
    SUNRISE(AlarmEditorPage.WAKE, R.string.alarm_edit_sunrise, R.string.alarm_edit_section_sunrise_description),
    GUARDIAN(AlarmEditorPage.INTEGRATIONS, R.string.alarm_edit_guardian, R.string.alarm_edit_section_guardian_description),
    ROUTINE(AlarmEditorPage.WAKE, R.string.alarm_edit_morning_routine, R.string.alarm_edit_section_routine_description),
    ADVANCED(AlarmEditorPage.ADVANCED, R.string.alarm_edit_advanced, R.string.alarm_edit_section_advanced_description)
}

internal val LocalAlarmEditorPage = staticCompositionLocalOf { AlarmEditorPage.OVERVIEW }

internal fun alarmEditorCategoryColumns(availableWidthDp: Int): Int =
    if (availableWidthDp >= 720) 2 else 1

internal data class AlarmNumpadTime(val hour: Int, val minute: Int)

internal fun parseAlarmNumpadTime(
    digits: String,
    is24Hour: Boolean,
    isPm: Boolean
): AlarmNumpadTime? {
    if (digits.length != 4 || digits.any { !it.isDigit() }) return null
    val enteredHour = digits.take(2).toInt()
    val minute = digits.takeLast(2).toInt()
    if (minute !in 0..59) return null

    val hour = if (is24Hour) {
        enteredHour.takeIf { it in 0..23 } ?: return null
    } else {
        if (enteredHour !in 1..12) return null
        (enteredHour % 12) + if (isPm) 12 else 0
    }
    return AlarmNumpadTime(hour, minute)
}

// v1.13.15: seed the numpad buffer from an existing time so sticky numpad mode
// round-trips through parseAlarmNumpadTime (12h entry uses display hours 1-12).
internal fun formatAlarmNumpadDigits(hour: Int, minute: Int, is24Hour: Boolean): String =
    if (is24Hour) {
        "%02d%02d".format(hour, minute)
    } else {
        "%02d%02d".format(if (hour % 12 == 0) 12 else hour % 12, minute)
    }

internal enum class AlarmEditorExitDecision {
    SHOW_OVERVIEW,
    NAVIGATE,
    CONFIRM_DISCARD,
    STAY
}

internal fun alarmEditorExitDecision(
    hasUnsavedChanges: Boolean,
    isSaving: Boolean,
    page: AlarmEditorPage = AlarmEditorPage.OVERVIEW
): AlarmEditorExitDecision = when {
    isSaving -> AlarmEditorExitDecision.STAY
    page != AlarmEditorPage.OVERVIEW -> AlarmEditorExitDecision.SHOW_OVERVIEW
    hasUnsavedChanges -> AlarmEditorExitDecision.CONFIRM_DISCARD
    else -> AlarmEditorExitDecision.NAVIGATE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditScreen(
    onNavigateBack: () -> Unit,
    viewModel: AlarmEditViewModel = hiltViewModel(),
    radioViewModel: RadioStationViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showTimePicker by remember { mutableStateOf(false) }
    var useTimeNumpad by rememberSaveable { mutableStateOf(false) }
    var timeNumpadDigits by rememberSaveable { mutableStateOf("") }
    var timeNumpadIsPm by rememberSaveable { mutableStateOf(false) }
    var showRingtonePicker by remember { mutableStateOf(false) }
    var showRadioSearch by remember { mutableStateOf(false) }
    var showChainPicker by remember { mutableStateOf(false) }
    var photoReferenceStatus by remember { mutableStateOf("") }
    var firingBackgroundStatus by remember { mutableStateOf("") }
    var locationDismissStatus by remember { mutableStateOf("") }
    var showDiscardConfirmation by rememberSaveable { mutableStateOf(false) }
    var editorPageName by rememberSaveable { mutableStateOf(AlarmEditorPage.OVERVIEW.name) }
    val editorPage = AlarmEditorPage.entries.firstOrNull { it.name == editorPageName }
        ?: AlarmEditorPage.OVERVIEW
    // One saved position per page. A single shared state meant returning from
    // a category scrolled the overview back to the top, so working down the
    // list lost your place every time.
    var overviewScrollIndex by rememberSaveable { mutableIntStateOf(0) }
    var overviewScrollOffset by rememberSaveable { mutableIntStateOf(0) }
    val editorScrollState = remember(editorPage) {
        if (editorPage == AlarmEditorPage.OVERVIEW) {
            LazyListState(overviewScrollIndex, overviewScrollOffset)
        } else {
            LazyListState()
        }
    }
    if (editorPage == AlarmEditorPage.OVERVIEW) {
        LaunchedEffect(editorScrollState) {
            snapshotFlow {
                editorScrollState.firstVisibleItemIndex to
                    editorScrollState.firstVisibleItemScrollOffset
            }.collect { (index, offset) ->
                overviewScrollIndex = index
                overviewScrollOffset = offset
            }
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val noReferencePhotoMessage = stringResource(R.string.alarm_edit_photo_none_captured)
    val noPickedPhotoMessage = stringResource(R.string.alarm_edit_photo_none_picked)
    val referencePhotoSavedMessage = stringResource(R.string.alarm_edit_photo_saved)
    val referencePhotoSaveFailedMessage = stringResource(R.string.alarm_edit_photo_save_failed)
    val referencePhotoReplaceFailedMessage = stringResource(R.string.alarm_edit_photo_replace_failed)
    // A failed replace leaves the alarm's photo in place, so say that instead of a bare failure.
    val photoSaveFailedStatus = {
        if (state.photoMatchUri.isBlank()) referencePhotoSaveFailedMessage else referencePhotoReplaceFailedMessage
    }
    val cameraPermissionMessage = stringResource(R.string.alarm_edit_camera_permission_required)
    val noBackgroundMessage = stringResource(R.string.alarm_edit_background_none_selected)
    val backgroundSelectedMessage = stringResource(R.string.alarm_edit_background_selected)
    val backgroundPermissionMessage = stringResource(R.string.alarm_edit_background_permission_warning)
    val locationSavedMessage = stringResource(R.string.alarm_edit_location_saved)
    val locationFixFailedMessage = stringResource(R.string.alarm_edit_location_fix_failed)
    val locationPermissionMessage = stringResource(R.string.alarm_edit_location_permission_required)
    val testSaveFirstMessage = stringResource(R.string.alarm_test_save_first)
    val testRefusedMessage = stringResource(R.string.alarm_test_refused_ringing)
    val testFailedMessage = stringResource(R.string.alarm_test_failed)
    val savedAsDefaultMessage = stringResource(R.string.alarm_edit_saved_as_default)
    val testScope = rememberCoroutineScope()
    // A test rings what is saved, so unsaved edits would make it lie.
    val testNow = {
        val message = if (state.hasUnsavedChanges) {
            testSaveFirstMessage
        } else {
            when (viewModel.testNow()) {
                AlarmTestRun.StartResult.STARTED -> null
                AlarmTestRun.StartResult.ALARM_RINGING -> testRefusedMessage
                AlarmTestRun.StartResult.FAILED -> testFailedMessage
            }
        }
        if (message != null) {
            testScope.launch { snackbarHostState.showSnackbar(message) }
        }
    }

    val requestNavigateBack = {
        when (alarmEditorExitDecision(state.hasUnsavedChanges, state.isSaving, editorPage)) {
            AlarmEditorExitDecision.SHOW_OVERVIEW -> editorPageName = AlarmEditorPage.OVERVIEW.name
            AlarmEditorExitDecision.NAVIGATE -> onNavigateBack()
            AlarmEditorExitDecision.CONFIRM_DISCARD -> showDiscardConfirmation = true
            AlarmEditorExitDecision.STAY -> Unit
        }
    }
    PredictiveBackHandler(enabled = !state.notFound) { progress ->
        try {
            progress.collect { }
            requestNavigateBack()
        } catch (_: CancellationException) {
            // The user cancelled the gesture; keep the editor open.
        }
    }

    LaunchedEffect(state.hasUnsavedChanges) {
        if (!state.hasUnsavedChanges) showDiscardConfirmation = false
    }

    LaunchedEffect(state.saveError) {
        state.saveError?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearSaveError()
        }
    }

    val photoReferenceKey = {
        if (state.isEditing && state.createdAt > 0) {
            state.createdAt
        } else {
            System.currentTimeMillis()
        }
    }
    val photoReferenceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap == null) {
            // Backing out keeps the photo the alarm already has, so only a first capture reports it.
            photoReferenceStatus = if (state.photoMatchUri.isBlank()) noReferencePhotoMessage else ""
            return@rememberLauncherForActivityResult
        }

        val referenceKey = photoReferenceKey()
        runCatching {
            PhotoMatcher.saveReference(context, referenceKey, bitmap)
        }.onSuccess { uri ->
            viewModel.updatePhotoMatchUri(uri)
            photoReferenceStatus = referencePhotoSavedMessage
        }.onFailure {
            photoReferenceStatus = photoSaveFailedStatus()
        }
        if (!bitmap.isRecycled) bitmap.recycle()
    }
    fun cameraAllowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    val cameraRequest = rememberPermissionRequest(
        Manifest.permission.CAMERA,
        onAllowedInSettings = { photoReferenceStatus = "" }
    ) {
        if (cameraAllowed()) {
            photoReferenceLauncher.launch(null)
        } else {
            photoReferenceStatus = cameraPermissionMessage
        }
    }
    val captureReferencePhoto = {
        if (cameraAllowed()) photoReferenceLauncher.launch(null) else cameraRequest()
    }
    val pickedPhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) {
            photoReferenceStatus = if (state.photoMatchUri.isBlank()) noPickedPhotoMessage else ""
            return@rememberLauncherForActivityResult
        }
        viewModel.savePickedReferencePhoto(uri, photoReferenceKey()) { saved ->
            photoReferenceStatus = if (saved) referencePhotoSavedMessage else photoSaveFailedStatus()
        }
    }
    val pickReferencePhoto = {
        pickedPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val firingBackgroundImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            firingBackgroundStatus = noBackgroundMessage
            return@rememberLauncherForActivityResult
        }
        val persisted = runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }.isSuccess
        viewModel.updateFiringBackgroundImage(uri.toString())
        firingBackgroundStatus = if (persisted) {
            backgroundSelectedMessage
        } else {
            backgroundPermissionMessage
        }
    }
    val captureLocationDismissTarget = {
        val location = LocationHelper.getLastKnownLocation(context)
        if (location != null) {
            viewModel.updateLocationDismissTarget(location.latitude, location.longitude)
            locationDismissStatus = locationSavedMessage
        } else {
            locationDismissStatus = locationFixFailedMessage
        }
    }
    // Android 12 and later can ignore a request for the precise location alone.
    val locationRequest = rememberPermissionRequest(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        onAllowedInSettings = { locationDismissStatus = "" }
    ) {
        if (LocationHelper.hasLocationPermission(context)) {
            captureLocationDismissTarget()
        } else {
            locationDismissStatus = locationPermissionMessage
        }
    }
    val requestLocationDismissTarget = {
        if (LocationHelper.hasLocationPermission(context)) {
            captureLocationDismissTarget()
        } else {
            locationRequest()
        }
    }

    // Handle invalid alarm ID
    if (state.notFound) {
        LaunchedEffect(Unit) { onNavigateBack() }
        return
    }

    // Ringtone picker sheet
    if (showRingtonePicker) {
        RingtonePickerSheet(
            currentUri = state.ringtoneUri,
            onSelect = viewModel::updateRingtoneUri,
            onDismiss = { showRingtonePicker = false }
        )
    }

    if (showRadioSearch) {
        RadioStationSearchSheet(
            viewModel = radioViewModel,
            currentUrl = state.internetRadioUrl,
            onChoose = viewModel::updateInternetRadioUrl,
            onDismiss = { showRadioSearch = false }
        )
    }

    if (showChainPicker) {
        ChallengeChainPickerSheet(
            currentChain = state.challengeChain.toChallengeChainList(),
            onApply = { chain ->
                viewModel.updateChallengeChain(chain.toChallengeChainValue())
                showChainPicker = false
            },
            onDismiss = { showChainPicker = false }
        )
    }

    if (showDiscardConfirmation) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirmation = false },
            title = { Text(stringResource(R.string.alarm_edit_discard_title)) },
            text = { Text(stringResource(R.string.alarm_edit_discard_message)) },
            confirmButton = {
                AppTextButton(
                    onClick = {
                        showDiscardConfirmation = false
                        onNavigateBack()
                    }
                ) {
                    Text(stringResource(R.string.alarm_edit_discard_action))
                }
            },
            dismissButton = {
                AppTextButton(onClick = { showDiscardConfirmation = false }) {
                    Text(stringResource(R.string.alarm_edit_keep_editing))
                }
            }
        )
    }

    Scaffold(
        containerColor = SurfaceDark,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            val editorTitle = if (editorPage == AlarmEditorPage.OVERVIEW) {
                stringResource(if (state.isEditing) R.string.edit_alarm else R.string.new_alarm)
            } else stringResource(editorPage.titleRes)
            val editorSubtitle = if (editorPage == AlarmEditorPage.OVERVIEW) {
                if (state.isEditing) {
                    stringResource(R.string.alarm_edit_existing_subtitle)
                } else {
                    stringResource(R.string.alarm_edit_new_subtitle)
                }
            } else stringResource(editorPage.subtitleRes)
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = editorTitle,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        // One line: the bar has a fixed height, so a second
                        // line spilled over the content below it.
                        Text(
                            text = editorSubtitle,
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = requestNavigateBack, enabled = !state.isSaving) {
                        Icon(
                            imageVector = if (editorPage == AlarmEditorPage.OVERVIEW) {
                                Icons.Default.Close
                            } else {
                                Icons.AutoMirrored.Filled.ArrowBack
                            },
                            contentDescription = if (editorPage == AlarmEditorPage.OVERVIEW) {
                                stringResource(R.string.alarm_edit_cancel_accessibility)
                            } else {
                                stringResource(R.string.alarm_edit_back_overview_accessibility)
                            },
                            tint = TextPrimary
                        )
                    }
                },
                actions = {
                    if (state.isEditing) {
                        IconButton(onClick = testNow, enabled = !state.isSaving) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.alarm_test_now),
                                tint = TextPrimary
                            )
                        }
                    }
                    var showMoreMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { showMoreMenu = true }, enabled = !state.isSaving) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.alarm_edit_more_options),
                                tint = TextPrimary
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.alarm_edit_save_as_default)) },
                                leadingIcon = { Icon(Icons.Default.Bookmark, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    viewModel.saveAsNewAlarmTemplate {
                                        testScope.launch { snackbarHostState.showSnackbar(savedAsDefaultMessage) }
                                    }
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceDark
                )
            )
        },
        bottomBar = {
            Surface(
                color = SurfaceDark.copy(alpha = 0.98f),
                tonalElevation = 6.dp,
                shadowElevation = 18.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Button(
                        onClick = { viewModel.save(onNavigateBack) },
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = AppButtonShape
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = LocalContentColor.current
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                state.isSaving -> stringResource(R.string.alarm_edit_saving)
                                state.isEditing -> stringResource(R.string.alarm_edit_save_changes)
                                else -> stringResource(R.string.alarm_edit_create)
                            },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    ) { padding ->
        LaunchedEffect(
            state.hour,
            state.minute,
            state.repeatDays,
            state.repeatWeekInterval,
            state.repeatWeekAnchorDate,
            state.monthlyDay,
            state.monthlyWeekdayOrdinal,
            state.monthlyWeekday,
            state.specificDate,
            state.solarOffsetMinutes,
            state.solarAnchor,
            state.shiftPattern,
            state.shiftPatternStartDate,
            state.timezonePolicy,
            state.fixedTimezoneId,
            state.skipOnHolidays
        ) {
            viewModel.computeForecast()
        }
        CompositionLocalProvider(LocalAlarmEditorPage provides editorPage) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                state = editorScrollState,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            when (editorPage) {
                AlarmEditorPage.OVERVIEW -> alarmEditOverviewSections(
                    editorPage = editorPage,
                    state = state,
                    viewModel = viewModel,
                    onEditTime = {
                        // v1.13.15: sticky numpad mode opens prefilled with the
                        // current time instead of empty digits + disabled Save.
                        timeNumpadDigits = if (useTimeNumpad) {
                            formatAlarmNumpadDigits(state.hour, state.minute, state.is24HourFormat)
                        } else {
                            ""
                        }
                        timeNumpadIsPm = state.hour >= 12
                        showTimePicker = true
                    },
                    onSelectPage = { page -> editorPageName = page.name }
                )
                AlarmEditorPage.SOUND -> alarmEditSoundSections(
                    editorPage = editorPage,
                    state = state,
                    viewModel = viewModel,
                    radioViewModel = radioViewModel,
                    onOpenRingtonePicker = { showRingtonePicker = true },
                    onOpenRadioSearch = { showRadioSearch = true }
                )
                AlarmEditorPage.DISMISS -> alarmEditDismissSections(
                    editorPage = editorPage,
                    state = state,
                    viewModel = viewModel,
                    context = context,
                    onCaptureReferencePhoto = captureReferencePhoto,
                    onPickReferencePhoto = pickReferencePhoto,
                    photoReferenceStatus = photoReferenceStatus,
                    requestLocationDismissTarget = requestLocationDismissTarget,
                    locationDismissStatus = locationDismissStatus,
                    onOpenChainPicker = { showChainPicker = true }
                )
                AlarmEditorPage.SCHEDULE -> alarmEditScheduleSections(
                    editorPage = editorPage,
                    state = state,
                    viewModel = viewModel
                )
                AlarmEditorPage.WAKE -> alarmEditWakeSections(
                    editorPage = editorPage,
                    state = state,
                    viewModel = viewModel,
                    onChooseBackground = {
                        firingBackgroundImageLauncher.launch(arrayOf("image/*"))
                    },
                    firingBackgroundStatus = firingBackgroundStatus
                )
                AlarmEditorPage.INTEGRATIONS -> alarmEditIntegrationSections(
                    editorPage = editorPage,
                    state = state,
                    viewModel = viewModel,
                    context = context
                )
                AlarmEditorPage.ADVANCED -> alarmEditAdvancedSection(
                    editorPage = editorPage,
                    state = state,
                    viewModel = viewModel
                )
            }

            item(key = "bottom-spacer") {
                Spacer(modifier = Modifier.height(28.dp))
            }
            }
        }
    }

    // Time Picker Dialog
    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = state.hour,
            initialMinute = state.minute,
            is24Hour = state.is24HourFormat
        )
        val numpadTime = parseAlarmNumpadTime(
            digits = timeNumpadDigits,
            is24Hour = state.is24HourFormat,
            isPm = timeNumpadIsPm
        )

        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                AppTextButton(onClick = {
                    val selectedTime = if (useTimeNumpad) {
                        numpadTime
                    } else {
                        AlarmNumpadTime(timePickerState.hour, timePickerState.minute)
                    }
                    selectedTime?.let { viewModel.updateTime(it.hour, it.minute) }
                    showTimePicker = false
                }, enabled = !useTimeNumpad || numpadTime != null) {
                    Text(stringResource(R.string.alarm_edit_save_time), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                AppTextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.alarm_edit_keep_current), color = TextSecondary)
                }
            },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppStatusChip(
                        label = stringResource(
                            if (state.is24HourFormat) R.string.alarm_edit_24_hour else R.string.alarm_edit_12_hour
                        ),
                        icon = Icons.Default.Schedule,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        stringResource(R.string.alarm_edit_choose_time),
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppFilterChip(
                            label = stringResource(R.string.alarm_edit_clock_entry),
                            selected = !useTimeNumpad,
                            onClick = { useTimeNumpad = false },
                            modifier = Modifier.weight(1f)
                        )
                        AppFilterChip(
                            label = stringResource(R.string.alarm_edit_numpad_entry),
                            selected = useTimeNumpad,
                            onClick = {
                                if (!useTimeNumpad && timeNumpadDigits.isEmpty()) {
                                    timeNumpadDigits = formatAlarmNumpadDigits(
                                        state.hour, state.minute, state.is24HourFormat
                                    )
                                    timeNumpadIsPm = state.hour >= 12
                                }
                                useTimeNumpad = true
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (useTimeNumpad) {
                        AlarmTimeNumpad(
                            digits = timeNumpadDigits,
                            is24Hour = state.is24HourFormat,
                            isPm = timeNumpadIsPm,
                            onPeriodChange = { timeNumpadIsPm = it },
                            onDigit = { digit ->
                                if (timeNumpadDigits.length < 4) {
                                    timeNumpadDigits += digit
                                }
                            },
                            onDelete = { timeNumpadDigits = timeNumpadDigits.dropLast(1) },
                            onClear = { timeNumpadDigits = "" }
                        )
                    } else {
                        TimePicker(
                            state = timePickerState,
                            colors = TimePickerDefaults.colors(
                                clockDialColor = SurfaceCard,
                                selectorColor = MaterialTheme.colorScheme.primary,
                                containerColor = SurfaceMedium,
                                timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                timeSelectorContainerColor = SurfaceCard
                            )
                        )
                    }
                }
            },
            containerColor = SurfaceMedium,
            shape = RoundedCornerShape(12.dp)
        )
    }
}
