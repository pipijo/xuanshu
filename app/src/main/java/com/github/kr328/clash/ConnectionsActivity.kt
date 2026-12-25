package com.github.kr328.clash

import com.github.kr328.clash.common.util.ticker
import com.github.kr328.clash.design.ConnectionsDesign
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.ui.ToastDuration
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.select
import org.json.JSONArray
import java.util.concurrent.TimeUnit

// Mihomo Box: sing-box Connections page equivalent.
class ConnectionsActivity : BaseActivity<ConnectionsDesign>() {
    override suspend fun main() {
        val design = ConnectionsDesign(this)
        setContentDesign(design)
        design.fetch()

        val ticker = ticker(TimeUnit.SECONDS.toMillis(1))

        while (isActive) {
            select<Unit> {
                events.onReceive {
                    when (it) {
                        Event.ActivityStart, Event.ClashStart, Event.ClashStop -> design.fetch()
                        else -> Unit
                    }
                }
                design.requests.onReceive {
                    when (it) {
                        is ConnectionsDesign.Request.Close -> {
                            withClash { closeConnection(it.id) }
                            design.showToast(R.string.connections_closed, ToastDuration.Short)
                            design.fetch()
                        }
                        ConnectionsDesign.Request.CloseAll -> {
                            withClash { closeAllConnections() }
                            design.showToast(R.string.connections_closed, ToastDuration.Short)
                            design.fetch()
                        }
                    }
                }
                if (activityStarted) {
                    ticker.onReceive { design.fetch() }
                }
            }
        }
    }

    private suspend fun ConnectionsDesign.fetch() {
        if (!clashRunning) {
            setItems(emptyList())
            return
        }
        val json = withClash { queryConnections() }
        val items = mutableListOf<ConnectionsDesign.Item>()
        runCatching {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val host = o.optString("host")
                val dstIp = o.optString("dstIp")
                val dstPort = o.optInt("dstPort")
                val title = when {
                    host.isNotEmpty() -> "$host:$dstPort"
                    dstIp.isNotEmpty() -> "$dstIp:$dstPort"
                    else -> ":$dstPort"
                }
                val chains = o.optJSONArray("chains")?.let { c ->
                    (0 until c.length()).joinToString(" → ") { c.optString(it) }
                } ?: ""
                val process = o.optString("process")
                val rule = o.optString("rule")
                val rulePayload = o.optString("rulePayload")
                items.add(
                    ConnectionsDesign.Item(
                        id = o.optString("id"),
                        title = title,
                        subtitle = listOf(
                            o.optString("network").uppercase(),
                            chains,
                            process
                        ).filter { it.isNotEmpty() }.joinToString(" · "),
                        detail = "↑ ${formatBytes(o.optLong("upload"))}  ↓ ${formatBytes(o.optLong("download"))}" +
                            if (rule.isNotEmpty()) "  ·  $rule${if (rulePayload.isNotEmpty()) "($rulePayload)" else ""}" else ""
                    )
                )
            }
        }
        setItems(items)
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1_000_000_000 -> "%.2f GB".format(bytes / 1_000_000_000.0)
            bytes >= 1_000_000 -> "%.2f MB".format(bytes / 1_000_000.0)
            bytes >= 1_000 -> "%.1f KB".format(bytes / 1_000.0)
            else -> "$bytes B"
        }
    }
}
