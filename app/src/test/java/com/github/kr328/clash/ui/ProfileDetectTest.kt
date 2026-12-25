package com.github.kr328.clash.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileDetectTest {
    @Test
    fun yamlPassesThrough() {
        val yaml = "mixed-port: 7890\nmode: rule\nrules:\n  - MATCH,DIRECT\n"
        val (out, warnings) = detectProfileContent(yaml)
        assertEquals(yaml, out)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun singBoxJsonConverted() {
        val json = """
        {
          "outbounds": [
            {"type": "shadowsocks", "tag": "ss1", "server": "1.2.3.4",
             "server_port": 8388, "method": "aes-128-gcm", "password": "secret"},
            {"type": "selector", "tag": "proxy", "outbounds": ["ss1", "direct"]},
            {"type": "direct", "tag": "direct"}
          ],
          "route": {"final": "proxy"}
        }
        """.trimIndent()
        val (out, _) = detectProfileContent(json)
        assertTrue(out.contains("type: ss"))
        assertTrue(out.contains("MATCH,proxy"))
    }

    @Test
    fun templateIsYaml() {
        val (out, warnings) = detectProfileContent(BoxController.TEMPLATE_YAML)
        assertEquals(BoxController.TEMPLATE_YAML, out)
        assertTrue(warnings.isEmpty())
    }
}
