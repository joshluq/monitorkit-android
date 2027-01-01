package es.joshluq.monitorkit.domain.usecase

import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import es.joshluq.monitorkit.domain.repository.MonitorRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

class CancelTraceUseCaseTest {
    private val repository = mockk<MonitorRepository>()
    private val useCase = CancelTraceUseCase(repository)

    @Test
    fun `invoke should call repository cancelTrace with default dispatchMode`() =
        runTest {
            val key = "trace"
            val input = CancelTraceInput(key)
            coEvery { repository.cancelTrace(any(), any(), any()) } returns Unit

            useCase(input)

            coVerify(exactly = 1) {
                repository.cancelTrace(key, null, ProviderDispatchMode.ALL)
            }
        }

    @Test
    fun `invoke should forward explicit LIVE_SPANS_ONLY dispatchMode`() =
        runTest {
            val input =
                CancelTraceInput(
                    traceKey = "live_trace",
                    providerKey = "firebase",
                    dispatchMode = ProviderDispatchMode.LIVE_SPANS_ONLY,
                )
            coEvery { repository.cancelTrace(any(), any(), any()) } returns Unit

            useCase(input)

            coVerify(exactly = 1) {
                repository.cancelTrace("live_trace", "firebase", ProviderDispatchMode.LIVE_SPANS_ONLY)
            }
        }
}
