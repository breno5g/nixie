package dev.breno5g.nixie

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** One live activity as the phone sent it (the protocol's item). */
class LiveItem(json: JSONObject) {
    val key: String = json.optString("key")
    val app: String = json.optString("app")
    val title: String = json.optString("title")
    val text: String = json.optString("text")
    val short: String = json.optString("short")
    val icon: String = json.optString("icon")
    val chrono: JSONObject? = json.optJSONObject("chrono")
    val progress: JSONObject? = json.optJSONObject("progress")

    fun value(now: Long): String? {
        val timer = chrono?.let { Values.timer(it.optLong("base"), it.optBoolean("down"), now) }
        val pct = progress?.takeUnless { it.optBoolean("indeterminate") }?.let { Values.percent(it.optInt("value"), it.optInt("max")) }
        return Values.card(timer, short, pct)
    }

    val fraction: Float?
        get() = progress?.takeUnless { it.optBoolean("indeterminate") }?.let { p -> Values.percent(p.optInt("value"), p.optInt("max"))?.let { it / 100f } }

    companion object {
        fun parse(snapshot: String): List<LiveItem> =
            runCatching { JSONArray(snapshot).let { a -> (0 until a.length()).map { LiveItem(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
    }
}

/**
 * The family's live card on the phone (design-system/guide-card.html): icon, label, the value in big dots on its own
 * line, title, two lines of text, progress in square dots. Kept per key and updated in place.
 */
class LiveCard(context: Context, private val brand: Brand) {
    val view: LinearLayout = brand.card().apply { orientation = LinearLayout.HORIZONTAL }
    private val icon = ImageView(context).apply {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) = outline.setRoundRect(0, 0, v.width, v.height, brand.dp(8).toFloat())
        }
        clipToOutline = true
    }
    private val label = brand.label("")
    private val dots = DotsView(context, 26, brand.palette.accentText, brand.palette.unlit)
    private val unit = brand.body(muted = true).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f) }
    private val valueRow = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(dots)
        addView(unit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = brand.dp(6) })
    }
    private val title = TextView(context).apply {
        typeface = brand.textSemiBoldFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(brand.palette.text)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val text = brand.body(muted = true).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    private val bar = DotBarView(context, 40, brand.palette.accentText, brand.palette.unlit)
    private var item: LiveItem? = null

    init {
        view.addView(icon, LinearLayout.LayoutParams(brand.dp(32), brand.dp(32)).apply { marginEnd = brand.dp(12) })
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(label)
        body.addView(valueRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = brand.dp(6); bottomMargin = brand.dp(4)
        })
        body.addView(title)
        body.addView(text)
        body.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = brand.dp(10) })
        view.addView(body, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    fun update(next: LiveItem, now: Long) {
        if (item?.icon != next.icon) {
            val bytes = runCatching { Base64.decode(next.icon, Base64.DEFAULT) }.getOrNull()
            val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            if (bitmap != null) icon.setImageBitmap(bitmap) else icon.setImageResource(android.R.drawable.sym_def_app_icon)
        }
        item = next
        label.text = next.app
        title.text = next.title.ifBlank { next.app }
        text.text = next.text
        text.visibility = if (next.text.isBlank()) View.GONE else View.VISIBLE
        val fraction = next.fraction
        bar.visibility = if (fraction == null) View.GONE else View.VISIBLE
        if (fraction != null) bar.value = fraction
        tick(now)
    }

    /** Timers move every second; nothing else does. */
    fun tick(now: Long) {
        val current = item ?: return
        val parts = Values.numberParts(current.value(now))
        valueRow.visibility = if (parts == null) View.GONE else View.VISIBLE
        if (parts != null) {
            dots.text = parts.first
            unit.text = parts.second
            unit.visibility = if (parts.second.isEmpty()) View.GONE else View.VISIBLE
        }
        view.contentDescription = listOf(current.app, current.title, current.text, current.value(now)).filter { !it.isNullOrBlank() }.joinToString(", ")
    }

    val ticks: Boolean get() = item?.chrono != null
}
