# Change Proposal: MonitorKit 1.5.0 — Live Spans, FIFO Ordering, Monotonic Clock & RFC-3986 URL Sanitizer
**Change ID**: `FEAT-150`
**Target Version**: `1.4.0` → `1.5.0`
**Status**: Approved
**Created At**: 2027-01-01 22:10:00

## 1. Intent & Business Value
En la integración de `MonitorKit 1.4.0` con consumidores de producción (`KmSafe`), las métricas de duración enviadas a SDKs basados en *spans* en tiempo real (como **Firebase Performance**, Sentry u OpenTelemetry) registran duraciones sub-milisegundo o caen en bloques `catch` de emergencia, mientras que la coexistencia con providers *post-hoc* (`LoggerMonitorProvider`, backends REST propios) resulta mutuamente excluyente.

Esta evolución a **`MonitorKit 1.5.0`** resuelve las **5 causas raíz** detectadas en la auditoría técnica manteniendo **100% de retrocompatibilidad** de firmas con `MonitorProvider` y `PerformanceMetric`:
1. **Capacidad declarativa por provider (`MonitorProvider.supportsLiveSpans`)**: Permite que providers *live-span* y *post-hoc* coexistan simultáneamente sin el bloqueo global de `useNativeTracing`.
2. **Ciclo de vida tipado *Start / Stop / Cancel* para `Network` y `ScreenLoad`**: Introduce `NetworkTraceStart`, `NetworkTraceStop` con correlación única `requestId` y `statusCode: Int?` (soportando fallos de red sin HTTP response), además de `startScreenLoad` / `stopScreenLoad` / `cancelScreenLoad`.
3. **Orden causal FIFO estricto y registro inicial síncrono**: Elimina condiciones de carrera entre `addProvider` / `setAttribute` y entre `start*` / `stop*` mediante `Dispatchers.IO.limitedParallelism(1)` y registro directo en `Builder.build()`.
4. **`UrlSanitizer` compatible con RFC-3986 y prevención de fuga de PII**: Conserva `scheme://authority`, elimina siempre `?query` y `#fragment`, redacta segmentos dinámicos con tokens RFC-3986 seguros (`_uuid_`, `_id_`, `_param_`) y expone `matchedPattern`.
5. **Reloj monotónico (`kotlin.time.TimeSource`)**: Sustituye `System.currentTimeMillis()` en el cálculo de duraciones para inmunizar las mediciones frente a ajustes NTP/zona horaria y habilitar tests deterministas con `TestTimeSource`.

## 2. Scope of Changes
- **Target Modules**: `:library` (`es.joshluq.monitorkit`) y versión en `gradle.properties` (`1.5.0`).
- **Out of Scope**: Modificaciones en repositorios consumidores externos (`KmSafe`), adición de dependencias de terceros en `:library` (se mantiene **cero dependencias de terceros**, usando exclusivamente `kotlin-stdlib`, `kotlinx-coroutines` vía `foundationkit-core`).
- **Key Capabilities**:
  - `MonitorProvider.supportsLiveSpans: Boolean` (default `false`) + métodos default `startNetworkTrace`, `stopNetworkTrace`, `cancelNetworkTrace`.
  - Modelos públicos `NetworkTraceStart` y `NetworkTraceStop` en `domain/model/NetworkTraceModels.kt`.
  - Enrutamiento dual simultáneo en `MonitorDataSource` / `MonitorRepository` / UseCases (`liveOnly` vs `postHocOnly` vs broadcast).
  - APIs públicas en `MonitorKitManager`: `startNetworkRequest`, `stopNetworkRequest`, `cancelNetworkRequest`, `startScreenLoad`, `stopScreenLoad`, `cancelScreenLoad`.
  - Deprecación suave (`@Deprecated`) de `setUseNativeTracing(Boolean)` en `MonitorKitManager` y `MonitorKitManager.Builder` conservando su comportamiento legacy si un consumidor antiguo lo activa explícitamente.
  - Refactorización de `UrlSanitizer` con `SanitizedUrlResult(sanitizedUrl, matchedPattern)`.

## 3. Dependencies & Compatibility
- **Dependencies**: Sin nuevas dependencias externas (`kotlin.time.TimeSource` y `Dispatchers.IO.limitedParallelism(1)` forman parte del runtime actual de Kotlin / Coroutines en `foundationkit-core:2.1.0`).
- **Breaking Changes**: Ninguno en firmas públicas de `MonitorProvider` ni `PerformanceMetric`.
  - *Nota de migración controlada en sanitización*: `UrlSanitizer` pasa de devolver el patrón wildcard literal (ej. `"**/api/stations/**"`) o asteriscos (`"*"`) a devolver URLs válidas RFC-3986 sin query/fragment y con tokens `_uuid_` / `_id_` / `_param_`, exponiendo el patrón coincidente en `NetworkTraceStart.routePattern` (`SanitizedUrlResult.matchedPattern`).

## 4. Reglas de Negocio con Consecuencia de Fallo (BR-xx)
| ID Regla | Enunciado de Regla | Condición de Fallo | Consecuencia en Sistema / Error |
|---|---|---|---|
| **BR-01** | Enrutamiento híbrido sin duplicidad: cada operación con ciclo de vida (`Trace`, `Network`, `ScreenLoad`) debe notificar eventos *start/stop/cancel* solo a providers con `supportsLiveSpans == true` y emitir el `PerformanceMetric` calculado solo a providers con `supportsLiveSpans == false`. | Un provider recibe tanto el span en vivo como la métrica *post-hoc*, o deja de recibir ambos. | Duplicación o pérdida de telemetría; mitigado mediante filtrado explícito en `MonitorDataSource` y cobertura unitaria dual. |
| **BR-02** | Orden causal FIFO garantizado: toda operación encolada en `MonitorKitManager` debe ejecutarse secuencialmente en el orden exacto de invocación, y los providers del `Builder` deben quedar registrados síncronamente antes de retornar `build()`. | `setAttribute` se ejecuta antes que `addProvider` o `stop*` se ejecuta antes que `start*` en llamadas sub-milisegundo. | Atributos perdidos o spans huérfanos (memory leak); prevenido por registro directo en `Builder.build()` y `Dispatchers.IO.limitedParallelism(1)`. |
| **BR-03** | Cierre o cancelación de identificadores inexistentes/ya cerrados (`traceKey`, `requestId`, `screenName`): `stopNetworkRequest`, `stopScreenLoad` y `stopTrace` (en modo estándar) sobre un ID desconocido o ya finalizado deben comportarse como *no-op* seguro sin lanzar excepción ni emitir métricas falsas. | Invocación doble de `stop*` o `stop*` tras `cancel*`. | El SDK ignora silenciosamente la operación redundante sin crashear al consumidor ni emitir métricas con duración inválida. |
| **BR-04** | Fallos de red sin respuesta HTTP (`IOException`, DNS, timeout): `stopNetworkRequest` debe aceptar `statusCode = null` y `errorType`. | El interceptor falla antes de recibir cabeceras HTTP (`statusCode == null`). | `NetworkTraceStop` entrega `statusCode = null` y `errorType` a providers *live*; para providers *post-hoc*, `PerformanceMetric.Network` recibe `statusCode = 0` manteniendo compatibilidad con su firma `Int` no nula. |
| **BR-05** | Sanitización estricta RFC-3986 y eliminación de PII: toda URL procesada por `UrlSanitizer` debe eliminar `?query` y `#fragment`, preservar `scheme://authority` intacto si existe y redactar UUIDs (`_uuid_`), enteros (`_id_`) y comodines de segmento `*` (`_param_`). | La URL contiene tokens/emails en query string, asteriscos crudos o un patrón `**` sin esquema/host. | `UrlSanitizer` purga query/fragment y devuelve una URI válida RFC-3986, evitando `IllegalArgumentException` en `FirebasePerformance.newHttpMetric` y fugas de PII. |
| **BR-06** | Inmunidad frente a saltos de reloj del sistema: toda duración interna (`Trace`, `Network`, `ScreenLoad`) debe medirse con `TimeSource` monotónico y truncarse a `>= 0L`. | Ajuste NTP o cambio manual de hora/zona horaria durante una operación en curso. | La duración calculada permanece exacta y monotónica (`>= 0 ms`), sin valores negativos ni picos espurios. |

## 5. Acceptance Criteria (AC-xx)
- **AC-01 (Coexistencia Live + Post-hoc en Traces)**: **Given** un `MonitorKitManager` con un provider `live` (`supportsLiveSpans = true`) y un provider `postHoc` (`supportsLiveSpans = false`), **When** se invoca `startTrace("sync", mapOf("a" to 1))`, avanza el reloj monotónico 120 ms y se invoca `stopTrace("sync", mapOf("b" to 2))`, **Then** el provider `live` recibe `startTrace` y `stopTrace` con propiedades combinadas y **no** recibe `trackMetric`, mientras que el provider `postHoc` recibe únicamente `trackMetric(PerformanceMetric.Trace("sync", 120L, mapOf("a" to 1, "b" to 2)))`.
- **AC-02 (Ciclo de vida Network concurrente con `requestId` y fallo sin HTTP status)**: **Given** providers `live` y `postHoc` registrados, **When** se inician dos peticiones concurrentes al mismo endpoint con `startNetworkRequest` y una finaliza con `statusCode = 200` (180 ms) y la otra con `statusCode = null, errorType = "IOException"` (45 ms), **Then** cada petición genera un `requestId` único, `live` recibe `startNetworkTrace` y `stopNetworkTrace` correlacionados con `url` sanitizada, `routePattern` y `statusCode` (`200` y `null`), y `postHoc` recibe dos `PerformanceMetric.Network` con `statusCode` `200` y `0` y tiempos `180L` y `45L`.
- **AC-03 (Cancelación limpia de Traces, Network y ScreenLoad)**: **Given** operaciones activas iniciadas con `startTrace`, `startNetworkRequest` y `startScreenLoad`, **When** se invocan `cancelTrace`, `cancelNetworkRequest` y `cancelScreenLoad` seguidos de un intento de `stop*`, **Then** los providers `live` reciben la señal `cancel*` correspondiente y ningún provider (`live` ni `postHoc`) recibe `stop*` ni `trackMetric`.
- **AC-04 (Ciclo de vida ScreenLoad híbrido)**: **Given** providers `live` y `postHoc`, **When** se invoca `startScreenLoad("HomeScreen")`, avanza el reloj monotónico 95 ms y se invoca `stopScreenLoad("HomeScreen")`, **Then** `live` recibe `startTrace("screen_load_HomeScreen")` y `stopTrace("screen_load_HomeScreen")`, y `postHoc` recibe `trackMetric(PerformanceMetric.ScreenLoad("HomeScreen", 95L))`.
- **AC-05 (Registro inicial síncrono y cola FIFO sin carreras)**: **Given** un `MonitorKitManager` construido con `Builder().addProvider(provider).build()`, **When** inmediatamente después se llama a `setAttribute("user_id", "u1")` y a pares `startTrace`/`stopTrace` de duración 0 ms en ráfaga, **Then** el provider ya está registrado antes de retornar `build()`, recibe `setAttribute` sin pérdida, y siempre procesa `startTrace` estrictamente antes que `stopTrace`.
- **AC-06 (Sanitización RFC-3986, preservación de host y purga de Query/Fragment)**: **Given** `UrlSanitizer` configurado con `listOf("**/functions/v1/api/stations/**", "**/users/*/profile")`, **When** se sanitiza `"https://xyz.supabase.co/functions/v1/api/stations/42?token=secret#top"` y `"https://api.example.com/users/uid_abc/profile?email=a@b.com"`, **Then** `sanitizeDetailed` devuelve `sanitizedUrl = "https://xyz.supabase.co/functions/v1/api/stations/_id_"` con `matchedPattern = "**/functions/v1/api/stations/**"` en el primer caso, y `sanitizedUrl = "https://api.example.com/users/_param_/profile"` con `matchedPattern = "**/users/*/profile"` en el segundo, sin filtrar nunca query params ni fragments y redactando UUIDs como `_uuid_`.
- **AC-07 (Determinismo con `TimeSource` monotónico)**: **Given** un `MonitorKitManager` instanciado con `TestTimeSource`, **When** se avanza `testTimeSource` artificialmente sin `Thread.sleep`, **Then** las duraciones reportadas en `Trace`, `Network` y `ScreenLoad` coinciden exactamente en milisegundos con el avance del reloj monotónico.
- **AC-08 (Retrocompatibilidad con `setUseNativeTracing(true)` deprecado)**: **Given** un consumidor legacy que configura `setUseNativeTracing(true)` con providers cuyo `supportsLiveSpans` es `false` (por defecto), **When** ejecuta `startTrace` / `stopTrace` / `cancelTrace`, **Then** el SDK mantiene la delegación nativa legacy a los providers sin romper tests ni integraciones de `1.4.0`.

## 6. Dudas Abiertas Bloqueantes (HITL Halt Gate)
> **GATE BLOQUEANTE**: Si existen dudas abiertas sin resolver, queda prohibido avanzar a implementación (`Phase 2`).
- [x] No existen dudas abiertas bloqueantes pendientes. Propuesta técnica completa y verificada contra el código fuente de `MonitorKit 1.4.0`.

<!-- APPROVAL_AUDIT -->
**Approved By**: `User`  
**Approved At**: `2027-01-01T21:44:06.415243+00:00`
