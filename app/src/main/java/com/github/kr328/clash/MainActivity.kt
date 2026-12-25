package com.github.kr328.clash

import android.app.ActivityManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.design.store.UiStore
import com.github.kr328.clash.remote.Broadcasts
import com.github.kr328.clash.remote.Remote
import com.github.kr328.clash.ui.BoxController
import com.github.kr328.clash.ui.MihomoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID
import com.github.kr328.clash.design.R as DesignR

// Mihomo Box v3: single-activity Compose UI replicating sing-box (SFA) pages.
class MainActivity : AppCompatActivity(), Broadcasts.Observer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var controller: BoxController

    /** 本次冷启动是否已尝试自动开启（失败不循环重试）。 */
    private var autoStartAttempted = false
    /** 当前启动流程是否来自自动开启（用于 VPN 授权被拒时提示）。 */
    private var pendingAutoStart = false

    private val vpnLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            controller.start()
        } else if (pendingAutoStart) {
            controller.message = "自动开启代理失败：未授予 VPN 权限，可点播放按钮手动开启"
        }
        pendingAutoStart = false
    }

    private val notificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        startFlow(auto = pendingAutoStart, fromNotification = true)
    }

    // 从最近任务隐藏：系统/启动器把任务带到前台时会清掉 exclude 标记，
    // 只在开关切换或 onCreate 设置一次不够（再次进入退出后就不隐藏）。
    // 每次 onCreate/onResume/onPause 都按开关状态重新应用。
    private fun applyExcludeFromRecents() {
        val hide = UiStore(this).hideFromRecents
        (getSystemService(ActivityManager::class.java))?.appTasks?.forEach { task ->
            task.setExcludeFromRecents(hide)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyExcludeFromRecents()
        controller = BoxController(this, scope)
        setContentView(ComposeView(this).apply {
            setContent {
                MihomoApp(controller, onStartRequest = { requestStart() })
            }
        })
        setupShortcuts()
        // 冷启动（退出后重开/被杀后重开）自动开启代理；切后台回来不走 onCreate，
        // 旋转等重建 savedInstanceState 非空也不重复触发。开关在设置-服务。
        if (savedInstanceState == null) {
            requestStart(auto = true)
        }
    }

    override fun onStart() {
        super.onStart()
        Remote.broadcasts.addObserver(this)
        controller.onRunningChanged(Remote.broadcasts.clashRunning)
        scope.launch { controller.refreshAll() }
    }

    override fun onResume() {
        super.onResume()
        applyExcludeFromRecents()
    }

    override fun onPause() {
        applyExcludeFromRecents()
        super.onPause()
    }

    override fun onStop() {
        applyExcludeFromRecents()
        Remote.broadcasts.removeObserver(this)
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun requestStart(auto: Boolean = false) {
        pendingAutoStart = auto
        // 自动开启先判定开关/配置/运行状态再谈权限，避免关了开关还弹通知授权
        if (!auto && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startFlow(auto = auto)
        }
    }

    private fun startFlow(auto: Boolean = false, fromNotification: Boolean = false) {
        scope.launch {
            controller.refreshProfiles()
            if (auto) {
                // 开关关/无配置/已在运行/已尝试过：静默跳过，不报错不重试
                if (!controller.shouldAutoStartNow(autoStartAttempted && !fromNotification)) {
                    pendingAutoStart = false
                    return@launch
                }
                autoStartAttempted = true
                // 与手动点播放一致：先要通知权限，再走 VPN 授权/启动
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity, android.Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    return@launch
                }
            }
            try {
                val vpnRequest = controller.start(auto = auto)
                if (vpnRequest != null) {
                    vpnLauncher.launch(vpnRequest)
                } else {
                    pendingAutoStart = false
                }
            } catch (e: Exception) {
                pendingAutoStart = false
                controller.message = if (auto) {
                    "自动开启代理失败：${e.message ?: "启动异常"}，可点播放按钮手动开启"
                } else {
                    "开启代理失败：${e.message ?: "启动异常"}"
                }
            }
        }
    }

    override fun onStarted() {
        controller.onRunningChanged(true)
    }

    override fun onStopped(cause: String?) {
        controller.onRunningChanged(false)
        if (!cause.isNullOrBlank()) {
            controller.message = cause
        }
    }

    override fun onServiceRecreated() {
        controller.onRunningChanged(false)
    }

    override fun onProfileChanged() {
        scope.launch { controller.refreshProfiles() }
    }

    override fun onProfileUpdateCompleted(uuid: UUID?) {
        scope.launch { controller.refreshProfiles() }
    }

    override fun onProfileUpdateFailed(uuid: UUID?, reason: String?) {
        scope.launch { controller.refreshProfiles() }
        if (!reason.isNullOrBlank()) {
            controller.message = "配置更新失败：$reason"
        }
    }

    override fun onProfileLoaded() {
        scope.launch { controller.refreshAll() }
    }

    private fun setupShortcuts() {
        if (UiStore(this).hideAppIcon) return
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
            Intent.FLAG_ACTIVITY_NO_ANIMATION
        val toggle = ShortcutInfoCompat.Builder(this, "toggle_clash")
            .setShortLabel(getString(DesignR.string.shortcut_toggle_short))
            .setLongLabel(getString(DesignR.string.shortcut_toggle_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_all))
            .setIntent(
                Intent(Intents.ACTION_TOGGLE_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(0)
            .build()
        val start = ShortcutInfoCompat.Builder(this, "start_clash")
            .setShortLabel(getString(DesignR.string.shortcut_start_short))
            .setLongLabel(getString(DesignR.string.shortcut_start_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_on))
            .setIntent(
                Intent(Intents.ACTION_START_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(1)
            .build()
        val stop = ShortcutInfoCompat.Builder(this, "stop_clash")
            .setShortLabel(getString(DesignR.string.shortcut_stop_short))
            .setLongLabel(getString(DesignR.string.shortcut_stop_long))
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_toggle_off))
            .setIntent(
                Intent(Intents.ACTION_STOP_CLASH)
                    .setClassName(this, ExternalControlActivity::class.java.name)
                    .addFlags(flags)
            )
            .setRank(2)
            .build()
        ShortcutManagerCompat.setDynamicShortcuts(this, listOf(toggle, start, stop))
    }
}
