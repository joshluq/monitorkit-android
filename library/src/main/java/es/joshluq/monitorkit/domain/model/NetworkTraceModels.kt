package es.joshluq.monitorkit.domain.model

/**
 * Payload emitted to live-span providers when an HTTP network request starts.
 *
 * @property requestId Unique correlation identifier generated for this in-flight HTTP request.
 * @property url RFC-3986 compliant sanitized URL with query parameters and fragments removed.
 * @property routePattern Optional configured URL pattern matched during sanitization.
 * @property method HTTP method used for the request (e.g., "GET", "POST").
 * @property requestPayloadBytes Optional size of the outgoing request payload in bytes.
 */
data class NetworkTraceStart(
    val requestId: String,
    val url: String,
    val routePattern: String? = null,
    val method: String,
    val requestPayloadBytes: Long? = null,
)

/**
 * Payload emitted to live-span providers when an HTTP network request finishes or fails.
 *
 * @property requestId Unique correlation identifier returned when the request started.
 * @property statusCode HTTP response status code, or `null` if transport failed before receiving a response.
 * @property responsePayloadBytes Optional size of the incoming response payload in bytes.
 * @property responseContentType Optional MIME content type of the HTTP response.
 * @property errorType Optional error classification when a transport failure occurs (e.g., "IOException").
 */
data class NetworkTraceStop(
    val requestId: String,
    val statusCode: Int?,
    val responsePayloadBytes: Long? = null,
    val responseContentType: String? = null,
    val errorType: String? = null,
)
