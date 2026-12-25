package com.github.kr328.clash

import androidx.activity.result.contract.ActivityResultContracts
import com.github.kr328.clash.common.util.intent
import com.github.kr328.clash.convert.SingBoxConverter
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.ToolsDesign
import com.github.kr328.clash.design.ui.ToastDuration
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.util.withProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.ByteBuffer
import java.security.SecureRandom

// Mihomo Box: sing-box Tools page equivalent.
class ToolsActivity : BaseActivity<ToolsDesign>() {
    override suspend fun main() {
        val design = ToolsDesign(this)
        setContentDesign(design)

        while (isActive) {
            select<Unit> {
                events.onReceive { }
                design.requests.onReceive {
                    when (it) {
                        ToolsDesign.Request.OpenConnections ->
                            startActivity(ConnectionsActivity::class.intent)
                        ToolsDesign.Request.OpenProviders ->
                            startActivity(ProvidersActivity::class.intent)
                        ToolsDesign.Request.OpenAccessControl ->
                            startActivity(AccessControlActivity::class.intent)
                        ToolsDesign.Request.OpenLogcat ->
                            startActivity(LogcatActivity::class.intent)
                        ToolsDesign.Request.NetworkQuality -> launch {
                            design.showToast(R.string.testing, ToastDuration.Short)
                            val result = runCatching { networkQualityTest() }
                            design.showResult(
                                getString(R.string.tools_network_quality),
                                result.getOrElse { e ->
                                    getString(R.string.test_failed, e.message ?: e.toString())
                                }
                            )
                        }
                        ToolsDesign.Request.StunTest -> launch {
                            design.showToast(R.string.testing, ToastDuration.Short)
                            val result = runCatching { stunTest() }
                            design.showResult(
                                getString(R.string.tools_stun),
                                result.getOrElse { e ->
                                    getString(R.string.test_failed, e.message ?: e.toString())
                                }
                            )
                        }
                        ToolsDesign.Request.ImportSingBox -> launch {
                            importSingBox(design)
                        }
                        ToolsDesign.Request.ShowParity -> launch {
                            design.showResult(
                                getString(R.string.tools_parity),
                                PARITY_TEXT
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun importSingBox(design: ToolsDesign) {
        val uri = startActivityForResult(
            ActivityResultContracts.OpenDocument(),
            arrayOf("*/*")
        ) ?: return
        try {
            val text = withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                    ?: throw IllegalStateException("无法读取文件")
            }
            val converted = withContext(Dispatchers.Default) {
                SingBoxConverter.convert(text)
            }
            val name = "sing-box 导入"
            val uuid = withProfile {
                create(Profile.Type.File, name)
            }
            withContext(Dispatchers.IO) {
                val dir = File(filesDir, "pending/$uuid")
                dir.mkdirs()
                File(dir, "config.yaml").writeText(converted.yaml)
            }
            withProfile { commit(uuid) }
            val message = buildString {
                append(getString(R.string.singbox_import_done, name))
                if (converted.warnings.isNotEmpty()) {
                    append("\n\n")
                    append(getString(R.string.singbox_import_warnings))
                    converted.warnings.forEach { w -> append("\n• ").append(w) }
                }
            }
            design.showResult(getString(R.string.tools_import_singbox), message)
        } catch (e: Exception) {
            design.showResult(
                getString(R.string.tools_import_singbox),
                getString(R.string.singbox_import_failed, e.message ?: e.toString())
            )
        }
    }

    private suspend fun networkQualityTest(): String = withContext(Dispatchers.IO) {
        // Download test via current network path (through tunnel when VPN is on).
        val url = URL("https://speed.cloudflare.com/__down?bytes=10000000")
        val start = System.nanoTime()
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 30000
            setRequestProperty("User-Agent", "MihomoBox")
        }
        var total = 0L
        var firstByteMs = -1L
        conn.inputStream.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (firstByteMs < 0) {
                    firstByteMs = (System.nanoTime() - start) / 1_000_000
                }
                total += n
                if (total >= 10_000_000) break
            }
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        val mbps = if (elapsedMs > 0) total * 8.0 / elapsedMs / 1000.0 else 0.0
        buildString {
            append("下载速度：%.2f Mbps\n".format(mbps))
            append("下载量：%.2f MB，用时 %d ms\n".format(total / 1_000_000.0, elapsedMs))
            append("首字节延迟：%d ms\n".format(firstByteMs))
            append("口径：经当前网络路径下载测速，VPN 开启时走隧道、关闭时直连。")
        }
    }

    private suspend fun stunTest(): String = withContext(Dispatchers.IO) {
        // RFC 5389 Binding request to a public STUN server.
        val server = "stun.l.google.com"
        val port = 19302
        val transactionId = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val request = ByteBuffer.allocate(20).apply {
            putShort(0x0001) // Binding Request
            putShort(0) // length
            putInt(0x2112A442) // magic cookie
            put(transactionId)
        }.array()

        DatagramSocket().use { socket ->
            socket.soTimeout = 5000
            val address = InetAddress.getByName(server)
            val start = System.nanoTime()
            socket.send(DatagramPacket(request, request.size, address, port))
            val buffer = ByteArray(1024)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            val rttMs = (System.nanoTime() - start) / 1_000_000

            val data = response.data
            val length = ByteBuffer.wrap(data, 2, 2).short.toInt() and 0xFFFF
            var offset = 20
            var mapped: String? = null
            while (offset + 4 <= 20 + length && offset + 4 <= response.length) {
                val type = ByteBuffer.wrap(data, offset, 2).short.toInt() and 0xFFFF
                val attrLen = ByteBuffer.wrap(data, offset + 2, 2).short.toInt() and 0xFFFF
                if ((type == 0x0020 || type == 0x0001) && attrLen >= 8) {
                    val family = data[offset + 5].toInt() and 0xFF
                    if (family == 0x01) {
                        var mappedPort = ByteBuffer.wrap(data, offset + 6, 2).short.toInt() and 0xFFFF
                        val ipBytes = data.copyOfRange(offset + 8, offset + 12)
                        if (type == 0x0020) {
                            mappedPort = mappedPort xor 0x2112
                            val cookie = byteArrayOf(0x21, 0x12, 0xA4.toByte(), 0x42)
                            for (i in ipBytes.indices) {
                                ipBytes[i] = (ipBytes[i].toInt() xor cookie[i].toInt()).toByte()
                            }
                        }
                        mapped = (InetAddress.getByAddress(ipBytes).hostAddress ?: "?") + ":" + mappedPort
                    }
                }
                offset += 4 + ((attrLen + 3) / 4) * 4
            }
            buildString {
                append("STUN 服务器：$server:$port\n")
                append("往返延迟：$rttMs ms\n")
                append("映射地址（公网出口）：${mapped ?: "未解析到"}\n")
                append("口径：UDP Binding 请求，VPN 开启时经隧道出口。")
            }
        }
    }

    companion object {
        private const val PARITY_TEXT = """与 sing-box 手机版（SFA）的功能对应：

已对齐：仪表盘启停/流量/模式、分组选节点测速、配置本地/远程/文件导入与自动更新、日志、连接列表与关闭、工具（网络质量/STUN）、提供者更新、分应用代理、快捷磁贴、通知、开机自启。

配置格式不同：本 App 内核是 mihomo，吃 Clash YAML；sing-box JSON 可在工具页导入转换，不支持项会列明。

无法实现（mihomo 内核没有）：Tailscale/OpenConnect/OpenVPN 端点、USB/IP、sing-box 远程控制协议、naive/tor/ssh 等 sing-box 特有出站、rule_set .srs 规则集。"""
    }
}
