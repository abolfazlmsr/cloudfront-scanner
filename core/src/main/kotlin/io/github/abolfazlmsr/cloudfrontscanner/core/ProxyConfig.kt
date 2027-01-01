package io.github.abolfazlmsr.cloudfrontscanner.core

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * VLESS / Trojan share-link parsing for WebSocket transport.
 * Only the address (IP) is ever replaced; SNI, Host, path, UUID/password
 * and every other parameter are preserved byte-for-byte in meaning.
 * Secrets are never exposed through [redacted] / toString.
 */
data class ProxyConfig(
    val protocol: String, // vless | trojan
    val credential: String, // UUID or password — secret, never log
    val address: String,
    val port: Int,
    val security: String, // tls | none | reality (reality: WS test not applicable)
    val transport: String, // ws | tcp | grpc | ...
    val sni: String,
    val host: String,
    val path: String,
    val remark: String,
    val params: Map<String, String>,
) {
    val isWebSocket: Boolean get() = transport == "ws"
    val isTls: Boolean get() = security == "tls"
    val effectiveHost: String get() = host.ifBlank { sni }.ifBlank { address }
    val effectiveSni: String get() = sni.ifBlank { host }.ifBlank { address }

    fun withIp(ip: String): ProxyConfig = copy(address = ip)

    /** Rebuilds the share link with the current address. Contains the secret. */
    fun toShareLink(): String {
        val query = params.entries.joinToString("&") { (k, v) ->
            "${enc(k)}=${enc(v)}"
        }
        val authorityHost = if (address.contains(':')) "[$address]" else address
        val base = "$protocol://${enc(credential)}@$authorityHost:$port"
        val withQuery = if (query.isEmpty()) base else "$base?$query"
        return if (remark.isBlank()) withQuery else "$withQuery#${enc(remark)}"
    }

    /** Safe for logs/UI summaries: no credential, no full path query. */
    fun redacted(): String =
        "$protocol://***@$address:$port security=$security transport=$transport sni=$effectiveSni"

    override fun toString(): String = redacted()

    sealed interface Result {
        data class Ok(val config: ProxyConfig) : Result
        data class Invalid(val message: String) : Result
    }

    companion object {
        private fun enc(s: String): String =
            URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        private fun dec(s: String): String =
            try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }

        fun parse(link: String): Result {
            val trimmed = link.trim()
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd <= 0) return Result.Invalid("missing scheme")
            val protocol = trimmed.substring(0, schemeEnd).lowercase()
            if (protocol != "vless" && protocol != "trojan") {
                return Result.Invalid("only vless:// and trojan:// are supported")
            }
            var rest = trimmed.substring(schemeEnd + 3)
            var remark = ""
            val hash = rest.indexOf('#')
            if (hash >= 0) {
                remark = dec(rest.substring(hash + 1))
                rest = rest.substring(0, hash)
            }
            var query = ""
            val q = rest.indexOf('?')
            if (q >= 0) {
                query = rest.substring(q + 1)
                rest = rest.substring(0, q)
            }
            val at = rest.lastIndexOf('@')
            if (at <= 0) return Result.Invalid("missing credential")
            val credential = dec(rest.substring(0, at))
            val hostPort = rest.substring(at + 1).substringBefore('/')
            val (address, port) = parseHostPort(hostPort)
                ?: return Result.Invalid("bad address:port")
            if (port !in 1..65535) return Result.Invalid("bad port")
            if (protocol == "vless") {
                try { UUID.fromString(credential) }
                catch (_: Exception) { return Result.Invalid("VLESS credential is not a UUID") }
            } else if (credential.isBlank()) {
                return Result.Invalid("empty Trojan password")
            }
            val params = linkedMapOf<String, String>()
            if (query.isNotEmpty()) {
                for (pair in query.split('&')) {
                    if (pair.isEmpty()) continue
                    val eq = pair.indexOf('=')
                    if (eq < 0) params[dec(pair)] = ""
                    else params[dec(pair.substring(0, eq))] = dec(pair.substring(eq + 1))
                }
            }
            val transport = (params["type"] ?: "tcp").lowercase()
            val security = (params["security"] ?: if (protocol == "trojan") "tls" else "none").lowercase()
            // Preserve the original hostname as SNI/Host when the link
            // omits them, otherwise replacing the address with a candidate
            // IP would silently turn SNI/Host into that IP on export.
            val addressIsHostname = isValidHostname(address)
            val host = params["host"] ?: if (addressIsHostname) address else ""
            val sni = params["sni"] ?: params["peer"]
                ?: host.ifBlank { if (addressIsHostname) address else "" }
            val path = params["path"]?.ifBlank { "/" } ?: "/"
            if (sni.isNotBlank() && !isValidHostname(sni)) return Result.Invalid("bad sni")
            if (host.isNotBlank() && !isValidHostname(host.substringBefore(':'))) {
                return Result.Invalid("bad host")
            }
            return Result.Ok(
                ProxyConfig(protocol, credential, address, port, security, transport, sni, host, path, remark, params)
            )
        }

        private fun parseHostPort(text: String): Pair<String, Int>? {
            if (text.startsWith("[")) {
                val close = text.indexOf(']')
                if (close < 0) return null
                val addr = text.substring(1, close)
                val portPart = text.substring(close + 1)
                if (!portPart.startsWith(":")) return null
                val port = portPart.substring(1).toIntOrNull() ?: return null
                return addr to port
            }
            val colon = text.lastIndexOf(':')
            if (colon <= 0) return null
            val port = text.substring(colon + 1).toIntOrNull() ?: return null
            return text.substring(0, colon) to port
        }

        fun isValidHostname(name: String): Boolean {
            if (name.isEmpty() || name.length > 253) return false
            if (name == "cloudfront.net") return false // bare apex is not a distribution
            return name.split('.').all { label ->
                label.isNotEmpty() && label.length <= 63 &&
                    label.all { it.isLetterOrDigit() || it == '-' } &&
                    !label.startsWith('-') && !label.endsWith('-')
            } && name.contains('.')
        }
    }
}
