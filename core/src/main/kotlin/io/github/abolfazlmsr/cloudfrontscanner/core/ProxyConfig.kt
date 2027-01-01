package io.github.abolfazlmsr.cloudfrontscanner.core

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

    fun withIp(ip: String): ProxyConfig =
        copy(address = ip.trim().removeSurrounding("[", "]"))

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
    fun redacted(): String {
        val shown = if (address.contains(':')) "[$address]" else address
        return "$protocol://***@$shown:$port security=$security " +
            "transport=$transport sni=$effectiveSni"
    }

    override fun toString(): String = redacted()

    sealed interface Result {
        data class Ok(val config: ProxyConfig) : Result
        data class Invalid(val message: String) : Result
    }

    companion object {
        private fun enc(s: String): String =
            URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** Percent-decoding only: '+' is a literal plus in share links,
         *  not a space (form decoding corrupted Trojan passwords). */
        private fun dec(s: String): String {
            if (!s.contains('%')) return s
            val bytes = java.io.ByteArrayOutputStream()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '%' && i + 2 < s.length) {
                    val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) {
                        bytes.write(hex); i += 3; continue
                    }
                }
                bytes.write(c.toString().toByteArray(Charsets.UTF_8)); i++
            }
            return String(bytes.toByteArray(), Charsets.UTF_8)
        }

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
            var credential = dec(rest.substring(0, at))
            val authority = rest.substring(at + 1)
            val slash = authority.indexOf('/')
            if (slash >= 0 && authority.substring(slash) != "/") {
                return Result.Invalid("unexpected path in authority; use path= parameter")
            }
            val hostPort = authority.substringBefore('/')
            val (address, port) = parseHostPort(hostPort)
                ?: return Result.Invalid("bad address:port")
            if (port !in 1..65535) return Result.Invalid("bad port")
            val addressIsIp = Cidr.parseAddress(address) != null
            if (!addressIsIp && !isValidHostname(address)) {
                return Result.Invalid("bad address")
            }
            if (protocol == "vless") {
                credential = try { UUID.fromString(credential).toString() }
                catch (_: Exception) {
                    return Result.Invalid("VLESS credential is not a UUID")
                }
            } else if (credential.isBlank()) {
                return Result.Invalid("empty Trojan password")
            }
            val params = linkedMapOf<String, String>()
            if (query.isNotEmpty()) {
                for (pair in query.split('&')) {
                    if (pair.isEmpty()) continue
                    val eq = pair.indexOf('=')
                    val rawKey = if (eq < 0) dec(pair) else dec(pair.substring(0, eq))
                    val key = rawKey.lowercase()
                    val value = if (eq < 0) "" else dec(pair.substring(eq + 1))
                    params[key] = if (key == "type" || key == "security") {
                        value.lowercase()
                    } else value
                }
            }
            val transport = (params["type"] ?: "tcp").lowercase()
            val security = (params["security"] ?: if (protocol == "trojan") "tls" else "none").lowercase()
            // Preserve the original hostname as SNI/Host when the link
            // omits them, otherwise replacing the address with a candidate
            // IP would silently turn SNI/Host into that IP on export.
            val addressIsHostname = !addressIsIp && isValidHostname(address)
            val host = params["host"] ?: if (addressIsHostname) address else ""
            val hostNameOnly = host.substringBefore(':')
            val hostPortPart = host.substringAfter(':', "")
            if (hostPortPart.isNotEmpty() &&
                hostPortPart.toIntOrNull()?.let { it in 1..65535 } != true
            ) return Result.Invalid("bad host port")
            val sni = params["sni"] ?: params["peer"]
                ?: hostNameOnly.ifBlank { if (addressIsHostname) address else "" }
            val path = params["path"]?.ifBlank { "/" } ?: "/"
            if (sni.isNotBlank() && !isValidHostname(sni)) return Result.Invalid("bad sni")
            if (host.isNotBlank() && !isValidHostname(hostNameOnly)) {
                return Result.Invalid("bad host")
            }
            // Materialize derived SNI/Host into the exported params, or
            // clients would default both to the substituted candidate IP.
            if (host.isNotBlank()) params.putIfAbsent("host", host)
            if (sni.isNotBlank() && security != "none") params.putIfAbsent("sni", sni)
            params.putIfAbsent("type", transport)
            if (security != "none") params.putIfAbsent("security", security)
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
            val labels = name.split('.')
            // All-numeric dotted strings are (possibly broken) IPs, not names.
            if (labels.last().all { it.isDigit() }) return false
            return labels.all { label ->
                label.isNotEmpty() && label.length <= 63 &&
                    label.all { it.isLetterOrDigit() || it == '-' } &&
                    !label.startsWith('-') && !label.endsWith('-')
            } && name.contains('.')
        }
    }
}
