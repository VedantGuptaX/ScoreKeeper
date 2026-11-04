package com.dev.scorekeeper.ui.common

/** Turns network / server exceptions into text a referee or viewer can act on. */
fun friendlyError(e: Throwable, fallback: String = "Something went wrong. Please try again."): String {
    val m = (e.message ?: "") + " " + (e.cause?.message ?: "")
    return when {
        m.contains("Unable to resolve host", true) || m.contains("No address associated", true) ||
            m.contains("failed to connect", true) || m.contains("timeout", true) || m.contains("timed out", true) ||
            m.contains("Network is unreachable", true) || m.contains("HTTP request to", true) && m.contains("failed", true) ->
            "No internet connection. Check your Wi-Fi or mobile data and try again."
        else -> e.message?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: fallback
    }
}
