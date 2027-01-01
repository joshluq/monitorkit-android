package es.joshluq.monitorkit.sdk

import es.joshluq.foundationkit.coroutines.ScopeOwner
import es.joshluq.monitorkit.data.datasource.MonitorDataSourceImpl
import es.joshluq.monitorkit.data.provider.MonitorProvider
import es.joshluq.monitorkit.data.repository.MonitorRepositoryImpl
import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import es.joshluq.monitorkit.domain.usecase.AddProviderInput
import es.joshluq.monitorkit.domain.usecase.AddProviderUseCase
import es.joshluq.monitorkit.domain.usecase.CancelNetworkTraceInput
import es.joshluq.monitorkit.domain.usecase.CancelNetworkTraceUseCase
import es.joshluq.monitorkit.domain.usecase.CancelTraceInput
import es.joshluq.monitorkit.domain.usecase.CancelTraceUseCase
import es.joshluq.monitorkit.domain.usecase.RemoveAttributeInput
import es.joshluq.monitorkit.domain.usecase.RemoveAttributeUseCase
import es.joshluq.monitorkit.domain.usecase.RemoveAttributesInput
import es.joshluq.monitorkit.domain.usecase.RemoveAttributesUseCase
import es.joshluq.monitorkit.domain.usecase.RemoveProviderInput
import es.joshluq.monitorkit.domain.usecase.RemoveProviderUseCase
import es.joshluq.monitorkit.domain.usecase.SetAttributeInput
import es.joshluq.monitorkit.domain.usecase.SetAttributeUseCase
import es.joshluq.monitorkit.domain.usecase.SetAttributesInput
import es.joshluq.monitorkit.domain.usecase.SetAttributesUseCase
import es.joshluq.monitorkit.domain.usecase.StartNetworkTraceInput
import es.joshluq.monitorkit.domain.usecase.StartNetworkTraceUseCase
import es.joshluq.monitorkit.domain.usecase.StartTraceInput
import es.joshluq.monitorkit.domain.usecase.StartTraceUseCase
import es.joshluq.monitorkit.domain.usecase.StopNetworkTraceInput
import es.joshluq.monitorkit.domain.usecase.StopNetworkTraceUseCase
import es.joshluq.monitorkit.domain.usecase.StopTraceInput
import es.joshluq.monitorkit.domain.usecase.StopTraceUseCase
import es.joshluq.monitorkit.domain.usecase.TrackEventInput
import es.joshluq.monitorkit.domain.usecase.TrackEventUseCase
import es.joshluq.monitorkit.domain.usecase.TrackMetricInput
import es.joshluq.monitorkit.domain.usecase.TrackMetricUseCase
import es.joshluq.monitorkit.sdk.sanitizer.UrlSanitizer
import es.joshluq.monitorkit.sdk.watchdog.AnrWatchdog
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Main entry point for the MonitorKit library.
 * Coordinates monitoring operations and routes them to registered providers.
 *
 * Uses the Builder pattern for declarative configuration via Manual Dependency Injection.
 * Operations execute off the main thread in strict completion-to-start FIFO causal order via a
 * single-lane [Dispatchers.IO] dispatcher and fair [Mutex], and durations are measured monotonically.
 */
@Suppress("TooManyFunctions", "LongParameterList")
class MonitorKitManager internal constructor(
    private val addProviderUseCase: AddProviderUseCase,
    private val removeProviderUseCase: RemoveProviderUseCase,
    private val trackEventUseCase: TrackEventUseCase,
    private val trackMetricUseCase: TrackMetricUseCase,
    private val startTraceUseCase: StartTraceUseCase,
    private val stopTraceUseCase: StopTraceUseCase,
    private val cancelTraceUseCase: CancelTraceUseCase,
    private val startNetworkTraceUseCase: StartNetworkTraceUseCase,
    private val stopNetworkTraceUseCase: StopNetworkTraceUseCase,
    private val cancelNetworkTraceUseCase: CancelNetworkTraceUseCase,
    private val setAttributeUseCase: SetAttributeUseCase,
    private val setAttributesUseCase: SetAttributesUseCase,
    private val removeAttributeUseCase: RemoveAttributeUseCase,
    private val removeAttributesUseCase: RemoveAttributesUseCase,
    private val urlSanitizer: UrlSanitizer,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    dispatcher: CoroutineDispatcher = defaultFifoDispatcher(),
) : ScopeOwner {
    internal var useNativeTracing: Boolean = false
    internal var anrWatchdog: AnrWatchdog? = null

    override val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val dispatchMutex = Mutex()
    private val activeTraces = ConcurrentHashMap<String, TraceContext>()
    private val activeNetworkRequests = ConcurrentHashMap<String, NetworkRequestContext>()
    private val activeScreenLoads = ConcurrentHashMap<String, ScreenLoadContext>()
    private val networkRequestCounter = AtomicLong(0L)

    private data class TraceContext(
        val mark: TimeMark,
        val properties: Map<String, Any>?,
    )

    private data class NetworkRequestContext(
        val mark: TimeMark,
        val sanitizedUrl: String,
        val method: String,
        val providerKey: String?,
    )

    private data class ScreenLoadContext(
        val mark: TimeMark,
        val providerKey: String?,
    )

    /**
     * Configures whether the SDK should delegate trace lifecycle (`startTrace`/`stopTrace`)
     * globally to all providers instead of using per-provider [MonitorProvider.supportsLiveSpans].
     *
     * @param enabled True for legacy global Native Mode, false for per-provider hybrid routing.
     */
    @Deprecated(
        message =
            "Global native tracing mode is deprecated in 1.5.0. " +
                "Override MonitorProvider.supportsLiveSpans per provider instead.",
        replaceWith = ReplaceWith("supportsLiveSpans"),
    )
    fun setUseNativeTracing(enabled: Boolean) {
        this.useNativeTracing = enabled
    }

    /**
     * Adds a monitoring provider to the library at runtime.
     *
     * @param provider The [MonitorProvider] implementation to add.
     */
    fun addProvider(provider: MonitorProvider) {
        enqueue {
            addProviderUseCase(AddProviderInput(provider))
        }
    }

    /**
     * Removes a monitoring provider from the library at runtime.
     *
     * @param providerKey The unique key of the provider to remove.
     */
    fun removeProvider(providerKey: String) {
        enqueue {
            removeProviderUseCase(RemoveProviderInput(providerKey))
        }
    }

    /**
     * Sets a global attribute for registered providers.
     *
     * @param key The attribute key (e.g., "user_id").
     * @param value The attribute value.
     * @param providerKey Optional. If provided, the attribute will only be set for that specific provider.
     */
    fun setAttribute(
        key: String,
        value: String,
        providerKey: String? = null,
    ) {
        enqueue {
            setAttributeUseCase(SetAttributeInput(key, value, providerKey))
        }
    }

    /**
     * Sets multiple global attributes for registered providers.
     *
     * @param attributes A map of key-value pairs to set.
     * @param providerKey Optional. If provided, the attributes will only be set for that specific provider.
     */
    fun setAttributes(
        attributes: Map<String, String>,
        providerKey: String? = null,
    ) {
        enqueue {
            setAttributesUseCase(SetAttributesInput(attributes, providerKey))
        }
    }

    /**
     * Removes a global attribute from registered providers.
     *
     * @param key The attribute key to remove.
     * @param providerKey Optional. If provided, the attribute will only be removed from that specific provider.
     */
    fun removeAttribute(
        key: String,
        providerKey: String? = null,
    ) {
        enqueue {
            removeAttributeUseCase(RemoveAttributeInput(key, providerKey))
        }
    }

    /**
     * Removes multiple global attributes from registered providers.
     *
     * @param keys The list of attribute keys to remove.
     * @param providerKey Optional. If provided, the attributes will only be removed from that specific provider.
     */
    fun removeAttributes(
        keys: List<String>,
        providerKey: String? = null,
    ) {
        enqueue {
            removeAttributesUseCase(RemoveAttributesInput(keys, providerKey))
        }
    }

    /**
     * Tracks a custom business event.
     *
     * @param name Unique name identifying the event.
     * @param properties Optional metadata associated with the event.
     * @param providerKey Optional. If provided, the event will only be sent to that specific provider.
     */
    fun trackEvent(
        name: String,
        properties: Map<String, Any> = emptyMap(),
        providerKey: String? = null,
    ) {
        val event = MonitorEvent(name, properties)
        enqueue {
            trackEventUseCase(TrackEventInput(event, providerKey))
        }
    }

    /**
     * Tracks a pre-calculated performance metric directly across matching providers.
     *
     * If the metric is [PerformanceMetric.Network], its URL is automatically sanitized
     * into an RFC-3986 safe URL with query and fragment stripped before dispatch.
     *
     * @param metric The [PerformanceMetric] to record.
     * @param providerKey Optional. If provided, the metric will only be sent to that specific provider.
     */
    fun trackMetric(
        metric: PerformanceMetric,
        providerKey: String? = null,
    ) {
        val processedMetric =
            when (metric) {
                is PerformanceMetric.Network -> metric.copy(url = urlSanitizer.sanitize(metric.url))
                else -> metric
            }
        enqueue {
            trackMetricUseCase(TrackMetricInput(processedMetric, providerKey))
        }
    }

    /**
     * Tracks a UI rendering jank (slow or frozen frame).
     *
     * @param screenName The screen or activity where the jank occurred.
     * @param durationMs The frame rendering duration in milliseconds.
     * @param isFrozen Whether the frame exceeded the frozen threshold (default: `durationMs >= 700ms`).
     * @param providerKey Optional. If provided, the metric will only be sent to that specific provider.
     */
    fun trackJank(
        screenName: String,
        durationMs: Long,
        isFrozen: Boolean = durationMs >= DEFAULT_FROZEN_FRAME_MS,
        providerKey: String? = null,
    ) {
        trackMetric(PerformanceMetric.Jank(screenName, durationMs, isFrozen), providerKey)
    }

    /**
     * Tracks application start duration (Cold, Warm, or Hot launch).
     *
     * @param processType Launch type, e.g., "COLD", "WARM", or "HOT".
     * @param durationMs Time in milliseconds taken to launch and display.
     * @param providerKey Optional. If provided, the metric will only be sent to that specific provider.
     */
    fun trackAppStart(
        processType: String,
        durationMs: Long,
        providerKey: String? = null,
    ) {
        trackMetric(PerformanceMetric.AppStart(processType, durationMs), providerKey)
    }

    /**
     * Stops the active ANR Watchdog if running.
     */
    fun stopAnrWatchdog() {
        anrWatchdog?.stopWatchdog()
        anrWatchdog = null
    }

    /**
     * Starts a custom trace timer.
     *
     * Records a monotonic start mark for post-hoc providers (`supportsLiveSpans == false`)
     * while simultaneously dispatching `startTrace` to live-span providers (`supportsLiveSpans == true`).
     *
     * @param traceKey Unique identifier for the trace (e.g., "image_upload").
     * @param properties Optional initial metadata for the trace.
     */
    fun startTrace(
        traceKey: String,
        properties: Map<String, Any>? = null,
    ) {
        putBounded(activeTraces, traceKey, TraceContext(timeSource.markNow(), properties))
        val mode = if (useNativeTracing) ProviderDispatchMode.ALL else ProviderDispatchMode.LIVE_SPANS_ONLY
        enqueue {
            startTraceUseCase(StartTraceInput(traceKey = traceKey, properties = properties, dispatchMode = mode))
        }
    }

    /**
     * Stops a custom trace and records its duration.
     *
     * Live-span providers receive `stopTrace` with merged properties, while post-hoc providers
     * receive [PerformanceMetric.Trace] with the exact monotonic elapsed duration.
     *
     * @param traceKey Unique identifier for the trace.
     * @param properties Optional final metadata to merge with the initial properties.
     */
    fun stopTrace(
        traceKey: String,
        properties: Map<String, Any>? = null,
    ) {
        val context = activeTraces.remove(traceKey)
        if (context == null) {
            if (useNativeTracing) {
                enqueue {
                    stopTraceUseCase(StopTraceInput(traceKey = traceKey, properties = properties))
                }
            }
            return
        }

        val durationMs =
            context.mark
                .elapsedNow()
                .inWholeMilliseconds
                .coerceAtLeast(0L)
        val mergedProperties = mergeProperties(context.properties, properties)

        if (useNativeTracing) {
            enqueue {
                stopTraceUseCase(StopTraceInput(traceKey = traceKey, properties = mergedProperties))
            }
            return
        }

        val metric = PerformanceMetric.Trace(traceKey, durationMs, mergedProperties)
        enqueue {
            stopTraceUseCase(
                StopTraceInput(
                    traceKey = traceKey,
                    properties = mergedProperties,
                    dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                ),
            )
            trackMetricUseCase(
                TrackMetricInput(
                    metric = metric,
                    dispatchMode = ProviderDispatchMode.POST_HOC_ONLY,
                ),
            )
        }
    }

    /**
     * Cancels an active trace without reporting any metric.
     *
     * @param traceKey Unique identifier for the trace to cancel.
     */
    fun cancelTrace(traceKey: String) {
        val removed = activeTraces.remove(traceKey)
        if (useNativeTracing) {
            enqueue {
                cancelTraceUseCase(CancelTraceInput(traceKey = traceKey))
            }
        } else if (removed != null) {
            enqueue {
                cancelTraceUseCase(
                    CancelTraceInput(
                        traceKey = traceKey,
                        dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                    ),
                )
            }
        }
    }

    /**
     * Starts tracking an in-flight HTTP network request and returns a unique correlation ID.
     *
     * Sanitizes [url] upfront according to RFC-3986 rules, records a monotonic start timestamp,
     * and dispatches [NetworkTraceStart] to providers with `supportsLiveSpans == true`.
     *
     * @param url Raw request URL.
     * @param method HTTP method (e.g., "GET", "POST").
     * @param requestPayloadBytes Optional outgoing request payload size in bytes.
     * @param providerKey Optional target provider key.
     * @return Unique `requestId` to pass into [stopNetworkRequest] or [cancelNetworkRequest].
     */
    fun startNetworkRequest(
        url: String,
        method: String,
        requestPayloadBytes: Long? = null,
        providerKey: String? = null,
    ): String {
        val requestId = "$NETWORK_REQUEST_ID_PREFIX${networkRequestCounter.incrementAndGet()}"
        val sanitized = urlSanitizer.sanitizeDetailed(url)
        putBounded(
            activeNetworkRequests,
            requestId,
            NetworkRequestContext(
                mark = timeSource.markNow(),
                sanitizedUrl = sanitized.sanitizedUrl,
                method = method,
                providerKey = providerKey,
            ),
        )
        val traceStart =
            NetworkTraceStart(
                requestId = requestId,
                url = sanitized.sanitizedUrl,
                routePattern = sanitized.matchedPattern,
                method = method,
                requestPayloadBytes = requestPayloadBytes,
            )
        enqueue {
            startNetworkTraceUseCase(StartNetworkTraceInput(traceStart, providerKey))
        }
        return requestId
    }

    /**
     * Completes tracking of an in-flight HTTP network request identified by [requestId].
     *
     * Dispatches [NetworkTraceStop] (preserving nullable [statusCode] for transport failures) to
     * live-span providers and emits [PerformanceMetric.Network] with monotonic `responseTime` to
     * post-hoc providers. Safe no-op if [requestId] is unknown or already stopped/canceled.
     *
     * @param requestId Correlation identifier returned by [startNetworkRequest].
     * @param statusCode HTTP response status code, or `null` when failing without an HTTP response.
     * @param responsePayloadBytes Optional incoming response payload size in bytes.
     * @param responseContentType Optional MIME content type of the HTTP response.
     * @param errorType Optional error classification when failing (e.g., "IOException").
     */
    fun stopNetworkRequest(
        requestId: String,
        statusCode: Int?,
        responsePayloadBytes: Long? = null,
        responseContentType: String? = null,
        errorType: String? = null,
    ) {
        val context = activeNetworkRequests.remove(requestId) ?: return
        val durationMs =
            context.mark
                .elapsedNow()
                .inWholeMilliseconds
                .coerceAtLeast(0L)
        val traceStop =
            NetworkTraceStop(
                requestId = requestId,
                statusCode = statusCode,
                responsePayloadBytes = responsePayloadBytes,
                responseContentType = responseContentType,
                errorType = errorType,
            )
        val metric =
            PerformanceMetric.Network(
                url = context.sanitizedUrl,
                method = context.method,
                statusCode = statusCode ?: NO_HTTP_STATUS_CODE,
                responseTime = durationMs,
            )
        enqueue {
            stopNetworkTraceUseCase(StopNetworkTraceInput(traceStop, context.providerKey))
            trackMetricUseCase(
                TrackMetricInput(
                    metric = metric,
                    providerKey = context.providerKey,
                    dispatchMode = ProviderDispatchMode.POST_HOC_ONLY,
                ),
            )
        }
    }

    /**
     * Cancels an in-flight HTTP network request trace without reporting a metric.
     *
     * @param requestId Correlation identifier returned by [startNetworkRequest].
     */
    fun cancelNetworkRequest(requestId: String) {
        val context = activeNetworkRequests.remove(requestId) ?: return
        enqueue {
            cancelNetworkTraceUseCase(CancelNetworkTraceInput(requestId, context.providerKey))
        }
    }

    /**
     * Starts measuring loading duration for [screenName].
     *
     * Dispatches `startTrace("screen_load_<screenName>")` to live-span providers while recording
     * a monotonic start timestamp for post-hoc providers.
     *
     * @param screenName Logical name of the screen or destination being loaded.
     * @param providerKey Optional target provider key.
     */
    fun startScreenLoad(
        screenName: String,
        providerKey: String? = null,
    ) {
        putBounded(
            activeScreenLoads,
            screenName,
            ScreenLoadContext(
                mark = timeSource.markNow(),
                providerKey = providerKey,
            ),
        )
        val traceKey = "$SCREEN_LOAD_TRACE_PREFIX$screenName"
        enqueue {
            startTraceUseCase(
                StartTraceInput(
                    traceKey = traceKey,
                    providerKey = providerKey,
                    dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                ),
            )
        }
    }

    /**
     * Completes screen load measurement for [screenName].
     *
     * Dispatches `stopTrace("screen_load_<screenName>")` to live-span providers and emits
     * [PerformanceMetric.ScreenLoad] with monotonic `loadTime` to post-hoc providers.
     *
     * @param screenName Logical name of the screen or destination that finished loading.
     */
    fun stopScreenLoad(screenName: String) {
        val context = activeScreenLoads.remove(screenName) ?: return
        val loadTimeMs =
            context.mark
                .elapsedNow()
                .inWholeMilliseconds
                .coerceAtLeast(0L)
        val traceKey = "$SCREEN_LOAD_TRACE_PREFIX$screenName"
        val metric = PerformanceMetric.ScreenLoad(screenName = screenName, loadTime = loadTimeMs)
        enqueue {
            stopTraceUseCase(
                StopTraceInput(
                    traceKey = traceKey,
                    providerKey = context.providerKey,
                    dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                ),
            )
            trackMetricUseCase(
                TrackMetricInput(
                    metric = metric,
                    providerKey = context.providerKey,
                    dispatchMode = ProviderDispatchMode.POST_HOC_ONLY,
                ),
            )
        }
    }

    /**
     * Cancels an active screen load measurement for [screenName] without reporting a metric.
     *
     * @param screenName Logical name of the screen or destination whose load was aborted.
     */
    fun cancelScreenLoad(screenName: String) {
        val context = activeScreenLoads.remove(screenName) ?: return
        val traceKey = "$SCREEN_LOAD_TRACE_PREFIX$screenName"
        enqueue {
            cancelTraceUseCase(
                CancelTraceInput(
                    traceKey = traceKey,
                    providerKey = context.providerKey,
                    dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                ),
            )
        }
    }

    private fun enqueue(block: suspend () -> Unit) {
        scope.launch {
            dispatchMutex.withLock {
                block()
            }
        }
    }

    private fun <V : Any> putBounded(
        map: ConcurrentHashMap<String, V>,
        key: String,
        value: V,
    ) {
        if (!map.containsKey(key) && map.size >= MAX_ACTIVE_SPANS) {
            map.keys.firstOrNull()?.let(map::remove)
        }
        map[key] = value
    }

    private fun mergeProperties(
        initial: Map<String, Any>?,
        final: Map<String, Any>?,
    ): Map<String, Any>? =
        when {
            initial.isNullOrEmpty() -> final?.takeIf { it.isNotEmpty() }
            final.isNullOrEmpty() -> initial
            else -> initial + final
        }

    /**
     * Builder class for [MonitorKitManager].
     * Instantiates all internal dependencies manually to remain framework-agnostic.
     */
    class Builder {
        private val providers = mutableListOf<MonitorProvider>()
        private var useNativeTracing = false
        private val urlPatterns = mutableListOf<String>()
        private var anrTimeoutMs: Long? = null

        /**
         * Adds an initial monitoring provider (e.g., Firebase, Sentry, Logcat).
         * Initial providers are registered synchronously during [build] to prevent startup races.
         *
         * @param provider The [MonitorProvider] implementation.
         */
        fun addProvider(provider: MonitorProvider) = apply { providers.add(provider) }

        /**
         * Configures whether the SDK should delegate trace lifecycle (`startTrace`/`stopTrace`)
         * globally to all providers instead of using per-provider [MonitorProvider.supportsLiveSpans].
         *
         * @param enabled True for legacy global Native Mode, false for per-provider hybrid routing.
         */
        @Deprecated(
            message =
                "Global native tracing mode is deprecated in 1.5.0. " +
                    "Override MonitorProvider.supportsLiveSpans per provider instead.",
        )
        fun setUseNativeTracing(enabled: Boolean) = apply { useNativeTracing = enabled }

        /**
         * Configures URL patterns for the [UrlSanitizer].
         *
         * Patterns support wildcards:
         * - `*`: matches a single path segment.
         * - `**`: matches any prefix or suffix across segments.
         *
         * @param patterns List of URL or path patterns.
         */
        fun configureUrlPatterns(patterns: List<String>) = apply { urlPatterns.addAll(patterns) }

        /**
         * Enables the ANR (Application Not Responding) Watchdog.
         * When the main thread is unresponsive for longer than [timeoutMs], an ANR metric is recorded.
         *
         * @param timeoutMs Threshold in milliseconds (default: 5000ms).
         */
        fun enableAnrWatchdog(timeoutMs: Long = AnrWatchdog.DEFAULT_TIMEOUT_MS) =
            apply {
                this.anrTimeoutMs = timeoutMs
            }

        /**
         * Disables the ANR Watchdog.
         */
        fun disableAnrWatchdog() =
            apply {
                this.anrTimeoutMs = null
            }

        /**
         * Builds and returns the [MonitorKitManager] instance with the specified configuration.
         *
         * @return A fully initialized [MonitorKitManager].
         */
        fun build(): MonitorKitManager {
            val dataSource = MonitorDataSourceImpl()
            providers.forEach(dataSource::addProvider)

            val repository = MonitorRepositoryImpl(dataSource)
            val sanitizer =
                UrlSanitizer().apply {
                    configurePatterns(urlPatterns)
                }

            return MonitorKitManager(
                addProviderUseCase = AddProviderUseCase(repository),
                removeProviderUseCase = RemoveProviderUseCase(repository),
                trackEventUseCase = TrackEventUseCase(repository),
                trackMetricUseCase = TrackMetricUseCase(repository),
                startTraceUseCase = StartTraceUseCase(repository),
                stopTraceUseCase = StopTraceUseCase(repository),
                cancelTraceUseCase = CancelTraceUseCase(repository),
                startNetworkTraceUseCase = StartNetworkTraceUseCase(repository),
                stopNetworkTraceUseCase = StopNetworkTraceUseCase(repository),
                cancelNetworkTraceUseCase = CancelNetworkTraceUseCase(repository),
                setAttributeUseCase = SetAttributeUseCase(repository),
                setAttributesUseCase = SetAttributesUseCase(repository),
                removeAttributeUseCase = RemoveAttributeUseCase(repository),
                removeAttributesUseCase = RemoveAttributesUseCase(repository),
                urlSanitizer = sanitizer,
            ).also { manager ->
                manager.useNativeTracing = useNativeTracing
                anrTimeoutMs?.let { timeout ->
                    manager.anrWatchdog =
                        AnrWatchdog(timeoutMs = timeout) { durationMs, stackTrace ->
                            manager.trackMetric(PerformanceMetric.Anr(durationMs, stackTrace))
                        }.apply { start() }
                }
            }
        }
    }

    internal companion object {
        const val DEFAULT_FROZEN_FRAME_MS = 700L
        const val NO_HTTP_STATUS_CODE = 0
        const val MAX_ACTIVE_SPANS = 1024
        const val NETWORK_REQUEST_ID_PREFIX = "net_"
        const val SCREEN_LOAD_TRACE_PREFIX = "screen_load_"

        fun defaultFifoDispatcher(): CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    }
}
