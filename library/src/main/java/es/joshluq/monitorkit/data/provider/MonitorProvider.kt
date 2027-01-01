package es.joshluq.monitorkit.data.provider

import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric

/**
 * Interface to be implemented by the consumer application to provide
 * integration with third-party monitoring services (e.g., Firebase, Sentry).
 */
interface MonitorProvider {
    /**
     * Unique identifier for the provider.
     */
    val key: String

    /**
     * Declares whether this provider consumes real-time span lifecycle callbacks
     * ([startTrace]/[stopTrace], [startNetworkTrace]/[stopNetworkTrace]) instead of
     * pre-calculated post-hoc duration metrics in [trackMetric].
     *
     * When `true`, MonitorKit invokes live start/stop/cancel callbacks on this provider
     * and omits the corresponding post-hoc duration [PerformanceMetric] to prevent duplicates.
     * When `false` (default), MonitorKit measures elapsed duration monotonically and delivers
     * the final result via [trackMetric].
     */
    val supportsLiveSpans: Boolean
        get() = false

    /**
     * Sends a custom event to the monitoring service.
     *
     * @param event The event to be tracked.
     */
    suspend fun trackEvent(event: MonitorEvent)

    /**
     * Sends a performance metric to the monitoring service.
     *
     * @param metric The metric to be recorded.
     */
    suspend fun trackMetric(metric: PerformanceMetric)

    /**
     * Sets a global attribute for this provider.
     *
     * @param key The attribute key.
     * @param value The attribute value.
     */
    fun setAttribute(
        key: String,
        value: String,
    ) {}

    /**
     * Sets multiple global attributes for this provider.
     *
     * @param attributes A map of key-value pairs to set as attributes.
     */
    fun setAttributes(attributes: Map<String, String>) {
        attributes.forEach { (key, value) -> setAttribute(key, value) }
    }

    /**
     * Removes a global attribute from this provider.
     *
     * @param key The attribute key to remove.
     */
    fun removeAttribute(key: String) {}

    /**
     * Removes multiple global attributes from this provider.
     *
     * @param keys The list of attribute keys to remove.
     */
    fun removeAttributes(keys: List<String>) {
        keys.forEach { removeAttribute(it) }
    }

    /**
     * Starts a native trace on the provider.
     *
     * @param traceKey Unique name of the trace.
     * @param properties Initial properties.
     */
    suspend fun startTrace(
        traceKey: String,
        properties: Map<String, Any>? = null,
    ) {}

    /**
     * Stops a native trace on the provider.
     *
     * @param traceKey Unique name of the trace.
     * @param properties Final properties to attach.
     */
    suspend fun stopTrace(
        traceKey: String,
        properties: Map<String, Any>? = null,
    ) {}

    /**
     * Cancels a native trace on the provider without recording it.
     *
     * @param traceKey Unique name of the trace.
     */
    suspend fun cancelTrace(traceKey: String) {}

    /**
     * Starts a live HTTP network request trace on the provider.
     * Invoked only when [supportsLiveSpans] is `true`.
     *
     * @param trace Metadata describing the outgoing network request.
     */
    suspend fun startNetworkTrace(trace: NetworkTraceStart) {}

    /**
     * Stops a live HTTP network request trace on the provider.
     * Invoked only when [supportsLiveSpans] is `true`.
     *
     * @param trace Metadata describing the completed or failed network response.
     */
    suspend fun stopNetworkTrace(trace: NetworkTraceStop) {}

    /**
     * Cancels an in-flight live HTTP network request trace without recording it.
     * Invoked only when [supportsLiveSpans] is `true`.
     *
     * @param requestId Correlation identifier of the network request to cancel.
     */
    suspend fun cancelNetworkTrace(requestId: String) {}
}
