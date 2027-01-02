package chat.stoat

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeoutOrNull
import chat.stoat.api.settings.LoadedSettings
import chat.stoat.platform.PushNotifications
import chat.stoat.platform.PushSubscription
import chat.stoat.core.model.data.ActiveInstance
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import chat.stoat.api.HitRateLimitException
import chat.stoat.api.StoatAPI
import chat.stoat.api.StoatHttp
import chat.stoat.api.api
import chat.stoat.api.routes.microservices.geo.queryGeo
import chat.stoat.api.routes.microservices.health.healthCheck
import chat.stoat.api.routes.onboard.needsOnboarding
import chat.stoat.api.settings.Experiments
import chat.stoat.api.settings.GeoStateProvider
import chat.stoat.core.model.schemas.HealthNotice
import chat.stoat.navigation.Route
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.NetworkStatus
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.rate_limit_toast
import co.touchlab.kermit.Logger
import io.ktor.client.request.get
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

class AppEntrypointViewModel(
    private val kvStorage: KVStorage,
    private val networkStatus: NetworkStatus,
    private val pushNotifications: PushNotifications,
) : ViewModel() {
    val nextDestination = MutableStateFlow<Route?>(null)
    var isConnected = MutableStateFlow(false)
    val isReady = MutableStateFlow(false)
    val couldNotLogIn = MutableStateFlow(false)

    /** One-off messages for the UI to show as toasts. */
    val toasts = MutableSharedFlow<String>(extraBufferCapacity = 1)

    private suspend fun <T> attempt(action: suspend () -> T): Result<T> = try {
        Result.success(action())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun startWithDestination(destination: Route) {
        nextDestination.emit(destination)
        isReady.emit(true)
    }

    private suspend fun startWithoutDestination() {
        isReady.emit(true)
    }

    private fun doPreStartupTasks() {
        Logger.withTag("AppEntrypoint").d("Performing pre-startup tasks")
        viewModelScope.launch {
            Logger.withTag("AppEntrypoint").d("Hydrating Experiments from KV")
            Experiments.hydrateWithKv()
            // These services describe the official deployment and know nothing about other servers.
            if (ActiveInstance.current.official) {
                Logger.withTag("AppEntrypoint").d("Performing health check")
                doHealthCheck()
                Logger.withTag("AppEntrypoint").d("Performing update geo state")
                updateGeoState()
            }
        }
    }

    private suspend fun updateGeoState() {
        try {
            Logger.withTag("AppEntrypoint").d("Querying geo state")
            GeoStateProvider.updateGeoState(queryGeo())
        } catch (e: Exception) {
            Logger.withTag("AppEntrypoint").e("Failed to query geo state", e)
        }
    }

    fun checkLoggedInState() {
        viewModelScope.launch {
            Logger.withTag("AppEntrypoint").d("Checking logged in state")

            isConnected.emit(networkStatus.isOnline())

            Logger.withTag("AppEntrypoint").d("Checking if we can reach Stoat")

            if (!isConnected.value) return@launch startWithoutDestination()

            Logger.withTag("AppEntrypoint").d("We can reach Stoat, checking if we're logged in")

            val token = kvStorage.get("sessionToken")
                ?: return@launch startWithDestination(Route.Login.Greeting)
            val id = kvStorage.get("sessionId") ?: ""

            Logger.withTag("AppEntrypoint").d("We have a session token, checking if it's valid and if we can still reach Stoat")

            // Every request retries for about half a minute, so without a limit an unreachable server
            // would leave people looking at the loading screen for minutes.
            // All at once, as every wait for the server is time in front of the loading screen.
            val answers = withTimeoutOrNull(12.seconds) {
                val onboarding = async { attempt { needsOnboarding(token) } }
                val valid = async { StoatAPI.checkSessionToken(token) }
                // The first chat needs it to tell which of its messages are new. It can do without, and the
                // connection asks again.
                val unreads = async {
                    withTimeoutOrNull(4.seconds) { attempt { StoatAPI.unreads.sync { StoatAPI.sessionToken == token } } }
                }
                val answers = valid.await() to onboarding.await()
                unreads.await()
                answers
            }
            if (answers == null) {
                Logger.withTag("AppEntrypoint").d("Server did not answer")
                couldNotLogIn.emit(true)
                return@launch
            }
            val (valid, onboarding) = answers

            if (!valid && onboarding.getOrNull() != true) {
                Logger.withTag("AppEntrypoint").d("Session token is invalid, could not log in")
                couldNotLogIn.emit(true)
            } else {
                try {
                    Logger.withTag("AppEntrypoint").d("Session token is valid, checking onboarding state")
                    val onboard = onboarding.getOrThrow()
                    if (onboard) {
                        Logger.withTag("AppEntrypoint").d("Onboarding state is incomplete, starting onboarding")
                        startWithDestination(Route.Register.Onboarding)
                        return@launch
                    }
                } catch (e: HitRateLimitException) {
                    Logger.withTag("AppEntrypoint").e("Rate limited while checking onboarding state", e)
                    toasts.tryEmit(getString(Res.string.rate_limit_toast))
                    return@launch startWithoutDestination()
                } catch (e: Exception) {
                    Logger.withTag("AppEntrypoint").e("Failed to check onboarding state, could not log in", e)
                    couldNotLogIn.emit(true)
                    return@launch
                }

                try {
                    Logger.withTag("AppEntrypoint").d("Onboarding state is complete, logging in")
                    StoatAPI.resumeSession()
                    StoatAPI.setSessionId(id)
                    if (Experiments.usePolar.isEnabled) {
                        startWithDestination(Route.Main.Home)
                    } else {
                        startWithDestination(Route.Chat)
                    }
                } catch (e: Exception) {
                    Logger.withTag("AppEntrypoint").e("Failed to login, could not log in", e)
                    couldNotLogIn.emit(true)
                }
            }
        }
    }

    fun logOut() {
        viewModelScope.launch {
            pushNotifications.unregister()
            kvStorage.remove("sessionToken")
            kvStorage.remove(PushSubscription.KV_KEY)
            kvStorage.remove("sessionId")
            kvStorage.remove("selfId")
            kvStorage.remove("selfName")
            kvStorage.remove("selfAvatarUrl")
            LoadedSettings.reset()
            startWithDestination(Route.Login.Greeting)
        }
    }

    fun finishOnboarding() {
        nextDestination.value = null
        checkLoggedInState()
    }

    val activeAlert = MutableStateFlow<HealthNotice?>(null)
    val isAlertActive = MutableStateFlow(false)

    private fun doHealthCheck() {
        viewModelScope.launch {
            try {
                val health = healthCheck()
                if (health.alert != null) {
                    activeAlert.emit(health)
                    isAlertActive.emit(true)
                }
            } catch (e: Exception) {
                Logger.withTag("AppEntrypoint").e("Failed to perform health check", e)
            }
        }
    }

    fun onDismissHealthAlert() {
        viewModelScope.launch {
            activeAlert.emit(null)
            isAlertActive.emit(false)
        }
    }

    fun onDismissLoginError() {
        viewModelScope.launch {
            couldNotLogIn.emit(false)
        }
    }

    init {
        Logger.withTag("AppEntrypoint").d("Starting up")
        doPreStartupTasks()
        checkLoggedInState()
    }
}
