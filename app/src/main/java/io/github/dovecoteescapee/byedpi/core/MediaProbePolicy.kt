package io.github.dovecoteescapee.byedpi.core

/** HTTP reachability is not proof of video playback or an authenticated voice session. */
object MediaProbePolicy {
    fun readStatusLine(input: java.io.InputStream, beforeRead: () -> Unit = {}): String? =
        readLine(input, 512, beforeRead)

    private fun readLine(input: java.io.InputStream, limit: Int, beforeRead: () -> Unit): String? {
        val line = StringBuilder()
        repeat(limit) {
            beforeRead()
            val ch = input.read()
            if (ch < 0) return null
            if (ch == 10) return line.toString().removeSuffix("\r")
            if (ch !in 32..126 && ch != 13) return null
            line.append(ch.toChar())
        }
        return null
    }

    /**
     * Reads the rest of the response until [minBytes] have arrived. A stalled
     * stream ends in a timeout thrown by [beforeRead] or the socket itself.
     */
    fun readAtLeast(input: java.io.InputStream, minBytes: Int, beforeRead: () -> Unit = {}): Boolean {
        if (minBytes <= 0) return true
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (total < minBytes) {
            beforeRead()
            val read = input.read(buffer, 0, minOf(buffer.size, minBytes - total))
            if (read <= 0) return false
            total += read
        }
        return true
    }

    /** Bounded HTTP/1.x framing; headers and chunk metadata never count as payload. */
    fun readBodyAtLeast(input: java.io.InputStream, minBytes: Int, beforeRead: () -> Unit = {}): Boolean {
        if (minBytes <= 0) return true
        var headerBytes = 0
        var contentLength: Long? = null
        var chunked = false
        var ended = false
        repeat(64) {
            if (!ended) {
                val line = readLine(input, 8 * 1024, beforeRead) ?: return false
                headerBytes += line.length + 2
                if (headerBytes > 32 * 1024) return false
                if (line.isEmpty()) ended = true
                else {
                    val colon = line.indexOf(':')
                    if (colon <= 0) return false
                    val name = line.substring(0, colon).lowercase(java.util.Locale.ROOT)
                    val value = line.substring(colon + 1).trim()
                    when (name) {
                        "content-length" -> {
                            val parsed = value.toLongOrNull()?.takeIf { it >= 0 } ?: return false
                            if (contentLength != null && contentLength != parsed) return false
                            contentLength = parsed
                        }
                        "transfer-encoding" -> {
                            if (!value.equals("chunked", ignoreCase = true) || chunked) return false
                            chunked = true
                        }
                        "content-encoding" -> if (!value.equals("identity", ignoreCase = true)) return false
                    }
                }
            }
        }
        if (!ended || chunked && contentLength != null) return false
        if (!chunked) return (contentLength == null || contentLength!! >= minBytes) &&
            readAtLeast(input, minBytes, beforeRead)
        var received = 0
        // Even a peer sending many tiny chunks has a finite work budget.
        repeat(minBytes + 1) {
            val line = readStatusLine(input, beforeRead) ?: return false
            val size = line.substringBefore(';').trim().toLongOrNull(16)?.takeIf { it >= 0 } ?: return false
            if (size == 0L) return false
            val needed = minOf(size, (minBytes - received).toLong()).toInt()
            if (!readAtLeast(input, needed, beforeRead)) return false
            received += needed
            if (received >= minBytes) return true
            beforeRead()
            if (input.read() != 13) return false
            beforeRead()
            if (input.read() != 10) return false
        }
        return false
    }

    const val GOAL_KEY = "strategy_probe_goal"
    const val STREAM_PROBE_BYTES = 64 * 1024
    const val PROBE_DEADLINE_MS = 12_000L
    const val STREAM_PROBE_DEADLINE_MS = 15_000L

    enum class Goal(val id: String, val required: Set<String>, val requireUdp: Boolean) {
        All("all", setOf("youtube-core", "youtube-media", "youtube-stream", "discord-core", "discord-gateway"), true),
        Video("video", setOf("youtube-core", "youtube-media", "youtube-stream"), false),
        Voice("voice", setOf("discord-core", "discord-gateway"), true);
        companion object {
            fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: All
        }
    }

    /**
     * [minBytes] > 0 tests sustained response payload, not just TLS/HTTP headers.
     * It does not confirm real video playback or identify a provider's DPI rules.
     */
    data class Target(
        val host: String,
        val product: String,
        val path: String,
        val allowNotFound: Boolean = false,
        val minBytes: Int = 0,
    ) {
        val deadlineMs: Long
            get() = if (minBytes > 0) STREAM_PROBE_DEADLINE_MS else PROBE_DEADLINE_MS
    }

    val targets = listOf(
        Target("discord.com", "discord-core", "/api/v10/gateway"),
        Target("gateway.discord.gg", "discord-gateway", "/", allowNotFound = true),
        Target("www.youtube.com", "youtube-core", "/generate_204"),
        Target("redirector.googlevideo.com", "youtube-media", "/report_mapping"),
        // A bounded page download tests sustained HTTPS, not a media CDN session.
        Target("www.youtube.com", "youtube-stream", "/", minBytes = STREAM_PROBE_BYTES),
    )

    fun acceptsStatus(line: String, allowNotFound: Boolean = false): Boolean {
        val match = Regex("^HTTP/1\\.[01] ([0-9]{3})(?: .*)?$").matchEntire(line) ?: return false
        val status = match.groupValues[1].toInt()
        // Redirects may be captive portals or block pages, not service reachability.
        return status in 200..299 || (allowNotFound && status == 404)
    }
}
