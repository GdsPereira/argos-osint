package com.argos.netlite.network

import com.argos.netlite.model.TracerouteHop
import com.argos.netlite.model.TracerouteProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress

object TracerouteEngine {

    private val TIME_EXCEEDED_REGEX = Regex("""From\s+(\d{1,3}(?:\.\d{1,3}){3})""", RegexOption.IGNORE_CASE)
    private val REACHED_REGEX = Regex("""bytes\s+from\s+(\d{1,3}(?:\.\d{1,3}){3})""", RegexOption.IGNORE_CASE)

    internal fun parseTracerouteOutput(
        output: String,
        ttl: Int,
        targetIp: String,
        measuredMs: Double? = null
    ): TracerouteHop {
        val reachedMatch = REACHED_REGEX.find(output)
        if (reachedMatch != null) {
            val hopIp = reachedMatch.groupValues[1]
            val rtt = PingEngine.parsePingLatencyMs(output) ?: measuredMs
            return TracerouteHop(
                ttl = ttl,
                ip = hopIp,
                hostname = null,
                latencyMs = rtt,
                reachedTarget = (hopIp == targetIp || output.contains("ttl=", ignoreCase = true)),
                timedOut = false
            )
        }

        val exceededMatch = TIME_EXCEEDED_REGEX.find(output)
        if (exceededMatch != null) {
            val hopIp = exceededMatch.groupValues[1]
            val rtt = PingEngine.parsePingLatencyMs(output) ?: measuredMs
            return TracerouteHop(
                ttl = ttl,
                ip = hopIp,
                hostname = null,
                latencyMs = rtt,
                reachedTarget = (hopIp == targetIp),
                timedOut = false
            )
        }

        return TracerouteHop(
            ttl = ttl,
            ip = null,
            hostname = null,
            latencyMs = null,
            reachedTarget = false,
            timedOut = true
        )
    }

    fun traceFlow(target: String, maxHops: Int = 22): Flow<TracerouteProgress> = flow {
        val clean = target.trim()
        if (clean.isEmpty()) {
            emit(TracerouteProgress(error = "Informe um IP ou domínio para rastrear a rota."))
            return@flow
        }

        val resolvedIp = runCatching { InetAddress.getByName(clean).hostAddress }.getOrNull()
        if (resolvedIp.isNullOrBlank()) {
            emit(TracerouteProgress(target = clean, error = "Não foi possível resolver '$clean'."))
            return@flow
        }

        val hops = mutableListOf<TracerouteHop>()
        emit(TracerouteProgress(isRunning = true, target = clean, resolvedIp = resolvedIp))

        var consecutiveTimeouts = 0
        for (ttl in 1..maxHops) {
            if (!currentCoroutineContext().isActive) break

            val t0 = System.nanoTime()
            val output = runCatching {
                val proc = ProcessBuilder(
                    "/system/bin/ping", "-c", "1", "-t", ttl.toString(), "-W", "2", resolvedIp
                ).redirectErrorStream(true).start()
                val text = proc.inputStream.bufferedReader().use { it.readText() }
                proc.waitFor()
                text
            }.getOrDefault("")
            val measuredMs = (System.nanoTime() - t0) / 1_000_000.0

            var hop = parseTracerouteOutput(output, ttl, resolvedIp, measuredMs)
            if (!hop.timedOut && !hop.ip.isNullOrBlank()) {
                val rdns = withTimeoutOrNull(350L) {
                    runCatching {
                        val name = InetAddress.getByName(hop.ip).canonicalHostName
                        if (name != hop.ip) name else null
                    }.getOrNull()
                }
                hop = hop.copy(hostname = rdns)
                consecutiveTimeouts = 0
            } else {
                consecutiveTimeouts++
            }

            hops.add(hop)
            val finished = hop.reachedTarget || ttl == maxHops || (ttl >= 5 && consecutiveTimeouts >= 5)
            emit(
                TracerouteProgress(
                    isRunning = !finished,
                    target = clean,
                    resolvedIp = resolvedIp,
                    hops = hops.toList(),
                    completed = finished
                )
            )
            if (finished) break
        }
    }.flowOn(Dispatchers.IO)
}
