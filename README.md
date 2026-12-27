![Aptabase](https://aptabase.com/og.png)

# Kotlin SDK for Aptabase

Instrument your apps with Aptabase, an Open Source, Privacy-First and, Simple Analytics for Mobile, Desktop and, Web Apps.

## Setup

Add the JitPack repository in `settings.gradle.kts` file:

```kotlin
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://www.jitpack.io") } // JitPack repository
    }
}
```

Add the dependency to your module-level `build.gradle.kts` file:

```kotlin
    implementation("com.github.aptabase:aptabase-kotlin:0.2.0")
```

> [!NOTE]
> Starting with `0.1.0` the library is compiled against API level 37 (Android 17) and depends on Kotlin stdlib 2.2.
> Your app still only needs `minSdk` 16 or higher, and Kotlin 1.9 or newer; it does not need to raise its own `compileSdk`.

If you don't already have an `Application` class, create one. Then, initialize the Aptabase object inside your application class:

```kotlin
private const val APTABASE_KEY = "YOUR_APP_KEY"
// Put the app key provided by Aptabase as the value of APTABASE_KEY
// It is a unique identifier for you application

class MyApplication : Application() {

   override fun onCreate() {
      super.onCreate()
      // Initialize Aptabase object
      Aptabase.instance.initialize(applicationContext, APTABASE_KEY)
      // OPTIONAL: Track app launch on startup
      Aptabase.instance.trackEvent("app_started")
   }

}
```

You can also pass options to customize behavior:

```kotlin
Aptabase.instance.initialize(applicationContext, APTABASE_KEY, InitOptions(
    host = "https://your-self-hosted-instance.com",  // For self-hosted Aptabase
    trackingMode = TrackingMode.asRelease,            // Force release mode
    appVersion = "2.0.0"                              // Override the app version
))
```

- `host` — Custom server URL for self-hosted Aptabase instances (required for `A-SH-*` app keys)
- `trackingMode` — `TrackingMode.readFromEnvironment` (default), `TrackingMode.asDebug`, or `TrackingMode.asRelease`
- `appVersion` — Override the app version reported with events (default: read from the app package info)

To get your `App Key`, you can find it inside `Instructions` tab from the left side menu of the Aptabase website.

## Usage

You are in charge of what information is sent! Therefore, no events are tracked automatically and you must register trackers manually. To do so, simply use the `trackEvent` function provided by the `Aptabase` object:

```kotlin
// Event with no properties
Aptabase.instance.trackEvent("event_name")
// Event with a custom property
Aptabase.instance.trackEvent("screen_view",
   mapOf<String, Any>(
      "name" to "Settings" // Only <String> and <Int> values are allowed for custom properties
   )
)
```

## Error Reporting

> Error reporting is in beta. Reports appear on the `Errors` page of your Aptabase dashboard.

Use `trackError` to report errors you've caught and handled:

```kotlin
try {
    doSomething()
} catch (e: Exception) {
    Aptabase.instance.trackError(e) // severity: error
}
```

For errors your app can't recover from, mark the report as fatal:

```kotlin
Aptabase.instance.trackError(e, fatal = true) // severity: fatal
```

To also report uncaught exceptions, call it from your own handler, after initializing Aptabase:

```kotlin
val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
    // The app is terminated right after this, so give the report some time to be sent
    val report = Aptabase.instance.trackError(throwable, fatal = true)
    runCatching { report.get(3, TimeUnit.SECONDS) }
    defaultHandler?.uncaughtException(thread, throwable)
}
```

A few important notes about error reporting:

1. Each report includes the error type, message, stack trace, severity (`error` or `fatal`), OS and app version.
2. Reports are sent right away in the background. If the network or the server is unavailable, up to 25 are kept in memory and retried every 30 seconds; they're lost if the app is closed.
3. Errors are only reported when you call `trackError`; uncaught exceptions, native crashes and ANRs are not captured automatically.
4. Error types and stack traces are not readable in apps obfuscated with R8.
5. Errors count against a separate monthly error quota. When the quota is exhausted, the server rejects new reports until it resets.

For AI/LLM integration instructions, see [llms.txt](./llms.txt)