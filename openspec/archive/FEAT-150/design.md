# Architecture & Technical Design: MonitorKit 1.5.0
**Change ID**: `FEAT-150`
**Target Module**: `:library` (`es.joshluq.monitorkit`)
**Architectural Standards**: Clean Architecture (Domain / Data / SDK), Manual DI via `Builder`, Strict `internal` Encapsulation, Zero External Dependencies, KDocs 100%.

---

## 1. Architectural Decisions (ADR-FEAT-150)

### 1.1 Per-Provider Live Span Capability (`supportsLiveSpans`)
En lugar de un flag global excluyente en `MonitorKitManager`, cada implementación de `MonitorProvider` declara su naturaleza:
- `supportsLiveSpans == true`: Recibe eventos de inicio, fin y cancelación en tiempo real (`startTrace`/`stopTrace`/`cancelTrace`, `startNetworkTrace`/`stopNetworkTrace`/`cancelNetworkTrace`).
- `supportsLiveSpans == false` (valor por defecto): No requiere gestionar mapas concurrentes de spans; `MonitorKitManager` mide la duración con `TimeSource.Monotonic` y le entrega la métrica consolidada en `trackMetric(PerformanceMetric)`.
- **Compatibilidad legacy (`@Deprecated setUseNativeTracing`)**: Si el consumidor invoca explícitamente `setUseNativeTracing(true)`, `MonitorKitManager` trata a todos los providers como *live* para operaciones `startTrace`/`stopTrace`/`cancelTrace`, preservando el comportamiento exacto de `1.4.0`.

### 1.2 Causal Ordering (FIFO) & Synchronous Bootstrap
1. **FIFO Dispatcher**: `MonitorKitManager` recibe en su constructor interno `dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)` y construye `override val scope = CoroutineScope(SupervisorJob() + dispatcher)`. Esto mantiene toda la E/S fuera del Main Thread garantizando ejecución estrictamente secuencial (FIFO) sin carreras entre `start*` y `stop*` ni entre `addProvider` dinámico y `setAttribute`.
2. **Synchronous Initial Providers**: En `Builder.build()`, los providers registrados durante la construcción se insertan directamente en `MonitorDataSourceImpl` (`providers.forEach(dataSource::addProvider)`) **antes** de devolver la instancia de `MonitorKitManager`.
3. **Captura síncrona del instante de inicio/fin**: `timeSource.markNow()` y `mark.elapsedNow()` se evalúan síncronamente en el hilo llamador en el instante exacto de `start*` y `stop*`, evitando que cualquier latencia de planificación de corrutinas distorsione la duración medida.

### 1.3 Monotonic Time Measurement (`kotlin.time.TimeSource`)
`MonitorKitManager` inyecta `private val timeSource: TimeSource = TimeSource.Monotonic` en su constructor `internal`. Los contextos internos (`TraceContext`, `NetworkRequestContext`, `ScreenLoadContext`) almacenan un `TimeMark`, calculando `mark.elapsedNow().inWholeMilliseconds.coerceAtLeast(0L)`.

---

## 2. Public & Internal Contracts by Layer

### 2.1 Domain Layer (`es.joshluq.monitorkit.domain`)

#### Public Models: `domain/model/NetworkTraceModels.kt`
```kotlin
package es.joshluq.monitorkit.domain.model

/**
 * Payload emitted when a live network request trace starts.
 *
 * @property requestId Unique correlation identifier for this in-flight HTTP request.
 * @property url RFC-3986 compliant sanitized URL with query and fragment stripped.
 * @property routePattern Matched configured URL pattern if any, useful for grouping or custom attributes.
 * @property method HTTP method (e.g., "GET", "POST").
 * @property requestPayloadBytes Optional request body size in bytes.
 */
data class NetworkTraceStart(
    val requestId: String,
    val url: String,
    val routePattern: String? = null,
    val method: String,
    val requestPayloadBytes: Long? = null,
)

/**
 * Payload emitted when a live network request trace completes or fails.
 *
 * @property requestId Unique correlation identifier returned when the request started.
 * @property statusCode HTTP response status code, or null if the call failed before receiving an HTTP response.
 * @property responsePayloadBytes Optional response body size in bytes.
 * @property responseContentType Optional MIME content type of the response.
 * @property errorType Optional error classification when the request fails (e.g., "IOException", "SocketTimeoutException").
 */
data class NetworkTraceStop(
    val requestId: String,
    val statusCode: Int?,
    val responsePayloadBytes: Long? = null,
    val responseContentType: String? = null,
    val errorType: String? = null,
)
```

#### Internal Routing Mode: `domain/model/ProviderDispatchMode.kt`
```kotlin
package es.joshluq.monitorkit.domain.model

/**
 * Internal routing selector to target all providers, only live-span providers,
 * or only post-hoc metric providers without event duplication.
 */
internal enum class ProviderDispatchMode {
    ALL,
    LIVE_SPANS_ONLY,
    POST_HOC_ONLY,
}
```

#### Internal Repository & UseCases (`internal`)
- `MonitorRepository`:
  - `trackMetric(metric: PerformanceMetric, providerKey: String? = null, dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL)`
  - `startTrace(traceKey: String, properties: Map<String, Any>? = null, providerKey: String? = null, dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL)`
  - `stopTrace(traceKey: String, properties: Map<String, Any>? = null, providerKey: String? = null, dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL)`
  - `cancelTrace(traceKey: String, providerKey: String? = null, dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL)`
  - `startNetworkTrace(trace: NetworkTraceStart, providerKey: String? = null)` (enrutado a `LIVE_SPANS_ONLY`)
  - `stopNetworkTrace(trace: NetworkTraceStop, providerKey: String? = null)` (enrutado a `LIVE_SPANS_ONLY`)
  - `cancelNetworkTrace(requestId: String, providerKey: String? = null)` (enrutado a `LIVE_SPANS_ONLY`)
- Nuevos UseCases `internal` (siguiendo `UseCase<Input, NoneOutput>` de `FoundationKit`):
  - `StartNetworkTraceUseCase` (`StartNetworkTraceInput(trace: NetworkTraceStart, providerKey: String? = null)`)
  - `StopNetworkTraceUseCase` (`StopNetworkTraceInput(trace: NetworkTraceStop, providerKey: String? = null)`)
  - `CancelNetworkTraceUseCase` (`CancelNetworkTraceInput(requestId: String, providerKey: String? = null)`)
- Extensión retrocompatible de inputs `internal` existentes con default `dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL` en `TrackMetricInput`, `StartTraceInput`, `StopTraceInput`, `CancelTraceInput`.

---

### 2.2 Data Layer (`es.joshluq.monitorkit.data`)

#### Public Interface: `data/provider/MonitorProvider.kt`
```kotlin
interface MonitorProvider {
    val key: String

    /**
     * Indicates whether this provider consumes real-time span lifecycle callbacks
     * ([startTrace]/[stopTrace], [startNetworkTrace]/[stopNetworkTrace]) instead of
     * pre-calculated post-hoc duration metrics in [trackMetric].
     *
     * Defaults to `false` for backward compatibility.
     */
    val supportsLiveSpans: Boolean
        get() = false

    // ... existing methods unchanged ...

    suspend fun startNetworkTrace(trace: NetworkTraceStart) {}

    suspend fun stopNetworkTrace(trace: NetworkTraceStop) {}

    suspend fun cancelNetworkTrace(requestId: String) {}
}
```

#### Internal DataSource: `data/datasource/MonitorDataSource.kt` & `MonitorDataSourceImpl.kt`
`MonitorDataSourceImpl` extiende su helper `inline` de iteración sobre `CopyOnWriteArrayList<MonitorProvider>` para filtrar simultáneamente por `providerKey` opcional y `ProviderDispatchMode`:
- `ALL`: todos los providers (o el que coincida con `providerKey`).
- `LIVE_SPANS_ONLY`: solo providers con `provider.supportsLiveSpans == true` (respetando `providerKey` si se indica).
- `POST_HOC_ONLY`: solo providers con `provider.supportsLiveSpans == false` (respetando `providerKey` si se indica).

---

### 2.3 SDK Layer (`es.joshluq.monitorkit.sdk`)

#### `sdk/sanitizer/UrlSanitizer.kt` (`internal`)
```kotlin
internal data class SanitizedUrlResult(
    val sanitizedUrl: String,
    val matchedPattern: String? = null,
)
```
Algoritmo de `sanitizeDetailed(rawUrl: String): SanitizedUrlResult`:
1. **Purga de Query y Fragment**: Recorta todo a partir del primer `?` o `#` (`cleanUrl`).
2. **Separación de `origin` y `path`**:
   - Si `cleanUrl` comienza con esquema y autoridad (`^[a-zA-Z][a-zA-Z0-9+.-]*://[^/]+`), separa `origin` (ej. `"https://xyz.supabase.co:8443"`) y `path` (ej. `"/functions/v1/api/stations/42"`).
   - Si es ruta relativa (ej. `"api/users/12345/profile"`), `origin = ""` y `path = cleanUrl`.
3. **Detección de `matchedPattern`**:
   - Evalúa `compiledPatterns` frente a `cleanUrl` (y frente a `path.trimStart('/')` si el patrón configurado es relativo y la URL es absoluta con `scheme://host`).
   - Si coincide, registra `matchedPattern = entry.originalPattern`.
   - Si el patrón coincidente usa comodines de segmento simple `*` (ej. `**/users/*/profile` o `api/users/*/profile`), identifica los segmentos dinámicos capturados por `*`.
4. **Redacción RFC-3986 de segmentos del `path`**:
   - Segmento UUID -> `_uuid_` (también reemplaza UUIDs embebidos en un segmento).
   - Segmento numérico puro (`\d+`) -> `_id_`.
   - Segmento capturado explícitamente por un wildcard `*` de un patrón coincidente (cuando no era numérico ni UUID, ej. un UID alfanumérico o slug sensible) -> `_param_`.
5. **Reconstrucción**: Devuelve `SanitizedUrlResult(sanitizedUrl = origin + sanitizedPath, matchedPattern = matchedPattern)`.
6. `sanitize(url: String): String = sanitizeDetailed(url).sanitizedUrl`.

#### `sdk/MonitorKitManager.kt` (Public Facade)
Nuevos métodos públicos documentados con KDocs:
- `startNetworkRequest(url: String, method: String, requestPayloadBytes: Long? = null, providerKey: String? = null): String`
- `stopNetworkRequest(requestId: String, statusCode: Int?, responsePayloadBytes: Long? = null, responseContentType: String? = null, errorType: String? = null)`
- `cancelNetworkRequest(requestId: String)`
- `startScreenLoad(screenName: String, providerKey: String? = null)`
- `stopScreenLoad(screenName: String)`
- `cancelScreenLoad(screenName: String)`

Flujo de datos resumido:
```mermaid
sequenceDiagram
    participant Caller as Consumer / Interceptor
    participant MK as MonitorKitManager (FIFO Scope)
    participant San as UrlSanitizer
    participant DS as MonitorDataSourceImpl
    participant Live as Live Provider (supportsLiveSpans=true)
    participant Post as Post-Hoc Provider (supportsLiveSpans=false)

    Caller->>MK: startNetworkRequest(rawUrl, "GET", 0L)
    MK->>San: sanitizeDetailed(rawUrl)
    San-->>MK: SanitizedUrlResult(sanitizedUrl, matchedPattern)
    Note over MK: reqId = "net_1", mark = timeSource.markNow()
    MK-->>Caller: returns "net_1" synchronously
    MK->>DS: startNetworkTrace(NetworkTraceStart("net_1", sanitizedUrl, matchedPattern, "GET", 0L))
    DS->>Live: startNetworkTrace(...)

    Caller->>MK: stopNetworkRequest("net_1", statusCode = 200, responsePayloadBytes = 512L)
    Note over MK: durationMs = mark.elapsedNow().inWholeMilliseconds
    MK->>DS: stopNetworkTrace(NetworkTraceStop("net_1", 200, 512L, ...))
    DS->>Live: stopNetworkTrace(...)
    MK->>DS: trackMetric(Network(sanitizedUrl, "GET", 200, durationMs), POST_HOC_ONLY)
    DS->>Post: trackMetric(Network(...))
```

---

## 3. File Manifest Plan (`:library`)

| Target File | Action | Purpose |
|---|---|---|
| `library/src/main/java/es/joshluq/monitorkit/domain/model/NetworkTraceModels.kt` | `CREATE` | Modelos públicos `NetworkTraceStart` y `NetworkTraceStop` con KDocs. |
| `library/src/main/java/es/joshluq/monitorkit/domain/model/ProviderDispatchMode.kt` | `CREATE` | Selector `internal` (`ALL`, `LIVE_SPANS_ONLY`, `POST_HOC_ONLY`). |
| `library/src/main/java/es/joshluq/monitorkit/data/provider/MonitorProvider.kt` | `MODIFY` | Añadir `supportsLiveSpans: Boolean = false` y callbacks default de `NetworkTrace`. |
| `library/src/main/java/es/joshluq/monitorkit/data/datasource/MonitorDataSource.kt` | `MODIFY` | Añadir soporte `ProviderDispatchMode` y métodos `start/stop/cancelNetworkTrace`. |
| `library/src/main/java/es/joshluq/monitorkit/data/datasource/MonitorDataSourceImpl.kt` | `MODIFY` | Filtrar providers por `supportsLiveSpans` y despachar trazas de red. |
| `library/src/main/java/es/joshluq/monitorkit/domain/repository/MonitorRepository.kt` | `MODIFY` | Exponer `ProviderDispatchMode` y operaciones de `NetworkTrace`. |
| `library/src/main/java/es/joshluq/monitorkit/data/repository/MonitorRepositoryImpl.kt` | `MODIFY` | Delegar operaciones híbridas y de red en `MonitorDataSource`. |
| `library/src/main/java/es/joshluq/monitorkit/domain/usecase/StartNetworkTraceUseCase.kt` | `CREATE` | Caso de uso `internal` para inicio de span de red. |
| `library/src/main/java/es/joshluq/monitorkit/domain/usecase/StopNetworkTraceUseCase.kt` | `CREATE` | Caso de uso `internal` para cierre de span de red. |
| `library/src/main/java/es/joshluq/monitorkit/domain/usecase/CancelNetworkTraceUseCase.kt` | `CREATE` | Caso de uso `internal` para cancelación de span de red. |
| `library/src/main/java/es/joshluq/monitorkit/domain/usecase/TrackMetricUseCase.kt` | `MODIFY` | Soportar `dispatchMode` opcional (`ALL` por defecto). |
| `library/src/main/java/es/joshluq/monitorkit/domain/usecase/StartTraceUseCase.kt` | `MODIFY` | Soportar `dispatchMode` opcional (`ALL` por defecto). |
| `library/src/main/java/es/joshluq/monitorkit/domain/usecase/StopTraceUseCase.kt` | `MODIFY` | Soportar `dispatchMode` opcional (`ALL` por defecto). |
| `library/src/main/java/es/joshluq/monitorkit/domain/usecase/CancelTraceUseCase.kt` | `MODIFY` | Soportar `dispatchMode` opcional (`ALL` por defecto). |
| `library/src/main/java/es/joshluq/monitorkit/sdk/sanitizer/UrlSanitizer.kt` | `MODIFY` | Sanitización RFC-3986 preservando `scheme://host`, purgando `?query`/`#fragment` y exponiendo `SanitizedUrlResult`. |
| `library/src/main/java/es/joshluq/monitorkit/sdk/MonitorKitManager.kt` | `MODIFY` | Cola FIFO `limitedParallelism(1)`, registro síncrono en `Builder.build()`, `TimeSource.Monotonic`, enrutamiento dual y APIs `Network`/`ScreenLoad`. |
| `gradle.properties` | `MODIFY` | Actualizar `libraryVersion=1.5.0`. |
