package com.shinibourne.dutchman.data.logs

/** Strips keys, tokens and links from a log line before it leaves the app. */
object LogRedactor {
    const val MASK = "[redacted]"

    private val url = Regex("""\b(https?)://([^\s/?#"'<>\\]+)([^\s"'<>]*)""", RegexOption.IGNORE_CASE)
    private val encodedUrl = Regex("""\b(https?)%3A%2F%2F[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val authorization = Regex("""(authorization["']?\s*[:=]\s*).+""", RegexOption.IGNORE_CASE)
    private val bearer = Regex("""\b(bearer\s+)[A-Za-z0-9._~+/=-]{8,}""", RegexOption.IGNORE_CASE)
    private val parameter = Regex("""((?:token|api[_-]?key)=)[^&\s"',;)\]}]+""", RegexOption.IGNORE_CASE)
    private val field =
        Regex("""((?:token|api[_-]?key)["']\s*[:=]\s*["']|x-api-key\s*:\s*)[^"'\s,}]+""", RegexOption.IGNORE_CASE)
    private val streamPath = Regex("""(/stream/)(?!movie/|series/)[^\s/?#"'<>]+""")

    /** The mobile country and network codes Android prints with the screen configuration. */
    private val carrier = Regex("""\b\d{3}mcc(?:\d{1,3}mnc)?""")

    /** [secrets] are exact values (the app's own keys) removed wherever they appear. */
    fun redact(line: String, secrets: List<String> = emptyList()): String {
        var out = line
        for (secret in secrets) if (secret.length >= 6) out = out.replace(secret, MASK)
        // JSON writes "https:\/\/".
        if ("\\/" in out) out = out.replace("\\/", "/")
        out = authorization.replace(out) { it.groupValues[1] + MASK }
        // Down to scheme and host: no user info, port, path or query.
        out = url.replace(out) {
            "${it.groupValues[1]}://${it.groupValues[2].substringAfterLast('@').substringBefore(':')}"
        }
        out = encodedUrl.replace(out) { "${it.groupValues[1]}://$MASK" }
        out = bearer.replace(out) { it.groupValues[1] + MASK }
        out = parameter.replace(out) { it.groupValues[1] + MASK }
        out = field.replace(out) { it.groupValues[1] + MASK }
        out = carrier.replace(out, MASK)
        return streamPath.replace(out) { it.groupValues[1] + MASK }
    }
}
