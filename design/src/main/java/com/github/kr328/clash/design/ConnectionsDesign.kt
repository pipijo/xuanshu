package com.github.kr328.clash.design

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Mihomo Box: sing-box Connections page equivalent.
class ConnectionsDesign(context: Context) : Design<ConnectionsDesign.Request>(context) {
    sealed class Request {
        data class Close(val id: String) : Request()
        object CloseAll : Request()
    }

    data class Item(
        val id: String,
        val title: String,
        val subtitle: String,
        val detail: String,
    )

    private val container = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
    }

    private val header = TextView(context).apply {
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        text = context.getString(R.string.connections_title)
    }

    private val emptyView = TextView(context).apply {
        text = context.getString(R.string.connections_empty)
        textSize = 14f
        val pad = (16 * resources.displayMetrics.density).toInt()
        setPadding(0, pad, 0, pad)
    }

    private val closeAllButton = MaterialButton(context).apply {
        text = context.getString(R.string.connections_close_all)
        setOnClickListener { requests.trySend(Request.CloseAll) }
    }

    override val root: View = ScrollView(context).apply {
        addView(container)
    }

    init {
        container.addView(header)
        container.addView(closeAllButton)
        container.addView(emptyView)
    }

    suspend fun setItems(items: List<Item>) {
        withContext(Dispatchers.Main) {
            // remove old cards (keep header, button, empty view placeholders)
            while (container.childCount > 3) {
                container.removeViewAt(3)
            }
            emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            closeAllButton.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
            header.text = context.getString(R.string.connections_title) +
                if (items.isEmpty()) "" else " (${items.size})"

            val density = context.resources.displayMetrics.density
            items.forEach { item ->
                val card = MaterialCardView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = (8 * density).toInt() }
                    isClickable = true
                    setOnClickListener { requests.trySend(Request.Close(item.id)) }
                }
                val inner = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    val pad = (12 * density).toInt()
                    setPadding(pad, pad, pad, pad)
                }
                inner.addView(TextView(context).apply {
                    text = item.title
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                })
                inner.addView(TextView(context).apply {
                    text = item.subtitle
                    textSize = 13f
                })
                inner.addView(TextView(context).apply {
                    text = item.detail
                    textSize = 12f
                    alpha = 0.7f
                })
                card.addView(inner)
                container.addView(card)
            }
        }
    }
}
