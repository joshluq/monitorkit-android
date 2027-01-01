package es.joshluq.monitorkit.domain.usecase

import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import es.joshluq.monitorkit.domain.repository.MonitorRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

class StartTraceUseCaseTest {
    private val repository = mockk<MonitorRepository>()
    private val useCase = StartTraceUseCase(repository)

    @Test
    fun `invoke should call repository startTrace with default dispatchMode`() =
        runTest {
            val key = "trace"
            val props = mapOf("a" to 1)
            val input = StartTraceInput(key, props)
            coEvery { repository.startTrace(any(), any(), any(), any()) } returns Unit

            useCase(input)

            coVerify(exactly = 1) {
                repository.startTrace(key, props, null, ProviderDispatchMode.ALL)
            }
        }

    @Test
    fun `invoke should forward explicit LIVE_SPANS_ONLY dispatchMode`() =
        runTest {
            val input =
                StartTraceInput(
                    traceKey = "live_trace",
                    properties = null,
                    providerKey = "firebase",
                    dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                )
            coEvery { repository.startTrace(any(), any(), any(), any()) } returns Unit

            useCase(input)

            coVerify(exactly = 1) {
                repository.startTrace("live_trace", null, "firebase", ProviderDispatchMode.LIVE_SPANS_ONLY)
            }
        }
}
