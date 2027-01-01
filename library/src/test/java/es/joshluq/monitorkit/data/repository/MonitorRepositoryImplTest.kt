package es.joshluq.monitorkit.data.repository

import es.joshluq.monitorkit.data.datasource.MonitorDataSource
import es.joshluq.monitorkit.data.provider.MonitorProvider
import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test

@Suppress("TooManyFunctions")
class MonitorRepositoryImplTest {
    private lateinit var repository: MonitorRepositoryImpl
    private val dataSource = mockk<MonitorDataSource>()

    @Before
    fun setUp() {
        repository = MonitorRepositoryImpl(dataSource)
    }

    @Test
    fun `addProvider should delegate to dataSource`() {
        val provider = mockk<MonitorProvider>()
        every { dataSource.addProvider(any()) } returns Unit
        repository.addProvider(provider)
        verify(exactly = 1) { dataSource.addProvider(provider) }
    }

    @Test
    fun `removeProvider should delegate to dataSource`() {
        val key = "key"
        every { dataSource.removeProvider(any()) } returns Unit
        repository.removeProvider(key)
        verify(exactly = 1) { dataSource.removeProvider(key) }
    }

    @Test
    fun `trackEvent with and without provider key should delegate to dataSource`() =
        runTest {
            val event = MonitorEvent("test")
            coEvery { dataSource.trackEvent(any(), any()) } returns Unit

            repository.trackEvent(event, "key")
            repository.trackEvent(event)

            coVerify(exactly = 1) { dataSource.trackEvent(event, "key") }
            coVerify(exactly = 1) { dataSource.trackEvent(event, null) }
        }

    @Test
    fun `trackMetric should delegate metric providerKey and dispatchMode to dataSource`() =
        runTest {
            val metric = PerformanceMetric.ScreenLoad("login", 100L)
            coEvery { dataSource.trackMetric(any(), any(), any()) } returns Unit

            repository.trackMetric(metric, "key", ProviderDispatchMode.POST_HOC_ONLY)
            repository.trackMetric(metric)

            coVerify(exactly = 1) {
                dataSource.trackMetric(metric, "key", ProviderDispatchMode.POST_HOC_ONLY)
            }
            coVerify(exactly = 1) {
                dataSource.trackMetric(metric, null, ProviderDispatchMode.ALL)
            }
        }

    @Test
    fun `setAttribute and setAttributes should delegate to dataSource`() {
        val attrs = mapOf("a" to "1")
        every { dataSource.setAttribute(any(), any(), any()) } returns Unit
        every { dataSource.setAttributes(any(), any()) } returns Unit

        repository.setAttribute("k", "v", "key")
        repository.setAttribute("k", "v")
        repository.setAttributes(attrs, "key")
        repository.setAttributes(attrs)

        verify(exactly = 1) { dataSource.setAttribute("k", "v", "key") }
        verify(exactly = 1) { dataSource.setAttribute("k", "v", null) }
        verify(exactly = 1) { dataSource.setAttributes(attrs, "key") }
        verify(exactly = 1) { dataSource.setAttributes(attrs, null) }
    }

    @Test
    fun `removeAttribute and removeAttributes should delegate to dataSource`() {
        val keys = listOf("a")
        every { dataSource.removeAttribute(any(), any()) } returns Unit
        every { dataSource.removeAttributes(any(), any()) } returns Unit

        repository.removeAttribute("k", "key")
        repository.removeAttribute("k")
        repository.removeAttributes(keys, "key")
        repository.removeAttributes(keys)

        verify(exactly = 1) { dataSource.removeAttribute("k", "key") }
        verify(exactly = 1) { dataSource.removeAttribute("k", null) }
        verify(exactly = 1) { dataSource.removeAttributes(keys, "key") }
        verify(exactly = 1) { dataSource.removeAttributes(keys, null) }
    }

    @Test
    fun `startTrace stopTrace and cancelTrace should delegate with dispatchMode`() =
        runTest {
            coEvery { dataSource.startTrace(any(), any(), any(), any()) } returns Unit
            coEvery { dataSource.stopTrace(any(), any(), any(), any()) } returns Unit
            coEvery { dataSource.cancelTrace(any(), any(), any()) } returns Unit

            repository.startTrace("t", null, "key", ProviderDispatchMode.LIVE_SPANS_ONLY)
            repository.startTrace("t")
            repository.stopTrace("t", null, "key", ProviderDispatchMode.LIVE_SPANS_ONLY)
            repository.stopTrace("t")
            repository.cancelTrace("t", "key", ProviderDispatchMode.LIVE_SPANS_ONLY)
            repository.cancelTrace("t")

            coVerify(exactly = 1) {
                dataSource.startTrace("t", null, "key", ProviderDispatchMode.LIVE_SPANS_ONLY)
            }
            coVerify(exactly = 1) { dataSource.startTrace("t", null, null, ProviderDispatchMode.ALL) }
            coVerify(exactly = 1) {
                dataSource.stopTrace("t", null, "key", ProviderDispatchMode.LIVE_SPANS_ONLY)
            }
            coVerify(exactly = 1) { dataSource.stopTrace("t", null, null, ProviderDispatchMode.ALL) }
            coVerify(exactly = 1) {
                dataSource.cancelTrace("t", "key", ProviderDispatchMode.LIVE_SPANS_ONLY)
            }
            coVerify(exactly = 1) { dataSource.cancelTrace("t", null, ProviderDispatchMode.ALL) }
        }

    @Test
    fun `startNetworkTrace stopNetworkTrace and cancelNetworkTrace should delegate to dataSource`() =
        runTest {
            val start = NetworkTraceStart(requestId = "net_1", url = "https://example.com", method = "GET")
            val stop = NetworkTraceStop(requestId = "net_1", statusCode = 204)
            coEvery { dataSource.startNetworkTrace(any(), any()) } returns Unit
            coEvery { dataSource.stopNetworkTrace(any(), any()) } returns Unit
            coEvery { dataSource.cancelNetworkTrace(any(), any()) } returns Unit

            repository.startNetworkTrace(start, "firebase")
            repository.startNetworkTrace(start)
            repository.stopNetworkTrace(stop, "firebase")
            repository.stopNetworkTrace(stop)
            repository.cancelNetworkTrace("net_1", "firebase")
            repository.cancelNetworkTrace("net_1")

            coVerify(exactly = 1) { dataSource.startNetworkTrace(start, "firebase") }
            coVerify(exactly = 1) { dataSource.startNetworkTrace(start, null) }
            coVerify(exactly = 1) { dataSource.stopNetworkTrace(stop, "firebase") }
            coVerify(exactly = 1) { dataSource.stopNetworkTrace(stop, null) }
            coVerify(exactly = 1) { dataSource.cancelNetworkTrace("net_1", "firebase") }
            coVerify(exactly = 1) { dataSource.cancelNetworkTrace("net_1", null) }
        }
}
