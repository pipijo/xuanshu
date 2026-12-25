package com.github.kr328.clash.service.store

import android.content.Context
import com.github.kr328.clash.common.store.Store
import com.github.kr328.clash.common.store.asStoreProvider
import com.github.kr328.clash.service.PreferenceProvider
import com.github.kr328.clash.service.model.AccessControlMode
import com.github.kr328.clash.service.model.PerAppProxyState
import java.util.*

class ServiceStore(context: Context) {
    private val store = Store(
        PreferenceProvider
            .createSharedPreferencesFromContext(context)
            .asStoreProvider()
    )

    var activeProfile: UUID? by store.typedString(
        key = "active_profile",
        from = { if (it.isBlank()) null else UUID.fromString(it) },
        to = { it?.toString() ?: "" }
    )

    var bypassPrivateNetwork: Boolean by store.boolean(
        key = "bypass_private_network",
        defaultValue = true
    )

    var accessControlMode: AccessControlMode by store.enum(
        key = "access_control_mode",
        defaultValue = AccessControlMode.AcceptAll,
        values = AccessControlMode.values()
    )

    var accessControlPackages by store.stringSet(
        key = "access_control_packages",
        defaultValue = emptySet()
    )

    // sing-box 风格分应用代理新键；空字符串表示未迁移，由旧 access_control_* 推导。
    private var perAppProxyEnabledRaw by store.string(
        key = "per_app_proxy_enabled",
        defaultValue = ""
    )

    private var perAppProxyModeRaw by store.string(
        key = "per_app_proxy_mode",
        defaultValue = ""
    )

    private var perAppProxyManagedRaw by store.string(
        key = "per_app_proxy_managed",
        defaultValue = ""
    )

    var perAppProxyState: PerAppProxyState
        get() = PerAppProxyState.fromStored(
            legacyMode = accessControlMode,
            packages = accessControlPackages,
            storedEnabled = perAppProxyEnabledRaw.toBooleanStrictOrNull(),
            storedMode = perAppProxyModeRaw.ifEmpty { null },
            storedManaged = perAppProxyManagedRaw.toBooleanStrictOrNull(),
        )
        set(value) {
            perAppProxyEnabledRaw = value.enabled.toString()
            perAppProxyModeRaw = value.mode.name
            perAppProxyManagedRaw = value.managed.toString()
            accessControlPackages = value.packages
            accessControlMode = value.toAccessControlMode()
        }

    var dnsHijacking by store.boolean(
        key = "dns_hijacking",
        defaultValue = true
    )

    var systemProxy by store.boolean(
        key = "system_proxy",
        defaultValue = true
    )

    var allowBypass by store.boolean(
        key = "allow_bypass",
        defaultValue = true
    )

    var allowIpv6 by store.boolean(
        key = "allow_ipv6",
        defaultValue = false
    )

    var tunStackMode by store.string(
        key = "tun_stack_mode",
        defaultValue = "mips"
    )

    var dynamicNotification by store.boolean(
        key = "dynamic_notification",
        defaultValue = true
    )
}