package com.github.kr328.clash.design

import android.content.Context
import android.view.View
import androidx.appcompat.app.AlertDialog
import com.github.kr328.clash.design.databinding.DesignSettingsCommonBinding
import com.github.kr328.clash.design.preference.category
import com.github.kr328.clash.design.preference.clickable
import com.github.kr328.clash.design.preference.preferenceScreen
import com.github.kr328.clash.design.preference.tips
import com.github.kr328.clash.design.util.applyFrom
import com.github.kr328.clash.design.util.bindAppBarElevation
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.root
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Mihomo Box: sing-box Tools page equivalent.
class ToolsDesign(context: Context) : Design<ToolsDesign.Request>(context) {
    sealed class Request {
        object OpenConnections : Request()
        object NetworkQuality : Request()
        object StunTest : Request()
        object ImportSingBox : Request()
        object OpenProviders : Request()
        object OpenAccessControl : Request()
        object OpenLogcat : Request()
        object ShowParity : Request()
    }

    private val binding = DesignSettingsCommonBinding
        .inflate(context.layoutInflater, context.root, false)

    override val root: View
        get() = binding.root

    suspend fun showResult(title: String, message: String) {
        withContext(Dispatchers.Main) {
            AlertDialog.Builder(context)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    init {
        binding.surface = surface
        binding.activityBarLayout.applyFrom(context)
        binding.scrollRoot.bindAppBarElevation(binding.activityBarLayout)

        val screen = preferenceScreen(context) {
            category(R.string.tools_network)

            clickable(
                title = R.string.tools_connections,
                icon = R.drawable.ic_baseline_swap_vert,
                summary = R.string.tools_connections_summary
            ) {
                clicked { requests.trySend(Request.OpenConnections) }
            }

            clickable(
                title = R.string.tools_network_quality,
                icon = R.drawable.ic_baseline_flash_on,
                summary = R.string.tools_network_quality_summary
            ) {
                clicked { requests.trySend(Request.NetworkQuality) }
            }

            clickable(
                title = R.string.tools_stun,
                icon = R.drawable.ic_baseline_dns,
                summary = R.string.tools_stun_summary
            ) {
                clicked { requests.trySend(Request.StunTest) }
            }

            category(R.string.tools_config)

            clickable(
                title = R.string.tools_import_singbox,
                icon = R.drawable.ic_baseline_get_app,
                summary = R.string.tools_import_singbox_summary
            ) {
                clicked { requests.trySend(Request.ImportSingBox) }
            }

            clickable(
                title = R.string.providers,
                icon = R.drawable.ic_baseline_swap_vertical_circle,
                summary = R.string.tools_providers_summary
            ) {
                clicked { requests.trySend(Request.OpenProviders) }
            }

            clickable(
                title = R.string.tools_access_control,
                icon = R.drawable.ic_baseline_apps,
                summary = R.string.tools_access_control_summary
            ) {
                clicked { requests.trySend(Request.OpenAccessControl) }
            }

            category(R.string.tools_debug)

            clickable(
                title = R.string.tools_logcat,
                icon = R.drawable.ic_baseline_assignment,
                summary = R.string.tools_logcat_summary
            ) {
                clicked { requests.trySend(Request.OpenLogcat) }
            }

            clickable(
                title = R.string.tools_parity,
                icon = R.drawable.ic_baseline_info,
                summary = R.string.tools_parity_summary
            ) {
                clicked { requests.trySend(Request.ShowParity) }
            }

            tips(R.string.tools_parity_summary)
        }

        binding.content.addView(screen.root)
    }
}
