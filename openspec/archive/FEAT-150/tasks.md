# Implementation Tasks: MonitorKit 1.5.0 — Live Spans, FIFO Scope, Monotonic Clock & RFC-3986 UrlSanitizer
**Change ID**: `FEAT-150`

## Phase 1: Specifications & Architecture (Product Owner & Architect)
- [x] Auditar las 5 causas raíz en `MonitorKit 1.4.0` y definir reglas de negocio (`BR-01`..`BR-06`) en `proposal.md`
- [x] Definir criterios de aceptación Given/When/Then (`AC-01`..`AC-08`) en `proposal.md` y `specs/delta_spec.md`
- [x] Diseñar arquitectura Clean Architecture retrocompatible y contratos públicos/internos en `design.md`
- [x] Validar payloads de handoff (`po_to_architect_FEAT-150.json` y `architect_to_dev_FEAT-150.json`) contra Draft-07 JSON Schemas

## Phase 2: Implementation (Senior Android Developer)
- [x] Crear `NetworkTraceModels.kt` (`NetworkTraceStart`, `NetworkTraceStop`) y `ProviderDispatchMode.kt` (`internal`)
- [x] Actualizar `MonitorProvider.kt` con `supportsLiveSpans: Boolean = false` y métodos default `startNetworkTrace`, `stopNetworkTrace`, `cancelNetworkTrace` con KDocs completos
- [x] Actualizar `MonitorDataSource`, `MonitorDataSourceImpl`, `MonitorRepository` y `MonitorRepositoryImpl` con filtrado por `ProviderDispatchMode` y operaciones de trazas de red
- [x] Crear `StartNetworkTraceUseCase`, `StopNetworkTraceUseCase`, `CancelNetworkTraceUseCase` (`internal`) y extender inputs de `TrackMetricUseCase`, `StartTraceUseCase`, `StopTraceUseCase`, `CancelTraceUseCase`
- [x] Refactorizar `UrlSanitizer.kt` con `SanitizedUrlResult`, preservación de `scheme://authority`, eliminación estricta de `?query`/`#fragment` y tokens RFC-3986 (`_uuid_`, `_id_`, `_param_`)
- [x] Refactorizar `MonitorKitManager.kt` con `Dispatchers.IO.limitedParallelism(1)`, registro síncrono en `Builder.build()`, `TimeSource.Monotonic`, enrutamiento simultáneo *live* + *post-hoc*, APIs `Network`/`ScreenLoad` y `@Deprecated` en `setUseNativeTracing`
- [x] Actualizar `gradle.properties` (`libraryVersion=1.5.0`) y documentación KDoc/README si aplica
- [x] Crear y actualizar tests unitarios al 100% (`UrlSanitizerTest`, `MonitorDataSourceImplTest`, `MonitorRepositoryImplTest`, `Start/Stop/CancelNetworkTraceUseCaseTest`, `MonitorKitManagerTest` con `TestTimeSource` y concurrencia FIFO)
- [x] Ejecutar `:library:testDebugUnitTest`, `:library:spotlessCheck` y `:library:detekt` con 0 errores ni warnings

## Phase 3: Independent Verification (QA Engineer)
- [x] Verificar trazabilidad 1-a-1 del 100% de `AC-01`..`AC-08` y ramas negativas `BR-01`..`BR-06` contra métodos de test automatizados
- [x] Auditar ausencia de dependencias externas nuevas en `library/build.gradle.kts`, encapsulación `internal` y 0 Ghost Code
- [x] Ejecutar reporte de cobertura `:library:koverHtmlReport` y suite de verificación de ecosistema
- [x] Emitir reporte `docs/qa/QA-REPORT-FEAT-150.md`, `handoffs/qa_verdict_FEAT-150.json` (`PASS`) y archivar especificación viviente en `openspec/specs/`
