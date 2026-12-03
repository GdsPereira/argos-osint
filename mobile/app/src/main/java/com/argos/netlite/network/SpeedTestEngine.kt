package com.argos.netlite.network

import com.argos.netlite.model.SpeedTestState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

object SpeedTestEngine {

    fun runSpeedTest(): Flow<SpeedTestState> = flow {
        var pingMs: Double? = null
        var jitterMs: Double? = null
        var downloadMbps: Double? = null
        var uploadMbps: Double? = null

        try {
            // Fase 1: Latência e Jitter (6 probes leves)
            emit(SpeedTestState(isRunning = true, phase = "Medindo latência e jitter...", progress = 0.08f))
            val rtts = mutableListOf<Double>()
            for (i in 1..6) {
                currentCoroutineContext().ensureActive()
                val t0 = System.nanoTime()
                val conn = (URL("https://speed.cloudflare.com/__down?bytes=0").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 4000
                    useCaches = false
                    setRequestProperty("User-Agent", "Argos/2.0")
                }
                try {
                    if (conn.responseCode in 200..299) {
                        val ms = (System.nanoTime() - t0) / 1_000_000.0
                        rtts.add(ms)
                    }
                } finally {
                    conn.disconnect()
                }
            }
            if (rtts.isNotEmpty()) {
                pingMs = rtts.average()
                jitterMs = if (rtts.size >= 2) {
                    (1 until rtts.size).sumOf { abs(rtts[it] - rtts[it - 1]) } / (rtts.size - 1)
                } else {
                    0.0
                }
            }

            // Fase 2: Download (até 10 MB ou máx 5 segundos)
            emit(
                SpeedTestState(
                    isRunning = true,
                    phase = "Testando Download...",
                    progress = 0.25f,
                    pingMs = pingMs,
                    jitterMs = jitterMs
                )
            )
            val dlConn = (URL("https://speed.cloudflare.com/__down?bytes=10000000").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                useCaches = false
                setRequestProperty("User-Agent", "Argos/2.0")
            }
            try {
                if (dlConn.responseCode !in 200..299) {
                    throw IllegalStateException("Download HTTP ${dlConn.responseCode}")
                }
                val buf = ByteArray(32 * 1024)
                var totalBytes = 0L
                val dlStart = System.nanoTime()
                var lastEmit = dlStart
                dlConn.inputStream.use { stream ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = stream.read(buf)
                        if (read <= 0) break
                        totalBytes += read
                        val now = System.nanoTime()
                        val elapsedSec = ((now - dlStart) / 1_000_000_000.0).coerceAtLeast(0.05)
                        downloadMbps = (totalBytes * 8.0) / elapsedSec / 1_000_000.0

                        if (now - lastEmit >= 180_000_000L) {
                            lastEmit = now
                            val p = 0.25f + (elapsedSec.toFloat() / 5.0f).coerceIn(0f, 1f) * 0.40f
                            emit(
                                SpeedTestState(
                                    isRunning = true,
                                    phase = "Testando Download...",
                                    progress = p,
                                    pingMs = pingMs,
                                    jitterMs = jitterMs,
                                    downloadMbps = downloadMbps
                                )
                            )
                        }
                        if (elapsedSec >= 5.0) break
                    }
                }
            } finally {
                dlConn.disconnect()
            }

            // Fase 3: Upload (2 MB em chunks)
            emit(
                SpeedTestState(
                    isRunning = true,
                    phase = "Testando Upload...",
                    progress = 0.70f,
                    pingMs = pingMs,
                    jitterMs = jitterMs,
                    downloadMbps = downloadMbps
                )
            )
            val uploadTotalBytes = 2 * 1024 * 1024
            val upConn = (URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 6000
                readTimeout = 8000
                useCaches = false
                setFixedLengthStreamingMode(uploadTotalBytes)
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("User-Agent", "Argos/2.0")
            }
            try {
                val chunk = ByteArray(32 * 1024) { 0x41 }
                val upStart = System.nanoTime()
                var sent = 0
                var lastEmit = upStart
                upConn.outputStream.use { out ->
                    while (sent < uploadTotalBytes) {
                        currentCoroutineContext().ensureActive()
                        val toWrite = minOf(chunk.size, uploadTotalBytes - sent)
                        out.write(chunk, 0, toWrite)
                        sent += toWrite
                        val now = System.nanoTime()
                        val elapsedSec = ((now - upStart) / 1_000_000_000.0).coerceAtLeast(0.05)
                        uploadMbps = (sent * 8.0) / elapsedSec / 1_000_000.0
                        if (now - lastEmit >= 180_000_000L) {
                            lastEmit = now
                            val frac = sent.toFloat() / uploadTotalBytes
                            emit(
                                SpeedTestState(
                                    isRunning = true,
                                    phase = "Testando Upload...",
                                    progress = 0.70f + frac * 0.25f,
                                    pingMs = pingMs,
                                    jitterMs = jitterMs,
                                    downloadMbps = downloadMbps,
                                    uploadMbps = uploadMbps
                                )
                            )
                        }
                    }
                    out.flush()
                }
                val code = upConn.responseCode
                val finalSec = ((System.nanoTime() - upStart) / 1_000_000_000.0).coerceAtLeast(0.05)
                if (code in 200..299) {
                    uploadMbps = (sent * 8.0) / finalSec / 1_000_000.0
                }
            } finally {
                upConn.disconnect()
            }

            val dl = downloadMbps ?: 0.0
            val p = pingMs ?: 999.0
            val verdict = when {
                dl >= 100 && p <= 35 -> "Excelente (4K / Cloud / Baixa Latência)"
                dl >= 35 && p <= 65 -> "Muito Boa (Streaming HD / Videoconferência)"
                dl >= 10 -> "Estável (Navegação Geral)"
                else -> "Lenta / Instável"
            }

            emit(
                SpeedTestState(
                    isRunning = false,
                    phase = "Teste Concluído",
                    progress = 1f,
                    pingMs = pingMs,
                    jitterMs = jitterMs,
                    downloadMbps = downloadMbps,
                    uploadMbps = uploadMbps,
                    qualityLabel = verdict
                )
            )
        } catch (exc: Exception) {
            if (exc is kotlinx.coroutines.CancellationException) throw exc
            emit(
                SpeedTestState(
                    isRunning = false,
                    phase = "Falha no teste",
                    progress = 0f,
                    pingMs = pingMs,
                    jitterMs = jitterMs,
                    downloadMbps = downloadMbps,
                    uploadMbps = uploadMbps,
                    error = exc.message ?: "Erro ao executar teste de velocidade."
                )
            )
        }
    }.flowOn(Dispatchers.IO)
}
