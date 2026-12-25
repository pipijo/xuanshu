package tunnel

import (
	"context"
	"sync"
	"time"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
)

// HealthCheck 对该组全部节点做一次延迟测试。
// 不只依赖 provider 的 health-check 配置：use 型组在配置未写 url 时
// provider 的测试 URL 为空、execute 会静默跳过（点测速没反应）。
// 这里直接对组内每个节点用默认测试 URL 做 URLTest，结果写入
// 节点 delay history，QueryProxyGroup 即可读到新延迟。
func HealthCheck(name string) {
	p := tunnel.Proxies()[name]

	if p == nil {
		log.Warnln("Request health check for `%s`: not found", name)

		return
	}

	g, ok := p.Adapter().(outboundgroup.ProxyGroup)
	if !ok {
		log.Warnln("Request health check for `%s`: invalid type %s", name, p.Type().String())

		return
	}

	proxies := g.Proxies()
	sem := make(chan struct{}, 10)
	wg := &sync.WaitGroup{}

	for _, pr := range proxies {
		wg.Add(1)
		go func(proxy C.Proxy) {
			defer wg.Done()
			sem <- struct{}{}
			defer func() { <-sem }()

			ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
			defer cancel()

			delay, err := proxy.URLTest(ctx, C.DefaultTestURL, nil)
			if err != nil {
				log.Debugln("Health Checked, proxy: %s, error: %v", proxy.Name(), err)
			} else {
				log.Debugln("Health Checked, proxy: %s, delay: %d ms", proxy.Name(), delay)
			}
		}(pr)
	}

	wg.Wait()
}

func HealthCheckAll() {
	for _, g := range QueryProxyGroupNames(false) {
		go func(group string) {
			HealthCheck(group)
		}(g)
	}
}
