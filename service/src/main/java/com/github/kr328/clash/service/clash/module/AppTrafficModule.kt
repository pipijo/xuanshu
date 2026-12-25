package com.github.kr328.clash.service.clash.module

import android.app.Service
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.common.traffic.APP_TRAFFIC_FILE_NAME
import com.github.kr328.clash.common.traffic.AppTrafficStore
import com.github.kr328.clash.common.traffic.ConnSample
import com.github.kr328.clash.common.traffic.ConnectionDiffer
import com.github.kr328.clash.common.traffic.isProxiedChain
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.service.util.sendOverrideChanged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * 应用流量记录采样（v4.3）：在服务进程里运行，界面退出也继续记。
 *
 * 每 5 秒读一次核心连接列表累计字节做差分，按连接的进程包名归属应用
 * （查不到包名的计「未知应用」），增量归到采样时刻所在整点小时；
 * 只记真正走代理节点出去的流量（按出口链路判定），直连/拒绝不计；
 * 每 30 秒落盘一次，停止/销毁时做最后一次结算落盘，
 * 被系统强杀最多丢最后一小段（<=30 秒）增量。保留 7 天，启动与落盘时清理。
 *
 * 归属前提：核心默认 strict 模式只在规则需要时才查进程，多数连接包名为空。
 * 本模块启动时把会话覆盖的 find-process-mode 切到 always 并触发重载，
 * 这样每条连接都查发起应用；代价是每条新连接多一次 UID 查询。
 */
class AppTrafficModule(service: Service) : Module<Unit>(service) {
    private val store = AppTrafficStore(File(service.filesDir, APP_TRAFFIC_FILE_NAME))
    private val differ = ConnectionDiffer()

    override suspend fun run() {
        store.load()
        store.prune(System.currentTimeMillis())
        runCatching { store.save() }
        ensureFindProcessAlways()

        var dirty = false
        var lastSaveAt = System.currentTimeMillis()
        try {
            while (true) {
                delay(SAMPLE_INTERVAL_MS)
                if (sampleOnce()) dirty = true
                val now = System.currentTimeMillis()
                if (dirty && now - lastSaveAt >= SAVE_INTERVAL_MS) {
                    store.prune(now)
                    runCatching { store.save() }
                        .onFailure { Log.w("AppTraffic save failed: ${it.message}") }
                    dirty = false
                    lastSaveAt = now
                }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            // 退出结算：停止代理/服务销毁时最后采一次并落盘，
            // 退出前用量完整保留（核心已先停时退回已采数据落盘）。
            withContext(NonCancellable) {
                runCatching { sampleOnce() }
                store.prune(System.currentTimeMillis())
                runCatching { store.save() }
                    .onFailure { Log.w("AppTraffic final save failed: ${it.message}") }
            }
        }
    }

    /** 采样一次并把增量并入存储；有增量返回 true。 */
    private fun sampleOnce(): Boolean {
        val json = runCatching { Clash.queryConnections() }.getOrNull() ?: return false
        val samples = parseSamples(json)
        val deltas = differ.sample(samples, System.currentTimeMillis())
        if (deltas.isEmpty()) return false
        store.add(deltas)
        return true
    }

    private fun parseSamples(json: String): List<ConnSample> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val chains = o.optJSONArray("chains")?.let { c ->
                (0 until c.length()).map { c.optString(it) }
            } ?: emptyList()
            ConnSample(
                id = o.optString("id"),
                // process 是核心查到的发起应用包名；为空/非包名形态计未知应用
                packageName = o.optString("process").takeIf { it.contains('.') } ?: "",
                uploadTotal = o.optLong("upload").coerceAtLeast(0),
                downloadTotal = o.optLong("download").coerceAtLeast(0),
                // 只记走代理节点的流量，直连/拒绝不计
                proxied = isProxiedChain(chains),
            )
        }
    }.getOrDefault(emptyList())

    private fun ensureFindProcessAlways() {
        runCatching {
            val session = Clash.queryOverride(Clash.OverrideSlot.Session)
            if (session.findProcessMode != ConfigurationOverride.FindProcessMode.Always) {
                session.findProcessMode = ConfigurationOverride.FindProcessMode.Always
                Clash.patchOverride(Clash.OverrideSlot.Session, session)
                // 覆盖在配置加载时应用，通知配置模块重载一次
                service.sendOverrideChanged()
                Log.i("AppTraffic: find-process-mode=always for per-app attribution")
            }
        }.onFailure { Log.w("AppTraffic ensure find-process failed: ${it.message}") }
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 5_000L
        private const val SAVE_INTERVAL_MS = 30_000L
    }
}
