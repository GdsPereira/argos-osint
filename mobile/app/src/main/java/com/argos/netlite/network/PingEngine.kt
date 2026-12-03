package com.argos.netlite.network

import com.argos.netlite.model.PingSample
import com.argos.netlite.model.PingSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs

object PingEngine {

    private val PING_TIME_REGEX = Regex("""time[=<]\s*([\d.]+)\s*ms""", RegexOption.IGNORE_CASE)

    fun parsePingLatencyMs(output: String): Double? {
        val match = PING_TIME_REGEX.find(output) ?: return null
        return match.groupValues[1].toDoubleOrNull()
    }

    fun pingFlow(
        target: String,
        count: Int = 12,
        intervalMs: Long = 700L
    ): Flow<PingSummary> = flow {
        val cleanTarget = target.trim()
        if (cleanTarget.isEmpty()) {
            emit(PingSummary(target = "", error = "Informe um IP ou domínio para ping."))
            return@flow
        }

        val resolvedIp = runCatching { InetAddress.getByName(cleanTarget).hostAddress }.getOrNull()
        if (resolvedIp == null) {
            emit(
                PingSummary(
                    target = cleanTarget,
                    error = "Não foi possível resolver '$cleanTarget'."
                )
            )
            return@flow
        }

        val samples = mutableListOf<PingSample>()
        emit(PingSummary(target = cleanTarget, resolvedIp = resolvedIp))

        for (seq in 1..count) {
            if (!currentCoroutineContext().isActive) break
            val sample = probeOnce(resolvedIp, seq)
            samples.add(sample)
            emit(buildSummary(cleanTarget, resolvedIp, samples.toList()))
            if (seq < count && currentCoroutineContext().isActive) {
                delay(intervalMs)
            }
        }
    }.flowOn(Dispatchers.IO)

    fun singlePingIcmp(ip: String, timeoutSec: Int = 1): Double? {
        return runCatching {
            val process = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", timeoutSec.toString(), ip)
                .redirectErrorStream(true)
                .start()
            val out = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            if (exitCode == 0) parsePingLatencyMs(out) else null
        }.getOrNull()
    }

    private fun probeOnce(ip: String, seq: Int): PingSample {
        val icmpLatency = singlePingIcmp(ip, timeoutSec = 2)
        if (icmpLatency != null) {
            return PingSample(
                sequence = seq,
                success = true,
                latencyMs = icmpLatency,
                method = "ICMP",
                message = "seq=$seq • ${"%.1f".format(icmpLatency)} ms (ICMP)"
            )
        }

        // Fallback TCP para hosts que bloqueiam ICMP (firewalls)
        for (port in listOf(443, 80, 22)) {
            val t0 = System.nanoTime()
            val ok = runCatching {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(ip, port), 1500)
                }
                true
            }.getOrDefault(false)

            if (ok) {
                val ms = (System.nanoTime() - t0) / 1_000_000.0
                return PingSample(
                    sequence = seq,
                    success = true,
                    latencyMs = ms,
                    method = "TCP:$port",
                    message = "seq=$seq • ${"%.1f".format(ms)} ms (TCP/$port)"
                )
            }
        }

        return PingSample(
            sequence = seq,
            success = false,
            latencyMs = null,
            method = "ICMP",
            message = "seq=$seq • Timeout (sem resposta)"
        )
    }

    private fun buildSummary(target: String, resolvedIp: String, samples: List<PingSample>): PingSummary {
        val sent = samples.size
        val rtts = samples.mapNotNull { if (it.success) it.latencyMs else null }
        val received = rtts.size
        val loss = if (sent > 0) ((sent - received).toDouble() / sent) * 100.0 else 0.0
        val min = rtts.minOrNull()
        val max = rtts.maxOrNull()
        val avg = if (rtts.isNotEmpty()) rtts.average() else null
        val jitter = if (rtts.size >= 2) {
            var diffs = 0.0
            for (i in 1 until rtts.size) {
                diffs += abs(rtts[i] - rtts[i - 1])
            }
            diffs / (rtts.size - 1)
        } else {
            null
        }

        return PingSummary(
            target = target,
            resolvedIp = resolvedIp,
            sent = sent,
            received = received,
            lossPercent = loss,
            minMs = min,
            avgMs = avg,
            maxMs = max,
            jitterMs = jitter,
            samples = samples
        )
    }
}
