package es.joshluq.monitorkit.domain.usecase

import es.joshluq.foundationkit.usecase.NoneOutput
import es.joshluq.foundationkit.usecase.UseCase
import es.joshluq.foundationkit.usecase.UseCaseInput
import es.joshluq.monitorkit.domain.model.ProviderDispatchMode
import es.joshluq.monitorkit.domain.repository.MonitorRepository

internal data class StartTraceInput(
    val traceKey: String,
    val properties: Map<String, Any>? = null,
    val providerKey: String? = null,
    val dispatchMode: ProviderDispatchMode = ProviderDispatchMode.ALL,
) : UseCaseInput

internal class StartTraceUseCase(
    private val repository: MonitorRepository,
) : UseCase<StartTraceInput, NoneOutput> {
    override suspend fun invoke(input: StartTraceInput): Result<NoneOutput> =
        runCatching {
            repository.startTrace(
                traceKey = input.traceKey,
                properties = input.properties,
                providerKey = input.providerKey,
                dispatchMode = input.dispatchMode,
            )
            NoneOutput
        }
}
