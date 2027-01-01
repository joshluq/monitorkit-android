package es.joshluq.monitorkit.domain.model

/**
 * Internal routing selector controlling which subset of registered providers
 * receives a trace signal or post-hoc performance metric.
 */
internal enum class ProviderDispatchMode {
    /** Dispatches the operation to all matching providers regardless of span mode. */
    ALL,

    /** Dispatches the operation exclusively to providers with `supportsLiveSpans == true`. */
    LIVE_SPANS_ONLY,

    /** Dispatches the operation exclusively to providers with `supportsLiveSpans == false`. */
    POST_HOC_ONLY,
}
