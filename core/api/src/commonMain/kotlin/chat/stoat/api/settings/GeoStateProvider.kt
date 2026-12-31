package chat.stoat.api.settings

import chat.stoat.core.model.data.ActiveInstance
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chat.stoat.api.routes.microservices.geo.GeoResponse

object GeoStateProvider {
    private var officialGeoState by mutableStateOf<GeoResponse?>(null)

    /** The official deployment's rules for this location. They do not apply to other servers. */
    val geoState: GeoResponse?
        get() = officialGeoState.takeIf { ActiveInstance.current.official }

    fun updateGeoState(newGeoState: GeoResponse?) {
        checkNotNull(newGeoState) { "You shall not unset this value" }
        check(if (geoState?.isAgeRestrictedGeo == true) newGeoState.isAgeRestrictedGeo else true) { "You shall not apply a laxer value" }

        officialGeoState = newGeoState
    }
}