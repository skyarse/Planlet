package io.github.skyarse.planlet.caldav

import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

data class DigestChallenge(
    val realm: String,
    val nonce: String,
    val qop: String,
    val algorithm: String,
    val opaque: String,
    val stale: Boolean
)

class DavAuthSession(
    private val username: String,
    private val password: String
) {
    private val random = SecureRandom()
    private var digestChallenge: DigestChallenge? = null
    private var useBasic: Boolean = false
    private var nonceCount: Int = 0

    @Synchronized
    fun initialHeader(method: String, url: String): String? {
        val challenge = digestChallenge
        if (challenge != null) {
            return buildDigestHeader(challenge, method, url)
        }
        return if (useBasic) basicHeader() else null
    }

    @Synchronized
    fun respondToChallenge(
        wwwAuthenticateHeaders: List<String>,
        method: String,
        url: String
    ): String? {
        val challenges = parseChallenges(wwwAuthenticateHeaders)
        val digest = selectDigest(challenges)
        if (digest != null) {
            digestChallenge = digest
            useBasic = false
            nonceCount = 0
            return buildDigestHeader(digest, method, url)
        }
        val basic = challenges.any { it.scheme.equals("Basic", ignoreCase = true) }
        if (basic) {
            digestChallenge = null
            useBasic = true
            return basicHeader()
        }
        return null
    }

    fun basicHeader(): String {
        val raw = "$username:$password".toByteArray(StandardCharsets.UTF_8)
        return "Basic " + Base64.getEncoder().encodeToString(raw)
    }

    private fun buildDigestHeader(challenge: DigestChallenge, method: String, url: String): String {
        val uri = URI(url)
        val path = (uri.rawPath ?: "/").ifEmpty { "/" } + (uri.rawQuery?.let { "?$it" } ?: "")
        val digestAlg = when (challenge.algorithm.uppercase(Locale.US)) {
            "MD5", "MD5-SESS", "" -> "MD5"
            "SHA-256", "SHA-256-SESS" -> "SHA-256"
            "SHA-512-256", "SHA-512-256-SESS" -> "SHA-512/256"
            else -> throw IllegalArgumentException("Unsupported Digest algorithm: ${challenge.algorithm}")
        }
        val sess = challenge.algorithm.uppercase(Locale.US).endsWith("-SESS")
        val qop = selectQop(challenge.qop)
        var ha1 = hashHex(digestAlg, "$username:${challenge.realm}:$password")
        val cnonceBytes = ByteArray(12)
        random.nextBytes(cnonceBytes)
        val cnonce = hex(cnonceBytes)
        if (sess) {
            ha1 = hashHex(digestAlg, "$ha1:${challenge.nonce}:$cnonce")
        }
        val ha2 = hashHex(digestAlg, "$method:$path")
        val nc = String.format(Locale.US, "%08x", ++nonceCount)
        val response = if (qop.isEmpty()) {
            hashHex(digestAlg, "$ha1:${challenge.nonce}:$ha2")
        } else {
            hashHex(digestAlg, "$ha1:${challenge.nonce}:$nc:$cnonce:$qop:$ha2")
        }
        val sb = StringBuilder("Digest ")
        sb.append("username=\"").append(quote(username)).append('"')
        sb.append(", realm=\"").append(quote(challenge.realm)).append('"')
        sb.append(", nonce=\"").append(quote(challenge.nonce)).append('"')
        sb.append(", uri=\"").append(quote(path)).append('"')
        sb.append(", response=\"").append(response).append('"')
        if (challenge.algorithm.isNotEmpty()) {
            sb.append(", algorithm=").append(challenge.algorithm)
        }
        if (challenge.opaque.isNotEmpty()) {
            sb.append(", opaque=\"").append(quote(challenge.opaque)).append('"')
        }
        if (qop.isNotEmpty()) {
            sb.append(", qop=").append(qop)
            sb.append(", nc=").append(nc)
            sb.append(", cnonce=\"").append(cnonce).append('"')
        }
        return sb.toString()
    }

    companion object {
        internal data class RawChallenge(
            val scheme: String,
            val params: Map<String, String>
        )

        internal fun parseChallenges(headers: List<String>): List<RawChallenge> {
            val result = mutableListOf<RawChallenge>()
            for (header in headers) {
                parseHeader(header, result)
            }
            return result
        }

        private fun parseHeader(header: String, out: MutableList<RawChallenge>) {
            var i = 0
            val len = header.length
            while (i < len) {
                while (i < len && (header[i] == ' ' || header[i] == ',')) i++
                if (i >= len) break
                val schemeStart = i
                while (i < len && header[i] != ' ' && header[i] != ',' && header[i] != '=') i++
                val scheme = header.substring(schemeStart, i)
                val params = LinkedHashMap<String, String>()
                while (i < len) {
                    while (i < len && (header[i] == ' ' || header[i] == ',')) i++
                    if (i >= len) break
                    val save = i
                    val keyStart = i
                    while (i < len && header[i] != '=' && header[i] != ' ' && header[i] != ',') i++
                    val keyEnd = i
                    while (i < len && header[i] == ' ') i++
                    if (i >= len || header[i] != '=') {
                        i = save
                        break
                    }
                    val key = header.substring(keyStart, keyEnd).lowercase(Locale.US)
                    i++ // skip '='
                    while (i < len && header[i] == ' ') i++
                    val value = if (i < len && header[i] == '"') {
                        i++
                        val sb = StringBuilder()
                        while (i < len && header[i] != '"') {
                            if (header[i] == '\\' && i + 1 < len) i++
                            sb.append(header[i++])
                        }
                        if (i < len && header[i] == '"') i++
                        sb.toString()
                    } else {
                        val valStart = i
                        while (i < len && header[i] != ',' && header[i] != ' ') i++
                        header.substring(valStart, i)
                    }
                    params[key] = value
                }
                if (scheme.isNotEmpty()) {
                    out.add(RawChallenge(scheme, params))
                }
            }
        }

        private fun selectDigest(challenges: List<RawChallenge>): DigestChallenge? {
            var best: DigestChallenge? = null
            var bestRank = -1
            for (c in challenges) {
                if (!c.scheme.equals("Digest", ignoreCase = true)) continue
                val realm = c.params["realm"] ?: continue
                val nonce = c.params["nonce"] ?: continue
                val alg = c.params["algorithm"] ?: "MD5"
                val qop = c.params["qop"] ?: ""
                if (qop.isNotEmpty() && selectQop(qop).isEmpty()) continue
                val rank = when (alg.uppercase(Locale.US)) {
                    "SHA-512-256", "SHA-512-256-SESS" -> if (isAlgorithmAvailable("SHA-512/256")) 3 else -1
                    "SHA-256", "SHA-256-SESS" -> if (isAlgorithmAvailable("SHA-256")) 2 else -1
                    "MD5", "MD5-SESS", "" -> if (isAlgorithmAvailable("MD5")) 1 else -1
                    else -> -1
                }
                if (rank > bestRank) {
                    bestRank = rank
                    best = DigestChallenge(
                        realm = realm,
                        nonce = nonce,
                        qop = qop,
                        algorithm = alg,
                        opaque = c.params["opaque"] ?: "",
                        stale = c.params["stale"].equals("true", ignoreCase = true)
                    )
                }
            }
            return best
        }

        private fun selectQop(qop: String): String {
            if (qop.isBlank()) return ""
            for (part in qop.split(',')) {
                if (part.trim().equals("auth", ignoreCase = true)) return "auth"
            }
            return ""
        }

        private fun isAlgorithmAvailable(algorithm: String): Boolean = try {
            MessageDigest.getInstance(algorithm)
            true
        } catch (_: Exception) {
            false
        }

        private fun hashHex(algorithm: String, text: String): String =
            hex(MessageDigest.getInstance(algorithm).digest(text.toByteArray(StandardCharsets.UTF_8)))

        private fun hex(bytes: ByteArray): String {
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) {
                sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xff))
            }
            return sb.toString()
        }

        private fun quote(s: String): String =
            s.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}
