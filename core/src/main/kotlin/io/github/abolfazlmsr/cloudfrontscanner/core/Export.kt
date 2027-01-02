package io.github.abolfazlmsr.cloudfrontscanner.core

object Export {
    fun txt(results: List<ProbeResult>): String =
        results.joinToString("\n") { it.ip } + if (results.isEmpty()) "" else "\n"

    fun csv(results: List<ProbeResult>): String {
        val header = "ip,cidr,region,ipv6,grade,score,ping_ms,ping_jitter_ms,ping_loss_percent,neighbor,tcp_ms,tls_ms,ttfb_ms,total_ms," +
            "http_status,cf_pop,cf_id,via,server,x_cache,alpn,tls_version,reason"
        val rows = results.map { r ->
            listOf(
                r.ip, r.cidr, r.region, r.ipv6.toString(), r.grade.name, r.score.toString(),
                r.pingMs?.toString() ?: "", r.pingJitterMs?.toString() ?: "",
                r.pingLossPercent.toString(), r.neighbor.toString(),
                r.tcpMs?.toString() ?: "",
                r.tlsMs?.toString() ?: "",
                r.ttfbMs?.toString() ?: "", r.totalMs?.toString() ?: "",
                r.httpStatus?.toString() ?: "", r.cfPop ?: "", r.cfId ?: "",
                r.via ?: "", r.server ?: "", r.xCache ?: "", r.alpn ?: "",
                r.tlsVersion ?: "", r.reason.name,
            ).joinToString(",") { csvEscape(it) }
        }
        return (listOf(header) + rows).joinToString("\n") + "\n"
    }

    private fun csvEscape(value: String): String {
        // Neutralize spreadsheet formula injection from server headers.
        val safe = if (value.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else value
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else safe
    }

    fun json(results: List<ProbeResult>): String {
        val sb = StringBuilder("[\n")
        results.forEachIndexed { index, r ->
            sb.append("  {")
            sb.append("\"ip\":${jsonString(r.ip)},")
            sb.append("\"cidr\":${jsonString(r.cidr)},")
            sb.append("\"region\":${jsonString(r.region)},")
            sb.append("\"ipv6\":${r.ipv6},")
            sb.append("\"grade\":${jsonString(r.grade.name)},")
            sb.append("\"score\":${r.score},")
            sb.append("\"pingMs\":${r.pingMs ?: "null"},")
            sb.append("\"pingJitterMs\":${r.pingJitterMs ?: "null"},")
            sb.append("\"pingLossPercent\":${r.pingLossPercent},")
            sb.append("\"neighbor\":${r.neighbor},")
            sb.append("\"tcpMs\":${r.tcpMs ?: "null"},")
            sb.append("\"tlsMs\":${r.tlsMs ?: "null"},")
            sb.append("\"ttfbMs\":${r.ttfbMs ?: "null"},")
            sb.append("\"totalMs\":${r.totalMs ?: "null"},")
            sb.append("\"httpStatus\":${r.httpStatus ?: "null"},")
            sb.append("\"cfPop\":${r.cfPop?.let { jsonString(it) } ?: "null"},")
            sb.append("\"cfId\":${r.cfId?.let { jsonString(it) } ?: "null"},")
            sb.append("\"via\":${r.via?.let { jsonString(it) } ?: "null"},")
            sb.append("\"server\":${r.server?.let { jsonString(it) } ?: "null"},")
            sb.append("\"xCache\":${r.xCache?.let { jsonString(it) } ?: "null"},")
            sb.append("\"alpn\":${r.alpn?.let { jsonString(it) } ?: "null"},")
            sb.append("\"tlsVersion\":${r.tlsVersion?.let { jsonString(it) } ?: "null"},")
            sb.append("\"reason\":${jsonString(r.reason.name)}")
            sb.append("}")
            if (index < results.size - 1) sb.append(",")
            sb.append("\n")
        }
        sb.append("]\n")
        return sb.toString()
    }

    private fun jsonString(value: String): String {
        val sb = StringBuilder("\"")
        for (c in value) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        return sb.append('"').toString()
    }

    /** Share links with the candidate IP substituted. Contains user secrets:
     *  only ever hand this to an explicit user export/share action. */
    fun configs(config: ProxyConfig, ips: List<String>): String =
        ips.distinct().joinToString("\n") { ip ->
            val remark = if (config.remark.isBlank()) ip else "${config.remark} $ip"
            config.withIp(ip).copy(remark = remark).toShareLink()
        } + if (ips.isEmpty()) "" else "\n"
}
