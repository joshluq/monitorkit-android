# Monitorkit

**"Data-driven decisions, not assumptions."**

Monitorkit is a lightweight, zero-dependency Android library for real-time performance monitoring and system health tracking. It provides precise metrics on resource consumption, network performance, screen responsiveness, custom process durations, UI jank, ANRs, and app start latency, and routes them to any number of pluggable providers (Firebase, Sentry, Datadog, logcat, custom REST...).

> **Current version: `1.5.0`** — see [What's new in 1.5.0](#-whats-new-in-150) and the [migration notes](#-migrating-from-14x).

---

## 🚀 Key Features

- **Zero Third-Party Dependencies in Core**: The `:monitorkit` library is fully agnostic of analytics or DI frameworks.
- **Hybrid Live Spans & Post-Hoc Metrics**: Each provider declares `supportsLiveSpans`. Real-time span SDKs (Firebase Performance, Sentry, OpenTelemetry) and post-hoc loggers coexist in the same manager without duplicated telemetry.
- **Correlated Network Lifecycle**: `startNetworkRequest` / `stopNetworkRequest` / `cancelNetworkRequest` with a unique `requestId` and a nullable `statusCode` for transport failures.
- **Screen Load Lifecycle**: `startScreenLoad` / `stopScreenLoad` / `cancelScreenLoad`.
- **RFC-3986 Safe URL Sanitization**: Keeps `scheme://host[:port]`, strips `userinfo@`, `?query` and `#fragment`, and redacts dynamic path segments (`_id_`, `_uuid_`, `_param_`).
- **Monotonic Timing**: Durations are measured with `kotlin.time.TimeSource.Monotonic`, immune to NTP / timezone changes.
- **Causal Ordering**: Operations run off the main thread in strict FIFO order, so a `stop*` can never overtake its `start*`.
- **ANR Watchdog**: Background daemon that detects main-thread freezes and captures stack traces.
- **Jank & App Start**: Record slow/frozen frames and cold/warm/hot startup durations.
- **Custom Events & Global Attributes**: Enrich telemetry with contextual metadata.
- **Targeted Monitoring & Dynamic Providers**: Route any operation to one provider via `providerKey`; add/remove providers at runtime.

---

## 🆕 What's new in 1.5.0

| Area | Change |
|---|---|
| `MonitorProvider` | New `val supportsLiveSpans: Boolean` (default `false`) and default no-op `startNetworkTrace` / `stopNetworkTrace` / `cancelNetworkTrace`. |
| `MonitorKitManager` | New `startNetworkRequest`, `stopNetworkRequest`, `cancelNetworkRequest`, `startScreenLoad`, `stopScreenLoad`, `cancelScreenLoad`. |
| Routing | Live providers get start/stop/cancel callbacks; post-hoc providers get the computed `PerformanceMetric` in `trackMetric`. Never both. |
| Models | New public `NetworkTraceStart` and `NetworkTraceStop`. |
| `UrlSanitizer` | Produces valid URLs (no more raw `*`/pattern output), never leaks query, fragment or credentials. |
| Concurrency | FIFO serialized dispatch; `Builder.build()` registers initial providers synchronously. |
| Deprecation | `setUseNativeTracing(Boolean)` is `@Deprecated` (still works). |

---

## 🏗 Architecture

Monitorkit follows **Clean Architecture**.

```mermaid
graph TD
    subgraph "Presentation Layer (SDK)"
        M[MonitorKitManager]
        S[UrlSanitizer]
        W[AnrWatchdog]
    end

    subgraph "Domain Layer"
        UC[UseCases]
        R[Repository Interface]
        MOD[PerformanceMetric / MonitorEvent / NetworkTraceStart / NetworkTraceStop]
    end

    subgraph "Data Layer"
        RepoImpl[Repository Implementation]
        DS[MonitorDataSource]
        P[MonitorProvider Interface]
    end

    subgraph "Consumer Application"
        ImplP[Custom Provider Implementation]
        ExtLib[Third-party SDKs: Firebase, Sentry, Datadog]
    end

    M --> S
    M --> W
    M --> UC
    UC --> R
    RepoImpl -- implements --> R
    RepoImpl --> DS
    DS --> P
    ImplP -- implements --> P
    ImplP --> ExtLib
```

### Live vs post-hoc routing

```mermaid
sequenceDiagram
    participant App as App / Interceptor
    participant MK as MonitorKitManager
    participant Live as Live provider (supportsLiveSpans = true)
    participant Post as Post-hoc provider (supportsLiveSpans = false)

    App->>MK: startNetworkRequest(url, "GET")
    MK-->>App: requestId
    MK->>Live: startNetworkTrace(NetworkTraceStart)
    App->>MK: stopNetworkRequest(requestId, 200)
    MK->>Live: stopNetworkTrace(NetworkTraceStop)
    MK->>Post: trackMetric(PerformanceMetric.Network)
```

---

## 📦 Implementation Guide for Consumer Apps

### 1. Implement a `MonitorProvider`

Only `key`, `trackEvent` and `trackMetric` are mandatory; everything else has a default no-op.

**Post-hoc provider** (logger, REST backend). It receives computed durations in `trackMetric`:

```kotlin
class LoggerMonitorProvider : MonitorProvider {
    override val key = "logger"
    // supportsLiveSpans defaults to false

    override suspend fun trackEvent(event: MonitorEvent) {
        Log.d("Monitor", "Event ${event.name}: ${event.properties}")
    }

    override suspend fun trackMetric(metric: PerformanceMetric) {
        when (metric) {
            is PerformanceMetric.Network ->
                Log.i("Monitor", "${metric.method} ${metric.url} -> ${metric.statusCode} in ${metric.responseTime}ms")
            is PerformanceMetric.ScreenLoad ->
                Log.i("Monitor", "Screen ${metric.screenName} loaded in ${metric.loadTime}ms")
            is PerformanceMetric.Trace ->
                Log.i("Monitor", "Trace ${metric.name}: ${metric.durationMs}ms ${metric.properties}")
            is PerformanceMetric.Jank ->
                Log.w("Monitor", "Jank on ${metric.screenName}: ${metric.durationMs}ms (frozen=${metric.isFrozen})")
            is PerformanceMetric.Anr ->
                Log.e("Monitor", "ANR ~${metric.durationMs}ms\n${metric.stackTrace}")
            is PerformanceMetric.AppStart ->
                Log.i("Monitor", "App start ${metric.processType}: ${metric.durationMs}ms")
            is PerformanceMetric.Resource ->
                Log.i("Monitor", "${metric.type}: ${metric.value}${metric.unit}")
        }
    }
}
```

**Live-span provider** (Firebase Performance, Sentry...). It receives real start/stop callbacks and **does not** receive `Trace`, `Network` or `ScreenLoad` in `trackMetric`:

```kotlin
class FirebaseMonitorProvider : MonitorProvider {
    override val key = "firebase"
    override val supportsLiveSpans = true

    private val traces = ConcurrentHashMap<String, Trace>()
    private val httpMetrics = ConcurrentHashMap<String, HttpMetric>()

    override suspend fun startTrace(traceKey: String, properties: Map<String, Any>?) {
        traces[traceKey] = FirebasePerformance.getInstance().newTrace(traceKey).apply { start() }
    }

    override suspend fun stopTrace(traceKey: String, properties: Map<String, Any>?) {
        traces.remove(traceKey)?.stop()
    }

    override suspend fun cancelTrace(traceKey: String) {
        traces.remove(traceKey) // Firebase has no cancel; drop the reference
    }

    override suspend fun startNetworkTrace(trace: NetworkTraceStart) {
        // trace.url is a valid RFC-3986 URL, safe for newHttpMetric
        httpMetrics[trace.requestId] =
            FirebasePerformance.getInstance().newHttpMetric(trace.url, trace.method).apply { start() }
    }

    override suspend fun stopNetworkTrace(trace: NetworkTraceStop) {
        httpMetrics.remove(trace.requestId)?.apply {
            trace.statusCode?.let(::setHttpResponseCode) // null = transport failure
            trace.errorType?.let { putAttribute("network_error", it) }
            stop()
        }
    }

    override suspend fun cancelNetworkTrace(requestId: String) {
        httpMetrics.remove(requestId)
    }

    override suspend fun trackEvent(event: MonitorEvent) { /* Analytics */ }

    override suspend fun trackMetric(metric: PerformanceMetric) {
        // Only Anr, Jank, Resource, AppStart arrive here for live providers
    }

    override fun setAttribute(key: String, value: String) {
        FirebaseCrashlytics.getInstance().setCustomKey(key, value)
    }
}
```

---

### 2. Initialize `MonitorKitManager`

```kotlin
class MyApplication : Application() {
    companion object {
        lateinit var monitorkit: MonitorKitManager
            private set
    }

    override fun onCreate() {
        super.onCreate()

        monitorkit = MonitorKitManager.Builder()
            // Providers are registered synchronously inside build()
            .addProvider(FirebaseMonitorProvider())
            .addProvider(LoggerMonitorProvider())
            // Allowlist patterns (* = one segment, ** = any prefix/suffix)
            .configureUrlPatterns(listOf(
                "**/api/v1/users/*/profile",
                "**/api/v1/orders/**"
            ))
            // Enable ANR Watchdog (default threshold 5000ms)
            .enableAnrWatchdog(timeoutMs = 5000L)
            .build()

        // Safe to call right away: initial providers are already registered
        monitorkit.setAttribute("environment", "production")
        monitorkit.setAttribute("app_version", BuildConfig.VERSION_NAME)
    }
}
```

---

### 3. ANR (Application Not Responding) Watchdog

When enabled, `AnrWatchdog` runs as a low-overhead background daemon thread. If the main thread does not respond within `timeoutMs`, it captures the main-thread stack trace and dispatches a `PerformanceMetric.Anr(durationMs, stackTrace)`.

```kotlin
monitorkit.stopAnrWatchdog()
```

---

### 4. Tracking Jank and Slow Frames

```kotlin
monitorkit.trackJank(screenName = "FeedScreen", durationMs = 32L, isFrozen = false)
monitorkit.trackJank(screenName = "CheckoutScreen", durationMs = 780L) // isFrozen defaults to >= 700ms
```

---

### 5. App Startup Measurement

```kotlin
monitorkit.trackAppStart(processType = "COLD", durationMs = coldStartDuration)
monitorkit.trackAppStart(processType = "WARM", durationMs = warmStartDuration)
```

---

### 6. Network Telemetry & URL Sanitization

Wrap the real HTTP call (e.g. in an OkHttp interceptor). `startNetworkRequest` returns a unique `requestId`, so concurrent calls to the same endpoint never collide.

```kotlin
val requestId = monitorkit.startNetworkRequest(
    url = "https://api.example.com/v1/users/98765/details?token=secret123",
    method = "GET",
)
try {
    val response = chain.proceed(request)
    monitorkit.stopNetworkRequest(
        requestId = requestId,
        statusCode = response.code,
        responsePayloadBytes = response.body?.contentLength(),
        responseContentType = response.header("Content-Type"),
    )
    return response
} catch (e: IOException) {
    // statusCode = null: no HTTP response was received
    monitorkit.stopNetworkRequest(requestId, statusCode = null, errorType = e::class.simpleName)
    throw e
}
// If the call is aborted and should not be reported: monitorkit.cancelNetworkRequest(requestId)
```

Sanitization rules (applied once, at `startNetworkRequest`):

| Input | Output |
|---|---|
| `https://api.example.com/v1/users/98765/details?token=secret123#x` | `https://api.example.com/v1/users/_id_/details` |
| `https://user:pw@api.example.com:8443/files/123e4567-e89b-12d3-a456-426614174000` | `https://api.example.com:8443/files/_uuid_` |
| `https://api.example.com/users/uid_abc/profile` with pattern `**/users/*/profile` | `https://api.example.com/users/_param_/profile` (`routePattern = "**/users/*/profile"`) |

What providers receive:
- **Live providers**: `NetworkTraceStart` (sanitized `url`, `routePattern`, `method`, payload size) and `NetworkTraceStop` (nullable `statusCode`, `errorType`...).
- **Post-hoc providers**: `PerformanceMetric.Network` with `responseTime` (ms); `statusCode = 0` when there was no HTTP response.

You can still report an already-measured request with `monitorkit.trackMetric(PerformanceMetric.Network(...))`; its URL is sanitized too and it goes to all providers.

---

### 7. Custom Traces (Process Durations)

```kotlin
monitorkit.startTrace("checkout_flow", mapOf("cart_items" to 3))
// ... business operations ...
monitorkit.stopTrace("checkout_flow", mapOf("payment_method" to "credit_card"))

// Abort without reporting:
monitorkit.cancelTrace("checkout_flow")
```

- Live providers receive `startTrace` / `stopTrace` (stop carries the merged properties).
- Post-hoc providers receive `PerformanceMetric.Trace(name, durationMs, properties)`.
- Calling `stopTrace` / `stopNetworkRequest` / `stopScreenLoad` twice, or after a cancel, is a safe no-op.

---

### 8. Screen Load & System Resources

```kotlin
monitorkit.startScreenLoad("ProductDetail")
// ... screen becomes interactive ...
monitorkit.stopScreenLoad("ProductDetail")   // or cancelScreenLoad("ProductDetail")
```

Live providers receive the trace `screen_load_ProductDetail`; post-hoc providers receive `PerformanceMetric.ScreenLoad("ProductDetail", loadTime)`.

```kotlin
monitorkit.trackMetric(PerformanceMetric.Resource(ResourceType.CPU, value = 14.5, unit = "%"))
monitorkit.trackMetric(PerformanceMetric.Resource(ResourceType.MEMORY, value = 50.0, unit = "MB"))
```

---

### 9. Targeted Monitoring & Dynamic Providers

```kotlin
monitorkit.trackEvent(
    name = "internal_debug_event",
    properties = mapOf("details" to "verbose"),
    providerKey = "logger",
)

monitorkit.addProvider(CustomAnalyticsProvider())
monitorkit.removeProvider("custom_analytics_provider")
```

---

## 🔄 Migrating from 1.4.x

Fully source-compatible: existing providers compile unchanged.

- **`setUseNativeTracing(true/false)`** is deprecated. Instead, override `supportsLiveSpans = true` in the providers that need real start/stop callbacks. If you still call `setUseNativeTracing(true)`, traces are delegated to *all* providers exactly as in 1.4.x.
- **Providers that relied on native tracing** (Firebase Performance, Sentry): set `supportsLiveSpans = true` and implement `startTrace`/`stopTrace` (and the new `startNetworkTrace`/`stopNetworkTrace`). They stop receiving `Trace`/`Network`/`ScreenLoad` in `trackMetric`.
- **Logger/REST providers**: no change. They keep receiving every duration via `trackMetric`.
- **Sanitized URLs changed format**: `*` is now `_id_` / `_uuid_` / `_param_`; query strings and fragments are always removed; a matched allowlist pattern is no longer returned as the URL but exposed as `NetworkTraceStart.routePattern`. Update any dashboards or filters that grouped by the old `*` form.
- **Prefer** `startNetworkRequest`/`stopNetworkRequest` and `startScreenLoad`/`stopScreenLoad` over `trackMetric(Network/ScreenLoad)` so live providers get accurate real-time durations.

---

## 🧪 Integration with FoundationKit

Monitorkit builds on **FoundationKit 2.1.0** (`foundationkit-core`). For tests use `MainDispatcherRule` from `es.joshluq.kit:foundationkit-testing`:

```kotlin
@OptIn(ExperimentalCoroutinesApi::class)
class MyTelemetryTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun testTelemetryFlow() = runTest {
        // Clean coroutine execution with a test dispatcher
    }
}
```

---

## 📂 Project Structure

- `:monitorkit` (`library/`): the core library module.
  - `sdk`: public API (`MonitorKitManager`), ANR Watchdog, URL Sanitizer.
  - `domain`: UseCases, Repository interfaces, models (`PerformanceMetric`, `MonitorEvent`, `NetworkTraceStart`, `NetworkTraceStop`).
  - `data`: thread-safe `MonitorDataSource`, repository implementation, `MonitorProvider` contract.
- `:showcase`: reference app with dynamic provider switching, ANR generation, jank simulation and a live metric console.

---

## 🗺️ Roadmap

1. **OkHttp / Ktor Automatic Interceptor (`:monitorkit-okhttp`)** built on `startNetworkRequest` / `stopNetworkRequest`.
2. **Offline Buffering & Dispatching** with a persistent ring buffer.
3. **Session Management & Breadcrumbs** attached to ANRs and errors.

---

## 🛡️ Quality & Testing Standards

- **KDocs**: documentation on all public APIs.
- **Unit Testing**: JUnit 4, MockK and Coroutines Test (63 tests, ~95% line coverage).
- **Formatting**: Spotless / ktlint (`./gradlew spotlessCheck`).
- **Static analysis**: Detekt (`./gradlew :monitorkit:detekt`, requires JDK 21+ toolchain in CI).
- **Thread Safety**: `CopyOnWriteArrayList`, `ConcurrentHashMap` and a serialized FIFO dispatch queue.

---

*Data-driven decisions, not assumptions.*
