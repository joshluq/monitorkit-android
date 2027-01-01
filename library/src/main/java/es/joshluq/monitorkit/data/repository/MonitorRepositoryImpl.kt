package es.joshluq.monitorkit.data.repository

import es.joshluq.monitorkit.data.datasource.MonitorDataSource
import es.joshluq.monitorkit.data.provider.MonitorProvider
import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import es.joshluq.monitorkit.domain.repository.MonitorRepository

/**
 * Implementation of [MonitorRepository].
 * Acts as a bridge between the domain layer and the data sources.
 */
internal class MonitorRepositoryImpl(
    private val dataSource: MonitorDataSource,
) : MonitorRepository {
    override fun addProvider(provider: MonitorProvider) {
        dataSource.addProvider(provider)
    }

    override fun removeProvider(providerKey: String) {
        dataSource.removeProvider(providerKey)
    }

    override suspend fun trackEvent(
        event: MonitorEvent,
        providerKey: String?,
    ) {
        dataSource.trackEvent(event, providerKey)
    }

    override suspend fun trackMetric(
        metric: PerformanceMetric,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode,
    ) {
        dataSource.trackMetric(metric, providerKey, dispatchMode)
    }

    override fun setAttribute(
        key: String,
        value: String,
        providerKey: String?,
    ) {
        dataSource.setAttribute(key, value, providerKey)
    }

    override fun setAttributes(
        attributes: Map<String, String>,
        providerKey: String?,
    ) {
        dataSource.setAttributes(attributes, providerKey)
    }

    override fun removeAttribute(
        key: String,
        providerKey: String?,
    ) {
        dataSource.removeAttribute(key, providerKey)
    }

    override fun removeAttributes(
        keys: List<String>,
        providerKey: String?,
    ) {
        dataSource.removeAttributes(keys, providerKey)
    }

    override suspend fun startTrace(
        traceKey: String,
        properties: Map<String, Any>?,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode,
    ) {
        dataSource.startTrace(traceKey, properties, providerKey, dispatchMode)
    }

    override suspend fun stopTrace(
        traceKey: String,
        properties: Map<String, Any>?,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode,
    ) {
        dataSource.stopTrace(traceKey, properties, providerKey, dispatchMode)
    }

    override suspend fun cancelTrace(
        traceKey: String,
        providerKey: String?,
        dispatchMode: ProviderDispatchMode,
    ) {
        dataSource.cancelTrace(traceKey, providerKey, dispatchMode)
    }

    override suspend fun startNetworkTrace(
        trace: NetworkTraceStart,
        providerKey: String?,
    ) {
        dataSource.startNetworkTrace(trace, providerKey)
    }

    override suspend fun stopNetworkTrace(
        trace: NetworkTraceStop,
        providerKey: String?,
    ) {
        dataSource.stopNetworkTrace(trace, providerKey)
    }

    override suspend fun cancelNetworkTrace(
        requestId: String,
        providerKey: String?,
    ) {
        dataSource.cancelNetworkTrace(requestId, providerKey)
    }
}
