package chat.stoat.core.model.data

// These follow the selected instance, so read them at the point of use and do not cache them.
val STOAT_BASE: String get() = ActiveInstance.current.api
val STOAT_FILES: String get() = ActiveInstance.current.files
val STOAT_PROXY: String get() = ActiveInstance.current.proxy
val STOAT_WEB_APP: String get() = ActiveInstance.current.webApp
val STOAT_INVITES: String get() = ActiveInstance.current.invites
val STOAT_WEBSOCKET: String get() = ActiveInstance.current.websocket

// Services that only exist for the official deployment.
const val STOAT_SUPPORT = "https://support.stoat.chat"
const val STOAT_MARKETING = "https://stoat.chat"
const val STOAT_BETA_WEB_APP = "https://beta.stoat.chat"
const val STOAT_CHANGELOG = "https://changelog.stoat.chat"
const val GIFBOX_RPC = "https://rpc.gifbox.me"
const val GIFBOX_SITE = "https://gifbox.me"
const val GIFBOX_ADMIN = "https://admin.gifbox.me"
