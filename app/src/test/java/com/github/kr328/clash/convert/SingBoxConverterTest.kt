package com.github.kr328.clash.convert

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SingBoxConverterTest {

    @Test
    fun selectorUrltestSsVlessRealityAndRoute() {
        val json = """
        {
          "log": {"level": "warn"},
          "outbounds": [
            {"type": "selector", "tag": "PROXY", "outbounds": ["auto", "ss1", "vless1"], "default": "ss1"},
            {"type": "urltest", "tag": "auto", "outbounds": ["ss1", "vless1"],
             "url": "https://www.gstatic.com/generate_204", "interval": "3m", "tolerance": 50},
            {"type": "shadowsocks", "tag": "ss1", "server": "1.2.3.4", "server_port": 8388,
             "method": "aes-128-gcm", "password": "secret", "network": ["tcp", "udp"]},
            {"type": "vless", "tag": "vless1", "server": "example.com", "server_port": 443,
             "uuid": "b831381d-6324-4d53-ad4f-8cda48b30811", "flow": "xtls-rprx-vision",
             "tls": {"enabled": true, "server_name": "www.microsoft.com",
                     "utls": {"enabled": true, "fingerprint": "chrome"},
                     "reality": {"enabled": true, "public_key": "PUBKEY123", "short_id": "abcd"}}}
          ],
          "route": {
            "rules": [
              {"domain_suffix": ["google.com", "youtube.com"], "outbound": "PROXY"},
              {"ip_cidr": ["8.8.8.0/24", "2001:db8::/32"], "outbound": "auto"},
              {"port": [53], "network": ["udp"], "outbound": "ss1"}
            ],
            "final": "PROXY"
          }
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("type: select"))
        assertTrue(yaml.contains("type: url-test"))
        assertTrue(yaml.contains("interval: 180"))
        assertTrue(yaml.contains("tolerance: 50"))
        assertTrue(yaml.contains("type: ss"))
        assertTrue(yaml.contains("cipher: aes-128-gcm"))
        assertTrue(yaml.contains("type: vless"))
        assertTrue(yaml.contains("flow: xtls-rprx-vision"))
        assertTrue(yaml.contains("reality-opts:"))
        assertTrue(yaml.contains("public-key: PUBKEY123"))
        assertTrue(yaml.contains("short-id: abcd"))
        assertTrue(yaml.contains("client-fingerprint: chrome"))
        assertTrue(yaml.contains("log-level: warning"))
        assertTrue(yaml.contains("DOMAIN-SUFFIX,google.com,PROXY"))
        assertTrue(yaml.contains("IP-CIDR,8.8.8.0/24,no-resolve,auto"))
        assertTrue(yaml.contains("IP-CIDR6,2001:db8::/32,no-resolve,auto"))
        // port + network 两个条件组 -> AND 复合规则
        assertTrue(yaml.contains("AND,((DST-PORT,53),(NETWORK,UDP)),ss1"))
        assertTrue(yaml.trimEnd().endsWith("MATCH,PROXY"))
        // default ss1 被置于 selector 成员首位
        val selectorSection = yaml.substringAfter("name: PROXY")
        assertTrue(selectorSection.indexOf("- ss1") < selectorSection.indexOf("- auto"))
        assertTrue(result.warnings.any { it.contains("default") })
    }

    @Test
    fun trojanWsHysteria2ObfsTuic() {
        val json = """
        {
          "outbounds": [
            {"type": "trojan", "tag": "trojan1", "server": "trojan.example.com", "server_port": 443,
             "password": "trojan-pass",
             "tls": {"enabled": true, "server_name": "trojan.example.com", "alpn": ["h2", "http/1.1"]},
             "transport": {"type": "ws", "path": "/ws-path", "headers": {"Host": "cdn.example.com"}}},
            {"type": "hysteria2", "tag": "hy2", "server": "hy2.example.com", "server_port": 8443,
             "password": "hy2-pass", "up_mbps": 100, "down_mbps": 200,
             "obfs": {"type": "salamander", "password": "obfs-pass"},
             "tls": {"enabled": true, "server_name": "hy2.example.com", "insecure": true}},
            {"type": "tuic", "tag": "tuic1", "server": "tuic.example.com", "server_port": 443,
             "uuid": "b831381d-6324-4d53-ad4f-8cda48b30811", "password": "tuic-pass",
             "congestion_control": "bbr", "udp_relay_mode": "native",
             "tls": {"enabled": true, "server_name": "tuic.example.com", "alpn": ["h3"]}}
          ],
          "route": {"final": "trojan1"}
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("type: trojan"))
        assertTrue(yaml.contains("network: ws"))
        assertTrue(yaml.contains("ws-opts:"))
        assertTrue(yaml.contains("path: /ws-path"))
        assertTrue(yaml.contains("Host: cdn.example.com"))
        assertTrue(yaml.contains("type: hysteria2"))
        assertTrue(yaml.contains("obfs: salamander"))
        assertTrue(yaml.contains("obfs-password: obfs-pass"))
        assertTrue(yaml.contains("up: 100 Mbps"))
        assertTrue(yaml.contains("down: 200 Mbps"))
        assertTrue(yaml.contains("skip-cert-verify: true"))
        assertTrue(yaml.contains("type: tuic"))
        assertTrue(yaml.contains("congestion-controller: bbr"))
        assertTrue(yaml.contains("udp-relay-mode: native"))
        // 没有 selector，自动创建代理组并告警
        assertTrue(yaml.contains("name: PROXY"))
        assertTrue(yaml.contains("type: select"))
        assertTrue(result.warnings.any { it.contains("自动创建") })
        assertTrue(yaml.trimEnd().endsWith("MATCH,trojan1"))
    }

    @Test
    fun vmessGrpcAndDnsPolicy() {
        val json = """
        {
          "dns": {
            "servers": [
              {"type": "https", "tag": "remote", "server": "dns.google", "path": "/dns-query"},
              {"type": "udp", "tag": "local-dns", "server": "223.5.5.5"},
              {"type": "fakeip", "tag": "fake", "inet4_range": "198.18.0.1/16"}
            ],
            "rules": [
              {"domain_suffix": ["example.com"], "server": "local-dns"},
              {"geosite": ["cn"], "server": "local-dns"}
            ],
            "final": "remote",
            "strategy": "prefer_ipv4"
          },
          "outbounds": [
            {"type": "vmess", "tag": "vmess1", "server": "vmess.example.com", "server_port": 443,
             "uuid": "b831381d-6324-4d53-ad4f-8cda48b30811", "alter_id": 0, "security": "auto",
             "tls": {"enabled": true, "server_name": "vmess.example.com"},
             "transport": {"type": "grpc", "service_name": "grpc-service"}},
            {"type": "direct", "tag": "direct"}
          ],
          "route": {"final": "vmess1"}
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("type: vmess"))
        assertTrue(yaml.contains("alterId: 0"))
        assertTrue(yaml.contains("network: grpc"))
        assertTrue(yaml.contains("grpc-service-name: grpc-service"))
        assertTrue(yaml.contains("enhanced-mode: fake-ip"))
        assertTrue(yaml.contains("fake-ip-range: 198.18.0.1/16"))
        assertTrue(yaml.contains("https://dns.google/dns-query"))
        assertTrue(yaml.contains("nameserver-policy:"))
        assertTrue(yaml.contains("+.example.com"))
        assertTrue(yaml.contains("geosite:cn"))
        assertTrue(yaml.contains("223.5.5.5"))
        assertTrue(result.warnings.any { it.contains("strategy") })
    }

    @Test
    fun wireguardEndpointDirectBlockPrivateIp() {
        val json = """
        {
          "endpoints": [
            {"type": "wireguard", "tag": "wg", "mtu": 1280,
             "address": ["172.16.0.2/32", "2606:4700:110:8f81:d551:a0:576a:925c/128"],
             "private_key": "PRIVATE_KEY_BASE64",
             "peers": [
               {"address": "engage.cloudflareclient.com", "port": 2408,
                "public_key": "PUBLIC_KEY_BASE64", "pre_shared_key": "PSK_BASE64",
                "allowed_ips": ["0.0.0.0/0", "::/0"], "reserved": [1, 2, 3]}
             ]}
          ],
          "outbounds": [
            {"type": "direct", "tag": "direct"},
            {"type": "block", "tag": "block"}
          ],
          "route": {
            "rules": [
              {"ip_is_private": true, "outbound": "direct"},
              {"domain_suffix": ["ads.example.com"], "outbound": "block"}
            ],
            "final": "wg"
          }
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("type: wireguard"))
        assertTrue(yaml.contains("private-key: PRIVATE_KEY_BASE64"))
        assertTrue(yaml.contains("public-key: PUBLIC_KEY_BASE64"))
        assertTrue(yaml.contains("pre-shared-key: PSK_BASE64"))
        assertTrue(yaml.contains("ip: \"172.16.0.2\""))
        assertTrue(yaml.contains("mtu: 1280"))
        assertTrue(yaml.contains("IP-CIDR,10.0.0.0/8,no-resolve,DIRECT"))
        assertTrue(yaml.contains("IP-CIDR,192.168.0.0/16,no-resolve,DIRECT"))
        assertTrue(yaml.contains("DOMAIN-SUFFIX,ads.example.com,REJECT"))
        assertTrue(yaml.trimEnd().endsWith("MATCH,wg"))
    }

    @Test
    fun unsupportedItemsProduceWarnings() {
        val json = """
        {
          "inbounds": [
            {"type": "tun", "tag": "tun-in", "address": ["172.19.0.1/30"], "auto_route": true}
          ],
          "outbounds": [
            {"type": "shadowsocks", "tag": "ss1", "server": "1.2.3.4", "server_port": 8388,
             "method": "aes-128-gcm", "password": "secret", "multiplex": {"enabled": true}},
            {"type": "ssh", "tag": "ssh1", "server": "ssh.example.com", "server_port": 22,
             "user": "root", "password": "x"},
            {"type": "direct", "tag": "direct"}
          ],
          "route": {
            "rule_set": [
              {"type": "remote", "tag": "geosite-cn", "format": "binary",
               "url": "https://example.com/geosite-cn.srs"}
            ],
            "rules": [
              {"action": "sniff"},
              {"rule_set": ["geosite-cn"], "outbound": "direct"},
              {"clash_mode": "global", "outbound": "ss1"},
              {"domain_suffix": ["example.com"], "outbound": "nonexistent"}
            ],
            "final": "ss1"
          },
          "experimental": {
            "cache_file": {"enabled": true},
            "clash_api": {"external_controller": "127.0.0.1:9090"}
          }
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)

        assertTrue(result.warnings.isNotEmpty())
        assertTrue(result.warnings.any { it.contains("rule_set") })
        assertTrue(result.warnings.any { it.contains("sniff") })
        assertTrue(result.warnings.any { it.contains("ssh") && it.contains("无对应协议") })
        assertTrue(result.warnings.any { it.contains("clash_mode") })
        assertTrue(result.warnings.any { it.contains("nonexistent") })
        assertTrue(result.yaml.contains("smux")) // multiplex 现已映射为 smux
        assertTrue(result.warnings.any { it.contains("入站") })
        assertTrue(result.warnings.any { it.contains("experimental") })
        // 不支持项被跳过，但配置主体仍然生成
        assertTrue(result.yaml.contains("type: ss"))
        assertTrue(result.yaml.trimEnd().endsWith("MATCH,ss1"))
    }

    @Test
    fun shadowTlsDetourAndOldDnsAddress() {
        val json = """
        {
          "dns": {
            "servers": [
              {"tag": "remote", "address": "https://dns.google/dns-query", "detour": "ss1"},
              {"tag": "local", "address": "local"}
            ],
            "final": "remote"
          },
          "outbounds": [
            {"type": "shadowsocks", "tag": "ss1", "server": "1.2.3.4", "server_port": 8388,
             "method": "2022-blake3-aes-128-gcm", "password": "secret"},
            {"type": "shadowtls", "tag": "stls", "server": "stls.example.com", "server_port": 443,
             "version": 3, "password": "stls-pass", "detour": "ss1",
             "tls": {"enabled": true, "server_name": "www.microsoft.com"}},
            {"type": "anytls", "tag": "any1", "server": "any.example.com", "server_port": 443,
             "password": "any-pass",
             "tls": {"enabled": true, "server_name": "any.example.com", "alpn": ["h2"]}}
          ],
          "route": {"final": "stls"}
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("type: shadow-tls"))
        assertTrue(yaml.contains("version: 3"))
        assertTrue(yaml.contains("dialer-proxy: ss1"))
        assertTrue(yaml.contains("type: anytls"))
        assertTrue(yaml.contains("https://dns.google/dns-query#ss1"))
        assertTrue(yaml.trimEnd().endsWith("MATCH,stls"))
    }

    @Test
    fun shadowsocksrSnellMultiplexAndDialerOptions() {
        val json = """
        {
          "${'$'}schema": "https://example.com/schema.json",
          "outbounds": [
            {"type": "shadowsocksr", "tag": "ssr1", "server": "ssr.example.com",
             "server_port": 8388, "method": "aes-128-cfb", "password": "ssr-pass",
             "protocol": "auth_sha1_v4", "protocol_param": "12345:abc",
             "obfs": "tls1.2_ticket_auth", "obfs_param": "cdn.example.com"},
            {"type": "snell", "tag": "snell1", "server": "snell.example.com",
             "server_port": 443, "psk": "snell-psk", "version": 4, "reuse": true,
             "obfs_mode": "http", "obfs_host": "www.bing.com"},
            {"type": "vmess", "tag": "vmess1", "server": "vmess.example.com",
             "server_port": 443, "uuid": "b831381d-6324-4d53-ad4f-8cda48b30811",
             "global_padding": true, "authenticated_length": true,
             "tcp_fast_open": true, "domain_strategy": "prefer_ipv4",
             "multiplex": {"enabled": true, "protocol": "h2mux",
                           "max_connections": 4, "min_streams": 4, "padding": true,
                           "brutal": {"enabled": true, "up_mbps": 100, "down_mbps": 100}}},
            {"type": "shadowsocks", "tag": "ss1", "server": "1.2.3.4", "server_port": 8388,
             "method": "aes-128-gcm", "password": "secret",
             "udp_over_tcp": {"enabled": true, "version": 2}}
          ],
          "route": {"final": "ssr1"}
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("type: ssr"))
        assertTrue(yaml.contains("protocol: auth_sha1_v4"))
        assertTrue(yaml.contains("protocol-param: 12345:abc"))
        assertTrue(yaml.contains("obfs: tls1.2_ticket_auth"))
        assertTrue(yaml.contains("obfs-param: cdn.example.com"))
        assertTrue(yaml.contains("type: snell"))
        assertTrue(yaml.contains("psk: snell-psk"))
        assertTrue(yaml.contains("version: 4"))
        assertTrue(yaml.contains("reuse: true"))
        assertTrue(yaml.contains("obfs-opts:"))
        assertTrue(yaml.contains("mode: http"))
        assertTrue(yaml.contains("host: www.bing.com"))
        assertTrue(yaml.contains("global-padding: true"))
        assertTrue(yaml.contains("authenticated-length: true"))
        assertTrue(yaml.contains("tfo: true"))
        assertTrue(yaml.contains("ip-version: ipv4-prefer"))
        assertTrue(yaml.contains("smux:"))
        assertTrue(yaml.contains("protocol: h2mux"))
        assertTrue(yaml.contains("max-connections: 4"))
        assertTrue(yaml.contains("udp-over-tcp: true"))
        assertTrue(yaml.contains("udp-over-tcp-version: 2"))
        // brutal 无确切对应，必须告警而非静默丢弃
        assertTrue(result.warnings.any { it.contains("brutal") })
        // $schema 静默消费，不应出现在告警里
        assertTrue(result.warnings.none { it.contains("schema") })
    }

    @Test
    fun hysteriaPortsAnyTlsPaddingAndUnsupportedProtocols() {
        val json = """
        {
          "outbounds": [
            {"type": "hysteria", "tag": "hy1", "server": "hy.example.com",
             "server_ports": ["20000:30000"], "hop_interval": "30s",
             "auth_str": "hy-pass", "up_mbps": 50, "down_mbps": 100,
             "tls": {"enabled": true, "server_name": "hy.example.com"}},
            {"type": "hysteria2", "tag": "hy2", "server": "hy2.example.com",
             "server_port": 8443, "password": "hy2-pass", "bbr_profile": "aggressive",
             "tls": {"enabled": true, "server_name": "hy2.example.com"}},
            {"type": "anytls", "tag": "any1", "server": "any.example.com",
             "server_port": 443, "password": "any-pass",
             "padding_scheme": ["stop=8", "0=30-30"],
             "tls": {"enabled": true, "server_name": "any.example.com"}},
            {"type": "naive", "tag": "naive1", "server": "naive.example.com",
             "server_port": 443, "username": "u", "password": "p"},
            {"type": "tor", "tag": "tor1"}
          ],
          "route": {"final": "hy1"}
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("type: hysteria"))
        assertTrue(yaml.contains("ports: 20000-30000"))
        assertTrue(yaml.contains("hop-interval: 30"))
        assertTrue(yaml.contains("bbr-profile: aggressive"))
        assertTrue(yaml.contains("padding-scheme:"))
        assertTrue(yaml.contains("- stop=8"))
        assertTrue(result.warnings.any { it.contains("naive") && it.contains("无对应协议") })
        assertTrue(result.warnings.any { it.contains("tor") && it.contains("无对应协议") })
    }

    @Test
    fun nestedLogicalRejectAndRegexProcessRules() {
        val json = """
        {
          "outbounds": [
            {"type": "shadowsocks", "tag": "ss1", "server": "1.2.3.4",
             "server_port": 8388, "method": "aes-128-gcm", "password": "secret"},
            {"type": "direct", "tag": "direct"}
          ],
          "route": {
            "rules": [
              {"type": "logical", "mode": "and", "action": "reject", "method": "drop",
               "rules": [
                 {"domain_suffix": ["ads.example.com"]},
                 {"type": "logical", "mode": "or",
                  "rules": [{"port": [443]}, {"network": ["udp"]}]}
               ]},
              {"process_path_regex": ["/usr/bin/.*"], "outbound": "direct"},
              {"package_name_regex": ["com\\.example\\..*"], "outbound": "ss1"},
              {"network_type": ["wifi"], "outbound": "direct"}
            ],
            "final": "ss1"
          }
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("REJECT-DROP"))
        assertTrue(yaml.contains("DOMAIN-SUFFIX,ads.example.com"))
        assertTrue(yaml.contains("OR,((DST-PORT,443),(NETWORK,UDP))"))
        assertTrue(yaml.contains("PROCESS-PATH-REGEX,/usr/bin/.*,DIRECT"))
        assertTrue(yaml.contains("PROCESS-NAME-REGEX"))
        // network_type 无法映射：整条跳过并告警，不放大匹配范围
        assertTrue(result.warnings.any { it.contains("network_type") })
    }

    @Test
    fun dnsHostsPredefinedAndTopLevelUnsupported() {
        val json = """
        {
          "dns": {
            "servers": [
              {"type": "hosts", "tag": "hosts1",
               "predefined": {"router.lan": ["192.168.1.1"],
                              "nas.lan": ["192.168.1.2", "fd00::2"]}},
              {"type": "udp", "tag": "remote", "server": "223.5.5.5"}
            ],
            "final": "remote"
          },
          "services": [{"type": "api", "tag": "api1"}],
          "outbounds": [
            {"type": "shadowsocks", "tag": "ss1", "server": "1.2.3.4",
             "server_port": 8388, "method": "aes-128-gcm", "password": "secret"}
          ],
          "route": {"final": "ss1"}
        }
        """.trimIndent()

        val result = SingBoxConverter.convert(json)
        val yaml = result.yaml

        assertTrue(yaml.contains("hosts:"))
        assertTrue(yaml.contains("router.lan: \"192.168.1.1\""))
        assertTrue(yaml.contains("nas.lan:"))
        assertTrue(yaml.contains("- \"192.168.1.2\""))
        assertTrue(result.warnings.any { it.contains("services") })
    }

    @Test
    fun invalidJsonAndMissingOutboundsThrow() {
        try {
            SingBoxConverter.convert("{not json")
            fail("非法 JSON 应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("JSON"))
        }
        try {
            SingBoxConverter.convert("""{"log": {"level": "info"}}""")
            fail("缺少 outbounds 应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("outbounds"))
        }
        try {
            SingBoxConverter.convert("""{"outbounds": []}""")
            fail("outbounds 为空应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("outbounds"))
        }
    }
}
