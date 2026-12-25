package com.github.kr328.clash.service.model

/**
 * sing-box 风格分应用代理状态：启用开关 + 黑/白名单模式，与旧版
 * [AccessControlMode] 双向映射。旧存储只有 access_control_mode +
 * access_control_packages；首次读取时由旧模式推导启用/模式，已选应用原样保留。
 */
enum class PerAppProxyMode {
    /** 黑名单：选定的应用从 VPN 中排除。 */
    Blacklist,

    /** 白名单：仅选定的应用通过 VPN。 */
    Whitelist,
}

data class PerAppProxyState(
    val enabled: Boolean,
    val mode: PerAppProxyMode,
    val managed: Boolean,
    val packages: Set<String>,
) {
    /** 落到旧存储的访问控制模式（TunService 仍按此执行）。 */
    fun toAccessControlMode(): AccessControlMode = when {
        !enabled -> AccessControlMode.AcceptAll
        mode == PerAppProxyMode.Whitelist -> AccessControlMode.AcceptSelected
        else -> AccessControlMode.DenySelected
    }

    companion object {
        /**
         * 从存储读取：新键（per_app_*）存在时以新键为准；不存在时由旧
         * access_control_mode 推导（AcceptAll→未启用，DenySelected→黑名单，
         * AcceptSelected→白名单），保证 v3.0 及更早的选择无损迁移。
         */
        fun fromStored(
            legacyMode: AccessControlMode,
            packages: Set<String>,
            storedEnabled: Boolean?,
            storedMode: String?,
            storedManaged: Boolean?,
        ): PerAppProxyState {
            val derivedEnabled = legacyMode != AccessControlMode.AcceptAll
            val derivedMode = if (legacyMode == AccessControlMode.AcceptSelected) {
                PerAppProxyMode.Whitelist
            } else {
                PerAppProxyMode.Blacklist
            }
            return PerAppProxyState(
                enabled = storedEnabled ?: derivedEnabled,
                mode = PerAppProxyMode.entries.firstOrNull { it.name == storedMode }
                    ?: derivedMode,
                managed = storedManaged ?: false,
                packages = packages,
            )
        }
    }
}

/** 托管模式/扫描中国应用用的包名前缀（常见国内厂商与应用）。 */
val ChineseAppPackagePrefixes: List<String> = listOf(
    "cn.", "com.tencent.", "com.alibaba.", "com.alipay.", "com.taobao.",
    "com.baidu.", "com.ss.android.", "com.bytedance.", "com.sina.",
    "com.weibo.", "com.netease.", "com.xiaomi.", "com.miui.", "com.huawei.",
    "com.hihonor.", "com.oppo.", "com.coloros.", "com.vivo.", "com.oneplus.",
    "com.meituan.", "com.dianping.", "com.jingdong.", "com.jd.", "com.pinduoduo.",
    "com.xunmeng.", "com.kuaishou.", "com.smile.gifmaker", "tv.danmaku.bili",
    "com.bilibili.", "com.zhihu.", "com.xingin.", "com.autonavi.",
    "com.eg.android.", "com.unionpay.", "com.icbc.", "com.ccb.", "com.cmbchina.",
    "com.chinamobile.", "com.ct.client", "com.sinovatech.", "com.iflytek.",
    "com.sogou.", "com.qihoo.", "com.kingsoft.", "com.wps.", "com.youdao.",
    "com.didi.", "com.sankuai.", "com.liepin.", "com.zhaopin.", "com.anjuke.",
    "com.lianjia.", "com.ke.", "com.ctrip.", "com.qunar.", "com.elong.",
    "com.tuniu.", "com.mafengwo.", "com.cainiao.", "com.sf.", "com.zto.",
    "com.yto.", "com.sto.", "com.jd.", "com.suning.", "com.gome.",
    "com.vip.", "com.yhd.", "com.dangdang.", "com.amazon.mShop.android.shopping.cn",
)

fun isChineseAppPackage(packageName: String): Boolean =
    ChineseAppPackagePrefixes.any { packageName.startsWith(it) }

/**
 * 计算实际生效的应用集合（不含本应用自身，调用方另行处理）：
 * 黑名单返回要排除的集合，白名单返回要放行的集合；托管模式下中国应用
 * 在黑名单中自动加入排除、白名单中自动移出放行。
 */
fun effectivePerAppPackages(
    state: PerAppProxyState,
    installedPackages: Collection<String>,
): Set<String> {
    if (!state.enabled) return emptySet()
    if (!state.managed) return state.packages
    val chinese = installedPackages.filter(::isChineseAppPackage).toSet()
    return when (state.mode) {
        PerAppProxyMode.Blacklist -> state.packages + chinese
        PerAppProxyMode.Whitelist -> state.packages - chinese
    }
}
