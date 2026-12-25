package com.github.kr328.clash.convert

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.util.Base64
import kotlin.math.roundToInt

private typealias YMap = LinkedHashMap<String, Any?>

/**
 * sing-box JSON 配置 -> mihomo (Clash.Meta) YAML 配置转换器。
 *
 * 只转换常见子集；任何不支持的类型/字段/规则都会进入 [Result.warnings]，
 * 绝不静默丢弃。纯逻辑实现，不依赖 Android API，可直接单元测试。
 */
object SingBoxConverter {

    data class Result(val yaml: String, val warnings: List<String>)

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /** 带"已消费字段"追踪的 JsonObject 读取器，finish() 时对未消费字段逐个告警。 */
    private class Reader(
        val obj: JsonObject,
        val context: String,
        val warnings: MutableList<String>,
    ) {
        private val consumed = mutableSetOf<String>()

        fun warn(message: String) {
            warnings += message
        }

        fun has(key: String): Boolean = obj.containsKey(key)

        fun raw(key: String): JsonElement? {
            consumed += key
            return obj[key]
        }

        fun remainingKeys(): List<String> =
            obj.keys.filter { it !in consumed && it != "type" && it != "tag" }

        private fun primitive(key: String): JsonPrimitive? {
            val element = raw(key) ?: return null
            if (element is JsonNull) return null
            val primitive = element as? JsonPrimitive
            if (primitive == null) {
                warn("$context 字段「$key」类型不正确，已忽略")
            }
            return primitive
        }

        fun str(key: String): String? = primitive(key)?.content

        fun int(key: String): Int? {
            val primitive = primitive(key) ?: return null
            val value = primitive.intOrNull ?: primitive.content.toIntOrNull()
            if (value == null) warn("$context 字段「$key」不是有效整数（${primitive.content}），已忽略")
            return value
        }

        fun bool(key: String): Boolean? {
            val primitive = primitive(key) ?: return null
            val value = primitive.booleanOrNull ?: primitive.content.toBooleanStrictOrNull()
            if (value == null) warn("$context 字段「$key」不是有效布尔值（${primitive.content}），已忽略")
            return value
        }

        fun strList(key: String): List<String> {
            val element = raw(key) ?: return emptyList()
            return when (element) {
                is JsonArray -> element.mapNotNull { item ->
                    (item as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
                }
                is JsonPrimitive -> if (element is JsonNull) emptyList() else listOf(element.content)
                else -> {
                    warn("$context 字段「$key」类型不正确，已忽略")
                    emptyList()
                }
            }
        }

        fun intList(key: String): List<Int> {
            val element = raw(key) ?: return emptyList()
            return when (element) {
                is JsonArray -> element.mapNotNull { item ->
                    (item as? JsonPrimitive)?.let { it.intOrNull ?: it.content.toIntOrNull() }
                }
                is JsonPrimitive -> listOfNotNull(element.intOrNull ?: element.content.toIntOrNull())
                else -> emptyList()
            }
        }

        fun reader(key: String, subContext: String = "$context.$key"): Reader? {
            val element = raw(key) ?: return null
            val sub = element as? JsonObject
            if (sub == null) {
                warn("$context 字段「$key」不是对象，已忽略")
                return null
            }
            return Reader(sub, subContext, warnings)
        }

        fun array(key: String): List<JsonElement> {
            val element = raw(key) ?: return emptyList()
            val array = element as? JsonArray
            if (array == null) {
                warn("$context 字段「$key」不是数组，已忽略")
                return emptyList()
            }
            return array
        }

        /** 对未被读取的字段逐个告警，保证不静默丢弃。 */
        fun finish() {
            for (key in remainingKeys()) {
                warn("$context 字段「$key」未支持，已忽略")
            }
        }
    }

    private class Ctx(val warnings: MutableList<String>) {
        /** sing-box tag -> mihomo 名称（DIRECT/REJECT/节点名/组名）。 */
        val nameByTag = mutableMapOf<String, String>()

        /** 已成功生成的代理组名。 */
        val groupNames = mutableSetOf<String>()

        /** 已成功生成的节点名。 */
        val proxyNames = mutableSetOf<String>()

        /** 已登记的节点/组名（含尚未转换的），供 detour 前向引用校验。 */
        val candidateNames = mutableSetOf<String>()

        /** 已占用的 mihomo 名称，用于去重。 */
        val usedNames = mutableSetOf("DIRECT", "REJECT", "REJECT-DROP", "GLOBAL", "PASS")

        fun resolve(tag: String?): String? = tag?.let { nameByTag[it] }

        fun isValidTarget(name: String): Boolean =
            name == "DIRECT" || name == "REJECT" || name == "REJECT-DROP" ||
                name in proxyNames || name in groupNames
    }

    private data class OutboundInfo(
        val obj: JsonObject,
        val type: String,
        val tag: String?,
        val name: String?,
    )

    private val proxyTypes = setOf(
        "shadowsocks", "shadowsocksr", "snell", "vmess", "vless", "trojan",
        "hysteria2", "hysteria", "tuic", "socks", "http", "anytls",
        "shadowtls", "wireguard",
    )

    /** sing-box 有、mihomo 无对应协议的 outbound 类型（明确告警，不静默丢弃）。 */
    private val knownUnsupportedOutbounds = setOf(
        "naive", "tor", "ssh", "bridge", "ikev2-client", "ikev2-server",
        "sstp-client", "sstp-server", "openconnect", "openvpn-client",
        "openvpn-server", "masque-client", "masque-server", "cloudflared",
        "tailcat",
    )
    private val groupTypes = setOf("selector", "urltest")

    private fun JsonElement?.primitiveContent(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun ymap(vararg pairs: Pair<String, Any?>): YMap {
        val map = YMap()
        for ((key, value) in pairs) {
            if (value != null) map[key] = value
        }
        return map
    }

    // ------------------------------------------------------------------
    // 入口
    // ------------------------------------------------------------------

    fun convert(jsonText: String): Result {
        val rootElement = try {
            Json.parseToJsonElement(jsonText)
        } catch (e: Exception) {
            throw IllegalArgumentException("JSON 解析失败：${e.message ?: "格式不正确"}", e)
        }
        val root = rootElement as? JsonObject
            ?: throw IllegalArgumentException("配置根节点不是 JSON 对象，无法转换")

        val outboundsElement = root["outbounds"] as? JsonArray
            ?: throw IllegalArgumentException("配置缺少 outbounds（出站）列表，无法转换")
        if (outboundsElement.isEmpty()) {
            throw IllegalArgumentException("outbounds（出站）列表为空，无法转换")
        }

        val warnings = mutableListOf<String>()
        val ctx = Ctx(warnings)
        val rootReader = Reader(root, "顶层配置", warnings)
        rootReader.raw("outbounds")
        rootReader.raw("endpoints")

        // 第一遍：登记 tag -> 名称，支持前向引用。
        val outboundInfos = registerOutbounds(ctx, outboundsElement)
        val endpointInfos = registerEndpoints(ctx, root["endpoints"] as? JsonArray)

        // 第二遍：转换节点，代理组延后（成员可能引用后面定义的节点）。
        val proxies = mutableListOf<YMap>()
        val groupInfos = mutableListOf<OutboundInfo>()
        for (info in outboundInfos) {
            when {
                info.type in groupTypes -> groupInfos += info
                info.type == "direct" || info.type == "block" -> {
                    val reader = Reader(info.obj, "outbound「${info.tag ?: info.type}」", warnings)
                    if (reader.has("override_address") || reader.has("override_port")) {
                        reader.raw("override_address")
                        reader.raw("override_port")
                        warnings += "outbound「${info.tag}」的 override_address/override_port 在 mihomo 中无对应项，已忽略"
                    }
                    if (reader.has("detour")) {
                        reader.raw("detour")
                        warnings += "outbound「${info.tag}」为 ${info.type} 类型，其 detour 已忽略"
                    }
                    reader.finish()
                }
                info.type in proxyTypes -> {
                    val proxy = convertProxy(ctx, info)
                    if (proxy != null && info.name != null) {
                        proxies += proxy
                        ctx.proxyNames += info.name
                    }
                }
                info.type == "dns" -> warnings +=
                    "outbound「${info.tag}」类型 dns 已不支持（新版 sing-box 用 route action hijack-dns），已忽略"
                info.type.isEmpty() -> warnings +=
                    "outbound「${info.tag ?: "?"}」缺少 type 字段，已忽略"
                info.type in knownUnsupportedOutbounds -> warnings +=
                    "outbound「${info.tag ?: "?"}」类型「${info.type}」在 mihomo 中无对应协议，已忽略"
                else -> warnings +=
                    "outbound「${info.tag ?: "?"}」类型「${info.type}」未支持，已忽略"
            }
        }
        for (info in endpointInfos) {
            if (info.type == "wireguard") {
                val proxy = convertWireGuard(ctx, info, isEndpoint = true)
                if (proxy != null && info.name != null) {
                    proxies += proxy
                    ctx.proxyNames += info.name
                }
            } else {
                warnings += "endpoint「${info.tag ?: "?"}」类型「${info.type}」未支持，已忽略"
            }
        }

        // 代理组
        val groups = mutableListOf<YMap>()
        for (info in groupInfos) {
            val group = convertGroup(ctx, info)
            if (group != null) groups += group
        }
        var autoGroupName: String? = null
        if (groups.isEmpty()) {
            autoGroupName = uniqueName(ctx, "PROXY", null)
            ctx.groupNames += autoGroupName
            val members = proxies.mapNotNull { it["name"] as? String } + "DIRECT"
            groups += ymap(
                "name" to autoGroupName,
                "type" to "select",
                "proxies" to members,
            )
            warnings += "配置中没有 selector/urltest，已自动创建代理组「$autoGroupName」包含全部节点与 DIRECT"
        }

        // DNS / 路由 / 日志 / 其余顶层字段
        val dnsResult = convertDns(ctx, rootReader)
        val rules = convertRoute(ctx, rootReader, groups)
        val logLevel = convertLog(rootReader)
        convertMiscTopLevel(rootReader)

        val top = YMap()
        top["mixed-port"] = 7890
        top["allow-lan"] = false
        top["mode"] = "rule"
        top["log-level"] = logLevel
        top["ipv6"] = dnsResult.ipv6
        if (dnsResult.hosts.isNotEmpty()) top["hosts"] = dnsResult.hosts
        top["dns"] = dnsResult.dns
        top["proxies"] = proxies
        top["proxy-groups"] = groups
        top["rules"] = rules

        return Result(emitYaml(top), warnings.toList())
    }

    private fun sanitizeName(ctx: Ctx, raw: String, tag: String?): String {
        var name = raw.trim().replace(Regex("[\\r\\n\\t]"), " ")
        if (name.contains(',')) {
            // mihomo 规则以逗号分隔，节点名含逗号会导致规则无法引用。
            name = name.replace(',', '_')
            ctx.warnings += "节点名「$raw」含逗号，已替换为下划线：「$name」"
        }
        if (name.isEmpty()) name = tag ?: "proxy"
        return name
    }

    private fun uniqueName(ctx: Ctx, base: String, tag: String?): String {
        var name = sanitizeName(ctx, base, tag)
        if (name in ctx.usedNames) {
            var suffix = 2
            while ("$name-$suffix" in ctx.usedNames) suffix++
            val renamed = "$name-$suffix"
            ctx.warnings += "名称「$name」与已有节点/组重名，已改名为「$renamed」"
            name = renamed
        }
        ctx.usedNames += name
        return name
    }

    private fun registerOutbounds(ctx: Ctx, outbounds: JsonArray): List<OutboundInfo> {
        val infos = mutableListOf<OutboundInfo>()
        for ((index, element) in outbounds.withIndex()) {
            val obj = element as? JsonObject
            if (obj == null) {
                ctx.warnings += "outbounds 第 ${index + 1} 项不是对象，已忽略"
                continue
            }
            val type = obj["type"].primitiveContent()?.lowercase() ?: ""
            val tag = obj["tag"].primitiveContent()
            when (type) {
                "direct", "block" -> {
                    val target = if (type == "direct") "DIRECT" else "REJECT"
                    if (tag == null) {
                        ctx.warnings += "$type outbound 缺少 tag，无法被规则引用"
                    } else if (tag in ctx.nameByTag) {
                        ctx.warnings += "outbound tag「$tag」重复，后一个已忽略引用登记"
                    } else {
                        ctx.nameByTag[tag] = target
                    }
                    infos += OutboundInfo(obj, type, tag, target)
                }
                in groupTypes, in proxyTypes -> {
                    val name = uniqueName(ctx, tag ?: "$type-${index + 1}", tag)
                    if (tag == null) {
                        ctx.warnings += "$type outbound 缺少 tag，已自动命名为「$name」，但无法被规则引用"
                    } else if (tag in ctx.nameByTag) {
                        ctx.warnings += "outbound tag「$tag」重复，引用将指向第一个；本节点改名为「$name」"
                    } else {
                        ctx.nameByTag[tag] = name
                    }
                    if (type in groupTypes) ctx.groupNames += name
                    ctx.candidateNames += name
                    infos += OutboundInfo(obj, type, tag, name)
                }
                else -> infos += OutboundInfo(obj, type, tag, null)
            }
        }
        return infos
    }

    private fun registerEndpoints(ctx: Ctx, endpoints: JsonArray?): List<OutboundInfo> {
        if (endpoints == null) return emptyList()
        val infos = mutableListOf<OutboundInfo>()
        for ((index, element) in endpoints.withIndex()) {
            val obj = element as? JsonObject
            if (obj == null) {
                ctx.warnings += "endpoints 第 ${index + 1} 项不是对象，已忽略"
                continue
            }
            val type = obj["type"].primitiveContent()?.lowercase() ?: ""
            val tag = obj["tag"].primitiveContent()
            if (type == "wireguard") {
                val name = uniqueName(ctx, tag ?: "wireguard-${index + 1}", tag)
                if (tag == null) {
                    ctx.warnings += "wireguard endpoint 缺少 tag，已自动命名为「$name」，但无法被规则引用"
                } else if (tag in ctx.nameByTag) {
                    ctx.warnings += "endpoint tag「$tag」与已有 outbound 重复，引用将指向第一个"
                } else {
                    ctx.nameByTag[tag] = name
                }
                ctx.candidateNames += name
                infos += OutboundInfo(obj, type, tag, name)
            } else {
                infos += OutboundInfo(obj, type, tag, null)
            }
        }
        return infos
    }

    private fun convertLog(rootReader: Reader): String {
        val log = rootReader.reader("log") ?: return "info"
        if (log.bool("disabled") == true) {
            log.raw("level")
            log.finish()
            return "silent"
        }
        val level = log.str("level")?.lowercase() ?: "info"
        log.finish()
        return when (level) {
            "trace", "debug" -> "debug"
            "info" -> "info"
            "warn", "warning" -> "warning"
            "error" -> "error"
            "fatal", "panic" -> {
                log.warn("log.level「$level」在 mihomo 中无对应级别，已映射为 error")
                "error"
            }
            else -> {
                log.warn("log.level「$level」无法识别，已使用 info")
                "info"
            }
        }
    }

    private fun convertMiscTopLevel(rootReader: Reader) {
        for ((index, element) in rootReader.array("inbounds").withIndex()) {
            val obj = element as? JsonObject
            val type = obj?.get("type").primitiveContent() ?: "?"
            val tag = obj?.get("tag").primitiveContent()
            rootReader.warn(
                "入站「${tag ?: "inbound-${index + 1}"}」（$type）由 App 的 VPN/TUN 接管，已忽略"
            )
        }
        if (rootReader.has("ntp")) {
            rootReader.raw("ntp")
            rootReader.warn("ntp 配置在 mihomo 中无对应项，已忽略")
        }
        rootReader.raw("\$schema") // 仅编辑器提示，无运行语义，静默消费
        for (key in listOf(
            "services", "certificate_providers", "http_clients",
            "network_namespaces", "certificate",
        )) {
            if (rootReader.has(key)) {
                rootReader.raw(key)
                rootReader.warn("顶层 $key 在 mihomo 中无对应项，已忽略")
            }
        }
        rootReader.reader("experimental")?.let { experimental ->
            for (key in experimental.obj.keys) {
                experimental.raw(key)
                experimental.warn("experimental.$key 在 mihomo 中无对应项，已忽略")
            }
        }
        rootReader.finish()
    }

    // ------------------------------------------------------------------
    // 通用小工具
    // ------------------------------------------------------------------

    /** sing-box 时长字符串（"3m"、"1h30m"、"90s"）或纯数字秒 -> 秒。 */
    private fun parseDurationSeconds(value: String?): Int? {
        if (value == null) return null
        val text = value.trim()
        text.toDoubleOrNull()?.let { return it.roundToInt() }
        val regex = Regex("""(\d+(?:\.\d+)?)(ns|us|µs|ms|s|m|h)""")
        var totalSeconds = 0.0
        var matchedLength = 0
        for (match in regex.findAll(text)) {
            matchedLength += match.value.length
            val amount = match.groupValues[1].toDouble()
            totalSeconds += when (match.groupValues[2]) {
                "ns" -> amount / 1_000_000_000.0
                "us", "µs" -> amount / 1_000_000.0
                "ms" -> amount / 1_000.0
                "s" -> amount
                "m" -> amount * 60
                "h" -> amount * 3600
                else -> 0.0
            }
        }
        if (matchedLength == 0 || matchedLength != text.length) return null
        return totalSeconds.roundToInt()
    }

    private fun Reader.durationSeconds(key: String): Int? {
        val raw = str(key) ?: return null
        val seconds = parseDurationSeconds(raw)
        if (seconds == null) warn("$context 字段「$key」时长「$raw」无法解析，已忽略")
        return seconds
    }

    private fun Reader.durationMillis(key: String): Long? {
        val raw = str(key) ?: return null
        val seconds = parseDurationSeconds(raw)
        if (seconds == null) {
            warn("$context 字段「$key」时长「$raw」无法解析，已忽略")
            return null
        }
        // parseDurationSeconds 已按秒取整；亚秒级时长（如 500ms）单独处理。
        val trimmed = raw.trim()
        if (trimmed.endsWith("ms")) {
            trimmed.removeSuffix("ms").toDoubleOrNull()?.let { return it.roundToInt().toLong() }
        }
        return seconds * 1000L
    }

    /** 带宽：优先 up_mbps/down_mbps 整数，其次 up/down 字符串，统一成 "100 Mbps"。 */
    private fun bandwidth(reader: Reader, mbpsKey: String, textKey: String): String? {
        val mbps = reader.int(mbpsKey)
        val text = reader.str(textKey)?.trim()
        return when {
            !text.isNullOrEmpty() ->
                if (text.any { it.isLetter() }) text else "$text Mbps"
            mbps != null -> "$mbps Mbps"
            else -> null
        }
    }

    private fun serverPort(reader: Reader, context: String): Pair<String, Int>? {
        val server = reader.str("server")
        val port = reader.int("server_port")
        if (server.isNullOrEmpty() || port == null) {
            reader.warn("$context 缺少 server/server_port，无法生成节点，已跳过")
            return null
        }
        return server to port
    }

    /** detour -> dialer-proxy。返回要写入 map 的值（可能为 null）。 */
    private fun detourProxy(ctx: Ctx, reader: Reader, selfName: String?, context: String): String? {
        val detourTag = reader.str("detour") ?: return null
        val target = ctx.resolve(detourTag)
        return when {
            target == null -> {
                reader.warn("$context 的 detour「$detourTag」找不到对应 outbound，已忽略")
                null
            }
            target == "DIRECT" -> null // 直连是默认行为，无需 dialer-proxy
            target == selfName -> {
                reader.warn("$context 的 detour 指向自身，已忽略")
                null
            }
            target !in ctx.candidateNames -> {
                reader.warn("$context 的 detour「$detourTag」对应的节点未成功生成，已忽略")
                null
            }
            else -> target
        }
    }

    private fun udpEnabled(reader: Reader, default: Boolean): Boolean {
        if (!reader.has("network")) return default
        val networks = reader.strList("network").map { it.lowercase() }
        return "udp" in networks
    }

    /**
     * sing-box DialerOptions 中 mihomo 有对应项的公共字段：
     * tcp_fast_open->tfo、tcp_multi_path->mptcp、bind_interface->interface-name、
     * routing_mark->routing-mark、domain_strategy->ip-version。
     * 其余拨号字段（domain_resolver/connect_timeout/绑定地址等）留给 finish() 告警。
     */
    private fun applyDialerOptions(reader: Reader, map: YMap, context: String) {
        if (reader.bool("tcp_fast_open") == true) map["tfo"] = true
        if (reader.bool("tcp_multi_path") == true) map["mptcp"] = true
        reader.str("bind_interface")?.takeIf { it.isNotEmpty() }
            ?.let { map["interface-name"] = it }
        reader.int("routing_mark")?.let { map["routing-mark"] = it }
        when (val strategy = reader.str("domain_strategy")?.lowercase()) {
            null -> Unit
            "prefer_ipv4" -> map["ip-version"] = "ipv4-prefer"
            "prefer_ipv6" -> map["ip-version"] = "ipv6-prefer"
            "ipv4_only" -> map["ip-version"] = "ipv4"
            "ipv6_only" -> map["ip-version"] = "ipv6"
            else -> reader.warn("$context 的 domain_strategy「$strategy」无法识别，已忽略")
        }
    }

    /** sing-box multiplex -> mihomo smux（brutal 子项无确切对应，告警忽略）。 */
    private fun applyMultiplex(reader: Reader, map: YMap, context: String) {
        val multiplex = reader.reader("multiplex", "$context.multiplex") ?: return
        if (multiplex.bool("enabled") == false) {
            multiplex.finish()
            return
        }
        val smux = YMap()
        smux["enabled"] = true
        multiplex.str("protocol")?.takeIf { it.isNotEmpty() }
            ?.let { smux["protocol"] = it }
        multiplex.int("max_connections")?.let { smux["max-connections"] = it }
        multiplex.int("min_streams")?.let { smux["min-streams"] = it }
        multiplex.int("max_streams")?.let { smux["max-streams"] = it }
        if (multiplex.bool("padding") == true) smux["padding"] = true
        if (multiplex.has("brutal")) {
            multiplex.raw("brutal")
            multiplex.warn("$context 的 multiplex.brutal 在 mihomo smux 中无确切对应项，已忽略")
        }
        multiplex.finish()
        map["smux"] = smux
    }

    /** sing-box udp_over_tcp（对象或布尔）-> mihomo udp-over-tcp / udp-over-tcp-version。 */
    private fun applyUdpOverTcp(reader: Reader, map: YMap, context: String) {
        if (!reader.has("udp_over_tcp")) return
        val element = reader.raw("udp_over_tcp")
        when (element) {
            is JsonObject -> {
                val sub = Reader(element, "$context.udp_over_tcp", reader.warnings)
                if (sub.bool("enabled") != false) {
                    map["udp-over-tcp"] = true
                    sub.int("version")?.let { map["udp-over-tcp-version"] = it }
                }
                sub.finish()
            }
            is JsonPrimitive -> if (element.booleanOrNull == true) map["udp-over-tcp"] = true
            else -> reader.warn("$context 的 udp_over_tcp 类型不正确，已忽略")
        }
    }

    // ------------------------------------------------------------------
    // TLS / transport
    // ------------------------------------------------------------------

    private data class TlsInfo(
        val enabled: Boolean,
        val serverName: String?,
        val skipCertVerify: Boolean?,
        val alpn: List<String>,
        val fingerprint: String?,
        val certFingerprint: String?,
        val realityPublicKey: String?,
        val realityShortId: String?,
        val disableSni: Boolean?,
    )

    private fun parseTls(reader: Reader, context: String): TlsInfo? {
        val tls = reader.reader("tls", "$context.tls") ?: return null
        val enabled = tls.bool("enabled") ?: true
        val serverName = tls.str("server_name")
        val insecure = tls.bool("insecure")
        val alpn = tls.strList("alpn")
        val disableSni = tls.bool("disable_sni")
        val certFingerprint = tls.str("certificate_public_key_sha256")

        var fingerprint: String? = null
        tls.reader("utls", "$context.tls.utls")?.let { utls ->
            val utlsEnabled = utls.bool("enabled") ?: true
            val fp = utls.str("fingerprint")
            if (utlsEnabled) fingerprint = fp
            utls.finish()
        }

        var realityPublicKey: String? = null
        var realityShortId: String? = null
        tls.reader("reality", "$context.tls.reality")?.let { reality ->
            val realityEnabled = reality.bool("enabled") ?: true
            if (realityEnabled) {
                realityPublicKey = reality.str("public_key")
                realityShortId = reality.str("short_id")
                if (realityPublicKey.isNullOrEmpty()) {
                    reality.warn("$context 的 reality 缺少 public_key，节点可能无法连接")
                }
            } else {
                reality.raw("public_key")
                reality.raw("short_id")
            }
            reality.finish()
        }

        if (tls.has("ech")) {
            tls.raw("ech")
            tls.warn("$context 的 tls.ech 在 mihomo 中无对应项，已忽略")
        }
        tls.finish()

        if (!enabled) {
            if (serverName != null || realityPublicKey != null) {
                tls.warn("$context 的 tls.enabled=false，TLS 设置已忽略")
            }
            return TlsInfo(false, null, null, emptyList(), null, null, null, null, null)
        }
        return TlsInfo(
            enabled = true,
            serverName = serverName,
            skipCertVerify = insecure,
            alpn = alpn,
            fingerprint = fingerprint,
            certFingerprint = certFingerprint,
            realityPublicKey = realityPublicKey,
            realityShortId = realityShortId,
            disableSni = disableSni,
        )
    }

    /**
     * 把 TLS 信息写入节点 map。
     * @param sniKey vmess/vless 用 "servername"，trojan/hysteria2/tuic/anytls/shadowtls/http 用 "sni"
     * @param includeTlsFlag vmess/vless 需要显式 tls: true，其余协议默认即 TLS
     */
    private fun applyTls(map: YMap, tls: TlsInfo?, sniKey: String, includeTlsFlag: Boolean) {
        if (tls == null || !tls.enabled) return
        if (includeTlsFlag) map["tls"] = true
        if (!tls.serverName.isNullOrEmpty()) map[sniKey] = tls.serverName
        if (tls.skipCertVerify != null) map["skip-cert-verify"] = tls.skipCertVerify
        if (tls.alpn.isNotEmpty()) map["alpn"] = tls.alpn
        if (!tls.fingerprint.isNullOrEmpty()) map["client-fingerprint"] = tls.fingerprint
        if (!tls.certFingerprint.isNullOrEmpty()) map["fingerprint"] = tls.certFingerprint
        if (tls.disableSni == true) map["disable-sni"] = true
        if (!tls.realityPublicKey.isNullOrEmpty()) {
            map["reality-opts"] = ymap(
                "public-key" to tls.realityPublicKey,
                "short-id" to tls.realityShortId?.takeIf { it.isNotEmpty() },
            )
        }
    }

    private fun headersMap(reader: Reader, key: String): YMap? {
        val element = reader.raw(key) ?: return null
        val obj = element as? JsonObject
        if (obj == null) {
            reader.warn("${reader.context} 字段「$key」不是对象，已忽略")
            return null
        }
        val headers = YMap()
        for ((name, value) in obj) {
            when (value) {
                is JsonArray -> headers[name] =
                    value.mapNotNull { it.primitiveContent() }.joinToString(", ")
                is JsonPrimitive -> if (value !is JsonNull) headers[name] = value.content
                else -> reader.warn("${reader.context} 的 header「$name」类型不正确，已忽略")
            }
        }
        return headers.takeIf { it.isNotEmpty() }
    }

    private fun applyTransport(
        reader: Reader,
        map: YMap,
        context: String,
        allowed: Set<String>,
    ) {
        val transport = reader.reader("transport", "$context.transport") ?: return
        val type = transport.str("type")?.lowercase()
        when {
            type == null -> transport.warn("$context 的 transport 缺少 type，已忽略")
            type == "tcp" -> Unit // 默认传输，无需 network 字段
            type !in allowed -> transport.warn(
                "$context 的 transport 类型「$type」在 mihomo 中不支持或不适用于该协议，已忽略"
            )
            type == "ws" -> {
                map["network"] = "ws"
                val opts = YMap()
                transport.str("path")?.let { opts["path"] = it }
                headersMap(transport, "headers")?.let { opts["headers"] = it }
                transport.int("max_early_data")?.let { opts["max-early-data"] = it }
                transport.str("early_data_header_name")?.let { opts["early-data-header-name"] = it }
                if (opts.isNotEmpty()) map["ws-opts"] = opts
            }
            type == "grpc" -> {
                map["network"] = "grpc"
                val serviceName = transport.str("service_name")
                map["grpc-opts"] = ymap("grpc-service-name" to (serviceName ?: ""))
                transport.durationSeconds("idle_timeout")?.let {
                    transport.warn("$context 的 transport.idle_timeout 在 mihomo 中无对应项，已忽略")
                }
                transport.durationSeconds("ping_timeout")?.let {
                    transport.warn("$context 的 transport.ping_timeout 在 mihomo 中无对应项，已忽略")
                }
                transport.bool("permit_without_stream")?.let {
                    transport.warn("$context 的 transport.permit_without_stream 在 mihomo 中无对应项，已忽略")
                }
            }
            type == "http" -> {
                map["network"] = "http"
                val opts = YMap()
                opts["method"] = transport.str("method") ?: "GET"
                transport.str("path")?.let { opts["path"] = listOf(it) }
                val headers = YMap()
                val hosts = transport.strList("host")
                if (hosts.isNotEmpty()) headers["Host"] = hosts
                headersMap(transport, "headers")?.forEach { (name, value) ->
                    headers[name] = listOf(value.toString())
                }
                if (headers.isNotEmpty()) opts["headers"] = headers
                map["http-opts"] = opts
            }
            type == "httpupgrade" -> {
                // mihomo 无 httpupgrade 网络类型，近似为 ws（path + Host 头）。
                map["network"] = "ws"
                val opts = YMap()
                transport.str("path")?.let { opts["path"] = it }
                val headers = headersMap(transport, "headers") ?: YMap()
                transport.str("host")?.let { host ->
                    if (!headers.containsKey("Host")) headers["Host"] = host
                }
                if (headers.isNotEmpty()) opts["headers"] = headers
                if (opts.isNotEmpty()) map["ws-opts"] = opts
                transport.warn("$context 的 transport 类型 httpupgrade 在 mihomo 中无对应项，已近似转换为 ws")
            }
            else -> transport.warn("$context 的 transport 类型「$type」未支持，已忽略")
        }
        // 未被上面分支消费的 transport 字段统一告警（但已整体忽略的类型不重复刷屏）。
        if (type != null && (type in allowed || type == "tcp")) transport.finish()
    }

    // ------------------------------------------------------------------
    // 节点转换
    // ------------------------------------------------------------------

    private fun convertProxy(ctx: Ctx, info: OutboundInfo): YMap? {
        if (info.type == "wireguard") return convertWireGuard(ctx, info, isEndpoint = false)
        val context = "outbound「${info.tag ?: info.name}」"
        val reader = Reader(info.obj, context, ctx.warnings)
        val name = info.name ?: return null

        val map = when (info.type) {
            "shadowsocks" -> convertShadowsocks(ctx, reader, name, context)
            "shadowsocksr" -> convertShadowsocksR(ctx, reader, name, context)
            "snell" -> convertSnell(ctx, reader, name, context)
            "vmess" -> convertVmess(ctx, reader, name, context)
            "vless" -> convertVless(ctx, reader, name, context)
            "trojan" -> convertTrojan(ctx, reader, name, context)
            "hysteria2" -> convertHysteria2(ctx, reader, name, context)
            "hysteria" -> convertHysteria(ctx, reader, name, context)
            "tuic" -> convertTuic(ctx, reader, name, context)
            "socks" -> convertSocks(ctx, reader, name, context)
            "http" -> convertHttp(ctx, reader, name, context)
            "anytls" -> convertAnyTls(ctx, reader, name, context)
            "shadowtls" -> convertShadowTls(ctx, reader, name, context)
            else -> null
        }
        if (map != null) applyDialerOptions(reader, map, context)
        reader.finish()
        return map
    }

    private fun baseProxy(name: String, type: String, server: String, port: Int): YMap = ymap(
        "name" to name,
        "type" to type,
        "server" to server,
        "port" to port,
    )

    private fun convertShadowsocks(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val method = reader.str("method") ?: "aes-128-gcm"
        val password = reader.str("password") ?: ""
        val map = baseProxy(name, "ss", server, port)
        map["cipher"] = method
        map["password"] = password
        map["udp"] = udpEnabled(reader, default = true)

        val plugin = reader.str("plugin")
        val pluginOptsText = reader.str("plugin_opts") ?: ""
        if (!plugin.isNullOrEmpty()) {
            applySsPlugin(reader, map, plugin, pluginOptsText, context)
        }
        applyUdpOverTcp(reader, map, context)
        applyMultiplex(reader, map, context)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertShadowsocksR(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val map = baseProxy(name, "ssr", server, port)
        map["cipher"] = reader.str("method") ?: "aes-128-cfb"
        map["password"] = reader.str("password") ?: ""
        reader.str("protocol")?.takeIf { it.isNotEmpty() }?.let { map["protocol"] = it }
        reader.str("protocol_param")?.takeIf { it.isNotEmpty() }
            ?.let { map["protocol-param"] = it }
        reader.str("obfs")?.takeIf { it.isNotEmpty() }?.let { map["obfs"] = it }
        reader.str("obfs_param")?.takeIf { it.isNotEmpty() }?.let { map["obfs-param"] = it }
        map["udp"] = udpEnabled(reader, default = true)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertSnell(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val psk = reader.str("psk")
        if (psk.isNullOrEmpty()) {
            reader.warn("$context 缺少 psk，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "snell", server, port)
        map["psk"] = psk
        val version = reader.int("version") ?: 4
        map["version"] = version
        if (version >= 6) {
            reader.warn("$context 的 snell version $version 可能超出 mihomo 支持范围，节点可能无法连接")
        }
        val obfsMode = reader.str("obfs_mode")?.lowercase()
        val obfsHost = reader.str("obfs_host")
        if (!obfsMode.isNullOrEmpty() && obfsMode != "none") {
            map["obfs-opts"] = ymap(
                "mode" to obfsMode,
                "host" to obfsHost?.takeIf { it.isNotEmpty() },
            )
        }
        if (reader.bool("reuse") == true) map["reuse"] = true
        if (reader.has("userkey")) {
            reader.raw("userkey")
            reader.warn("$context 的 userkey 在 mihomo snell 中无确切对应项，已忽略")
        }
        if (reader.has("mode")) {
            reader.raw("mode")
            reader.warn("$context 的 mode（snell v6） 在 mihomo 中无对应项，已忽略")
        }
        map["udp"] = udpEnabled(reader, default = true)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun applySsPlugin(
        reader: Reader,
        map: YMap,
        plugin: String,
        pluginOptsText: String,
        context: String,
    ) {
        val opts = mutableMapOf<String, String>()
        val flags = mutableSetOf<String>()
        for (part in pluginOptsText.split(';')) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val eq = trimmed.indexOf('=')
            if (eq > 0) opts[trimmed.substring(0, eq)] = trimmed.substring(eq + 1)
            else flags += trimmed
        }
        when (plugin.lowercase()) {
            "obfs-local", "obfs" -> {
                map["plugin"] = "obfs"
                val pluginOpts = YMap()
                pluginOpts["mode"] = opts["obfs"] ?: "http"
                opts["obfs-host"]?.let { pluginOpts["host"] = it }
                map["plugin-opts"] = pluginOpts
                val unknown = opts.keys - setOf("obfs", "obfs-host")
                if (unknown.isNotEmpty() || flags.isNotEmpty()) {
                    reader.warn("$context 的 obfs plugin_opts 中 ${(unknown + flags).joinToString()} 未支持，已忽略")
                }
            }
            "v2ray-plugin" -> {
                map["plugin"] = "v2ray-plugin"
                val pluginOpts = YMap()
                pluginOpts["mode"] = opts["mode"] ?: "websocket"
                opts["host"]?.let { pluginOpts["host"] = it }
                opts["path"]?.let { pluginOpts["path"] = it }
                if ("tls" in flags || opts.containsKey("tls")) pluginOpts["tls"] = true
                if ("mux" in opts) {
                    opts["mux"]?.toIntOrNull()?.let { pluginOpts["mux"] = it }
                }
                map["plugin-opts"] = pluginOpts
                val unknown = opts.keys - setOf("mode", "host", "path", "tls", "mux")
                val unknownFlags = flags - setOf("tls")
                if (unknown.isNotEmpty() || unknownFlags.isNotEmpty()) {
                    reader.warn("$context 的 v2ray-plugin plugin_opts 中 ${(unknown + unknownFlags).joinToString()} 未支持，已忽略")
                }
            }
            else -> reader.warn("$context 的 shadowsocks plugin「$plugin」未支持，已忽略插件设置")
        }
    }

    private fun convertVmess(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val uuid = reader.str("uuid")
        if (uuid.isNullOrEmpty()) {
            reader.warn("$context 缺少 uuid，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "vmess", server, port)
        map["uuid"] = uuid
        map["alterId"] = reader.int("alter_id") ?: reader.int("alterId") ?: 0
        if (reader.bool("global_padding") == true) map["global-padding"] = true
        if (reader.bool("authenticated_length") == true) map["authenticated-length"] = true
        val security = reader.str("security")?.lowercase() ?: "auto"
        map["cipher"] = when (security) {
            "zero" -> {
                reader.warn("$context 的 security「zero」已映射为 cipher none")
                "none"
            }
            else -> security
        }
        map["udp"] = udpEnabled(reader, default = true)
        reader.str("packet_encoding")?.let { encoding ->
            if (encoding != "none") map["packet-encoding"] = encoding
        }
        applyTls(map, parseTls(reader, context), sniKey = "servername", includeTlsFlag = true)
        applyTransport(reader, map, context, setOf("ws", "grpc", "http", "httpupgrade"))
        applyMultiplex(reader, map, context)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertVless(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val uuid = reader.str("uuid")
        if (uuid.isNullOrEmpty()) {
            reader.warn("$context 缺少 uuid，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "vless", server, port)
        map["uuid"] = uuid
        reader.str("flow")?.takeIf { it.isNotEmpty() }?.let { map["flow"] = it }
        reader.str("encryption")?.takeIf { it.isNotEmpty() && it != "none" }
            ?.let { map["encryption"] = it }
        map["udp"] = udpEnabled(reader, default = true)
        reader.str("packet_encoding")?.let { encoding ->
            if (encoding != "none") map["packet-encoding"] = encoding
        }
        applyTls(map, parseTls(reader, context), sniKey = "servername", includeTlsFlag = true)
        applyTransport(reader, map, context, setOf("ws", "grpc", "http", "httpupgrade"))
        applyMultiplex(reader, map, context)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertTrojan(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val password = reader.str("password")
        if (password.isNullOrEmpty()) {
            reader.warn("$context 缺少 password，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "trojan", server, port)
        map["password"] = password
        map["udp"] = udpEnabled(reader, default = true)
        applyTls(map, parseTls(reader, context), sniKey = "sni", includeTlsFlag = false)
        applyTransport(reader, map, context, setOf("ws", "grpc", "httpupgrade"))
        applyMultiplex(reader, map, context)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertHysteria2(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val server = reader.str("server")
        val serverPorts = reader.strList("server_ports")
        val port = reader.int("server_port")
            ?: serverPorts.firstOrNull()
                ?.substringBefore(':')?.substringBefore('-')?.toIntOrNull()
        if (server.isNullOrEmpty() || port == null) {
            reader.warn("$context 缺少 server/server_port，无法生成节点，已跳过")
            return null
        }
        val password = reader.str("password")
        if (password.isNullOrEmpty()) {
            reader.warn("$context 缺少 password，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "hysteria2", server, port)
        if (serverPorts.isNotEmpty()) {
            map["ports"] = serverPorts.joinToString(",") { it.replace(':', '-') }
            reader.durationSeconds("hop_interval")?.let { map["hop-interval"] = it }
        } else if (reader.has("hop_interval")) {
            reader.raw("hop_interval")
            reader.warn("$context 的 hop_interval 仅在设置 server_ports 时有效，已忽略")
        }
        map["password"] = password
        reader.reader("obfs", "$context.obfs")?.let { obfs ->
            val obfsType = obfs.str("type")?.lowercase()
            val obfsPassword = obfs.str("password")
            if (obfsType == "salamander") {
                map["obfs"] = "salamander"
                if (!obfsPassword.isNullOrEmpty()) map["obfs-password"] = obfsPassword
            } else {
                obfs.warn("$context 的 obfs 类型「$obfsType」未支持，已忽略")
            }
            obfs.finish()
        }
        bandwidth(reader, "up_mbps", "up")?.let { map["up"] = it }
        bandwidth(reader, "down_mbps", "down")?.let { map["down"] = it }
        reader.str("bbr_profile")?.takeIf { it.isNotEmpty() }
            ?.let { map["bbr-profile"] = it }
        applyTls(map, parseTls(reader, context), sniKey = "sni", includeTlsFlag = false)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertHysteria(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val server = reader.str("server")
        val serverPorts = reader.strList("server_ports")
        val port = reader.int("server_port")
            ?: serverPorts.firstOrNull()
                ?.substringBefore(':')?.substringBefore('-')?.toIntOrNull()
        if (server.isNullOrEmpty() || port == null) {
            reader.warn("$context 缺少 server/server_port，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "hysteria", server, port)
        if (serverPorts.isNotEmpty()) {
            map["ports"] = serverPorts.joinToString(",") { it.replace(':', '-') }
            reader.durationSeconds("hop_interval")?.let { map["hop-interval"] = it }
        } else if (reader.has("hop_interval")) {
            reader.raw("hop_interval")
            reader.warn("$context 的 hop_interval 仅在设置 server_ports 时有效，已忽略")
        }
        val authStr = reader.str("auth_str")
        val auth = reader.str("auth")
        when {
            !authStr.isNullOrEmpty() -> map["auth-str"] = authStr
            !auth.isNullOrEmpty() -> {
                // sing-box 的 auth 是 auth_str 的 base64，mihomo 需要明文 auth-str。
                val decoded = try {
                    String(Base64.getDecoder().decode(auth), Charsets.UTF_8)
                } catch (e: IllegalArgumentException) {
                    null
                }
                if (decoded != null) {
                    map["auth-str"] = decoded
                } else {
                    reader.warn("$context 的 auth 不是有效 base64，已原样写入 auth-str")
                    map["auth-str"] = auth
                }
            }
        }
        reader.str("protocol")?.let { map["protocol"] = it }
        reader.str("obfs")?.takeIf { it.isNotEmpty() }?.let { map["obfs"] = it }
        bandwidth(reader, "up_mbps", "up")?.let { map["up"] = it }
        bandwidth(reader, "down_mbps", "down")?.let { map["down"] = it }
        applyTls(map, parseTls(reader, context), sniKey = "sni", includeTlsFlag = false)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertTuic(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val uuid = reader.str("uuid")
        val password = reader.str("password")
        if (uuid.isNullOrEmpty() || password.isNullOrEmpty()) {
            reader.warn("$context 缺少 uuid/password，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "tuic", server, port)
        map["uuid"] = uuid
        map["password"] = password
        reader.str("congestion_control")?.let { map["congestion-controller"] = it }
        reader.str("udp_relay_mode")?.let { map["udp-relay-mode"] = it }
        if (reader.bool("zero_rtt_handshake") == true) map["reduce-rtt"] = true
        reader.durationMillis("heartbeat")?.let { map["heartbeat-interval"] = it }
        if (reader.has("udp_over_stream")) {
            reader.raw("udp_over_stream")
            reader.warn("$context 的 udp_over_stream 在 mihomo 中无对应项，已忽略")
        }
        applyTls(map, parseTls(reader, context), sniKey = "sni", includeTlsFlag = false)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertSocks(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val version = reader.str("version")
        if (version != null && version != "5") {
            reader.warn("$context 的 socks version「$version」在 mihomo 中只支持 5，已按 socks5 转换")
        }
        val map = baseProxy(name, "socks5", server, port)
        reader.str("username")?.takeIf { it.isNotEmpty() }?.let { map["username"] = it }
        reader.str("password")?.takeIf { it.isNotEmpty() }?.let { map["password"] = it }
        map["udp"] = udpEnabled(reader, default = false)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertHttp(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val map = baseProxy(name, "http", server, port)
        reader.str("username")?.takeIf { it.isNotEmpty() }?.let { map["username"] = it }
        reader.str("password")?.takeIf { it.isNotEmpty() }?.let { map["password"] = it }
        headersMap(reader, "headers")?.let { map["headers"] = it }
        val tls = parseTls(reader, context)
        if (tls != null && tls.enabled) {
            map["tls"] = true
            applyTls(map, tls, sniKey = "sni", includeTlsFlag = false)
        }
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertAnyTls(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val password = reader.str("password")
        if (password.isNullOrEmpty()) {
            reader.warn("$context 缺少 password，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "anytls", server, port)
        map["password"] = password
        reader.durationSeconds("idle_session_check_interval")
            ?.let { map["idle-session-check-interval"] = it }
        reader.durationSeconds("idle_session_timeout")
            ?.let { map["idle-session-timeout"] = it }
        reader.int("min_idle_session")?.let { map["min-idle-session"] = it }
        val paddingScheme = reader.strList("padding_scheme")
        if (paddingScheme.isNotEmpty()) map["padding-scheme"] = paddingScheme
        applyTls(map, parseTls(reader, context), sniKey = "sni", includeTlsFlag = false)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        return map
    }

    private fun convertShadowTls(ctx: Ctx, reader: Reader, name: String, context: String): YMap? {
        val (server, port) = serverPort(reader, context) ?: return null
        val password = reader.str("password")
        if (password.isNullOrEmpty()) {
            reader.warn("$context 缺少 password，无法生成节点，已跳过")
            return null
        }
        val map = baseProxy(name, "shadow-tls", server, port)
        map["password"] = password
        map["version"] = reader.int("version") ?: 2
        if (reader.bool("strict_mode") == true) map["strict-mode"] = true
        applyTls(map, parseTls(reader, context), sniKey = "sni", includeTlsFlag = false)
        val dialer = detourProxy(ctx, reader, name, context)
        if (dialer != null) {
            map["dialer-proxy"] = dialer
        } else if (!reader.has("detour")) {
            reader.warn("$context 缺少 detour（底层代理），mihomo 的 shadow-tls 需要 dialer-proxy，节点可能无法使用")
        }
        return map
    }

    // ------------------------------------------------------------------
    // WireGuard（outbound 旧格式 + endpoint 新格式）
    // ------------------------------------------------------------------

    private data class WgPeer(
        val server: String?,
        val port: Int?,
        val publicKey: String?,
        val preSharedKey: String?,
        val reserved: List<Int>,
        val allowedIps: List<String>,
        val keepalive: Int?,
    )

    private fun parseReserved(reader: Reader, context: String): List<Int> {
        val element = reader.raw("reserved") ?: return emptyList()
        return when (element) {
            is JsonArray -> element.mapNotNull {
                (it as? JsonPrimitive)?.let { p -> p.intOrNull ?: p.content.toIntOrNull() }
            }
            is JsonPrimitive -> {
                val text = element.content.trim()
                when {
                    text.isEmpty() -> emptyList()
                    text.contains(',') -> text.split(',').mapNotNull { it.trim().toIntOrNull() }
                    else -> try {
                        Base64.getDecoder().decode(text).map { it.toInt() and 0xFF }
                    } catch (e: IllegalArgumentException) {
                        reader.warn("$context 的 reserved 无法解析，已忽略")
                        emptyList()
                    }
                }
            }
            else -> emptyList()
        }
    }

    private fun convertWireGuard(ctx: Ctx, info: OutboundInfo, isEndpoint: Boolean): YMap? {
        val context = if (isEndpoint) {
            "endpoint「${info.tag ?: info.name}」"
        } else {
            "outbound「${info.tag ?: info.name}」"
        }
        val reader = Reader(info.obj, context, ctx.warnings)
        val name = info.name ?: return null

        val privateKey = reader.str("private_key")
        if (privateKey.isNullOrEmpty()) {
            reader.warn("$context 缺少 private_key，无法生成节点，已跳过")
            reader.finish()
            return null
        }

        // 本地地址：endpoint 用 address，旧 outbound 用 local_address。
        val addresses = reader.strList("address") + reader.strList("local_address")
        var ip: String? = null
        var ipv6: String? = null
        for (address in addresses) {
            val host = address.substringBefore('/')
            if (host.contains(':')) {
                if (ipv6 == null) ipv6 = host
            } else if (ip == null) {
                ip = host
            }
        }
        if (ip == null && ipv6 == null) {
            reader.warn("$context 缺少本地地址（address/local_address），节点可能无法使用")
        }

        // Peers：endpoint 用 peers 数组，旧 outbound 用 server/peer_public_key 等平铺字段。
        val peers = mutableListOf<WgPeer>()
        val peerElements = reader.array("peers")
        if (peerElements.isNotEmpty()) {
            for ((index, element) in peerElements.withIndex()) {
                val peerObj = element as? JsonObject
                if (peerObj == null) {
                    reader.warn("$context 的 peers 第 ${index + 1} 项不是对象，已忽略")
                    continue
                }
                val peer = Reader(peerObj, "$context.peers[${index + 1}]", ctx.warnings)
                var peerServer = peer.str("address") ?: peer.str("server")
                var peerPort = peer.int("port") ?: peer.int("server_port")
                peer.str("endpoint")?.let { endpoint ->
                    // "host:port" 或 "[ipv6]:port"
                    val host: String
                    val portText: String
                    if (endpoint.startsWith("[")) {
                        host = endpoint.substringAfter('[').substringBefore(']')
                        portText = endpoint.substringAfter("]:", "")
                    } else {
                        host = endpoint.substringBeforeLast(':')
                        portText = endpoint.substringAfterLast(':', "")
                    }
                    if (peerServer == null) peerServer = host
                    if (peerPort == null) peerPort = portText.toIntOrNull()
                }
                peers += WgPeer(
                    server = peerServer,
                    port = peerPort,
                    publicKey = peer.str("public_key"),
                    preSharedKey = peer.str("pre_shared_key"),
                    reserved = parseReserved(peer, "$context.peers[${index + 1}]"),
                    allowedIps = peer.strList("allowed_ips"),
                    keepalive = peer.int("persistent_keepalive_interval")
                        ?: peer.durationSeconds("persistent_keepalive"),
                )
                peer.finish()
            }
            // endpoint 模式下平铺字段不存在，消费掉避免误报。
            reader.raw("server")
            reader.raw("server_port")
            reader.raw("peer_public_key")
            reader.raw("pre_shared_key")
            reader.raw("reserved")
        } else {
            peers += WgPeer(
                server = reader.str("server"),
                port = reader.int("server_port"),
                publicKey = reader.str("peer_public_key"),
                preSharedKey = reader.str("pre_shared_key"),
                reserved = parseReserved(reader, context),
                allowedIps = reader.strList("allowed_ips"),
                keepalive = reader.int("persistent_keepalive_interval"),
            )
        }

        if (peers.isEmpty() || peers.all { it.publicKey.isNullOrEmpty() }) {
            reader.warn("$context 缺少 peer public_key，无法生成节点，已跳过")
            reader.finish()
            return null
        }

        val map = YMap()
        map["name"] = name
        map["type"] = "wireguard"
        if (peers.size == 1) {
            val peer = peers[0]
            if (!peer.server.isNullOrEmpty()) map["server"] = peer.server
            if (peer.port != null) map["port"] = peer.port
            if (peer.server.isNullOrEmpty() || peer.port == null) {
                reader.warn("$context 的 peer 缺少 address/port，节点可能无法连接")
            }
            if (ip != null) map["ip"] = ip
            if (ipv6 != null) map["ipv6"] = ipv6
            map["private-key"] = privateKey
            map["public-key"] = peer.publicKey
            if (!peer.preSharedKey.isNullOrEmpty()) map["pre-shared-key"] = peer.preSharedKey
            if (peer.reserved.isNotEmpty()) map["reserved"] = peer.reserved
            if (peer.allowedIps.isNotEmpty()) map["allowed-ips"] = peer.allowedIps
            if (peer.keepalive != null) map["persistent-keepalive"] = peer.keepalive
        } else {
            // mihomo 支持 peers 列表写法，多 peer 直接映射。
            if (ip != null) map["ip"] = ip
            if (ipv6 != null) map["ipv6"] = ipv6
            map["private-key"] = privateKey
            map["peers"] = peers.map { peer ->
                ymap(
                    "server" to peer.server,
                    "port" to peer.port,
                    "public-key" to peer.publicKey,
                    "pre-shared-key" to peer.preSharedKey?.takeIf { it.isNotEmpty() },
                    "reserved" to peer.reserved.takeIf { it.isNotEmpty() },
                    "allowed-ips" to peer.allowedIps.takeIf { it.isNotEmpty() },
                    "persistent-keepalive" to peer.keepalive,
                )
            }
            reader.warn("$context 有 ${peers.size} 个 peer，已映射为 mihomo 的 peers 列表")
        }
        reader.int("mtu")?.let { map["mtu"] = it }
        map["udp"] = true
        applyDialerOptions(reader, map, context)
        detourProxy(ctx, reader, name, context)?.let { map["dialer-proxy"] = it }
        reader.finish()
        return map
    }

    // ------------------------------------------------------------------
    // 代理组
    // ------------------------------------------------------------------

    private fun groupMembers(
        ctx: Ctx,
        reader: Reader,
        context: String,
    ): MutableList<String> {
        val members = mutableListOf<String>()
        for (tag in reader.strList("outbounds")) {
            val member = ctx.resolve(tag)
            when {
                member == null ->
                    reader.warn("$context 的成员「$tag」找不到对应 outbound，已忽略")
                !ctx.isValidTarget(member) ->
                    reader.warn("$context 的成员「$tag」对应的节点未成功生成，已忽略")
                member !in members -> members += member
            }
        }
        if (members.isEmpty()) {
            reader.warn("$context 没有可用成员，已填入 DIRECT 保证配置合法")
            members += "DIRECT"
        }
        return members
    }

    private fun convertGroup(ctx: Ctx, info: OutboundInfo): YMap? {
        val context = "outbound「${info.tag ?: info.name}」"
        val reader = Reader(info.obj, context, ctx.warnings)
        val name = info.name ?: return null
        val members = groupMembers(ctx, reader, context)

        if (reader.has("detour")) {
            reader.raw("detour")
            reader.warn("$context 为 ${info.type} 代理组，其 detour 在 mihomo 中无对应项，已忽略")
        }
        if (reader.bool("interrupt_exist_connections") == true) {
            reader.warn("$context 的 interrupt_exist_connections 在 mihomo 中无对应项，已忽略")
        }

        val map = YMap()
        map["name"] = name
        when (info.type) {
            "selector" -> {
                map["type"] = "select"
                val defaultTag = reader.str("default")
                if (!defaultTag.isNullOrEmpty()) {
                    val defaultName = ctx.resolve(defaultTag)
                    when {
                        defaultName == null ->
                            reader.warn("$context 的 default「$defaultTag」找不到对应 outbound，已忽略")
                        defaultName in members -> {
                            if (members.first() != defaultName) {
                                members.remove(defaultName)
                                members.add(0, defaultName)
                                reader.warn(
                                    "$context 的 default「$defaultTag」已通过置于成员首位实现（mihomo select 组默认选第一个）"
                                )
                            }
                        }
                        else ->
                            reader.warn("$context 的 default「$defaultTag」不在成员列表中，已忽略")
                    }
                }
                map["proxies"] = members
            }
            "urltest" -> {
                map["type"] = "url-test"
                map["proxies"] = members
                map["url"] = reader.str("url") ?: "https://www.gstatic.com/generate_204"
                map["interval"] = reader.durationSeconds("interval") ?: 180
                map["tolerance"] = reader.int("tolerance") ?: 50
                if (reader.has("idle_timeout")) {
                    reader.raw("idle_timeout")
                    reader.warn("$context 的 idle_timeout 在 mihomo 中无对应项，已忽略")
                }
            }
            else -> return null
        }
        reader.finish()
        return map
    }

    // ------------------------------------------------------------------
    // 路由规则
    // ------------------------------------------------------------------

    private val privateCidrsV4 = listOf(
        "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8",
        "169.254.0.0/16", "100.64.0.0/10", "192.0.0.0/24", "198.18.0.0/15",
    )
    private val privateCidrsV6 = listOf(
        "::1/128", "fc00::/7", "fe80::/10",
    )

    private fun convertRoute(ctx: Ctx, rootReader: Reader, groups: List<YMap>): List<String> {
        val route = rootReader.reader("route")
        val rules = mutableListOf<String>()
        var finalTag: String? = null

        if (route == null) {
            rootReader.warn("配置缺少 route，已生成仅含 MATCH 的规则")
        } else {
            finalTag = route.str("final")
            for (element in route.array("rule_set")) {
                val tag = (element as? JsonObject)?.get("tag").primitiveContent()
                route.warn(
                    "route.rule_set「${tag ?: "?"}」为 sing-box .srs 规则集，与 mihomo rule-providers 格式不兼容，已忽略"
                )
            }
            for ((index, element) in route.array("rules").withIndex()) {
                val obj = element as? JsonObject
                if (obj == null) {
                    route.warn("route.rules 第 ${index + 1} 项不是对象，已忽略")
                    continue
                }
                rules += convertRule(ctx, obj, index)
            }
            route.finish()
        }

        // MATCH 置于末尾
        val fallbackGroup = groups.firstOrNull()?.get("name") as? String ?: "DIRECT"
        val finalTarget = when {
            finalTag.isNullOrEmpty() -> {
                if (route != null) {
                    rootReader.warn("route.final 未指定，MATCH 已指向第一个代理组「$fallbackGroup」")
                }
                fallbackGroup
            }
            else -> {
                val resolved = ctx.resolve(finalTag)
                if (resolved == null || !ctx.isValidTarget(resolved)) {
                    rootReader.warn("route.final「$finalTag」找不到可用 outbound，MATCH 已指向「$fallbackGroup」")
                    fallbackGroup
                } else {
                    resolved
                }
            }
        }
        rules += "MATCH,$finalTarget"
        return rules
    }

    /** 一组条件：组内为 OR，组间为 AND（与 sing-box 语义一致）。 */
    private fun convertRule(ctx: Ctx, obj: JsonObject, index: Int): List<String> {
        val context = "route.rules[${index + 1}]"
        val reader = Reader(obj, context, ctx.warnings)

        // 逻辑规则：子规则全部可映射时用 AND/OR 复合，否则告警跳过。
        if (reader.str("type")?.lowercase() == "logical") {
            return convertLogicalRule(ctx, reader, context)
        }

        val action = reader.str("action")?.lowercase()
        val outboundTag = reader.str("outbound")
        val invert = reader.bool("invert") == true
        val method = reader.str("method")?.lowercase()
        if (reader.has("no_drop")) {
            reader.raw("no_drop")
            reader.warn("$context 的 no_drop 在 mihomo 中无对应项，已忽略")
        }

        val target: String = when (action) {
            null, "route" -> {
                if (outboundTag.isNullOrEmpty()) {
                    reader.warn("$context 缺少 outbound，已跳过该规则")
                    reader.finish()
                    return emptyList()
                }
                val resolved = ctx.resolve(outboundTag)
                if (resolved == null || !ctx.isValidTarget(resolved)) {
                    reader.warn("$context 的 outbound「$outboundTag」找不到可用节点/组，已跳过该规则")
                    reader.finish()
                    return emptyList()
                }
                resolved
            }
            "reject" -> if (method == "drop") "REJECT-DROP" else "REJECT"
            "sniff", "resolve", "hijack-dns", "route-options" -> {
                reader.warn("$context 的 action「$action」在 mihomo 中无对应项，已跳过该规则")
                reader.finish()
                return emptyList()
            }
            else -> {
                reader.warn("$context 的 action「$action」未支持，已跳过该规则")
                reader.finish()
                return emptyList()
            }
        }

        val groups = extractConditions(reader, context)
            ?: run {
                reader.finish()
                return emptyList()
            }

        val unknown = reader.remainingKeys()
        if (unknown.isNotEmpty()) {
            // 未知条件字段若直接忽略会放大匹配范围，整条跳过更安全。
            reader.warn("$context 含未支持字段 ${unknown.joinToString()}，为避免放大匹配范围已整条跳过")
            return emptyList()
        }

        if (groups.isEmpty()) {
            reader.warn("$context 没有可映射的匹配条件，已跳过")
            return emptyList()
        }
        return buildRules(groups, invert, target)
    }

    private fun convertLogicalRule(ctx: Ctx, reader: Reader, context: String): List<String> {
        val mode = reader.str("mode")?.lowercase()
        val outboundTag = reader.str("outbound")
        val invert = reader.bool("invert") == true
        val action = reader.str("action")?.lowercase()
        val subElements = reader.array("rules")

        if (mode != "and" && mode != "or") {
            reader.warn("$context 逻辑规则 mode「$mode」无法识别，已跳过")
            reader.finish()
            return emptyList()
        }
        if (action != null && action != "route" && action != "reject") {
            reader.warn("$context 逻辑规则的 action「$action」未支持，已跳过")
            reader.finish()
            return emptyList()
        }
        val method = reader.str("method")?.lowercase()
        val target: String? = if (action == "reject") {
            if (method == "drop") "REJECT-DROP" else "REJECT"
        } else {
            outboundTag?.let { ctx.resolve(it) }
        }
        if (target == null || !ctx.isValidTarget(target)) {
            reader.warn("$context 逻辑规则的 outbound「$outboundTag」找不到可用节点/组，已跳过")
            reader.finish()
            return emptyList()
        }

        val subExpressions = mutableListOf<String>()
        for ((subIndex, element) in subElements.withIndex()) {
            val subObj = element as? JsonObject
            if (subObj == null) {
                reader.warn("$context 子规则 ${subIndex + 1} 不是对象，整条逻辑规则已跳过")
                reader.finish()
                return emptyList()
            }
            val expression = logicalSubExpression(
                ctx, subObj, "$context.rules[${subIndex + 1}]",
            )
            if (expression == null) {
                reader.warn("$context 子规则 ${subIndex + 1} 含未支持条件，整条逻辑规则已跳过")
                reader.finish()
                return emptyList()
            }
            subExpressions += "($expression)"
        }
        reader.finish()
        if (subExpressions.isEmpty()) {
            reader.warn("$context 逻辑规则没有子规则，已跳过")
            return emptyList()
        }
        val combined = if (subExpressions.size == 1) {
            subExpressions[0].removeSurrounding("(", ")")
        } else {
            "${mode.uppercase()},(${subExpressions.joinToString(",")})"
        }
        val rule = if (invert) "NOT,(($combined)),$target" else "$combined,$target"
        return listOf(rule)
    }

    /** 逻辑规则子规则 -> mihomo 逻辑表达式（支持嵌套 logical 与 invert），不支持返回 null。 */
    private fun logicalSubExpression(ctx: Ctx, obj: JsonObject, context: String): String? {
        val reader = Reader(obj, context, ctx.warnings)
        val invert = reader.bool("invert") == true
        val expression: String = if (reader.str("type")?.lowercase() == "logical") {
            val mode = reader.str("mode")?.lowercase()
            if (mode != "and" && mode != "or") return null
            val subs = mutableListOf<String>()
            for ((subIndex, element) in reader.array("rules").withIndex()) {
                val subObj = element as? JsonObject ?: return null
                val sub = logicalSubExpression(ctx, subObj, "$context.rules[${subIndex + 1}]")
                    ?: return null
                subs += "($sub)"
            }
            if (subs.isEmpty() || reader.remainingKeys().isNotEmpty()) return null
            if (subs.size == 1) subs[0].removeSurrounding("(", ")")
            else "${mode.uppercase()},(${subs.joinToString(",")})"
        } else {
            val groups = extractConditions(reader, context)
            if (groups == null || groups.isEmpty() || reader.remainingKeys().isNotEmpty()) {
                return null
            }
            logicExpression(groups)
        }
        return if (invert) "NOT,(($expression))" else expression
    }

    /**
     * 提取一条规则的匹配条件。返回 null 表示含无法映射的条件、整条应跳过；
     * 返回空列表表示没有条件字段。
     */
    private fun extractConditions(reader: Reader, context: String): List<List<String>>? {
        val groups = mutableListOf<List<String>>()
        var unsupported = false

        fun addAtoms(atoms: List<String>) {
            val valid = atoms.filter { atom ->
                // 规则以逗号分隔，条件值本身含逗号无法表达。
                val valuePart = atom.substringAfter(',', "")
                val ok = !valuePart.removeSuffix(",no-resolve").contains(',')
                if (!ok) reader.warn("$context 条件「$atom」的值含逗号，mihomo 规则无法表达，已忽略该条件值")
                ok
            }
            if (valid.isNotEmpty()) groups += valid
        }

        fun domainAtoms(key: String, ruleType: String, normalizeSuffix: Boolean = false) {
            if (!reader.has(key)) return
            addAtoms(reader.strList(key).map { value ->
                val normalized = if (normalizeSuffix) value.removePrefix(".") else value
                "$ruleType,$normalized"
            })
        }

        domainAtoms("domain", "DOMAIN")
        domainAtoms("domain_suffix", "DOMAIN-SUFFIX", normalizeSuffix = true)
        domainAtoms("domain_keyword", "DOMAIN-KEYWORD")
        domainAtoms("domain_regex", "DOMAIN-REGEX")

        fun cidrAtoms(key: String, ruleTypeV4: String, ruleTypeV6: String) {
            if (!reader.has(key)) return
            addAtoms(reader.strList(key).map { cidr ->
                val isV6 = cidr.contains(':')
                val withPrefix = if (cidr.contains('/')) cidr else cidr + if (isV6) "/128" else "/32"
                // sing-box ip_cidr 只匹配 IP 本身、不触发域名解析，对应 mihomo 的 no-resolve。
                "${if (isV6) ruleTypeV6 else ruleTypeV4},$withPrefix,no-resolve"
            })
        }
        cidrAtoms("ip_cidr", "IP-CIDR", "IP-CIDR6")
        cidrAtoms("source_ip_cidr", "SRC-IP-CIDR", "SRC-IP-CIDR6")

        fun privateAtoms(key: String, ruleTypeV4: String, ruleTypeV6: String) {
            if (!reader.has(key)) return
            if (reader.bool(key) == true) {
                addAtoms(
                    privateCidrsV4.map { "$ruleTypeV4,$it,no-resolve" } +
                        privateCidrsV6.map { "$ruleTypeV6,$it,no-resolve" }
                )
            } else {
                reader.warn("$context 的 $key=false（匹配公网 IP）无法用 mihomo 规则直接表达，整条规则已跳过")
                unsupported = true
            }
        }
        privateAtoms("ip_is_private", "IP-CIDR", "IP-CIDR6")
        privateAtoms("source_ip_is_private", "SRC-IP-CIDR", "SRC-IP-CIDR6")

        fun portAtoms(intKey: String, rangeKey: String, ruleType: String) {
            if (reader.has(intKey)) {
                addAtoms(reader.intList(intKey).map { "$ruleType,$it" })
            }
            if (reader.has(rangeKey)) {
                addAtoms(reader.strList(rangeKey).mapNotNull { range ->
                    val parts = range.split(':', '-')
                    when {
                        parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty() ->
                            "$ruleType,${parts[0]}-${parts[1]}"
                        parts.size == 2 && parts[0].isEmpty() && parts[1].isNotEmpty() ->
                            "$ruleType,1-${parts[1]}"
                        parts.size == 2 && parts[0].isNotEmpty() && parts[1].isEmpty() ->
                            "$ruleType,${parts[0]}-65535"
                        else -> {
                            reader.warn("$context 的 $rangeKey「$range」无法解析，已忽略")
                            null
                        }
                    }
                })
            }
        }
        portAtoms("port", "port_range", "DST-PORT")
        portAtoms("source_port", "source_port_range", "SRC-PORT")

        if (reader.has("network")) {
            addAtoms(reader.strList("network").mapNotNull { network ->
                when (network.lowercase()) {
                    "tcp" -> "NETWORK,TCP"
                    "udp" -> "NETWORK,UDP"
                    else -> {
                        reader.warn("$context 的 network「$network」未支持，已忽略")
                        null
                    }
                }
            })
        }
        domainAtoms("process_name", "PROCESS-NAME")
        domainAtoms("process_path", "PROCESS-PATH")
        domainAtoms("process_path_regex", "PROCESS-PATH-REGEX")
        if (reader.has("package_name_regex")) {
            val patterns = reader.strList("package_name_regex")
            if (patterns.isNotEmpty()) {
                reader.warn("$context 的 package_name_regex 已映射为 PROCESS-NAME-REGEX（mihomo 安卓版以包名匹配进程）")
                addAtoms(patterns.map { "PROCESS-NAME-REGEX,$it" })
            }
        }
        if (reader.has("package_name")) {
            val packages = reader.strList("package_name")
            if (packages.isNotEmpty()) {
                reader.warn("$context 的 package_name 已映射为 PROCESS-NAME（mihomo 安卓版以包名匹配进程）")
                addAtoms(packages.map { "PROCESS-NAME,$it" })
            }
        }
        if (reader.has("user_id")) {
            addAtoms(reader.intList("user_id").map { "UID,$it" })
        }
        domainAtoms("geosite", "GEOSITE")
        if (reader.has("geoip")) {
            addAtoms(reader.strList("geoip").map { "GEOIP,$it,no-resolve" })
        }
        if (reader.has("auth_user")) {
            addAtoms(reader.strList("auth_user").map { "IN-USER,$it" })
        }

        // 以下条件无法映射：出现即整条跳过，避免放大匹配范围。
        val unsupportedKeys = mapOf(
            "rule_set" to "rule_set 为 sing-box .srs 规则集，与 mihomo rule-providers 不兼容",
            "clash_mode" to "clash_mode 由 App 的模式切换控制",
            "inbound" to "inbound 入站条件在 mihomo 中无对应项",
            "ip_version" to "ip_version 在 mihomo 中无对应项",
            "query_type" to "query_type 仅用于 DNS 规则",
            "protocol" to "protocol 嗅探条件在 mihomo 中无对应项",
            "wifi_ssid" to "wifi_ssid 在 mihomo 中无对应项",
            "wifi_bssid" to "wifi_bssid 在 mihomo 中无对应项",
            "user" to "user（用户名）在 mihomo 中无对应项",
            "source_geoip" to "source_geoip 在 mihomo 中无对应项",
            "source_port_range_is_private" to "该条件在 mihomo 中无对应项",
            "network_type" to "network_type（wifi/蜂窝等）在 mihomo 中无对应项",
            "network_is_expensive" to "network_is_expensive 在 mihomo 中无对应项",
            "network_is_constrained" to "network_is_constrained 在 mihomo 中无对应项",
            "interface_address" to "interface_address 在 mihomo 中无对应项",
            "default_interface_address" to "default_interface_address 在 mihomo 中无对应项",
            "network_interface_address" to "network_interface_address 在 mihomo 中无对应项",
            "gateway_mac_address" to "gateway_mac_address 在 mihomo 中无对应项",
            "source_mac_address" to "source_mac_address 在 mihomo 中无对应项",
            "source_hostname" to "source_hostname 在 mihomo 中无对应项",
            "client" to "client（嗅探客户端类型）在 mihomo 中无对应项",
            "preferred_by" to "preferred_by 在 mihomo 中无对应项",
        )
        for ((key, reason) in unsupportedKeys) {
            if (reader.has(key)) {
                reader.raw(key)
                reader.warn("$context 的 $key 未支持（$reason），整条规则已跳过")
                unsupported = true
            }
        }

        return if (unsupported) null else groups
    }

    /** 条件组 -> mihomo 逻辑表达式（不含目标），如 AND,((DOMAIN,x),(NETWORK,UDP))。 */
    private fun logicExpression(groups: List<List<String>>): String {
        val groupExpressions = groups.map { atoms ->
            if (atoms.size == 1) {
                "(${atoms[0]})"
            } else {
                "(OR,(${atoms.joinToString(",") { "($it)" }}))"
            }
        }
        return if (groupExpressions.size == 1) {
            groupExpressions[0].removeSurrounding("(", ")")
        } else {
            "AND,(${groupExpressions.joinToString(",")})"
        }
    }

    private fun buildRules(
        groups: List<List<String>>,
        invert: Boolean,
        target: String,
    ): List<String> {
        if (!invert && groups.size == 1) {
            // 单条件组：组内 OR 展开为多条规则，最易读。
            return groups[0].map { "$it,$target" }
        }
        val expression = logicExpression(groups)
        return if (invert) {
            listOf("NOT,(($expression)),$target")
        } else {
            listOf("$expression,$target")
        }
    }

    // ------------------------------------------------------------------
    // DNS
    // ------------------------------------------------------------------

    private data class DnsResult(val dns: YMap, val ipv6: Boolean, val hosts: YMap)

    private class DnsServerInfo(
        val tag: String?,
        val nameserver: String?, // null 表示 fakeip 或不支持
        val isFakeIp: Boolean,
        val hosts: YMap = YMap(), // hosts 服务器的 predefined 映射
    )

    private fun convertDns(ctx: Ctx, rootReader: Reader): DnsResult {
        val warnings = ctx.warnings
        val dnsReader = rootReader.reader("dns")

        var ipv6 = true
        var fakeIpRange: String? = null
        var fakeIpRange6: String? = null
        val servers = mutableListOf<DnsServerInfo>()
        val serverByTag = mutableMapOf<String, DnsServerInfo>()
        var finalTag: String? = null
        val policy = YMap()

        if (dnsReader == null) {
            warnings += "配置未提供 dns，已生成默认 DNS（fake-ip + 公共解析器）"
        } else {
            finalTag = dnsReader.str("final")
            when (val strategy = dnsReader.str("strategy")?.lowercase()) {
                null -> Unit
                "prefer_ipv4" -> {
                    ipv6 = true
                    warnings += "dns.strategy「prefer_ipv4」已粗映射为 ipv6: true（mihomo 无偏好顺序设置）"
                }
                "prefer_ipv6" -> {
                    ipv6 = true
                    warnings += "dns.strategy「prefer_ipv6」已粗映射为 ipv6: true"
                }
                "ipv4_only" -> {
                    ipv6 = false
                    warnings += "dns.strategy「ipv4_only」已映射为 ipv6: false"
                }
                "ipv6_only" -> {
                    ipv6 = true
                    warnings += "dns.strategy「ipv6_only」已粗映射为 ipv6: true（mihomo 无法只用 IPv6）"
                }
                else -> warnings += "dns.strategy「$strategy」无法识别，已忽略"
            }

            // 旧版 dns.fakeip 对象
            dnsReader.reader("fakeip", "dns.fakeip")?.let { fakeip ->
                if (fakeip.bool("enabled") != false) {
                    fakeIpRange = fakeip.str("inet4_range") ?: fakeIpRange
                    fakeIpRange6 = fakeip.str("inet6_range") ?: fakeIpRange6
                }
                fakeip.finish()
            }

            for ((index, element) in dnsReader.array("servers").withIndex()) {
                val obj = element as? JsonObject
                if (obj == null) {
                    warnings += "dns.servers 第 ${index + 1} 项不是对象，已忽略"
                    continue
                }
                val tag = obj["tag"].primitiveContent()
                val context = "dns.servers「${tag ?: "server-${index + 1}"}」"
                val reader = Reader(obj, context, warnings)
                val info = convertDnsServer(ctx, reader, context) { range4, range6 ->
                    if (range4 != null) fakeIpRange = range4
                    if (range6 != null) fakeIpRange6 = range6
                }
                reader.finish()
                servers += info
                if (tag != null) serverByTag[tag] = info
            }

            // dns.rules -> nameserver-policy
            for ((index, element) in dnsReader.array("rules").withIndex()) {
                val obj = element as? JsonObject
                if (obj == null) {
                    warnings += "dns.rules 第 ${index + 1} 项不是对象，已忽略"
                    continue
                }
                convertDnsRule(ctx, obj, index, serverByTag, policy)
            }
            dnsReader.finish()
        }

        // 主 nameserver：dns.final 指定的服务器，否则第一个可用服务器。
        val referencedInPolicy = policy.values
            .flatMap { (it as? List<*>)?.filterIsInstance<String>() ?: emptyList() }
            .toSet()
        var mainServer: String? = null
        if (!finalTag.isNullOrEmpty()) {
            val finalInfo = serverByTag[finalTag]
            when {
                finalInfo == null ->
                    warnings += "dns.final「$finalTag」找不到对应 DNS 服务器，已使用默认解析器"
                finalInfo.isFakeIp ->
                    warnings += "dns.final 指向 fakeip 服务器，mihomo 的 fake-ip 由 enhanced-mode 控制，主解析器已改用默认"
                finalInfo.hosts.isNotEmpty() ->
                    warnings += "dns.final 指向 hosts 服务器，其映射已写入顶层 hosts，主解析器已改用默认"
                finalInfo.nameserver == null ->
                    warnings += "dns.final「$finalTag」对应的服务器类型未支持，已使用默认解析器"
                else -> mainServer = finalInfo.nameserver
            }
        }
        if (mainServer == null) {
            mainServer = servers.firstOrNull { it.nameserver != null }?.nameserver
        }
        val nameservers: List<String> = if (mainServer != null) {
            listOf(mainServer)
        } else {
            if (dnsReader != null) warnings += "dns 中没有可用的解析服务器，已使用默认解析器"
            listOf("223.5.5.5", "https://dns.google/dns-query")
        }
        // 未被 final / policy 引用的服务器不加入 nameserver（与 sing-box 语义一致），但要告警。
        for (server in servers) {
            val ns = server.nameserver ?: continue
            if (ns !in nameservers && ns !in referencedInPolicy) {
                warnings += "dns 服务器「${server.tag ?: ns}」未被 dns.final 或 dns.rules 引用，未加入 nameserver"
            }
        }

        val dns = YMap()
        dns["enable"] = true
        dns["ipv6"] = ipv6
        dns["enhanced-mode"] = "fake-ip"
        dns["fake-ip-range"] = fakeIpRange ?: "198.18.0.1/16"
        if (fakeIpRange6 != null) dns["fake-ip-range6"] = fakeIpRange6
        dns["fake-ip-filter"] = listOf("*.lan", "+.local")
        dns["default-nameserver"] = listOf("223.5.5.5", "119.29.29.29")
        dns["nameserver"] = nameservers
        if (policy.isNotEmpty()) dns["nameserver-policy"] = policy
        val hosts = YMap()
        for (server in servers) hosts.putAll(server.hosts)
        return DnsResult(dns, ipv6, hosts)
    }

    private fun convertDnsServer(
        ctx: Ctx,
        reader: Reader,
        context: String,
        onFakeIp: (String?, String?) -> Unit,
    ): DnsServerInfo {
        val tag = reader.obj["tag"].primitiveContent()
        val type = reader.str("type")?.lowercase()
        val address = reader.str("address")
        val detourTag = reader.str("detour")
        val detourName = detourTag?.let { ctx.resolve(it) }
        if (detourTag != null && detourName == null) {
            reader.warn("$context 的 detour「$detourTag」找不到对应 outbound，已忽略")
        }
        // mihomo nameserver 可用 #节点名 指定解析走哪个代理（DIRECT 时省略）。
        val proxyFragment = detourName?.takeIf { it != "DIRECT" }?.let { "#$it" } ?: ""

        // fakeip 服务器（新旧格式）
        if (type == "fakeip" || address == "fakeip") {
            if (detourTag != null) {
                reader.warn("$context 为 fakeip 服务器，其 detour 已忽略")
            }
            onFakeIp(reader.str("inet4_range"), reader.str("inet6_range"))
            reader.raw("server")
            reader.raw("server_port")
            return DnsServerInfo(tag, null, isFakeIp = true)
        }

        // 旧版 address 字段
        if (type == null && !address.isNullOrEmpty()) {
            val nameserver = when {
                address == "local" -> "system"
                address.startsWith("https://") || address.startsWith("tls://") ||
                    address.startsWith("quic://") || address.startsWith("tcp://") ||
                    address.startsWith("dhcp://") -> address + proxyFragment
                address.startsWith("udp://") ->
                    address.removePrefix("udp://") + proxyFragment
                address.startsWith("rcode://") -> {
                    reader.warn("$context 的 address「$address」在 mihomo 中无对应项，已忽略该服务器")
                    null
                }
                else -> address + proxyFragment // 裸 IP/域名按 UDP 处理
            }
            return DnsServerInfo(tag, nameserver, isFakeIp = false)
        }

        // 新版 type + server 字段
        val server = reader.str("server")
        val serverPort = reader.int("server_port")
        val path = reader.str("path")
        var tlsServerName: String? = null
        reader.reader("tls", "$context.tls")?.let { tls ->
            tlsServerName = tls.str("server_name")
            if (tls.bool("insecure") == true) {
                tls.warn("$context 的 tls.insecure 在 mihomo nameserver 中无对应项，已忽略")
            }
            tls.strList("alpn")
            tls.finish()
        }

        fun hostPort(defaultPort: Int): String? {
            if (server.isNullOrEmpty()) return null
            val host = if (server.contains(':') && !server.startsWith("[")) "[$server]" else server
            val port = serverPort ?: defaultPort
            return if (port == defaultPort) host else "$host:$port"
        }

        val nameserver: String? = when (type) {
            "udp" -> hostPort(53)?.let { it + proxyFragment }
            "tcp" -> hostPort(53)?.let { "tcp://$it$proxyFragment" }
            "tls" -> hostPort(853)?.let { host ->
                // tls:// 的 fragment 在 mihomo 中表示 SNI，与代理 fragment 冲突时优先 SNI。
                when {
                    !tlsServerName.isNullOrEmpty() -> {
                        if (proxyFragment.isNotEmpty()) {
                            reader.warn("$context 同时设置了 detour 与 tls.server_name，mihomo 只能保留其一，已保留 SNI")
                        }
                        "tls://$host#$tlsServerName"
                    }
                    else -> "tls://$host$proxyFragment"
                }
            }
            "quic" -> hostPort(853)?.let { host ->
                when {
                    !tlsServerName.isNullOrEmpty() -> {
                        if (proxyFragment.isNotEmpty()) {
                            reader.warn("$context 同时设置了 detour 与 tls.server_name，mihomo 只能保留其一，已保留 SNI")
                        }
                        "quic://$host#$tlsServerName"
                    }
                    else -> "quic://$host$proxyFragment"
                }
            }
            "https", "h3" -> {
                if (server.isNullOrEmpty()) {
                    null
                } else {
                    val host = if (server.contains(':') && !server.startsWith("[")) {
                        "[$server]"
                    } else {
                        server
                    }
                    val portPart = if (serverPort != null && serverPort != 443) ":$serverPort" else ""
                    val pathPart = path?.takeIf { it.isNotEmpty() } ?: "/dns-query"
                    if (!tlsServerName.isNullOrEmpty() && tlsServerName != server) {
                        reader.warn("$context 的 tls.server_name 与 server 不同，mihomo DoH 无法单独指定 SNI，已忽略")
                    }
                    "https://$host$portPart$pathPart$proxyFragment"
                }
            }
            "hosts" -> null // predefined 映射单独收集到顶层 hosts，见下方
            "local" -> "system"
            "dhcp" -> {
                val iface = reader.str("interface")
                if (iface.isNullOrEmpty()) "dhcp://system" else "dhcp://$iface"
            }
            "mdns", "tailscale", "resolved" -> {
                reader.warn("$context 类型「$type」在 mihomo 中无对应项，已忽略该服务器")
                null
            }
            null -> {
                reader.warn("$context 缺少 type/address，已忽略该服务器")
                null
            }
            else -> {
                reader.warn("$context 类型「$type」未支持，已忽略该服务器")
                null
            }
        }
        if (nameserver == null && type in setOf("udp", "tcp", "tls", "quic", "https", "h3")) {
            reader.warn("$context 缺少 server，已忽略该服务器")
        }
        if (type == "hosts") {
            val hosts = YMap()
            val predefined = reader.raw("predefined") as? JsonObject
            if (predefined != null) {
                for ((domain, value) in predefined) {
                    val ips = when (value) {
                        is JsonArray -> value.mapNotNull { it.primitiveContent() }
                        else -> listOfNotNull(value.primitiveContent())
                    }
                    if (ips.size == 1) hosts[domain] = ips[0]
                    else if (ips.isNotEmpty()) hosts[domain] = ips
                }
            }
            if (reader.has("path")) {
                reader.raw("path")
                reader.warn("$context 的 path（hosts 文件）在 mihomo 中无对应项，已忽略")
            }
            if (hosts.isEmpty()) {
                reader.warn("$context 为 hosts 服务器但没有 predefined 映射，已忽略")
            }
            return DnsServerInfo(tag, null, isFakeIp = false, hosts = hosts)
        }
        return DnsServerInfo(tag, nameserver, isFakeIp = false)
    }

    private fun convertDnsRule(
        ctx: Ctx,
        obj: JsonObject,
        index: Int,
        serverByTag: Map<String, DnsServerInfo>,
        policy: YMap,
    ) {
        val context = "dns.rules[${index + 1}]"
        val reader = Reader(obj, context, ctx.warnings)
        val action = reader.str("action")?.lowercase()
        if (action != null && action != "route") {
            reader.warn("$context 的 action「$action」在 mihomo 中无对应项，已跳过")
            reader.finish()
            return
        }
        val serverTag = reader.str("server")
        val nameserver = serverTag?.let { serverByTag[it] }?.nameserver
        if (nameserver == null) {
            reader.warn("$context 的 server「$serverTag」找不到可用 DNS 服务器，已跳过")
            reader.finish()
            return
        }

        val keys = mutableListOf<String>()
        // nameserver-policy 键：精确域名原样，后缀用 +. 前缀，geosite 用 geosite: 前缀。
        keys += reader.strList("domain")
        keys += reader.strList("domain_suffix").map { "+." + it.removePrefix(".") }
        keys += reader.strList("geosite").map { "geosite:$it" }

        val unknown = reader.remainingKeys()
        if (unknown.isNotEmpty()) {
            reader.warn(
                "$context 含未支持条件 ${unknown.joinToString()}，nameserver-policy 无法表达，整条已跳过"
            )
            return
        }
        if (keys.isEmpty()) {
            reader.warn("$context 没有可映射的域名条件，已跳过")
            return
        }
        for (key in keys) {
            @Suppress("UNCHECKED_CAST")
            val existing = policy[key] as? MutableList<String>
            if (existing == null) {
                policy[key] = mutableListOf(nameserver)
            } else if (nameserver !in existing) {
                existing += nameserver
            }
        }
    }

    // ------------------------------------------------------------------
    // YAML 输出（自拼字符串，统一转义策略）
    // ------------------------------------------------------------------

    private fun emitYaml(map: YMap): String {
        val sb = StringBuilder()
        writeMap(sb, map, indent = 0, firstLinePrefix = null)
        return sb.toString()
    }

    private fun writeMap(sb: StringBuilder, map: YMap, indent: Int, firstLinePrefix: String?) {
        var first = true
        for ((key, value) in map) {
            if (first && firstLinePrefix != null) {
                sb.append(firstLinePrefix)
            } else {
                sb.append(" ".repeat(indent))
            }
            first = false
            sb.append(yamlKey(key)).append(':')
            writeValue(sb, value, indent)
        }
    }

    private fun writeValue(sb: StringBuilder, value: Any?, indent: Int) {
        when (value) {
            null -> sb.append(" null\n")
            is String, is Number, is Boolean -> sb.append(' ').append(yamlScalar(value)).append('\n')
            is Map<*, *> -> {
                if (value.isEmpty()) {
                    sb.append(" {}\n")
                } else {
                    sb.append('\n')
                    @Suppress("UNCHECKED_CAST")
                    writeMap(sb, value as YMap, indent + 2, firstLinePrefix = null)
                }
            }
            is List<*> -> {
                if (value.isEmpty()) {
                    sb.append(" []\n")
                } else {
                    sb.append('\n')
                    writeList(sb, value, indent + 2)
                }
            }
            else -> sb.append(' ').append(yamlScalar(value.toString())).append('\n')
        }
    }

    private fun writeList(sb: StringBuilder, list: List<*>, indent: Int) {
        for (item in list) {
            when (item) {
                null -> sb.append(" ".repeat(indent)).append("- null\n")
                is String, is Number, is Boolean ->
                    sb.append(" ".repeat(indent)).append("- ").append(yamlScalar(item)).append('\n')
                is Map<*, *> -> {
                    if (item.isEmpty()) {
                        sb.append(" ".repeat(indent)).append("- {}\n")
                    } else {
                        @Suppress("UNCHECKED_CAST")
                        writeMap(
                            sb,
                            item as YMap,
                            indent = indent + 2,
                            firstLinePrefix = " ".repeat(indent) + "- ",
                        )
                    }
                }
                is List<*> -> {
                    if (item.isEmpty()) {
                        sb.append(" ".repeat(indent)).append("- []\n")
                    } else {
                        sb.append(" ".repeat(indent)).append("-\n")
                        writeList(sb, item, indent + 2)
                    }
                }
                else -> sb.append(" ".repeat(indent)).append("- ")
                    .append(yamlScalar(item.toString())).append('\n')
            }
        }
    }

    private fun yamlKey(key: String): String =
        if (key.matches(Regex("[A-Za-z0-9_.\\-+]+")) && !isReservedScalar(key)) {
            key
        } else {
            yamlQuote(key)
        }

    private fun yamlScalar(value: Any): String = when (value) {
        is Boolean, is Number -> value.toString()
        else -> {
            val text = value.toString()
            if (isPlainSafe(text)) text else yamlQuote(text)
        }
    }

    private fun isReservedScalar(text: String): Boolean {
        val lower = text.lowercase()
        return lower in setOf("true", "false", "null", "yes", "no", "on", "off", "~") ||
            text.matches(Regex("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?")) ||
            text.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}")) // IPv4 加引号更明确
    }

    private fun isPlainSafe(text: String): Boolean {
        if (text.isEmpty() || text != text.trim()) return false
        if (isReservedScalar(text)) return false
        if (text.contains("://")) return false
        if (text.contains(": ") || text.endsWith(':')) return false
        if (text.contains(" #")) return false
        if (text.any { it.code < 0x20 || it.code == 0x7F }) return false
        if (text.any { it in "\"\\[]{}" }) return false
        val first = text[0]
        if (first in "-?:,[]{}#&*!|>'\"%@`") return false
        return true
    }

    /** 统一双引号转义：反斜杠、引号与控制字符。 */
    private fun yamlQuote(text: String): String {
        val sb = StringBuilder()
        sb.append('"')
        for (ch in text) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20 || ch.code == 0x7F) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
