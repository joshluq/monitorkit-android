package es.joshluq.monitorkit.sdk.sanitizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class UrlSanitizerTest {
    private lateinit var sanitizer: UrlSanitizer

    @Before
    fun setUp() {
        sanitizer = UrlSanitizer()
    }

    @Test
    fun `AC-06 - sanitizeDetailed should preserve scheme and host strip query and fragment and expose matchedPattern`() {
        sanitizer.configurePatterns(listOf("**/functions/v1/api/stations/**"))
        val rawUrl = "https://xyz.supabase.co/functions/v1/api/stations/42?token=eyJSecret&email=user@mail.com#top"

        val result = sanitizer.sanitizeDetailed(rawUrl)

        assertEquals("https://xyz.supabase.co/functions/v1/api/stations/_id_", result.sanitizedUrl)
        assertEquals("**/functions/v1/api/stations/**", result.matchedPattern)
    }

    @Test
    fun `AC-06 - sanitizeDetailed should redact single-segment wildcard non-numeric parameter as _param_`() {
        sanitizer.configurePatterns(listOf("**/users/*/profile"))
        val rawUrl = "https://api.example.com/users/uid_abc_123/profile?email=a@b.com"

        val result = sanitizer.sanitizeDetailed(rawUrl)

        assertEquals("https://api.example.com/users/_param_/profile", result.sanitizedUrl)
        assertEquals("**/users/*/profile", result.matchedPattern)
    }

    @Test
    fun `sanitizeDetailed should match leading-slash and non-leading-slash relative patterns on full and relative URLs`() {
        sanitizer.configurePatterns(listOf("/auth/verify/*", "api/users/*/profile"))

        val leadingOnFull = sanitizer.sanitizeDetailed("https://api.example.com/auth/verify/magic_tok_xyz?redirect=1")
        val leadingOnRelativeNoSlash = sanitizer.sanitizeDetailed("auth/verify/magic_tok_xyz")
        val relativeResult = sanitizer.sanitizeDetailed("api/users/12345/profile?foo=bar")
        val fullUrlResult = sanitizer.sanitizeDetailed("https://api.example.com/api/users/12345/profile?foo=bar")

        assertEquals("https://api.example.com/auth/verify/_param_", leadingOnFull.sanitizedUrl)
        assertEquals("/auth/verify/*", leadingOnFull.matchedPattern)
        assertEquals("auth/verify/_param_", leadingOnRelativeNoSlash.sanitizedUrl)
        assertEquals("/auth/verify/*", leadingOnRelativeNoSlash.matchedPattern)
        assertEquals("api/users/_id_/profile", relativeResult.sanitizedUrl)
        assertEquals("api/users/*/profile", relativeResult.matchedPattern)
        assertEquals("https://api.example.com/api/users/_id_/profile", fullUrlResult.sanitizedUrl)
        assertEquals("api/users/*/profile", fullUrlResult.matchedPattern)
    }

    @Test
    fun `sanitizeDetailed should strip RFC-3986 userinfo credentials from authority`() {
        sanitizer.configurePatterns(listOf("/users/*/profile"))
        val rawUrl = "https://admin:super_secret_pw@api.example.com:8443/users/josh_luq/profile?token=1"

        val result = sanitizer.sanitizeDetailed(rawUrl)

        assertEquals("https://api.example.com:8443/users/_param_/profile", result.sanitizedUrl)
        assertEquals("/users/*/profile", result.matchedPattern)
    }

    @Test
    fun `sanitizeDetailed should redact hex-only UUIDs containing no decimal digits`() {
        sanitizer.configurePatterns(listOf("**/files/**"))
        val hexOnlyUuid = "deadbeef-cafe-babe-face-abcdefabcdef"

        val result = sanitizer.sanitizeDetailed("https://api.example.com/files/$hexOnlyUuid/download")

        assertEquals("https://api.example.com/files/_uuid_/download", result.sanitizedUrl)
        assertEquals("**/files/**", result.matchedPattern)
    }

    @Test
    fun `sanitizeDetailed should classify UUID captured by single-segment wildcard as _uuid_`() {
        sanitizer.configurePatterns(listOf("api/documents/*/metadata"))
        val uuid = "123e4567-e89b-12d3-a456-426614174000"

        val result = sanitizer.sanitizeDetailed("https://api.example.com/api/documents/$uuid/metadata")

        assertEquals("https://api.example.com/api/documents/_uuid_/metadata", result.sanitizedUrl)
        assertEquals("api/documents/*/metadata", result.matchedPattern)
    }

    @Test
    fun `sanitize should redact numeric IDs and UUIDs while preserving port and versioned path segments`() {
        sanitizer.configurePatterns(emptyList())
        val uuid = "123e4567-e89b-12d3-a456-426614174000"
        val rawUrl = "https://api.example.com:8443/v2/users/101/documents/$uuid?apiKey=secret#section"

        val result = sanitizer.sanitizeDetailed(rawUrl)

        assertEquals("https://api.example.com:8443/v2/users/_id_/documents/_uuid_", result.sanitizedUrl)
        assertNull(result.matchedPattern)
        assertEquals(result.sanitizedUrl, sanitizer.sanitize(rawUrl))
    }

    @Test
    fun `sanitize should strip fragment when no query string is present`() {
        sanitizer.configurePatterns(listOf("auth/***"))
        val rawUrl = "auth/v1/login/callback#access_token=jwt_secret"

        val result = sanitizer.sanitizeDetailed(rawUrl)

        assertEquals("auth/v1/login/callback", result.sanitizedUrl)
        assertEquals("auth/***", result.matchedPattern)
    }

    @Test
    fun `sanitize should return clean URL untouched when no pattern matches and no dynamic IDs exist`() {
        sanitizer.configurePatterns(emptyList())
        val rawUrl = "https://api.example.com/api/config/settings"

        val result = sanitizer.sanitizeDetailed(rawUrl)

        assertEquals("https://api.example.com/api/config/settings", result.sanitizedUrl)
        assertNull(result.matchedPattern)
    }
}
