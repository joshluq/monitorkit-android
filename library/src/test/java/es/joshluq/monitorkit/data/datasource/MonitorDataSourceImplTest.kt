package es.joshluq.monitorkit.data.datasource

import es.joshluq.monitorkit.data.provider.MonitorProvider
import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import es.joshluq.monitorkit.domain.model.ResourceType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@Suppress("TooManyFunctions")
class MonitorDataSourceImplTest {
    private lateinit var dataSource: MonitorDataSourceImpl
    private val postHocProvider = mockk<MonitorProvider>()
    private val liveProvider = mockk<MonitorProvider>()

    @Before
    fun setUp() {
        dataSource = MonitorDataSourceImpl()
        every { postHocProvider.key } returns "logger"
        every { postHocProvider.supportsLiveSpans } returns false
        every { liveProvider.key } returns "firebase"
        every { liveProvider.supportsLiveSpans } returns true
    }

    @Test
    fun `MonitorProvider default methods should be safe no-ops with supportsLiveSpans false`() =
        runTest {
            val defaultProvider =
                object : MonitorProvider {
                    override val key: String = "default"

                    override suspend fun trackEvent(event: MonitorEvent) = Unit

                    override suspend fun trackMetric(metric: PerformanceMetric) = Unit
                }

            assertFalse(defaultProvider.supportsLiveSpans)
            defaultProvider.setAttribute("k", "v")
            defaultProvider.setAttributes(mapOf("a" to "1"))
            defaultProvider.removeAttribute("k")
            defaultProvider.removeAttributes(listOf("a"))
            defaultProvider.startTrace("t", mapOf("p" to 1))
            defaultProvider.stopTrace("t", null)
            defaultProvider.cancelTrace("t")
            defaultProvider.startNetworkTrace(
                NetworkTraceStart(requestId = "r1", url = "https://example.com", method = "GET"),
            )
            defaultProvider.stopNetworkTrace(NetworkTraceStop(requestId = "r1", statusCode = 200))
            defaultProvider.cancelNetworkTrace("r1")
        }

    @Test
    fun `addProvider should add provider to the list`() =
        runTest {
            val event = MonitorEvent("test_event")
            dataSource.addProvider(postHocProvider)
            coEvery { postHocProvider.trackEvent(any()) } returns Unit

            dataSource.trackEvent(event)

            coVerify(exactly = 1) { postHocProvider.trackEvent(event) }
        }

    @Test
    fun `removeProvider should remove provider from the list`() =
        runTest {
            val event = MonitorEvent("test_event")
            dataSource.addProvider(postHocProvider)
            dataSource.addProvider(liveProvider)
            coEvery { postHocProvider.trackEvent(any()) } returns Unit
            coEvery { liveProvider.trackEvent(any()) } returns Unit

            dataSource.removeProvider("logger")
            dataSource.trackEvent(event)

            coVerify(exactly = 0) { postHocProvider.trackEvent(event) }
            coVerify(exactly = 1) { liveProvider.trackEvent(event) }
        }

    @Test
    fun `setAttribute should notify matching providers`() {
        dataSource.addProvider(postHocProvider)
        dataSource.addProvider(liveProvider)
        every { postHocProvider.setAttribute(any(), any()) } returns Unit
        every { liveProvider.setAttribute(any(), any()) } returns Unit

        dataSource.setAttribute("key", "value", "logger")

        verify(exactly = 1) { postHocProvider.setAttribute("key", "value") }
        verify(exactly = 0) { liveProvider.setAttribute(any(), any()) }
    }

    @Test
    fun `setAttributes should notify all providers when no key is specified`() {
        val attrs = mapOf("a" to "1", "b" to "2")
        dataSource.addProvider(postHocProvider)
        dataSource.addProvider(liveProvider)
        every { postHocProvider.setAttributes(any()) } returns Unit
        every { liveProvider.setAttributes(any()) } returns Unit

        dataSource.setAttributes(attrs)

        verify(exactly = 1) { postHocProvider.setAttributes(attrs) }
        verify(exactly = 1) { liveProvider.setAttributes(attrs) }
    }

    @Test
    fun `removeAttribute should notify all providers when no key is specified`() {
        dataSource.addProvider(postHocProvider)
        dataSource.addProvider(liveProvider)
        every { postHocProvider.removeAttribute(any()) } returns Unit
        every { liveProvider.removeAttribute(any()) } returns Unit

        dataSource.removeAttribute("key")

        verify(exactly = 1) { postHocProvider.removeAttribute("key") }
        verify(exactly = 1) { liveProvider.removeAttribute("key") }
    }

    @Test
    fun `removeAttributes should notify all providers when no key is specified`() {
        val keys = listOf("a", "b")
        dataSource.addProvider(postHocProvider)
        dataSource.addProvider(liveProvider)
        every { postHocProvider.removeAttributes(any()) } returns Unit
        every { liveProvider.removeAttributes(any()) } returns Unit

        dataSource.removeAttributes(keys)

        verify(exactly = 1) { postHocProvider.removeAttributes(keys) }
        verify(exactly = 1) { liveProvider.removeAttributes(keys) }
    }

    @Test
    fun `trackEvent should notify all providers when no key is specified`() =
        runTest {
            val event = MonitorEvent("test_event")
            dataSource.addProvider(postHocProvider)
            dataSource.addProvider(liveProvider)
            coEvery { postHocProvider.trackEvent(any()) } returns Unit
            coEvery { liveProvider.trackEvent(any()) } returns Unit

            dataSource.trackEvent(event)

            coVerify(exactly = 1) { postHocProvider.trackEvent(event) }
            coVerify(exactly = 1) { liveProvider.trackEvent(event) }
        }

    @Test
    fun `trackMetric with ALL should notify both live and post-hoc providers`() =
        runTest {
            val metric = PerformanceMetric.Resource(ResourceType.CPU, 50.0, "%")
            dataSource.addProvider(postHocProvider)
            dataSource.addProvider(liveProvider)
            coEvery { postHocProvider.trackMetric(any()) } returns Unit
            coEvery { liveProvider.trackMetric(any()) } returns Unit

            dataSource.trackMetric(metric, null, ProviderDispatchMode.ALL)

            coVerify(exactly = 1) { postHocProvider.trackMetric(metric) }
            coVerify(exactly = 1) { liveProvider.trackMetric(metric) }
        }

    @Test
    fun `trackMetric with POST_HOC_ONLY should exclude live providers`() =
        runTest {
            val metric = PerformanceMetric.Trace("sync", 120L)
            dataSource.addProvider(postHocProvider)
            dataSource.addProvider(liveProvider)
            coEvery { postHocProvider.trackMetric(any()) } returns Unit
            coEvery { liveProvider.trackMetric(any()) } returns Unit

            dataSource.trackMetric(metric, null, ProviderDispatchMode.POST_HOC_ONLY)

            coVerify(exactly = 1) { postHocProvider.trackMetric(metric) }
            coVerify(exactly = 0) { liveProvider.trackMetric(any()) }
        }

    @Test
    fun `startTrace stopTrace and cancelTrace with LIVE_SPANS_ONLY should exclude post-hoc providers`() =
        runTest {
            val props = mapOf("k" to 1)
            dataSource.addProvider(postHocProvider)
            dataSource.addProvider(liveProvider)
            coEvery { liveProvider.startTrace(any(), any()) } returns Unit
            coEvery { liveProvider.stopTrace(any(), any()) } returns Unit
            coEvery { liveProvider.cancelTrace(any()) } returns Unit

            dataSource.startTrace("t1", props, null, ProviderDispatchMode.LIVE_SPANS_ONLY)
            dataSource.stopTrace("t1", props, null, ProviderDispatchMode.LIVE_SPANS_ONLY)
            dataSource.cancelTrace("t1", null, ProviderDispatchMode.LIVE_SPANS_ONLY)

            coVerify(exactly = 1) { liveProvider.startTrace("t1", props) }
            coVerify(exactly = 1) { liveProvider.stopTrace("t1", props) }
            coVerify(exactly = 1) { liveProvider.cancelTrace("t1") }
            coVerify(exactly = 0) { postHocProvider.startTrace(any(), any()) }
            coVerify(exactly = 0) { postHocProvider.stopTrace(any(), any()) }
            coVerify(exactly = 0) { postHocProvider.cancelTrace(any()) }
        }

    @Test
    fun `startNetworkTrace stopNetworkTrace and cancelNetworkTrace should target live providers only`() =
        runTest {
            val start =
                NetworkTraceStart(
                    requestId = "net_1",
                    url = "https://api.example.com/stations/_id_",
                    routePattern = "**/stations/**",
                    method = "GET",
                )
            val stop = NetworkTraceStop(requestId = "net_1", statusCode = 200)
            dataSource.addProvider(postHocProvider)
            dataSource.addProvider(liveProvider)
            coEvery { liveProvider.startNetworkTrace(any()) } returns Unit
            coEvery { liveProvider.stopNetworkTrace(any()) } returns Unit
            coEvery { liveProvider.cancelNetworkTrace(any()) } returns Unit

            dataSource.startNetworkTrace(start)
            dataSource.stopNetworkTrace(stop)
            dataSource.cancelNetworkTrace("net_1")

            coVerify(exactly = 1) { liveProvider.startNetworkTrace(start) }
            coVerify(exactly = 1) { liveProvider.stopNetworkTrace(stop) }
            coVerify(exactly = 1) { liveProvider.cancelNetworkTrace("net_1") }
            coVerify(exactly = 0) { postHocProvider.startNetworkTrace(any()) }
            coVerify(exactly = 0) { postHocProvider.stopNetworkTrace(any()) }
            coVerify(exactly = 0) { postHocProvider.cancelNetworkTrace(any()) }
        }
}
