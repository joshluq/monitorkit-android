package es.joshluq.monitorkit.domain.usecase

import es.joshluq.monitorkit.domain.repository.MonitorRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class CancelNetworkTraceUseCaseTest {
    private val repository = mockk<MonitorRepository>()
    private val useCase = CancelNetworkTraceUseCase(repository)

    @Test
    fun `invoke should delegate cancelNetworkTrace to repository and succeed`() =
        runTest {
            coEvery { repository.cancelNetworkTrace(any(), any()) } returns Unit

            val result = useCase(CancelNetworkTraceInput("net_42", "firebase"))

            assertTrue(result.isSuccess)
            coVerify(exactly = 1) { repository.cancelNetworkTrace("net_42", "firebase") }
        }
}
