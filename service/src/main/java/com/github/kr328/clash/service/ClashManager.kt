package com.github.kr328.clash.service

import android.content.Context
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.*
import com.github.kr328.clash.service.data.Selection
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.remote.IClashManager
import com.github.kr328.clash.service.remote.ILogObserver
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.sendOverrideChanged
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ReceiveChannel

class ClashManager(private val context: Context) : IClashManager,
    CoroutineScope by CoroutineScope(Dispatchers.IO) {
    private val store = ServiceStore(context)
    private var logReceiver: ReceiveChannel<LogMessage>? = null
    // 多观察者：日志页/应用级缓冲与 LogcatService 写文件可同时收，
    // 互不抢占（旧版单观察者，打开日志页会顶掉写文件，反之亦然）
    private val logObservers = mutableSetOf<ILogObserver>()

    override fun queryTunnelState(): TunnelState {
        return Clash.queryTunnelState()
    }

    override fun queryTrafficTotal(): Long {
        return Clash.queryTrafficTotal()
    }

    override fun queryTrafficNow(): Long {
        return Clash.queryTrafficNow()
    }

    override fun queryProxyGroupNames(excludeNotSelectable: Boolean): List<String> {
        return Clash.queryGroupNames(excludeNotSelectable)
    }

    override fun queryProxyGroup(name: String, proxySort: ProxySort): ProxyGroup {
        return Clash.queryGroup(name, proxySort)
    }

    override fun queryConfiguration(): UiConfiguration {
        return Clash.queryConfiguration()
    }

    override fun queryProviders(): ProviderList {
        return ProviderList(Clash.queryProviders())
    }

    override fun queryConnections(): String {
        return Clash.queryConnections()
    }

    override fun queryGoroutines(): Int {
        return Clash.queryGoroutines()
    }

    override fun closeConnection(id: String): Boolean {
        return Clash.closeConnection(id)
    }

    override fun closeAllConnections() {
        Clash.closeAllConnections()
    }

    override fun queryOverride(slot: Clash.OverrideSlot): ConfigurationOverride {
        return Clash.queryOverride(slot)
    }

    override fun patchSelector(group: String, name: String): Boolean {
        return Clash.patchSelector(group, name).also {
            val current = store.activeProfile ?: return@also

            if (it) {
                SelectionDao().setSelected(Selection(current, group, name))
            } else {
                SelectionDao().removeSelected(current, group)
            }
        }
    }

    override fun patchOverride(slot: Clash.OverrideSlot, configuration: ConfigurationOverride) {
        Clash.patchOverride(slot, configuration)

        context.sendOverrideChanged()
    }

    override fun clearOverride(slot: Clash.OverrideSlot) {
        Clash.clearOverride(slot)
    }

    override suspend fun healthCheck(group: String) {
        return Clash.healthCheck(group).await()
    }

    override suspend fun updateProvider(type: Provider.Type, name: String) {
        return Clash.updateProvider(type, name).await()
    }

    override fun setLogObserver(observer: ILogObserver?) {
        synchronized(this) {
            if (observer == null) {
                logObservers.clear()
            } else {
                logObservers.add(observer)
            }
            updateLogReceiverLocked()
        }
    }

    override fun removeLogObserver(observer: ILogObserver) {
        synchronized(this) {
            logObservers.remove(observer)
            updateLogReceiverLocked()
        }
    }

    private fun updateLogReceiverLocked() {
        if (logObservers.isEmpty()) {
            logReceiver?.cancel()
            logReceiver = null
            Clash.forceGc()
            return
        }
        if (logReceiver != null) return
        logReceiver = Clash.subscribeLogcat().also { c ->
            launch {
                try {
                    while (isActive) {
                        val msg = c.receive()
                        val targets = synchronized(this@ClashManager) {
                            logObservers.toList()
                        }
                        targets.forEach { observer ->
                            runCatching { observer.newItem(msg) }
                                .onFailure { Log.w("Log observer crashed", it) }
                        }
                    }
                } catch (e: CancellationException) {
                    // intended behavior
                } catch (e: Exception) {
                    Log.w("Log receiver crashed", e)
                } finally {
                    withContext(NonCancellable) {
                        c.cancel()
                        Clash.forceGc()
                    }
                }
            }
        }
    }
}