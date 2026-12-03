package com.argos.netlite.network

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.argos.netlite.MainActivity
import com.argos.netlite.data.ScanHistoryStore
import com.argos.netlite.model.LanScanProgress
import com.argos.netlite.model.RiskLevel
import com.argos.netlite.model.SavedScanRecord
import kotlinx.coroutines.flow.lastOrNull
import java.util.UUID
import java.util.concurrent.TimeUnit

class SentinelScanWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val store = ScanHistoryStore(context)
        val settings = store.loadSettings()
        if (!settings.sentinelEnabled) {
            return Result.success()
        }

        val netProvider = NetworkInfoProvider(context)
        val wifiInfo = netProvider.getCurrentNetworkInfo()
        if (!wifiInfo.isConnected || !wifiInfo.isWifi || wifiInfo.localIp.isNullOrBlank()) {
            return Result.success()
        }

        val previousIps = store.getPreviousHostIpsForSsid(wifiInfo.ssid)
        val overrides = store.loadDeviceOverrides()

        val finalProgress: LanScanProgress = LanDiscoveryEngine.scanNetwork(
            context = context,
            wifiInfo = wifiInfo,
            previousHostIps = previousIps,
            probeTimeoutMs = settings.probeTimeoutMs,
            deviceOverrides = overrides
        ).lastOrNull() ?: return Result.success()

        if (finalProgress.error != null || finalProgress.hosts.isEmpty()) {
            return Result.success()
        }

        val newUntrusted = finalProgress.hosts.filter { it.isNewInScan && !it.isTrusted && !it.isSelf }
        val highRiskUntrusted = finalProgress.hosts.filter { it.riskLevel == RiskLevel.HIGH && !it.isTrusted && !it.isSelf }

        val record = SavedScanRecord(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            ssid = wifiInfo.ssid,
            subnetCidr = wifiInfo.subnetCidr ?: wifiInfo.localIp,
            gatewayIp = wifiInfo.gatewayIp,
            hostCount = finalProgress.hosts.size,
            newDevicesCount = finalProgress.hosts.count { it.isNewInScan },
            securityScore = finalProgress.networkSecurityScore,
            hosts = finalProgress.hosts
        )
        store.saveScan(record)

        if (newUntrusted.isNotEmpty() || highRiskUntrusted.isNotEmpty()) {
            val title = if (newUntrusted.isNotEmpty()) {
                "Sentinela Argos: ${newUntrusted.size} novo(s) dispositivo(s) em ${wifiInfo.ssid}"
            } else {
                "Sentinela Argos: ${highRiskUntrusted.size} alerta(s) crítico(s) em ${wifiInfo.ssid}"
            }
            val body = buildString {
                if (newUntrusted.isNotEmpty()) {
                    append("Novos: ")
                    append(newUntrusted.take(3).joinToString(", ") { "${it.displayName} (${it.ip})" })
                }
                if (highRiskUntrusted.isNotEmpty()) {
                    if (isNotEmpty()) append(" • ")
                    append("Risco Alto: ")
                    append(highRiskUntrusted.take(2).joinToString(", ") { "${it.displayName} (${it.openPorts.joinToString("/")})" })
                }
            }
            sendSentinelNotification(context, title, body)
        }

        return Result.success()
    }

    private fun sendSentinelNotification(context: Context, title: String, message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "argos_sentinel_alerts"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Sentinela Argos (Alertas de Rede)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifica quando dispositivos desconhecidos ou portas críticas entram no Wi-Fi."
            }
            nm.createNotificationChannel(channel)
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(1001, notif)
    }

    companion object {
        private const val WORK_NAME = "argos_sentinel_periodic_work"

        fun scheduleOrCancel(context: Context, enabled: Boolean, intervalMinutes: Int) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val safeMinutes = intervalMinutes.coerceIn(15, 360).toLong()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build()
            val req = PeriodicWorkRequestBuilder<SentinelScanWorker>(safeMinutes, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }
    }
}
