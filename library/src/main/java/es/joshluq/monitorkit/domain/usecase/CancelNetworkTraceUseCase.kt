package es.joshluq.monitorkit.domain.usecase

import es.joshluq.foundationkit.usecase.NoneOutput
import es.joshluq.foundationkit.usecase.UseCase
import es.joshluq.foundationkit.usecase.UseCaseInput
import es.joshluq.monitorkit.domain.repository.MonitorRepository

internal data class CancelNetworkTraceInput(
    val requestId: String,
    val providerKey: String? = null,
) : UseCaseInput

internal class CancelNetworkTraceUseCase(
    private val repository: MonitorRepository,
) : UseCase<CancelNetworkTraceInput, NoneOutput> {
    override suspend fun invoke(input: CancelNetworkTraceInput): Result<NoneOutput> =
        runCatching {
            repository.cancelNetworkTrace(input.requestId, input.providerKey)
            NoneOutput
        }
}
