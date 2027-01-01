package es.joshluq.monitorkit.domain.repository

import es.joshluq.monitorkit.data.provider.MonitorProvider
import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode

/**
 * Repository interface for monitoring operations.
 * Defines the contract for tracking events, live spans, and collecting system metrics.
 */
internal interface MonitorRepository {
    /**
     * Adds a provider to the repository.
     */
    fun addProvider(provider: MonitorProvider)

    /**
     * Removes a provider from the repository by its key.
     */
    fun removeProvider(providerKey: String)

    /**
     * Tracks a custom event.
     */
    suspend fun trackEvent(
        event: MonitorEvent,
        providerKey: String? = null,
    )

    /**
     * Records a performance metric routed according to [dispatchMode].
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
     * Starts a trace on registered providers matching [dispatchMode].
     */
    suspend fun startTrace(
        traceKey: String,
        properties: Map<String, Any>? = null,
        providerKey: String? = null,
        dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
    )

    /**
     * Stops a trace on registered providers matching [dispatchMode].
     */
    suspend fun stopTrace(
        traceKey: String,
        properties: Map<String, Any>? = null,
        providerKey: String? = null,
        dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
    )

    /**
     * Cancels a trace on registered providers matching [dispatchMode].
     */
    suspend fun cancelTrace(
        traceKey: String,
        providerKey: String? = null,
        dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
    )

    /**
     * Starts a live network trace on providers supporting live spans.
     */
    suspend fun startNetworkTrace(
        trace: NetworkTraceStart,
        providerKey: String? = null,
    )

    /**
     * Stops a live network trace on providers supporting live spans.
     */
    suspend fun stopNetworkTrace(
        trace: NetworkTraceStop,
        providerKey: String? = null,
    )

    /**
     * Cancels an active live network trace on providers supporting live spans.
     */
    suspend fun cancelNetworkTrace(
        requestId: String,
        providerKey: String? = null,
    )
}
