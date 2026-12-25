package tunnel

import (
	"sort"

	"github.com/metacubex/mihomo/tunnel/statistic"
)

// Mihomo Box: connection list bridge (sing-box Connections page equivalent).

type ConnectionInfo struct {
	ID          string   `json:"id"`
	Network     string   `json:"network"`
	Type        string   `json:"type"`
	Host        string   `json:"host"`
	DstIP       string   `json:"dstIp"`
	DstPort     uint16   `json:"dstPort"`
	SrcIP       string   `json:"srcIp"`
	SrcPort     uint16   `json:"srcPort"`
	Process     string   `json:"process"`
	Upload      int64    `json:"upload"`
	Download    int64    `json:"download"`
	Start       int64    `json:"start"`
	Chains      []string `json:"chains"`
	Rule        string   `json:"rule"`
	RulePayload string   `json:"rulePayload"`
}

func QueryConnections() []ConnectionInfo {
	result := make([]ConnectionInfo, 0)
	statistic.DefaultManager.Range(func(c statistic.Tracker) bool {
		info := c.Info()
		if info == nil || info.Metadata == nil {
			return true
		}
		m := info.Metadata
		host := m.Host
		if host == "" {
			host = m.SniffHost
		}
		chains := make([]string, 0, len(info.Chain))
		chains = append(chains, info.Chain...)
		result = append(result, ConnectionInfo{
			ID:          c.ID(),
			Network:     m.NetWork.String(),
			Type:        m.Type.String(),
			Host:        host,
			DstIP:       m.DstIP.String(),
			DstPort:     m.DstPort,
			SrcIP:       m.SrcIP.String(),
			SrcPort:     m.SrcPort,
			Process:     m.Process,
			Upload:      info.UploadTotal.Load(),
			Download:    info.DownloadTotal.Load(),
			Start:       info.Start.UnixMilli(),
			Chains:      chains,
			Rule:        info.Rule,
			RulePayload: info.RulePayload,
		})
		return true
	})
	sort.Slice(result, func(i, j int) bool {
		return result[i].Start > result[j].Start
	})
	return result
}

func CloseConnection(id string) bool {
	closed := false
	statistic.DefaultManager.Range(func(c statistic.Tracker) bool {
		if c.ID() == id {
			_ = c.Close()
			closed = true
			return false
		}
		return true
	})
	return closed
}
