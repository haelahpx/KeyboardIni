package com.keyboardini.app.input

enum class TransportMode {
    NONE,
    BLUETOOTH
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

data class ConnectionStatus(
    val mode: TransportMode = TransportMode.NONE,
    val state: ConnectionState = ConnectionState.DISCONNECTED,
    val deviceName: String = "",
    val detail: String = ""
)

object MouseButton {
    const val LEFT = 1
    const val RIGHT = 2
    const val MIDDLE = 4
}

object KeyMod {
    const val NONE = 0x00
    const val CTRL = 0x01
    const val SHIFT = 0x02
    const val ALT = 0x04
    const val META = 0x08
}

interface InputTransport {
    fun sendMouseMove(dx: Int, dy: Int)
    fun sendMouseButton(buttonMask: Int, pressed: Boolean)
    fun sendMouseClick(buttonMask: Int)
    fun sendScroll(dy: Int, dx: Int = 0)
    fun sendZoom(delta: Int)
    fun sendMedia(action: String)
    fun sendGamepadButton(button: String, pressed: Boolean)
    fun sendGamepadStick(stick: String, x: Int, y: Int)
    fun sendText(text: String)
    fun sendSpecialKey(keyName: String, hidUsage: Int, modifiers: Int = KeyMod.NONE)
    fun disconnect()
}
