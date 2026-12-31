package chat.stoat.screens.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import chat.stoat.api.StoatAPIHost
import chat.stoat.composables.generic.AnyLink
import chat.stoat.composables.generic.Weblink
import chat.stoat.navigation.Navigator
import chat.stoat.navigation.Route
import chat.stoat.platform.DebugTools
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.community_guidelines
import chat.stoat.shared.resources.login
import chat.stoat.shared.resources.login_onboarding_body
import chat.stoat.shared.resources.login_onboarding_heading
import chat.stoat.shared.resources.privacy_policy
import chat.stoat.shared.resources.signup
import chat.stoat.shared.resources.terms_of_service
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun LoginGreetingScreen(
    navigator: Navigator,
    instancePicker: InstancePickerViewModel = koinViewModel(),
) {
    val openNetworkInspector = koinInject<DebugTools>().rememberNetworkInspectorOpener()
    val instance = instancePicker.instance
    var showInstanceSheet by rememberSaveable { mutableStateOf(false) }

    if (showInstanceSheet) {
        InstanceSheet(instancePicker, onDismiss = { showInstanceSheet = false })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.weight(1f).widthIn(max = 480.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(Res.string.login_onboarding_heading),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(Res.string.login_onboarding_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InstanceCard(instance, onClick = { showInstanceSheet = true })
            Button(
                onClick = { navigator.navigate(Route.Login.Credentials) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("view_login_page_button"),
            ) { Text(stringResource(Res.string.login)) }
            FilledTonalButton(
                onClick = { navigator.navigate(Route.Register.Greeting) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("view_signup_page_button"),
            ) { Text(stringResource(Res.string.signup)) }

            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            ) {
                instance.terms?.let { Weblink(stringResource(Res.string.terms_of_service), it) }
                instance.privacy?.let { Weblink(stringResource(Res.string.privacy_policy), it) }
                instance.guidelines?.let { Weblink(stringResource(Res.string.community_guidelines), it) }
                if (StoatAPIHost.config.isDebug) AnyLink("Network log", openNetworkInspector)
            }
        }
    }
}
