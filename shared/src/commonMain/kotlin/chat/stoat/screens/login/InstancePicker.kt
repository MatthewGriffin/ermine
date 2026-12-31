package chat.stoat.screens.login

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import chat.stoat.api.instance.DiscoveryFailure
import chat.stoat.api.instance.DiscoveryResult
import chat.stoat.api.instance.InstanceDiscovery
import chat.stoat.api.instance.InstanceStore
import chat.stoat.api.routes.microservices.geo.queryGeo
import chat.stoat.api.settings.GeoStateProvider
import chat.stoat.core.model.data.ActiveInstance
import chat.stoat.core.model.data.Instance
import chat.stoat.persistence.KVStorage
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.instance_address
import chat.stoat.shared.resources.instance_address_placeholder
import chat.stoat.shared.resources.instance_body
import chat.stoat.shared.resources.instance_change
import chat.stoat.shared.resources.instance_connect
import chat.stoat.shared.resources.instance_error_insecure
import chat.stoat.shared.resources.instance_error_invalid
import chat.stoat.shared.resources.instance_error_not_stoat
import chat.stoat.shared.resources.instance_error_unreachable
import chat.stoat.shared.resources.instance_label
import chat.stoat.shared.resources.instance_official
import chat.stoat.shared.resources.instance_title
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

class InstancePickerViewModel(private val kvStorage: KVStorage) : ViewModel() {
    var instance by mutableStateOf(ActiveInstance.current)
        private set
    var address by mutableStateOf(if (instance.official) "" else instance.displayName)
        private set
    var failure by mutableStateOf<DiscoveryFailure?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun onAddressChange(value: String) {
        address = value
        failure = null
    }

    fun connect(onDone: () -> Unit) = run(onDone) { InstanceDiscovery().discover(address) }

    fun useOfficial(onDone: () -> Unit) = run(onDone) { DiscoveryResult.Found(Instance.Official) }

    private fun run(onDone: () -> Unit, find: suspend () -> DiscoveryResult) {
        if (busy) return
        busy = true
        failure = null
        viewModelScope.launch {
            try {
                when (val result = find()) {
                    is DiscoveryResult.Failed -> failure = result.reason
                    is DiscoveryResult.Found -> {
                        InstanceStore.select(kvStorage, result.instance)
                        instance = result.instance
                        if (instance.official) {
                            // Normally loaded at startup, which was skipped if another server was active.
                            viewModelScope.launch {
                                runCatching { GeoStateProvider.updateGeoState(queryGeo()) }
                            }
                        }
                        address = if (instance.official) "" else instance.displayName
                        onDone()
                    }
                }
            } finally {
                busy = false
            }
        }
    }
}

/** Shows the server the app will sign in to. */
@Composable
fun InstanceCard(instance: Instance, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().testTag("instance_card"),
    ) {
        Row(
            modifier = Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.instance_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = instance.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(Res.string.instance_change),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstanceSheet(viewModel: InstancePickerViewModel, onDismiss: () -> Unit) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.instance_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(Res.string.instance_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = viewModel.address,
                onValueChange = viewModel::onAddressChange,
                label = { Text(stringResource(Res.string.instance_address)) },
                placeholder = { Text(stringResource(Res.string.instance_address_placeholder)) },
                singleLine = true,
                // Disabling it would drop focus, and typing after a failed attempt would go nowhere.
                readOnly = viewModel.busy,
                isError = viewModel.failure != null,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { viewModel.connect(onDismiss) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("instance_address"),
            )
            AnimatedVisibility(viewModel.failure != null) {
                Text(
                    text = viewModel.failure?.let { failureText(it, viewModel.address.trim()) }.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = { viewModel.connect(onDismiss) },
                enabled = !viewModel.busy && viewModel.address.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("instance_connect"),
            ) {
                if (viewModel.busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(Res.string.instance_connect))
                }
            }
            if (!viewModel.instance.official) {
                TextButton(
                    onClick = { viewModel.useOfficial(onDismiss) },
                    enabled = !viewModel.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(Res.string.instance_official)) }
            }
        }
    }
}

@Composable
private fun failureText(failure: DiscoveryFailure, address: String): String = when (failure) {
    DiscoveryFailure.InvalidAddress -> stringResource(Res.string.instance_error_invalid)
    DiscoveryFailure.InsecureAddress -> stringResource(Res.string.instance_error_insecure)
    DiscoveryFailure.Unreachable -> stringResource(Res.string.instance_error_unreachable, address)
    DiscoveryFailure.NotStoat -> stringResource(Res.string.instance_error_not_stoat, address)
}
