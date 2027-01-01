package es.joshluq.monitorkit.data.datasource

import es.joshluq.monitorkit.data.provider.MonitorProvider
import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode

/**
 * Data source interface for monitoring operations.
 * It abstracts how events, traces, and metrics are dispatched to the providers.
 */
internal interface MonitorDataSource {
    /**
     * Adds a provider to the data source.
     */
    fun addProvider(provider: MonitorProvider)

    /**
     * Removes a provider from the data source by its key.
     */
    fun removeProvider(providerKey: String)

    /**
     * Dispatches a custom event.
     */
    suspend fun trackEvent(
        event: MonitorEvent,
        providerKey: String? = null,
    )

    /**
     * Dispatches a performance metric according to [dispatchMode].
     */
    suspend fun trackMetric(
        metric: PerformanceMetric,
        providerKey: String? = null,
        dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
    )

    /**
     * Sets a global attribute for providers.
     */
    fun setAttribute(
        key: String,
        value: String,
        providerKey: String? = null,
    )

    /**
     * Sets multiple global attributes for providers.
     */
    fun setAttributes(
        attributes: Map<String, String>,
        providerKey: String? = null,
    )

    /**
     * Removes a global attribute from providers.
     */
    fun removeAttribute(
        key: String,
        providerKey: String? = null,
    )

    /**
     * Removes multiple global attributes from providers.
     */
    fun removeAttributes(
        keys: List<String>,
        providerKey: String? = null,
    )

    /**
     * Dispatches a start trace operation to providers matching [dispatchMode].
     */
    suspend fun startTrace(
        traceKey: String,
        properties: Map<String, Any>?,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
    )

    /**
     * Dispatches a stop trace operation to providers matching [dispatchMode].
     */
    suspend fun stopTrace(
        traceKey: String,
        properties: Map<String, Any>?,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
    )

    /**
     * Dispatches a cancel trace operation to providers matching [dispatchMode].
     */
    suspend fun cancelTrace(
        traceKey: String,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
    )

    /**
     * Dispatches a live network trace start event exclusively to live-span providers.
     */
    suspend fun startNetworkTrace(
        trace: NetworkTraceStart,
        providerKey: String? = null,
    )

    /**
     * Dispatches a live network trace stop event exclusively to live-span providers.
     */
    suspend fun stopNetworkTrace(
        trace: NetworkTraceStop,
        providerKey: String? = null,
    )

    /**
     * Dispatches a live network trace cancellation exclusively to live-span providers.
     */
    suspend fun cancelNetworkTrace(
        requestId: String,
        providerKey: String? = null,
    )
}
