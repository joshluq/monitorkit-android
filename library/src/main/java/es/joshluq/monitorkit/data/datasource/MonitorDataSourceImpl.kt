package es.joshluq.monitorkit.data.datasource

import es.joshluq.monitorkit.data.provider.MonitorProvider
import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Implementation of [MonitorDataSource].
 * Manages a collection of providers and routes data to them.
 * Optimized for high-frequency reads and low-frequency writes using [CopyOnWriteArrayList].
 */
internal class MonitorDataSourceImpl : MonitorDataSource {
    private val providers = CopyOnWriteArrayList<MonitorProvider>()

    override fun addProvider(provider: MonitorProvider) {
        providers.add(provider)
    }

    override fun removeProvider(providerKey: String) {
        providers.removeIf { it.key == providerKey }
    }

    override suspend fun trackEvent(
        event: MonitorEvent,
        providerKey: String?,
    ) {
        forEachProvider(providerKey) { it.trackEvent(event) }
    }

    override suspend fun trackMetric(
        metric: PerformanceMetric,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode,
    ) {
        forEachProvider(providerKey, dispatchMode) { it.trackMetric(metric) }
    }

    override fun setAttribute(
        key: String,
        value: String,
        providerKey: String?,
    ) {
        forEachProvider(providerKey) { it.setAttribute(key, value) }
    }

    override fun setAttributes(
        attributes: Map<String, String>,
        providerKey: String?,
    ) {
        forEachProvider(providerKey) { it.setAttributes(attributes) }
    }

    override fun removeAttribute(
        key: String,
        providerKey: String?,
    ) {
        forEachProvider(providerKey) { it.removeAttribute(key) }
    }

    override fun removeAttributes(
        keys: List<String>,
        providerKey: String?,
    ) {
        forEachProvider(providerKey) { it.removeAttributes(keys) }
    }

    override suspend fun startTrace(
        traceKey: String,
        properties: Map<String, Any>?,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode,
    ) {
        forEachProvider(providerKey, dispatchMode) { it.startTrace(traceKey, properties) }
    }

    override suspend fun stopTrace(
        traceKey: String,
        properties: Map<String, Any>?,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode,
    ) {
        forEachProvider(providerKey, dispatchMode) { it.stopTrace(traceKey, properties) }
    }

    override suspend fun cancelTrace(
        traceKey: String,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode,
    ) {
        forEachProvider(providerKey, dispatchMode) { it.cancelTrace(traceKey) }
    }

    override suspend fun startNetworkTrace(
        trace: NetworkTraceStart,
        providerKey: String?,
    ) {
        forEachProvider(providerKey, ProviderDispatchMode.LIVE_SPANS_ONLY) {
            it.startNetworkTrace(trace)
        }
    }

    override suspend fun stopNetworkTrace(
        trace: NetworkTraceStop,
        providerKey: String?,
    ) {
        forEachProvider(providerKey, ProviderDispatchMode.LIVE_SPANS_ONLY) {
            it.stopNetworkTrace(trace)
        }
    }

    override suspend fun cancelNetworkTrace(
        requestId: String,
        providerKey: String?,
    ) {
        forEachProvider(providerKey, ProviderDispatchMode.LIVE_SPANS_ONLY) {
            it.cancelNetworkTrace(requestId)
        }
    }

    /**
     * Iterates over providers matching [key] (or all when `null`) and [dispatchMode].
     * Inline to avoid lambda allocation and allow suspend calls inside the block.
     */
    private inline fun forEachProvider(
        key: String?,
        dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
        action: (MonitorProvider) -> Unit,
    ) {
        for (provider in providers) {
            val matchesKey = key == null || provider.key == key
            if (matchesKey && matchesDispatchMode(provider, dispatchMode)) {
                action(provider)
            }
        }
    }

    private fun matchesDispatchMode(
        provider: MonitorProvider,
        dispatchMode: ProviderDispatchMode,
    ): Boolean =
        when (dispatchMode) {
            ProviderDispatchMode.ALL -> true
            ProviderDispatchMode.LIVE_SPANS_ONLY -> provider.supportsLiveSpans
            ProviderDispatchMode.POST_HOC_ONLY -> !provider.supportsLiveSpans
        }
}
