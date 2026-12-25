# SingBoxConverter 审计报告

审计对象：`app/src/main/java/com/github/kr328/clash/convert/SingBoxConverter.kt`
（sing-box JSON → mihomo YAML），单测 `app/src/test/.../SingBoxConverterTest.kt`。

## 核对来源（只读，未运行/构建/导入其中任何代码，未照抄代码）

- `~/workspace/sing-box-ref-src/sing-box-testing/option/*.go`：仅核对 JSON 字段名与结构
  （outbound/inbound/route/rule/rule_action/rule_dns/dns/tls/transport/multiplex/
  各协议、endpoint、experimental、log、ntp 等定义）。
- `~/workspace/sing-box-ref-src/sing-box-testing/constant/proxy.go`、`constant/dns.go`、
  `constant/rule.go`：仅核对 type/action 字符串常量全集。
- mihomo YAML 字段名以转换器已有风格为准（连字符小写）；不确定的一律进 warnings，
  不瞎映射。原则不变：任何不支持的类型/字段/规则都进 `Result.warnings`，绝不静默丢弃；
  规则含无法映射的条件时整条跳过，避免放大匹配范围。

## 本次补上的映射（逐项）

### 新协议（此前整节点被丢弃）
1. `shadowsocksr` → mihomo `ssr`：method→cipher、password、protocol、protocol_param→
   protocol-param、obfs、obfs_param→obfs-param、network→udp、detour→dialer-proxy。
2. `snell` → mihomo `snell`：psk、version（≥6 告警可能超出 mihomo 支持）、
   obfs_mode/obfs_host→obfs-opts{mode,host}（none 不写）、reuse、network→udp、detour。
   userkey、mode（v6）无确切对应 → warnings。

### 公共拨号字段（DialerOptions，此前逐字段告警忽略）
3. 所有代理节点（含 WireGuard endpoint/outbound）统一映射：
   tcp_fast_open→tfo、tcp_multi_path→mptcp、bind_interface→interface-name、
   routing_mark→routing-mark、domain_strategy→ip-version
   （prefer_ipv4→ipv4-prefer、prefer_ipv6→ipv6-prefer、ipv4_only→ipv4、ipv6_only→ipv6；
   无法识别告警）。

### 协议字段
4. `multiplex`（shadowsocks/vmess/vless/trojan）→ mihomo `smux`：
   enabled、protocol、max_connections→max-connections、min_streams→min-streams、
   max_streams→max-streams、padding。brutal 子项无确切对应 → warnings。
   enabled=false 时不写 smux 也不误报。
5. shadowsocks `udp_over_tcp`（对象 {enabled,version} 或布尔）→
   udp-over-tcp / udp-over-tcp-version。
6. vmess：`global_padding`→global-padding、`authenticated_length`→authenticated-length；
   alter_id 缺失时兼容驼峰 `alterId`。
7. hysteria（v1）：`server_ports`→ports、`hop_interval`→hop-interval（与 hysteria2 同逻辑，
   含无 server_ports 时告警）；server_port 缺失时从 server_ports 首段推导。
8. hysteria2：`bbr_profile`→bbr-profile。
9. anytls：`padding_scheme`→padding-scheme。

### 路由规则
10. `process_path_regex`→PROCESS-PATH-REGEX；
    `package_name_regex`→PROCESS-NAME-REGEX（附告警，说明安卓版以包名匹配进程，
    与既有 package_name→PROCESS-NAME 同处理）。正则值含逗号时 mihomo 规则无法表达，
    该条件值被忽略并告警（既有 addAtoms 机制）。
11. 逻辑规则支持嵌套 logical 子规则（递归生成 AND/OR/NOT 复合表达式，
    子规则 invert 一并处理）；逻辑规则支持 action=reject（含 method=drop→REJECT-DROP）。
    修复 isValidTarget 未包含 REJECT-DROP 的问题。
12. 新增明确不支持条件的原因说明（此前走"未知字段整条跳过"，现给出具体原因）：
    network_type、network_is_expensive、network_is_constrained、interface_address、
    default_interface_address、network_interface_address、gateway_mac_address、
    source_mac_address、source_hostname、client、preferred_by。

### DNS / 顶层
13. DNS `hosts` 服务器的 `predefined` 映射 → 顶层 `hosts:`（单 IP 写标量、多 IP 写列表）；
    hosts 的 path（文件）无对应 → warnings；dns.final 指向 hosts 时给出专门提示。
14. 顶层 `$schema` 静默消费（仅编辑器提示，无运行语义）；
    services、certificate_providers、http_clients、network_namespaces、certificate
    给出明确"无对应项"告警（此前走通用未支持字段告警）。
15. 已知 mihomo 无对应协议的 outbound（naive、tor、ssh、bridge、ikev2-client/server、
    sstp-client/server、openconnect、openvpn-client/server、masque-client/server、
    cloudflared、tailcat）告警措辞明确为"在 mihomo 中无对应协议"。

## 仍不支持（均进 warnings，不静默丢弃）及原因

- 协议：naive/tor/ssh/bridge/ikev2/sstp/openconnect/openvpn/masque/cloudflared/tailcat
  及 tailscale 等 endpoint —— mihomo 无对应协议/端点实现。
- multiplex.brutal、snell userkey/mode(v6)、shadowtls wildcard_sni/handshake、
  anytls client_metadata、tuic auth_timeout/udp_over_stream、hysteria recv_window*/
  disable_mtu_discovery、hysteria2 realm/masquerade/hop_interval_max/ignore_client_bandwidth
  等 —— mihomo 无对应或字段名不确定，按原则告警不瞎映射。
- TLS：ech、fragment/record_fragment、cipher_suites、curve_preferences、min/max_version、
  certificate/client_certificate 等 mTLS 与证书固定细节 —— 无确切对应，告警
  （既有：server_name/insecure/alpn/utls fingerprint/certificate_public_key_sha256/
  reality/disable_sni 已映射）。
- 拨号：domain_resolver、connect_timeout、绑定地址（inet4/6_bind_address）、
  network_strategy/network_type、fallback_*、netns、protect_path 等 —— 告警。
- transport：quic 传输、grpc idle/ping 超时等 —— 告警（ws/grpc/http/httpupgrade 已映射）。
- 路由：rule_set（.srs 与 rule-providers 不兼容）、clash_mode、inbound、ip_version、
  protocol 嗅探、wifi_ssid/bssid、user、source_geoip、network_type 等（见上）——
  整条规则跳过并告警；action sniff/resolve/hijack-dns/route-options/bypass/evaluate/
  respond/predefined —— mihomo 无对应动作，跳过并告警（route/reject 已映射）。
- DNS：disable_cache/independent_cache/cache_capacity、client_subnet（ECS）、
  reverse_mapping、optimistic、服务器 headers/domain_resolver、mdns/tailscale/resolved
  服务器、dns.rules 的 domain_keyword/domain_regex/query_type 等非域名后缀条件 ——
  告警（nameserver-policy 只能表达精确域名/后缀/geosite）。
- 顶层/其他：inbounds（App VPN/TUN 接管）、ntp、experimental.*（含 clash_api，
  App 自行管理控制器）、log.output/timestamp、route 的 geoip/geosite 下载、
  auto_detect_interface/default_interface/find_process 等 —— 告警。
- direct/block 的 override_address/override_port、proxy_protocol —— 告警。

## 新增单测（沿用现有风格，自备样例，无真实订阅信息）

在 `SingBoxConverterTest.kt` 新增 4 个用例（原 7 个保留，共 11 个）：

1. `shadowsocksrSnellMultiplexAndDialerOptions`：ssr 全字段、snell obfs-opts/reuse、
   vmess global-padding/authenticated-length/tfo/ip-version、multiplex→smux、
   brutal 告警、ss udp_over_tcp、$schema 不告警。
2. `hysteriaPortsAnyTlsPaddingAndUnsupportedProtocols`：hysteria v1 ports/hop-interval、
   hysteria2 bbr-profile、anytls padding-scheme、naive/tor 明确无对应协议告警。
3. `nestedLogicalRejectAndRegexProcessRules`：嵌套逻辑规则 + reject/drop→REJECT-DROP、
   PROCESS-PATH-REGEX、package_name_regex→PROCESS-NAME-REGEX、network_type 整条跳过告警。
4. `dnsHostsPredefinedAndTopLevelUnsupported`：hosts predefined→顶层 hosts（单/多 IP）、
   services 告警。

注：按任务边界未运行 Gradle，单测由主任务统一跑；本次仅做代码自洽检查
（括号平衡、调用点核对、YAML 输出形式与断言逐项对照）。
