package com.calculator.feature.vault

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calculator.R

/**
 * The hidden space: everything that has been moved into the vault, and
 * everything that could be moved next.
 *
 * Reached only from the calculator's PIN gate, never from the tools menu
 * or a launcher shortcut, so there is no second door in.
 *
 * @param onBack Returns to the calculator (and re-locks the gate).
 * @param viewModel Holds the two app lists and every action below.
 */
@Composable
fun VaultScreen(
    onBack: () -> Unit,
    viewModel: VaultViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val message = state.message
    // The text is resolved during composition: lint rejects
    // context.getString inside the effect because LocalContext is not
    // configuration-aware.
    val messageText = message?.let { stringResource(it) }

    SecureWindow()
    RefreshOnResume(viewModel)

    LaunchedEffect(message) {
        if (messageText == null) return@LaunchedEffect
        snackbarHostState.showSnackbar(messageText)
        viewModel.consumeMessage()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .systemBarsPadding()
                    .padding(horizontal = 12.dp),
        ) {
            VaultTopBar(onBack = onBack, onChangePin = viewModel::changePin)
            VaultSearch(query = state.search, onQueryChange = viewModel::onSearch)
            VaultLists(
                state = state,
                onLaunch = viewModel::launch,
                onRestore = viewModel::restore,
                onExport = viewModel::export,
                onAskHide = viewModel::askHide,
                onAskRemove = viewModel::askRemove,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    state.confirm?.let { confirm ->
        ConfirmVaultActionDialog(confirm = confirm, onConfirm = viewModel::confirm, onDismiss = viewModel::dismissConfirm)
    }
    state.changePin?.let { dialog ->
        PinChangeDialog(
            dialog = dialog,
            onSubmit = viewModel::submitPin,
            onDismiss = viewModel::cancelChangePin,
        )
    }
    if (state.needsInstallPermission) {
        InstallPermissionDialog(
            onOpenSettings = viewModel::openInstallPermissionSettings,
            onDismiss = viewModel::dismissInstallPermission,
        )
    }
}

/** Blocks recents-screen screenshots while this composable is in front. */
@Composable
private fun SecureWindow() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Re-reads the lists whenever the user comes back from a system dialog. */
@Composable
private fun RefreshOnResume(viewModel: VaultViewModel) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
            }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun VaultTopBar(
    onBack: () -> Unit,
    onChangePin: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.vault_back),
            )
        }
        Text(
            text = stringResource(R.string.vault_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        IconButton(onClick = onChangePin) {
            Icon(
                imageVector = Icons.Filled.VpnKey,
                contentDescription = stringResource(R.string.vault_change_pin),
            )
        }
    }
}

@Composable
private fun VaultSearch(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        singleLine = true,
        placeholder = { Text(stringResource(R.string.vault_search)) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
    )
}

@Suppress("LongParameterList")
@Composable
private fun VaultLists(
    state: VaultUiState,
    onLaunch: (VaultApp) -> Unit,
    onRestore: (VaultApp) -> Unit,
    onExport: (VaultApp) -> Unit,
    onAskHide: (VaultApp) -> Unit,
    onAskRemove: (VaultApp) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.loading) {
        Column(modifier = modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
        }
        return
    }
    val query = state.search.trim().lowercase()
    val hidden = remember(state.hidden, query) { state.hidden.filter { it.matches(query) } }
    val candidates = remember(state.candidates, query) { state.candidates.filter { it.matches(query) } }

    LazyColumn(modifier = modifier, contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "hidden-header") {
            VaultSectionTitle(stringResource(R.string.vault_section_hidden))
        }
        if (hidden.isEmpty()) {
            item(key = "hidden-empty") {
                VaultEmptyText(stringResource(if (query.isEmpty()) R.string.vault_empty_hidden else R.string.vault_no_match))
            }
        } else {
            items(hidden, key = { "hidden:${it.packageName}" }) { app ->
                HiddenAppRow(
                    app = app,
                    onLaunch = onLaunch,
                    onRestore = onRestore,
                    onExport = onExport,
                    onAskRemove = onAskRemove,
                )
            }
        }
        item(key = "candidates-header") {
            VaultSectionTitle(stringResource(R.string.vault_section_available))
        }
        if (candidates.isEmpty()) {
            item(key = "candidates-empty") {
                VaultEmptyText(stringResource(if (query.isEmpty()) R.string.vault_empty_candidates else R.string.vault_no_match))
            }
        } else {
            items(candidates, key = { "candidate:${it.packageName}" }) { app ->
                CandidateAppRow(app = app, onAskHide = onAskHide)
            }
        }
    }
}

private fun VaultApp.matches(query: String): Boolean =
    query.isEmpty() || label.lowercase().contains(query) || packageName.lowercase().contains(query)

@Composable
private fun VaultSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp, start = 4.dp),
    )
}

@Composable
private fun VaultEmptyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp),
    )
}

@Composable
private fun HiddenAppRow(
    app: VaultApp,
    onLaunch: (VaultApp) -> Unit,
    onRestore: (VaultApp) -> Unit,
    onExport: (VaultApp) -> Unit,
    onAskRemove: (VaultApp) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = !app.installedInSystem) { onLaunch(app) }
                .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppAvatar(app)
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (app.installedInSystem) stringResource(R.string.vault_still_installed) else app.versionName.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = { onExport(app) }) {
            Icon(
                imageVector = Icons.Filled.FileDownload,
                contentDescription = stringResource(R.string.vault_export),
            )
        }
        if (!app.installedInSystem) {
            IconButton(onClick = { onRestore(app) }) {
                Icon(
                    imageVector = Icons.Filled.SettingsBackupRestore,
                    contentDescription = stringResource(R.string.vault_restore),
                )
            }
        }
        IconButton(onClick = { onAskRemove(app) }) {
            Icon(
                imageVector = Icons.Filled.DeleteOutline,
                contentDescription =
                    stringResource(
                        if (app.installedInSystem) R.string.vault_remove_entry else R.string.vault_delete_backup,
                    ),
            )
        }
    }
}

@Composable
private fun CandidateAppRow(
    app: VaultApp,
    onAskHide: (VaultApp) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onAskHide(app) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppAvatar(app)
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = app.versionName.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Filled.OpenInNew,
            contentDescription = stringResource(R.string.vault_hide_action),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AppAvatar(app: VaultApp) {
    val icon = app.icon
    val bitmap =
        remember(icon) {
            icon?.let { runCatching { it.toBitmap().asImageBitmap() }.getOrNull() }
        }
    if (bitmap == null) {
        Spacer(modifier = Modifier.size(40.dp))
    } else {
        Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(40.dp))
    }
}
