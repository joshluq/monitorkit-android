package es.joshluq.monitorkit.domain.usecase

import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.repository.MonitorRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class StartNetworkTraceUseCaseTest {
    private val repository = mockk<MonitorRepository>()
    private val useCase = StartNetworkTraceUseCase(repository)

    @Test
    fun `invoke should delegate startNetworkTrace to repository and succeed`() =
        runTest {
            val trace =
                NetworkTraceStart(
                    requestId = "net_1",
                    url = "https://api.example.com/stations/_id_",
                    routePattern = "**/stations/**",
                    method = "GET",
                    requestPayloadBytes = 128L,
                )
            coEvery { repository.startNetworkTrace(any(), any()) } returns Unit

            val result = useCase(StartNetworkTraceInput(trace, "firebase"))

            assertTrue(result.isSuccess)
            coVerify(exactly = 1) { repository.startNetworkTrace(trace, "firebase") }
        }
}
