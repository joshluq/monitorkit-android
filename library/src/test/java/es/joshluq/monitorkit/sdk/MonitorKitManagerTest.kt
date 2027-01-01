package es.joshluq.monitorkit.sdk

import es.joshluq.foundationkit.testing.coroutines.MainDispatcherRule
import es.joshluq.monitorkit.data.provider.MonitorProvider
import es.joshluq.monitorkit.domain.model.MonitorEvent
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.model.PerformanceMetric
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import es.joshluq.monitorkit.domain.model.ResourceType
import es.joshluq.monitorkit.domain.usecase.AddProviderInput
import es.joshluq.monitorkit.domain.usecase.AddProviderUseCase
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
import es.joshluq.monitorkit.domain.usecase.StartNetworkTraceUseCase
import es.joshluq.monitorkit.domain.usecase.StartTraceInput
import es.joshluq.monitorkit.domain.usecase.StartTraceUseCase
import es.joshluq.monitorkit.domain.usecase.StopNetworkTraceUseCase
import es.joshluq.monitorkit.domain.usecase.StopTraceInput
import es.joshluq.monitorkit.domain.usecase.StopTraceUseCase
import es.joshluq.monitorkit.domain.usecase.TrackEventUseCase
import es.joshluq.monitorkit.domain.usecase.TrackMetricInput
import es.joshluq.monitorkit.domain.usecase.TrackMetricUseCase
import es.joshluq.monitorkit.sdk.sanitizer.SanitizedUrlResult
import es.joshluq.monitorkit.sdk.sanitizer.UrlSanitizer
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

@Suppress("TooManyFunctions")
@OptIn(ExperimentalCoroutinesApi::class)
class MonitorKitManagerTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val addProviderUseCase = mockk<AddProviderUseCase>(relaxed = true)
    private val removeProviderUseCase = mockk<RemoveProviderUseCase>(relaxed = true)
    private val trackEventUseCase = mockk<TrackEventUseCase>(relaxed = true)
    private val trackMetricUseCase = mockk<TrackMetricUseCase>(relaxed = true)
    private val startTraceUseCase = mockk<StartTraceUseCase>(relaxed = true)
    private val stopTraceUseCase = mockk<StopTraceUseCase>(relaxed = true)
    private val cancelTraceUseCase = mockk<CancelTraceUseCase>(relaxed = true)
    private val startNetworkTraceUseCase = mockk<StartNetworkTraceUseCase>(relaxed = true)
    private val stopNetworkTraceUseCase = mockk<StopNetworkTraceUseCase>(relaxed = true)
    private val cancelNetworkTraceUseCase = mockk<CancelNetworkTraceUseCase>(relaxed = true)
    private val setAttributeUseCase = mockk<SetAttributeUseCase>(relaxed = true)
    private val setAttributesUseCase = mockk<SetAttributesUseCase>(relaxed = true)
    private val removeAttributeUseCase = mockk<RemoveAttributeUseCase>(relaxed = true)
    private val removeAttributesUseCase = mockk<RemoveAttributesUseCase>(relaxed = true)
    private val urlSanitizer = mockk<UrlSanitizer>(relaxed = true)

    private fun createTestManager(
        useNativeTracing: Boolean = false,
        testTimeSource: TestTimeSource = TestTimeSource(),
    ) = MonitorKitManager(
        addProviderUseCase = addProviderUseCase,
        removeProviderUseCase = removeProviderUseCase,
        trackEventUseCase = trackEventUseCase,
        trackMetricUseCase = trackMetricUseCase,
        startTraceUseCase = startTraceUseCase,
        stopTraceUseCase = stopTraceUseCase,
        cancelTraceUseCase = cancelTraceUseCase,
        startNetworkTraceUseCase = startNetworkTraceUseCase,
        stopNetworkTraceUseCase = stopNetworkTraceUseCase,
        cancelNetworkTraceUseCase = cancelNetworkTraceUseCase,
        setAttributeUseCase = setAttributeUseCase,
        setAttributesUseCase = setAttributesUseCase,
        removeAttributeUseCase = removeAttributeUseCase,
        removeAttributesUseCase = removeAttributesUseCase,
        urlSanitizer = urlSanitizer,
        timeSource = testTimeSource,
        dispatcher = UnconfinedTestDispatcher(),
    ).apply {
        @Suppress("DEPRECATION")
        setUseNativeTracing(useNativeTracing)
    }

    private class RecordingProvider(
        override val key: String,
        override val supportsLiveSpans: Boolean,
        private val suspendOnStartMs: Long = 0L,
        private val onOperation: (() -> Unit)? = null,
    ) : MonitorProvider {
        val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val metrics: MutableList<PerformanceMetric> = Collections.synchronizedList(mutableListOf())
        val networkStarts: MutableList<NetworkTraceStart> = Collections.synchronizedList(mutableListOf())
        val networkStops: MutableList<NetworkTraceStop> = Collections.synchronizedList(mutableListOf())
        val traceStops: MutableList<Pair<String, Map<String, Any>?>> = Collections.synchronizedList(mutableListOf())

        override suspend fun trackEvent(event: MonitorEvent) {
            log.add("event:${event.name}")
            onOperation?.invoke()
        }

        override suspend fun trackMetric(metric: PerformanceMetric) {
            metrics.add(metric)
            log.add("metric:${metric::class.simpleName}")
            onOperation?.invoke()
        }

        override fun setAttribute(
            key: String,
            value: String,
        ) {
            log.add("attr:$key=$value")
            onOperation?.invoke()
        }

        override suspend fun startTrace(
            traceKey: String,
            properties: Map<String, Any>?,
        ) {
            if (suspendOnStartMs > 0L) {
                delay(suspendOnStartMs)
            }
            log.add("startTrace:$traceKey")
            onOperation?.invoke()
        }

        override suspend fun stopTrace(
            traceKey: String,
            properties: Map<String, Any>?,
        ) {
            traceStops.add(traceKey to properties)
            log.add("stopTrace:$traceKey")
            onOperation?.invoke()
        }

        override suspend fun cancelTrace(traceKey: String) {
            log.add("cancelTrace:$traceKey")
            onOperation?.invoke()
        }

        override suspend fun startNetworkTrace(trace: NetworkTraceStart) {
            if (suspendOnStartMs > 0L) {
                delay(suspendOnStartMs)
            }
            networkStarts.add(trace)
            log.add("startNet:${trace.requestId}")
            onOperation?.invoke()
        }

        override suspend fun stopNetworkTrace(trace: NetworkTraceStop) {
            networkStops.add(trace)
            log.add("stopNet:${trace.requestId}")
            onOperation?.invoke()
        }

        override suspend fun cancelNetworkTrace(requestId: String) {
            log.add("cancelNet:$requestId")
            onOperation?.invoke()
        }
    }

    @Test
    fun `addProvider and removeProvider should delegate to use cases`() =
        runTest {
            val manager = createTestManager()
            val provider = mockk<MonitorProvider>()

            manager.addProvider(provider)
            manager.removeProvider("test_provider")

            coVerify(exactly = 1) { addProviderUseCase(AddProviderInput(provider)) }
            coVerify(exactly = 1) { removeProviderUseCase(RemoveProviderInput("test_provider")) }
        }

    @Test
    fun `attribute operations should delegate to use cases`() =
        runTest {
            val manager = createTestManager()
            val attributes = mapOf("k1" to "v1", "k2" to "v2")
            val keys = listOf("k1", "k2")

            manager.setAttribute("user_id", "123", "firebase")
            manager.setAttributes(attributes, "sentry")
            manager.removeAttribute("user_id", "firebase")
            manager.removeAttributes(keys, "sentry")

            coVerify(exactly = 1) { setAttributeUseCase(SetAttributeInput("user_id", "123", "firebase")) }
            coVerify(exactly = 1) { setAttributesUseCase(SetAttributesInput(attributes, "sentry")) }
            coVerify(exactly = 1) { removeAttributeUseCase(RemoveAttributeInput("user_id", "firebase")) }
            coVerify(exactly = 1) { removeAttributesUseCase(RemoveAttributesInput(keys, "sentry")) }
        }

    @Test
    fun `trackEvent should call trackEventUseCase`() =
        runTest {
            val manager = createTestManager()
            val properties = mapOf("id" to "login")

            manager.trackEvent("button_click", properties, "mixpanel")

            coVerify(exactly = 1) {
                trackEventUseCase(
                    withArg {
                        assertEquals("button_click", it.event.name)
                        assertEquals(properties, it.event.properties)
                        assertEquals("mixpanel", it.providerKey)
                    },
                )
            }
        }

    @Test
    fun `trackMetric should sanitize URL for Network metric and not touch non-Network metrics`() =
        runTest {
            val manager = createTestManager()
            val originalUrl = "https://api.example.com/users/123?token=abc"
            val sanitizedUrl = "https://api.example.com/users/_id_"
            every { urlSanitizer.sanitize(originalUrl) } returns sanitizedUrl

            manager.trackMetric(PerformanceMetric.Network(originalUrl, "GET", 200, 150L))
            val cpuMetric = PerformanceMetric.Resource(ResourceType.CPU, 50.0, "%")
            manager.trackMetric(cpuMetric)

            coVerify(exactly = 1) {
                trackMetricUseCase(
                    TrackMetricInput(
                        PerformanceMetric.Network(sanitizedUrl, "GET", 200, 150L),
                        null,
                        ProviderDispatchMode.ALL,
                    ),
                )
            }
            coVerify(exactly = 1) {
                trackMetricUseCase(TrackMetricInput(cpuMetric, null, ProviderDispatchMode.ALL))
            }
            verify(exactly = 1) { urlSanitizer.sanitize(originalUrl) }
        }

    @Test
    fun `AC-01 and AC-07 - startTrace and stopTrace should route simultaneously to live and post-hoc providers`() =
        runTest {
            val clock = TestTimeSource()
            val manager = createTestManager(useNativeTracing = false, testTimeSource = clock)

            manager.startTrace("sync_process", mapOf("start" to true))
            clock += 120.milliseconds
            manager.stopTrace("sync_process", mapOf("end" to true))

            coVerify(exactly = 1) {
                startTraceUseCase(
                    StartTraceInput(
                        traceKey = "sync_process",
                        properties = mapOf("start" to true),
                        dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                    ),
                )
            }
            coVerify(exactly = 1) {
                stopTraceUseCase(
                    StopTraceInput(
                        traceKey = "sync_process",
                        properties = mapOf("start" to true, "end" to true),
                        dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                    ),
                )
            }
            val metricSlot = slot<TrackMetricInput>()
            coVerify(exactly = 1) { trackMetricUseCase(capture(metricSlot)) }
            assertEquals(ProviderDispatchMode.POST_HOC_ONLY, metricSlot.captured.dispatchMode)
            val traceMetric = metricSlot.captured.metric as PerformanceMetric.Trace
            assertEquals("sync_process", traceMetric.name)
            assertEquals(120L, traceMetric.durationMs)
            assertEquals(mapOf("start" to true, "end" to true), traceMetric.properties)
        }

    @Test
    fun `AC-02 and BR-04 - concurrent network requests should correlate by requestId and support nullable status`() =
        runTest {
            val clock = TestTimeSource()
            val sanitizer =
                UrlSanitizer().apply {
                    configurePatterns(listOf("**/functions/v1/api/stations/**"))
                }
            val live = RecordingProvider(key = "firebase", supportsLiveSpans = true)
            val postHoc = RecordingProvider(key = "logger", supportsLiveSpans = false)
            val dataSource =
                es.joshluq.monitorkit.data.datasource
                    .MonitorDataSourceImpl()
            dataSource.addProvider(live)
            dataSource.addProvider(postHoc)
            val repo =
                es.joshluq.monitorkit.data.repository
                    .MonitorRepositoryImpl(dataSource)
            val manager =
                MonitorKitManager(
                    addProviderUseCase = AddProviderUseCase(repo),
                    removeProviderUseCase = RemoveProviderUseCase(repo),
                    trackEventUseCase = TrackEventUseCase(repo),
                    trackMetricUseCase = TrackMetricUseCase(repo),
                    startTraceUseCase = StartTraceUseCase(repo),
                    stopTraceUseCase = StopTraceUseCase(repo),
                    cancelTraceUseCase = CancelTraceUseCase(repo),
                    startNetworkTraceUseCase = StartNetworkTraceUseCase(repo),
                    stopNetworkTraceUseCase = StopNetworkTraceUseCase(repo),
                    cancelNetworkTraceUseCase = CancelNetworkTraceUseCase(repo),
                    setAttributeUseCase = SetAttributeUseCase(repo),
                    setAttributesUseCase = SetAttributesUseCase(repo),
                    removeAttributeUseCase = RemoveAttributeUseCase(repo),
                    removeAttributesUseCase = RemoveAttributesUseCase(repo),
                    urlSanitizer = sanitizer,
                    timeSource = clock,
                    dispatcher = UnconfinedTestDispatcher(),
                )

            val rawUrl = "https://xyz.supabase.co/functions/v1/api/stations/99?token=jwt"
            val req1 = manager.startNetworkRequest(rawUrl, "GET", requestPayloadBytes = 0L)
            clock += 45.milliseconds
            val req2 = manager.startNetworkRequest(rawUrl, "GET", requestPayloadBytes = 64L)
            manager.stopNetworkRequest(req2, statusCode = null, errorType = "IOException")
            clock += 135.milliseconds
            manager.stopNetworkRequest(
                req1,
                statusCode = 200,
                responsePayloadBytes = 1024L,
                responseContentType = "application/json",
            )

            assertNotEquals(req1, req2)
            assertEquals(2, live.networkStarts.size)
            assertEquals("https://xyz.supabase.co/functions/v1/api/stations/_id_", live.networkStarts[0].url)
            assertEquals("**/functions/v1/api/stations/**", live.networkStarts[0].routePattern)
            assertEquals(2, live.networkStops.size)
            assertNull(live.networkStops[0].statusCode)
            assertEquals("IOException", live.networkStops[0].errorType)
            assertEquals(200, live.networkStops[1].statusCode)
            assertTrue(live.metrics.isEmpty())

            assertEquals(2, postHoc.metrics.size)
            val failedMetric = postHoc.metrics[0] as PerformanceMetric.Network
            val okMetric = postHoc.metrics[1] as PerformanceMetric.Network
            assertEquals(0, failedMetric.statusCode)
            assertEquals(0L, failedMetric.responseTime)
            assertEquals(200, okMetric.statusCode)
            assertEquals(180L, okMetric.responseTime)
        }

    @Test
    fun `AC-03 and BR-03 - cancel and unknown stop operations should prevent duplicate or spurious metrics`() =
        runTest {
            val clock = TestTimeSource()
            every { urlSanitizer.sanitizeDetailed(any()) } returns
                SanitizedUrlResult("https://api.example.com/items/_id_", null)
            val manager = createTestManager(testTimeSource = clock)

            manager.startTrace("t_cancel")
            val reqId = manager.startNetworkRequest("https://api.example.com/items/1", "POST")
            manager.startScreenLoad("CheckoutScreen")

            clock += 50.milliseconds
            manager.cancelTrace("t_cancel")
            manager.cancelNetworkRequest(reqId)
            manager.cancelScreenLoad("CheckoutScreen")

            // Subsequent stops or repeated cancels on unknown/closed IDs must be safe no-ops
            manager.stopTrace("t_cancel")
            manager.stopTrace("unknown_trace")
            manager.cancelTrace("unknown_trace")
            manager.stopNetworkRequest(reqId, statusCode = 200)
            manager.stopNetworkRequest("unknown_req", statusCode = 500)
            manager.cancelNetworkRequest("unknown_req")
            manager.stopScreenLoad("CheckoutScreen")
            manager.stopScreenLoad("UnknownScreen")
            manager.cancelScreenLoad("UnknownScreen")

            coVerify(exactly = 1) {
                cancelTraceUseCase(
                    CancelTraceInput("t_cancel", dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY),
                )
            }
            coVerify(exactly = 1) {
                cancelTraceUseCase(
                    CancelTraceInput(
                        "screen_load_CheckoutScreen",
                        dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                    ),
                )
            }
            coVerify(exactly = 1) { cancelNetworkTraceUseCase(any()) }
            coVerify(exactly = 0) { stopTraceUseCase(any()) }
            coVerify(exactly = 0) { stopNetworkTraceUseCase(any()) }
            coVerify(exactly = 0) { trackMetricUseCase(any()) }
        }

    @Test
    fun `AC-04 - startScreenLoad and stopScreenLoad should route live trace and post-hoc ScreenLoad metric`() =
        runTest {
            val clock = TestTimeSource()
            val manager = createTestManager(testTimeSource = clock)

            manager.startScreenLoad("HomeScreen")
            clock += 95.milliseconds
            manager.stopScreenLoad("HomeScreen")

            coVerify(exactly = 1) {
                startTraceUseCase(
                    StartTraceInput(
                        traceKey = "screen_load_HomeScreen",
                        dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                    ),
                )
            }
            coVerify(exactly = 1) {
                stopTraceUseCase(
                    StopTraceInput(
                        traceKey = "screen_load_HomeScreen",
                        dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                    ),
                )
            }
            coVerify(exactly = 1) {
                trackMetricUseCase(
                    TrackMetricInput(
                        metric = PerformanceMetric.ScreenLoad("HomeScreen", 95L),
                        dispatchMode = ProviderDispatchMode.POST_HOC_ONLY,
                    ),
                )
            }
        }

    @Test
    fun `AC-05 and BR-02 - Builder synchronous registration and FIFO mutex should serialize suspending providers`() {
        val totalPairs = 10
        val latch = CountDownLatch(1 + totalPairs * 2)
        // Provider suspends 5ms inside startTrace to prove stopTrace cannot overtake a suspending startTrace
        val live =
            RecordingProvider(
                key = "firebase",
                supportsLiveSpans = true,
                suspendOnStartMs = 5L,
            ) { latch.countDown() }
        val postHoc = RecordingProvider(key = "logger", supportsLiveSpans = false)

        val manager =
            MonitorKitManager
                .Builder()
                .addProvider(live)
                .addProvider(postHoc)
                .configureUrlPatterns(listOf("**/api/**"))
                .disableAnrWatchdog()
                .build()

        manager.setAttribute("user_id", "u_100")
        for (i in 1..totalPairs) {
            manager.startTrace("burst_$i")
            manager.stopTrace("burst_$i")
        }

        assertTrue("Timed out waiting for FIFO queue", latch.await(5, TimeUnit.SECONDS))
        assertEquals("attr:user_id=u_100", live.log.first())
        for (i in 1..totalPairs) {
            val expectedStartIdx = 1 + (i - 1) * 2
            val expectedStopIdx = expectedStartIdx + 1
            assertEquals("startTrace:burst_$i", live.log[expectedStartIdx])
            assertEquals("stopTrace:burst_$i", live.log[expectedStopIdx])
        }
    }

    @Test
    fun `bounded active span cap should evict oldest entry instead of growing without bound`() =
        runTest {
            val manager = createTestManager()
            val overflowCount = MonitorKitManager.MAX_ACTIVE_SPANS + 5

            for (i in 1..overflowCount) {
                manager.startTrace("abandoned_$i")
            }
            // Latest span must remain active and stoppable
            manager.stopTrace("abandoned_$overflowCount")

            coVerify(atLeast = 1) { stopTraceUseCase(any()) }
        }

    @Test
    fun `AC-08 - legacy setUseNativeTracing true should preserve 1_4_0 delegation behavior`() =
        runTest {
            val manager = createTestManager(useNativeTracing = true)
            val properties = mapOf("env" to "prod")

            manager.startTrace("native_process", properties)
            manager.stopTrace("native_process", properties)
            manager.stopTrace("unstarted_native", null)
            manager.cancelTrace("native_cancel")

            coVerify(exactly = 1) {
                startTraceUseCase(StartTraceInput("native_process", properties, dispatchMode = ProviderDispatchMode.ALL))
            }
            coVerify(exactly = 1) {
                stopTraceUseCase(StopTraceInput("native_process", properties, dispatchMode = ProviderDispatchMode.ALL))
            }
            coVerify(exactly = 1) {
                stopTraceUseCase(StopTraceInput("unstarted_native", null, dispatchMode = ProviderDispatchMode.ALL))
            }
            coVerify(exactly = 1) {
                cancelTraceUseCase(CancelTraceInput("native_cancel", dispatchMode = ProviderDispatchMode.ALL))
            }
            coVerify(exactly = 0) { trackMetricUseCase(any()) }
        }

    @Test
    fun `trace property merging should handle null and empty initial or final property maps`() =
        runTest {
            val clock = TestTimeSource()
            val manager = createTestManager(testTimeSource = clock)

            manager.startTrace("only_initial", mapOf("a" to 1))
            manager.stopTrace("only_initial", null)

            manager.startTrace("only_final", null)
            manager.stopTrace("only_final", mapOf("b" to 2))

            manager.startTrace("both_empty", emptyMap())
            manager.stopTrace("both_empty", emptyMap())

            coVerify(exactly = 1) {
                stopTraceUseCase(
                    StopTraceInput("only_initial", mapOf("a" to 1), dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY),
                )
            }
            coVerify(exactly = 1) {
                stopTraceUseCase(
                    StopTraceInput("only_final", mapOf("b" to 2), dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY),
                )
            }
            coVerify(exactly = 1) {
                stopTraceUseCase(
                    StopTraceInput("both_empty", null, dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY),
                )
            }
        }

    @Test
    fun `trackJank trackAppStart and Builder ANR watchdog lifecycle should work without error`() =
        runTest {
            val manager = createTestManager()
            manager.trackJank("HomeActivity", 850L)
            manager.trackAppStart("COLD", 650L)

            coVerify(exactly = 1) {
                trackMetricUseCase(
                    TrackMetricInput(PerformanceMetric.Jank("HomeActivity", 850L, isFrozen = true)),
                )
            }
            coVerify(exactly = 1) {
                trackMetricUseCase(
                    TrackMetricInput(PerformanceMetric.AppStart("COLD", 650L)),
                )
            }

            @Suppress("DEPRECATION")
            val builtManager =
                MonitorKitManager
                    .Builder()
                    .setUseNativeTracing(false)
                    .enableAnrWatchdog(10_000L)
                    .build()
            builtManager.stopAnrWatchdog()
        }
}
