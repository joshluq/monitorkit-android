package es.joshluq.monitorkit.sdk.sanitizer

/**
 * Structured output of [UrlSanitizer.sanitizeDetailed].
 *
 * @property sanitizedUrl RFC-3986 compliant URL with query/fragment removed and dynamic segments redacted.
 * @property matchedPattern The configured wildcard pattern that matched the URL, or `null` if none matched.
 */
internal data class SanitizedUrlResult(
    val sanitizedUrl: String,
    val matchedPattern: String? = null,
)

/**
 * Utility class responsible for sanitizing URLs before they are reported.
 * Prevents sensitive data (credentials, query tokens, PII, numeric IDs, UUIDs) from leaking
 * while keeping the resulting URI valid according to RFC-3986 (`scheme://host[:port]/path`).
 */
internal class UrlSanitizer {
    private data class PatternEntry(
        val originalPattern: String,
        val regex: Regex,
    )

    private data class PatternMatchInfo(
        val matchedPattern: String,
        val pathWithRedactedWildcards: String,
    )

    @Volatile
    private var compiledPatterns: List<PatternEntry> = emptyList()

    private val originRegex = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://)([^/]+)")
    private val multiStarRegex = Regex("\\*{3,}")
    private val uuidRegex = Regex("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val digitsOnlyRegex = Regex("^\\d+$")
    private val numberSegmentRegex = Regex("(?<=/|^)\\d+(?=/|$)")

    /**
     * Configures the list of URL patterns to be used for route matching and wildcard redaction.
     *
     * Wildcards supported:
     * - `*`: Matches a single path segment (e.g., "users/`*`/profile").
     * - `**`: Matches any prefix or suffix across segments (e.g., "api/v1/`**`").
     *
     * @param patterns List of URL or path patterns.
     */
    fun configurePatterns(patterns: List<String>) {
        compiledPatterns =
            patterns.map { pattern ->
                val normalizedPattern = pattern.replace(multiStarRegex, "**")
                val escaped =
                    buildString {
                        for (ch in normalizedPattern) {
                            when (ch) {
                                '*', '/' -> {
                                    append(ch)
                                }

                                '.', '?', '+', '^', '$', '(', ')', '[', ']', '{', '}', '|', '\\' -> {
                                    append('\\')
                                    append(ch)
                                }

                                else -> {
                                    append(ch)
                                }
                            }
                        }
                    }
                val regexString =
                    escaped
                        .replace("**", "##DOUBLE_WILD##")
                        .replace("*", "##SINGLE_WILD##")
                        .replace("##DOUBLE_WILD##", "(?:.*)")
                        .replace("##SINGLE_WILD##", "([^/]+)")

                PatternEntry(pattern, Regex("^$regexString$"))
            }
    }

    /**
     * Sanitizes a raw URL or path and returns only the RFC-3986 safe sanitized URL string.
     *
     * @param url The raw URL or relative path.
     * @return The sanitized URL with credentials, query, fragment, and dynamic segments removed.
     */
    fun sanitize(url: String): String = sanitizeDetailed(url).sanitizedUrl

    /**
     * Sanitizes a raw URL or path, returning both the RFC-3986 safe URL and any matched pattern.
     *
     * @param rawUrl The raw URL or relative path.
     * @return [SanitizedUrlResult] containing the sanitized URL and optional matched pattern.
     */
    fun sanitizeDetailed(rawUrl: String): SanitizedUrlResult {
        val cleanUrl = stripQueryAndFragment(rawUrl)
        val originMatch = originRegex.find(cleanUrl)
        val rawOrigin = originMatch?.value.orEmpty()
        val safeOrigin = sanitizeOriginAuthority(originMatch)
        val rawPath = if (rawOrigin.isNotEmpty()) cleanUrl.substring(rawOrigin.length) else cleanUrl
        val safeCleanUrl = safeOrigin + rawPath

        val patternMatch = matchConfiguredPatterns(safeCleanUrl, safeOrigin, rawPath)
        val workingPath = patternMatch?.pathWithRedactedWildcards ?: rawPath
        val sanitizedPath = redactDynamicSegments(workingPath)

        return SanitizedUrlResult(
            sanitizedUrl = safeOrigin + sanitizedPath,
            matchedPattern = patternMatch?.matchedPattern,
        )
    }

    private fun sanitizeOriginAuthority(originMatch: MatchResult?): String {
        if (originMatch == null) return ""
        val schemePrefix = originMatch.groupValues[1]
        val authority = originMatch.groupValues[2]
        val atIndex = authority.lastIndexOf('@')
        val hostPort = if (atIndex >= 0) authority.substring(atIndex + 1) else authority
        return schemePrefix + hostPort
    }

    private fun stripQueryAndFragment(rawUrl: String): String {
        val queryIdx = rawUrl.indexOf('?')
        val fragmentIdx = rawUrl.indexOf('#')
        val cutIdx =
            when {
                queryIdx >= 0 && fragmentIdx >= 0 -> minOf(queryIdx, fragmentIdx)
                queryIdx >= 0 -> queryIdx
                fragmentIdx >= 0 -> fragmentIdx
                else -> -1
            }
        return if (cutIdx >= 0) rawUrl.substring(0, cutIdx) else rawUrl
    }

    private fun matchConfiguredPatterns(
        cleanUrl: String,
        origin: String,
        rawPath: String,
    ): PatternMatchInfo? {
        val patterns = compiledPatterns
        if (patterns.isEmpty()) return null

        for (entry in patterns) {
            val matched = tryMatchEntry(entry, cleanUrl, origin, rawPath)
            if (matched != null) return matched
        }
        return null
    }

    private fun tryMatchEntry(
        entry: PatternEntry,
        cleanUrl: String,
        origin: String,
        rawPath: String,
    ): PatternMatchInfo? {
        val fullMatch = entry.regex.matchEntire(cleanUrl)
        if (fullMatch != null) {
            val updatedPath = applyCapturedReplacements(rawPath, fullMatch, origin.length)
            return PatternMatchInfo(entry.originalPattern, updatedPath)
        }

        if (origin.isNotEmpty() && rawPath.isNotEmpty()) {
            val rawPathMatch = entry.regex.matchEntire(rawPath)
            if (rawPathMatch != null) {
                val updatedPath = applyCapturedReplacements(rawPath, rawPathMatch, 0)
                return PatternMatchInfo(entry.originalPattern, updatedPath)
            }
        }

        val trimmedPath = rawPath.trimStart('/')
        val leadingSlashes = rawPath.length - trimmedPath.length
        if (leadingSlashes > 0) {
            val trimmedMatch = entry.regex.matchEntire(trimmedPath)
            if (trimmedMatch != null) {
                val prefix = rawPath.substring(0, leadingSlashes)
                val updatedTrimmed = applyCapturedReplacements(trimmedPath, trimmedMatch, 0)
                return PatternMatchInfo(entry.originalPattern, prefix + updatedTrimmed)
            }
        } else if (origin.isEmpty() && rawPath.isNotEmpty()) {
            val slashPrefixedMatch = entry.regex.matchEntire("/$rawPath")
            if (slashPrefixedMatch != null) {
                val updatedPath = applyCapturedReplacements(rawPath, slashPrefixedMatch, 1)
                return PatternMatchInfo(entry.originalPattern, updatedPath)
            }
        }
        return null
    }

    private fun applyCapturedReplacements(
        targetPath: String,
        matchResult: MatchResult,
        pathStartOffset: Int,
    ): String {
        val groups = matchResult.groups
        if (groups.size <= 1) return targetPath

        val replacements = mutableListOf<Pair<IntRange, String>>()
        for (groupIndex in 1 until groups.size) {
            val group = groups[groupIndex] ?: continue
            val relativeStart = group.range.first - pathStartOffset
            val relativeEnd = group.range.last - pathStartOffset
            if (relativeStart >= 0 && relativeEnd < targetPath.length) {
                replacements.add((relativeStart..relativeEnd) to classifySegmentToken(group.value))
            }
        }
        if (replacements.isEmpty()) return targetPath

        val builder = StringBuilder(targetPath)
        for (i in replacements.indices.reversed()) {
            val (range, token) = replacements[i]
            builder.replace(range.first, range.last + 1, token)
        }
        return builder.toString()
    }

    private fun classifySegmentToken(segment: String): String =
        when {
            uuidRegex.matches(segment) -> TOKEN_UUID
            digitsOnlyRegex.matches(segment) -> TOKEN_ID
            else -> TOKEN_PARAM
        }

    private fun redactDynamicSegments(path: String): String {
        if (path.isEmpty()) return path
        val hasHyphen = path.contains('-')
        val hasDigit = containsDigits(path)
        if (!hasHyphen && !hasDigit) return path

        val afterUuid = if (hasHyphen) path.replace(uuidRegex, TOKEN_UUID) else path
        return if (hasDigit) afterUuid.replace(numberSegmentRegex, TOKEN_ID) else afterUuid
    }

    private fun containsDigits(value: String): Boolean {
        for (ch in value) {
            if (ch.isDigit()) return true
        }
        return false
    }

    internal companion object {
        const val TOKEN_UUID = "_uuid_"
        const val TOKEN_ID = "_id_"
        const val TOKEN_PARAM = "_param_"
    }
}
