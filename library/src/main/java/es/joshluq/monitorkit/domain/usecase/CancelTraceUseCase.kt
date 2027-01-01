package es.joshluq.monitorkit.domain.usecase

import es.joshluq.foundationkit.usecase.NoneOutput
import es.joshluq.foundationkit.usecase.UseCase
import es.joshluq.foundationkit.usecase.UseCaseInput
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import es.joshluq.monitorkit.domain.repository.MonitorRepository

internal data class CancelTraceInput(
    val traceKey: String,
    val providerKey: String? = null,
    val dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
) : UseCaseInput

internal class CancelTraceUseCase(
    private val repository: MonitorRepository,
) : UseCase<CancelTraceInput, NoneOutput> {
    override suspend fun invoke(input: CancelTraceInput): Result<NoneOutput> =
        runCatching {
            repository.cancelTrace(input.traceKey, input.providerKey, input.dispatchMode)
            NoneOutput
        }
}
