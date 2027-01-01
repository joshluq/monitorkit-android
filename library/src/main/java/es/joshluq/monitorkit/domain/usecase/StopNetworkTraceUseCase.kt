package es.joshluq.monitorkit.domain.usecase

import es.joshluq.foundationkit.usecase.NoneOutput
import es.joshluq.foundationkit.usecase.UseCase
import es.joshluq.foundationkit.usecase.UseCaseInput
import es.joshluq.monitorkit.domain.model.NetworkTraceStop
import es.joshluq.monitorkit.domain.repository.MonitorRepository

internal data class StopNetworkTraceInput(
    val trace: NetworkTraceStop,
    val providerKey: String? = null,
) : UseCaseInput

internal class StopNetworkTraceUseCase(
    private val repository: MonitorRepository,
) : UseCase<StopNetworkTraceInput, NoneOutput> {
    override suspend fun invoke(input: StopNetworkTraceInput): Result<NoneOutput> =
        runCatching {
            repository.stopNetworkTrace(input.trace, input.providerKey)
            NoneOutput
        }
}
