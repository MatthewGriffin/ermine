package chat.stoat.internals

actual object Platform {
    actual fun needsShowClipboardNotification(): Boolean = true

    actual fun supportsMathRendering(): Boolean = true

    actual fun usesMouseAndKeyboard(): Boolean = true

    actual fun hidesKeyboardAsDrawerOpens(): Boolean = false
}
