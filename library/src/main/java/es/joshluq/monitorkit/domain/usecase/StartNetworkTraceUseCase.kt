package es.joshluq.monitorkit.domain.usecase

import es.joshluq.foundationkit.usecase.NoneOutput
import es.joshluq.foundationkit.usecase.UseCase
import es.joshluq.foundationkit.usecase.UseCaseInput
import es.joshluq.monitorkit.domain.model.NetworkTraceStart
import es.joshluq.monitorkit.domain.repository.MonitorRepository

internal data class StartNetworkTraceInput(
    val trace: NetworkTraceStart,
    val providerKey: String? = null,
) : UseCaseInput

internal class StartNetworkTraceUseCase(
    private val repository: MonitorRepository,
) : UseCase<StartNetworkTraceInput, NoneOutput> {
    override suspend fun invoke(input: StartNetworkTraceInput): Result<NoneOutput> =
        runCatching {
            repository.startNetworkTrace(input.trace, input.providerKey)
            NoneOutput
        }
}
