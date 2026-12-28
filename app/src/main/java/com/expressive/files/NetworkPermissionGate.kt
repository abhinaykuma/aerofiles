package com.expressive.files

/** Holds only one user action while Android displays its permission dialog. */
internal class NetworkPermissionGate {
    private var pending: (() -> Unit)? = null

    fun request(sdk: Int, targetSdk: Int, granted: Boolean, action: () -> Unit): Boolean {
        if (pending != null) return false
        if (sdk < 37 || targetSdk < 37 || granted) {
            action()
            return false
        }
        pending = action
        return true
    }

    fun finish(granted: Boolean) {
        val action = pending
        pending = null
        if (granted) action?.invoke()
    }
}
