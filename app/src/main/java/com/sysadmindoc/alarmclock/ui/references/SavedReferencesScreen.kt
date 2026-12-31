package com.sysadmindoc.alarmclock.ui.references

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sysadmindoc.alarmclock.R
import com.sysadmindoc.alarmclock.data.references.SavedReference
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.domain.NfcTagIds
import com.sysadmindoc.alarmclock.ui.alarmedit.BarcodeRegisterButton
import com.sysadmindoc.alarmclock.ui.components.AlarmClockHeroHeader
import com.sysadmindoc.alarmclock.ui.components.AppButtonShape
import com.sysadmindoc.alarmclock.ui.components.AppChipShape
import com.sysadmindoc.alarmclock.ui.components.AppInputShape
import com.sysadmindoc.alarmclock.ui.components.AppSectionTitle
import com.sysadmindoc.alarmclock.ui.components.AppSurfaceCard
import com.sysadmindoc.alarmclock.ui.components.AppTextButton
import com.sysadmindoc.alarmclock.ui.components.NfcTagScanButton
import com.sysadmindoc.alarmclock.ui.components.appOutlinedTextFieldColors
import com.sysadmindoc.alarmclock.ui.permissions.PermissionRequestButton
import com.sysadmindoc.alarmclock.ui.theme.SurfaceDark
import com.sysadmindoc.alarmclock.ui.theme.TextMuted
import com.sysadmindoc.alarmclock.ui.theme.TextPrimary
import com.sysadmindoc.alarmclock.util.CurrentWifi
import com.sysadmindoc.alarmclock.util.PhotoMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings page for the tags, codes, networks and photos saved for any alarm.
 * Each is added by scanning or typing, renamed in place, and deleted at once
 * with Undo.
 */
@Composable
fun SavedReferencesScreen(
    onNavigateBack: () -> Unit = {},
    viewModel: SavedReferencesViewModel = hiltViewModel()
) {
    val references by viewModel.references.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.common_undo)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceDark)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 40.dp)
        ) {
            item(key = "saved-references-header") {
                AlarmClockHeroHeader(
                    title = stringResource(R.string.saved_references_title),
                    subtitle = stringResource(R.string.saved_references_subtitle),
                    onBack = onNavigateBack,
                    backContentDescription = stringResource(R.string.settings_back_to_settings)
                )
            }
            SavedReferenceType.entries.forEach { type ->
                item(key = "saved-references-${type.name.lowercase()}") {
                    SavedReferenceTypeCard(
                        type = type,
                        entries = SavedReferences.ofType(references, type),
                        viewModel = viewModel,
                        onDeleted = { removal, title ->
                            scope.launch {
                                val result = snackbarHostState.showSnackbar(
                                    message = resources.getString(R.string.saved_references_deleted, title),
                                    actionLabel = undoLabel,
                                    duration = SnackbarDuration.Short
                                )
                                if (result == SnackbarResult.ActionPerformed) viewModel.restore(removal)
                            }
                        }
                    )
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }
}

private fun SavedReferenceType.titleRes(): Int = when (this) {
    SavedReferenceType.NFC -> R.string.alarm_edit_nfc_tags
    SavedReferenceType.BARCODE -> R.string.saved_references_type_barcode
    SavedReferenceType.WIFI -> R.string.saved_references_type_wifi
    SavedReferenceType.PHOTO -> R.string.saved_references_type_photo
}

@Composable
private fun SavedReferenceTypeCard(
    type: SavedReferenceType,
    entries: List<SavedReference>,
    viewModel: SavedReferencesViewModel,
    onDeleted: (SavedReferences.Removal, String) -> Unit
) {
    AppSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        AppSectionTitle(title = stringResource(type.titleRes()))
        if (entries.isEmpty()) {
            Text(
                stringResource(R.string.saved_references_none),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall
            )
        }
        entries.forEachIndexed { index, entry ->
            SavedReferenceRow(entry = entry, index = index, viewModel = viewModel, onDeleted = onDeleted)
        }
        HorizontalDivider(color = TextMuted.copy(alpha = 0.16f))
        SavedReferenceAddForm(type = type, viewModel = viewModel)
    }
}

@Composable
private fun SavedReferenceRow(
    entry: SavedReference,
    index: Int,
    viewModel: SavedReferencesViewModel,
    onDeleted: (SavedReferences.Removal, String) -> Unit
) {
    var renaming by rememberSaveable(entry.id) { mutableStateOf(false) }
    var newName by rememberSaveable(entry.id) { mutableStateOf(entry.name) }
    val title = savedReferenceTitle(entry, index)
    val valueLabel = savedReferenceValueLabel(entry)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (entry.type == SavedReferenceType.PHOTO.name) {
            SavedPhotoThumbnail(entry.value)
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (entry.name.isNotBlank() && valueLabel.isNotBlank()) {
                Text(
                    valueLabel,
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = {
            newName = entry.name
            renaming = !renaming
        }) {
            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.saved_references_rename))
        }
        IconButton(onClick = {
            viewModel.remove(entry.id) { removal -> onDeleted(removal, title) }
        }) {
            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.saved_references_delete))
        }
    }
    if (renaming) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it.take(SavedReferences.MAX_NAME_CHARS) },
                label = { Text(stringResource(R.string.saved_references_name), color = TextMuted) },
                colors = appOutlinedTextFieldColors(),
                shape = AppInputShape,
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            Spacer(Modifier.width(8.dp))
            AppTextButton(onClick = {
                viewModel.rename(entry.id, newName)
                renaming = false
            }) {
                Text(stringResource(R.string.saved_references_done))
            }
        }
    }
}

/** A small preview, decoded off the main thread at thumbnail size. */
@Composable
internal fun SavedPhotoThumbnail(path: String) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            val uri = if (path.startsWith("/")) Uri.fromFile(File(path)) else Uri.parse(path)
            PhotoMatcher.decodePicked(context, uri, targetSide = THUMBNAIL_SIDE)?.asImageBitmap()
        }
    }
    val modifier = Modifier
        .size(48.dp)
        .clip(AppChipShape)
    image?.let {
        Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } ?: Box(modifier.background(TextMuted.copy(alpha = 0.16f)))
}

private const val THUMBNAIL_SIDE = 96

/** Name first, then the value by scanning or typing (or by camera, gallery or the current network). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedReferenceAddForm(type: SavedReferenceType, viewModel: SavedReferencesViewModel) {
    val context = LocalContext.current
    var name by rememberSaveable(type) { mutableStateOf("") }
    var typed by rememberSaveable(type) { mutableStateOf("") }
    val addedMessage = stringResource(R.string.saved_references_added)
    val duplicateMessage = stringResource(R.string.saved_references_already_saved)
    val photoFailedMessage = stringResource(R.string.saved_references_photo_failed)
    val wifiUnreadableMessage = stringResource(R.string.saved_references_wifi_unreadable)
    fun report(added: Boolean, failure: String = duplicateMessage) {
        Toast.makeText(context, if (added) addedMessage else failure, Toast.LENGTH_SHORT).show()
    }
    fun addValue(value: String) {
        viewModel.add(type, name, value) { added ->
            report(added)
            if (added) {
                name = ""
                typed = ""
            }
        }
    }
    fun photoDone(added: Boolean) {
        report(added, failure = photoFailedMessage)
        if (added) name = ""
    }

    OutlinedTextField(
        value = name,
        onValueChange = { name = it.take(SavedReferences.MAX_NAME_CHARS) },
        label = { Text(stringResource(R.string.saved_references_name), color = TextMuted) },
        colors = appOutlinedTextFieldColors(),
        shape = AppInputShape,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )
    when (type) {
        SavedReferenceType.NFC -> {
            NfcTagScanButton(onTagRead = ::addValue)
            TypedValueRow(
                value = typed,
                onValueChange = { typed = it.take(NfcTagIds.MAX_ID_CHARS * 2) },
                label = stringResource(R.string.alarm_edit_nfc_id),
                canAdd = NfcTagIds.looksLikeTagId(typed),
                onAdd = { addValue(typed) }
            )
            if (typed.isNotBlank() && !NfcTagIds.looksLikeTagId(typed)) {
                Text(
                    stringResource(R.string.alarm_edit_nfc_id_format_hint),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        SavedReferenceType.BARCODE -> {
            BarcodeRegisterButton(onCodeRead = ::addValue)
            TypedValueRow(
                value = typed,
                onValueChange = { typed = it },
                label = stringResource(R.string.alarm_edit_barcode_value),
                canAdd = typed.isNotBlank(),
                onAdd = { addValue(typed) }
            )
        }
        SavedReferenceType.WIFI -> {
            var canReadWifi by remember { mutableStateOf(CurrentWifi.hasPermission(context)) }
            if (canReadWifi) {
                OutlinedButton(
                    onClick = {
                        val ssid = CurrentWifi.ssid(context)
                        if (ssid.isEmpty()) {
                            Toast.makeText(context, wifiUnreadableMessage, Toast.LENGTH_LONG).show()
                        } else {
                            addValue(ssid)
                        }
                    },
                    shape = AppButtonShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Wifi, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.saved_references_use_current_wifi))
                }
            } else {
                PermissionRequestButton(
                    permission = CurrentWifi.requiredPermission,
                    label = stringResource(R.string.saved_references_wifi_permission),
                    onResult = { canReadWifi = CurrentWifi.hasPermission(context) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            TypedValueRow(
                value = typed,
                onValueChange = { typed = it },
                label = stringResource(R.string.alarm_edit_wifi_name),
                canAdd = typed.isNotBlank(),
                onAdd = { addValue(typed) }
            )
        }
        SavedReferenceType.PHOTO -> {
            fun cameraAllowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            var canUseCamera by remember { mutableStateOf(cameraAllowed()) }
            val captureLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.TakePicturePreview()
            ) { bitmap ->
                if (bitmap != null) viewModel.addPhoto(bitmap, name, ::photoDone)
            }
            val pickLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.PickVisualMedia()
            ) { uri ->
                if (uri != null) viewModel.addPickedPhoto(uri, name, ::photoDone)
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (canUseCamera) {
                    OutlinedButton(
                        onClick = { captureLauncher.launch(null) },
                        shape = AppButtonShape,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.alarm_edit_capture))
                    }
                } else {
                    PermissionRequestButton(
                        permission = Manifest.permission.CAMERA,
                        label = stringResource(R.string.saved_references_camera_permission),
                        onResult = { canUseCamera = cameraAllowed() }
                    )
                }
                OutlinedButton(
                    onClick = {
                        pickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    shape = AppButtonShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.alarm_edit_photo_from_gallery))
                }
            }
        }
    }
}

@Composable
private fun TypedValueRow(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    canAdd: Boolean,
    onAdd: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label, color = TextMuted) },
            colors = appOutlinedTextFieldColors(),
            shape = AppInputShape,
            modifier = Modifier.weight(1f),
            singleLine = true
        )
        Spacer(Modifier.width(8.dp))
        AppTextButton(onClick = onAdd, enabled = canAdd) {
            Text(stringResource(R.string.alarm_edit_add))
        }
    }
}
