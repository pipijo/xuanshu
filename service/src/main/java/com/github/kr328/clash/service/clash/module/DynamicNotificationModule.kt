package com.github.kr328.clash.service.clash.module

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import com.github.kr328.clash.common.compat.getColorCompat
import com.github.kr328.clash.common.compat.pendingIntentFlags
import com.github.kr328.clash.common.constants.Components
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.util.ticker
import com.github.kr328.clash.common.traffic.ConnSample
import com.github.kr328.clash.common.traffic.ProxyTrafficTracker
import com.github.kr328.clash.common.traffic.formatTrafficBytes
import com.github.kr328.clash.common.traffic.isProxiedChain
import com.github.kr328.clash.core.Clash
import org.json.JSONArray
import com.github.kr328.clash.service.R
import com.github.kr328.clash.service.StatusProvider
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import java.util.concurrent.TimeUnit

class DynamicNotificationModule(service: Service) : Module<Unit>(service) {
    private val builder = NotificationCompat.Builder(service, StaticNotificationModule.CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_logo_service)
        .setOngoing(true)
        .setColor(service.getColorCompat(R.color.color_clash))
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setContentTitle("Not Selected")
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(
            PendingIntent.getActivity(
                service,
                R.id.nf_clash_status,
                Intent().setComponent(Components.MAIN_ACTIVITY)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                pendingIntentFlags(PendingIntent.FLAG_UPDATE_CURRENT)
            )
        )

    private val notificationManager = NotificationManagerCompat.from(service)

    // 通知栏速度/累计与首页一致：只算走代理节点的流量，直连不计（v4.4）
    private val proxyTrafficTracker = ProxyTrafficTracker()

    private fun update() {
        val samples = runCatching {
            val arr = JSONArray(Clash.queryConnections())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val chains = o.optJSONArray("chains")?.let { c ->
                    (0 until c.length()).map { c.optString(it) }
                } ?: emptyList()
                ConnSample(
                    id = o.optString("id"),
                    packageName = o.optString("process"),
                    uploadTotal = o.optLong("upload").coerceAtLeast(0),
                    downloadTotal = o.optLong("download").coerceAtLeast(0),
                    proxied = isProxiedChain(chains),
                    startMs = o.optLong("start"),
                )
            }
        }.getOrDefault(emptyList())
        val snapshot = proxyTrafficTracker.sample(samples, System.currentTimeMillis())

        val notification = builder
            .setContentText(
                "代理当前速度 " + service.getString(
                    R.string.clash_notification_content,
                    "${formatTrafficBytes(snapshot.uploadSpeed)}/s",
                    "${formatTrafficBytes(snapshot.downloadSpeed)}/s"
                )
            )
            .setSubText(
                "本次累计 " + service.getString(
                    R.string.clash_notification_content,
                    formatTrafficBytes(snapshot.uploadTotal),
                    formatTrafficBytes(snapshot.downloadTotal)
                )
            )
            .build()

        notificationManager.notify(R.id.nf_clash_status, notification)
    }

    override suspend fun run() = coroutineScope {
        var shouldUpdate = service.getSystemService<PowerManager>()?.isInteractive ?: true

        val screenToggle = receiveBroadcast(false, Channel.CONFLATED) {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }

        val profileLoaded = receiveBroadcast(capacity = Channel.CONFLATED) {
            addAction(Intents.ACTION_PROFILE_LOADED)
        }

        val ticker = ticker(TimeUnit.SECONDS.toMillis(1))

        while (true) {
            select<Unit> {
                screenToggle.onReceive {
                    when (it.action) {
                        Intent.ACTION_SCREEN_ON ->
                            shouldUpdate = true
                        Intent.ACTION_SCREEN_OFF ->
                            shouldUpdate = false
                    }
                }
                profileLoaded.onReceive {
                    builder.setContentTitle(StatusProvider.currentProfile ?: "Not selected")
                }
                if (shouldUpdate) {
                    ticker.onReceive {
                        update()
                    }
                }
            }
        }
    }
}