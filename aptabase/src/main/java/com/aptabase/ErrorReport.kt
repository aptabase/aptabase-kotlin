package com.aptabase

import java.io.PrintWriter
import java.io.StringWriter

// The server rejects reports with fields longer than these
private const val MAX_ERROR_MESSAGE = 5000
private const val MAX_ERROR_TYPE = 100
private const val MAX_STACK_TRACE = 10000
private const val MAX_OS_VERSION = 100
private const val MAX_APP_VERSION = 50

internal fun buildErrorReport(
    throwable: Throwable,
    fatal: Boolean,
    timestamp: String,
    sessionId: String,
    env: EnvironmentInfo,
    sdkVersion: String
): Map<String, Any> {
    val type = typeName(throwable)
    val message = describe { throwable.localizedMessage }
    val prefix = if (fatal) "Fatal " else ""

    return mapOf(
        "errorType" to type.truncate(MAX_ERROR_TYPE),
        "errorMessage" to
            (prefix + if (message.isNullOrEmpty()) type else "$type: $message").truncate(MAX_ERROR_MESSAGE),
        "stackTrace" to stackTrace(throwable).truncate(MAX_STACK_TRACE),
        "timestamp" to timestamp,
        "sessionId" to sessionId,
        "platform" to "Android",
        "osName" to env.osName,
        "osVersion" to env.osVersion.truncate(MAX_OS_VERSION),
        "appVersion" to env.appVersion.truncate(MAX_APP_VERSION),
        "sdkVersion" to sdkVersion,
        "severity" to if (fatal) "fatal" else "error",
        "kind" to if (fatal) "crash" else "handled",
        "isDebug" to env.isDebug
    )
}

private fun typeName(throwable: Throwable): String {
    // Anonymous classes don't have a name, so use the one they extend
    var type: Class<*>? = throwable.javaClass
    while (type != null && type.simpleName.isEmpty()) type = type.superclass
    return type?.simpleName ?: "Error"
}

// Not Log.getStackTraceString, which returns nothing for UnknownHostException
private fun stackTrace(throwable: Throwable): String = describe {
    StringWriter().also { throwable.printStackTrace(PrintWriter(it, true)) }.toString()
} ?: ""

// Exceptions can override these methods, and reporting one must not throw another
private fun describe(read: () -> String?): String? = try {
    read()
} catch (_: Exception) {
    "[unserializable error]"
}

private fun String.truncate(maxLength: Int): String {
    if (length <= maxLength) return this

    // Don't cut a surrogate pair in half, the server can't parse unpaired ones
    return substring(0, if (this[maxLength - 1].isHighSurrogate()) maxLength - 1 else maxLength)
}
