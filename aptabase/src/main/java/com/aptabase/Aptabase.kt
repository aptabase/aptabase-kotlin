package com.aptabase

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask

data class InitOptions(
    val host: String? = null,
    val trackingMode: TrackingMode = TrackingMode.readFromEnvironment,
    val appVersion: String? = null
)

class Aptabase private constructor() {
  private val SDK_VERSION = "aptabase-kotlin@0.2.0"
  private val SESSION_TIMEOUT: Long = TimeUnit.HOURS.toMillis(1)
  private val ERROR_REQUEST_TIMEOUT = TimeUnit.SECONDS.toMillis(10).toInt()
  private var appKey: String? = null
  private var sessionId = UUID.randomUUID()
  private var env: EnvironmentInfo? = null
  private var lastTouched = Date()
  private var apiURL: String? = null
  private val errorDispatcher = ErrorDispatcher<Map<String, Any>> { sendError(it) }
  private val threadPool = Executors.newFixedThreadPool(5)

  init {
    Runtime.getRuntime().addShutdownHook(Thread {
      threadPool.shutdown()
    })
  }

  private val hosts =
    mapOf(
      "US" to "https://us.aptabase.com",
      "EU" to "https://eu.aptabase.com",
      "DEV" to "http://localhost:3000",
      "SH" to ""
    )

  fun initialize(context: Context, appKey: String, opts: InitOptions? = null) {
    val parts = appKey.split("-")
    if (parts.size != 3 || !hosts.containsKey(parts[1])) {
      println("The Aptabase App Key $appKey is invalid. Tracking will be disabled.")
      return
    }

    apiURL = getApiUrl(parts[1], opts)
    this.appKey = appKey
    env = EnvironmentInfo.get(context)

    if (opts?.trackingMode != null && opts.trackingMode != TrackingMode.readFromEnvironment) {
      env?.isDebug = opts.trackingMode == TrackingMode.asDebug
    }

    opts?.appVersion?.let { env?.appVersion = it }
  }

  fun trackEvent(eventName: String, props: Map<String, Any> = emptyMap<String, Any>()) {
    appKey?.let { appKey ->
      env?.let { env ->
        apiURL?.let { apiURL ->
          val sessionId = evalSessionId()
          val body = JSONObject(
            mapOf(
              "timestamp" to dateFormatter.format(Date()),
              "sessionId" to sessionId,
              "eventName" to eventName,
              "systemProps" to mapOf(
                "isDebug" to env.isDebug,
                "osName" to "Android",
                "osVersion" to Build.VERSION.RELEASE,
                "locale" to env.locale,
                "appVersion" to env.appVersion,
                "appBuildNumber" to env.appBuildNumber,
                "sdkVersion" to SDK_VERSION,
                "deviceModel" to env.deviceModel
              ),
              "props" to props
            )
          )

          threadPool.execute {
            try {
              val url = URL(apiURL)
              (url.openConnection() as? HttpURLConnection)?.apply {
                requestMethod = "POST"
                setRequestProperty("App-Key", appKey)
                setRequestProperty("Content-Type", "application/json")

                doOutput = true
                BufferedWriter(OutputStreamWriter(outputStream)).use { writer ->
                  writer.write(body.toString())
                }

                val responseCode = responseCode
                if (responseCode >= 300) {
                  println(
                    "trackEvent failed with status code $responseCode: ${
                      inputStream.bufferedReader().use { it.readText() }
                    }"
                  )
                }

                disconnect()
              }
            } catch (e: MalformedURLException) {
              println("Malformed URL: ${e.message}")
            } catch (e: IOException) {
              println("Connection Error: ${e.message}")
            } catch (e: Exception) {
              println("Unexpected exception: ${e.message}")
            }
          }
        }
      }
    }
  }

  /**
   * Reports an error to the Errors page of the dashboard.
   *
   * It never throws and doesn't block. The returned future completes once delivery was attempted,
   * so you only need it to wait for the report when the app is about to be terminated.
   *
   * @param fatal marks the error as one the app can't recover from.
   */
  @JvmOverloads
  fun trackError(throwable: Throwable, fatal: Boolean = false): Future<*> {
    val env = env
    if (appKey == null || env == null || apiURL == null) {
      return FutureTask({}, null).apply { run() }
    }

    return errorDispatcher.add(
      buildErrorReport(
        throwable = throwable,
        fatal = fatal,
        timestamp = dateFormatter.format(Date()),
        sessionId = evalSessionId(),
        env = env,
        sdkVersion = SDK_VERSION
      )
    )
  }

  // Returns the status code, or null when there's no response
  private fun sendError(report: Map<String, Any>): Int? {
    try {
      val url = URL(apiURL?.replace(Regex("/event$"), "/error"))
      val connection = url.openConnection() as HttpURLConnection
      try {
        connection.requestMethod = "POST"
        connection.connectTimeout = ERROR_REQUEST_TIMEOUT
        connection.readTimeout = ERROR_REQUEST_TIMEOUT
        connection.setRequestProperty("App-Key", appKey)
        connection.setRequestProperty("Content-Type", "application/json")
        connection.doOutput = true
        connection.outputStream.use { it.write(JSONObject(report).toString().toByteArray()) }
        return connection.responseCode
      } finally {
        connection.disconnect()
      }
    } catch (e: Exception) {
      println("Connection Error: ${e.message}")
      return null
    }
  }

  @Synchronized
  private fun evalSessionId(): String {
    val now = Date()
    if (now.time - lastTouched.time > SESSION_TIMEOUT) {
      sessionId = UUID.randomUUID()
    }

    lastTouched = now
    return sessionId.toString().lowercase()
  }

  private fun getApiUrl(region: String, opts: InitOptions?): String? {
    var baseURL = hosts[region] ?: error("Region not found")
    if (region == "SH") {
      val host = opts?.host ?: run {
        println("Host parameter must be defined when using Self-Hosted App Key. Tracking will be disabled.")
        return null
      }
      baseURL = host
    }

    return "$baseURL/api/v0/event"
  }

  private val dateFormatter: SimpleDateFormat
    get() {
      val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
      formatter.timeZone = TimeZone.getTimeZone("UTC")
      return formatter
    }

  companion object {
    @JvmStatic
    val instance = Aptabase()
  }
}
