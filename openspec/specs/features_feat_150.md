# Living Specification: FEAT-150
# Delta Specification: MonitorKit 1.5.0 — Live Spans, Causal Ordering & RFC-3986 Sanitization
**Domain**: `FEAT-150` (`es.joshluq.monitorkit`)

## Added Requirements

### REQ-FEAT-150-001: Per-Provider Live Span Routing (`AC-01`, `BR-01`)
`MonitorProvider` SHALL expose `val supportsLiveSpans: Boolean` defaulting to `false`, allowing real-time span providers and post-hoc metric providers to coexist simultaneously in the same `MonitorKitManager` instance.
- **Given** a `MonitorKitManager` configured with both a live provider (`supportsLiveSpans = true`) and a post-hoc provider (`supportsLiveSpans = false`)
- **When** `startTrace` and `stopTrace` are invoked across a monotonic elapsed interval
- **Then** the live provider receives `startTrace` and `stopTrace` with merged properties and does NOT receive `trackMetric(PerformanceMetric.Trace)`, while the post-hoc provider receives `trackMetric(PerformanceMetric.Trace)` with the exact monotonic duration and does NOT receive `startTrace` or `stopTrace`.

### REQ-FEAT-150-002: Correlated Network Request Lifecycle (`AC-02`, `AC-03`, `BR-03`, `BR-04`)
`MonitorKitManager` SHALL expose `startNetworkRequest`, `stopNetworkRequest`, and `cancelNetworkRequest` returning a collision-free `requestId` and supporting nullable HTTP status codes for transport-level failures.
- **Given** concurrent HTTP calls to the same URL monitored via `startNetworkRequest`
- **When** one call completes with `statusCode = 200` and another fails with `statusCode = null` and `errorType = "IOException"`
- **Then** live providers receive `NetworkTraceStart` (with pre-sanitized RFC-3986 `url` and `routePattern`) and `NetworkTraceStop` correlated by unique `requestId` (preserving `statusCode = null` on transport failure), and post-hoc providers receive `PerformanceMetric.Network` with `statusCode = 200` and `statusCode = 0` respectively.

### REQ-FEAT-150-003: ScreenLoad Start/Stop/Cancel Lifecycle (`AC-03`, `AC-04`, `BR-03`)
`MonitorKitManager` SHALL expose `startScreenLoad`, `stopScreenLoad`, and `cancelScreenLoad` to measure screen load intervals monotonically across both provider types.
- **Given** registered live and post-hoc providers
- **When** `startScreenLoad("Dashboard")` and `stopScreenLoad("Dashboard")` are invoked (or `cancelScreenLoad("Dashboard")` aborts navigation)
- **Then** on completion, live providers receive `startTrace("screen_load_Dashboard")` and `stopTrace("screen_load_Dashboard")` while post-hoc providers receive `PerformanceMetric.ScreenLoad("Dashboard", loadTimeMs)`; on cancellation, live providers receive `cancelTrace("screen_load_Dashboard")` and no `ScreenLoad` metric is emitted.

### REQ-FEAT-150-004: Strict FIFO Execution & Synchronous Builder Registration (`AC-05`, `BR-02`)
`MonitorKitManager` SHALL execute provider operations on a single-lane FIFO coroutine dispatcher (`Dispatchers.IO.limitedParallelism(1)`) and register initial `Builder` providers synchronously during `build()`.
- **Given** initial providers supplied via `MonitorKitManager.Builder().addProvider(...)`
- **When** `build()` returns and the caller immediately invokes `setAttribute` followed by sub-millisecond `startTrace` / `stopTrace` pairs
- **Then** every initial provider receives `setAttribute` without race loss and receives every `start*` invocation strictly before its corresponding `stop*` or `cancel*`.

## Modified Requirements

### REQ-FEAT-150-005: RFC-3986 Compliant URL Sanitization & Query/Fragment Purging (`AC-06`, `BR-05`)
`UrlSanitizer` SHALL preserve `scheme://authority`, strip all `?query` parameters and `#fragment` identifiers, replace UUIDs with `_uuid_`, numeric path segments with `_id_`, and single-segment pattern wildcards (`*`) with `_param_`, while exposing any matched configured pattern separately as `matchedPattern`.
- **Given** a full URL containing `https://host:port`, dynamic path IDs/UUIDs, configured wildcard patterns (`*` / `**`), and sensitive query strings (`?token=...&email=...#frag`)
- **When** sanitized via `UrlSanitizer.sanitizeDetailed` or `UrlSanitizer.sanitize`
- **Then** `sanitizedUrl` retains `https://host:port`, strips `?query` and `#fragment`, replaces dynamic segments with RFC-3986 unreserved tokens (`_id_`, `_uuid_`, `_param_`), and returns the configured pattern in `matchedPattern`.

### REQ-FEAT-150-006: Monotonic Clock Duration Calculation & Legacy Native Flag Deprecation (`AC-07`, `AC-08`, `BR-06`)
`MonitorKitManager` SHALL measure internal durations via an injectable `kotlin.time.TimeSource` (defaulting to `TimeSource.Monotonic`) and deprecate `setUseNativeTracing(Boolean)` while preserving legacy delegation when explicitly enabled.
- **Given** wall-clock shifts or deterministic `TestTimeSource` advances, or legacy callers invoking `setUseNativeTracing(true)`
- **When** traces, network requests, or screen loads are measured
- **Then** durations reflect exclusively monotonic elapsed time (`>= 0L`), and legacy `setUseNativeTracing(true)` callers continue delegating trace lifecycle signals to providers without regression.
