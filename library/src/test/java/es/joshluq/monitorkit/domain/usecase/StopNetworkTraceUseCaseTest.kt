package es.joshluq.monitorkit.domain.usecase

import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.repository.MonitorRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class StopNetworkTraceUseCaseTest {
    private val repository = mockk<MonitorRepository>()
    private val useCase = StopNetworkTraceUseCase(repository)

    @Test
    fun `invoke should delegate stopNetworkTrace to repository and succeed`() =
        runTest {
            val trace =
                NetworkTraceStop(
                    requestId = "net_1",
                    statusCode = 200,
                    responsePayloadBytes = 512L,
                    responseContentType = "application/json",
                )
            coEvery { repository.stopNetworkTrace(any(), any()) } returns Unit

            val result = useCase(StopNetworkTraceInput(trace))

            assertTrue(result.isSuccess)
            coVerify(exactly = 1) { repository.stopNetworkTrace(trace, null) }
        }
}
