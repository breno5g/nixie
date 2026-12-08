package dev.breno5g.nixie

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The app family's tokens and pieces on Android (design-system/tokens.css, components.css, guide-controls.html):
 * colours by role for dark and light, Hanken Grotesk for text and Newsreader for titles (both SIL OFL, in assets/fonts
 * with their licences). Jade means "live" only: the primary action is ink, and the only italic in jade is the wordmark.
 */
class Brand(private val context: Context) {
    class Palette(
        val bg: Int, val surface: Int, val border: Int, val borderHover: Int, val text: Int, val muted: Int,
        val accentText: Int, val accent: Int, val tintSelected: Int, val primary: Int, val onPrimary: Int, val tintPressed: Int,
        val unlit: Int, val warn: Int, val warnBg: Int, val danger: Int, val dangerBg: Int, val dangerText: Int,
        val onDanger: Int, val divider: Int,
    )

    /** primary: the one action on a screen. secondary: bordered. destructive: confirms what can't be undone. */
    enum class Kind { PRIMARY, SECONDARY, DESTRUCTIVE }

    val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val palette = if (dark) DARK else LIGHT

    private val assets = context.assets
    val textFont: Typeface = Typeface.createFromAsset(assets, "fonts/HankenGrotesk-Regular.ttf")
    val textSemiBoldFont: Typeface = Typeface.createFromAsset(assets, "fonts/HankenGrotesk-SemiBold.ttf")
    val displayFont: Typeface = Typeface.createFromAsset(assets, "fonts/Newsreader-Medium.ttf")
    val displayItalicFont: Typeface = Typeface.createFromAsset(assets, "fonts/Newsreader-MediumItalic.ttf")

    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    /** The app's name, the only italic in the accent, once per screen. */
    fun wordmark(name: String) = TextView(context).apply {
        text = name
        typeface = displayItalicFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        setTextColor(palette.accentText)
    }

    /** A screen's or a sheet's title: Newsreader roman at the title size (28/32), in the text colour. */
    fun title(value: String) = TextView(context).apply {
        text = value
        typeface = displayFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        setLineSpacing(0f, 1.1f)
        setTextColor(palette.text)
    }

    /** Small, uppercase, tracked: the family's label. */
    fun label(value: String) = TextView(context).apply {
        text = value
        isAllCaps = true
        letterSpacing = .08f
        typeface = textSemiBoldFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(palette.muted)
    }

    fun body(muted: Boolean = false) = TextView(context).apply {
        typeface = textFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (muted) 13f else 15f)
        setLineSpacing(0f, 1.15f)
        setTextColor(if (muted) palette.muted else palette.text)
    }

    /** A bordered surface with the family's medium corner. */
    fun card() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(palette.surface)
            setStroke(dp(1), palette.border)
            cornerRadius = dp(14).toFloat()
        }
        setPadding(dp(16), dp(14), dp(16), dp(16))
    }

    /** A button of the family's three filled-or-bordered kinds; the quiet kind is [link]. */
    fun button(label: String, kind: Kind, border: Int = palette.border, onClick: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        typeface = textSemiBoldFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        minHeight = dp(44)
        setPadding(dp(16), 0, dp(16), 0)
        isClickable = true
        isFocusable = true
        setTextColor(when (kind) { Kind.PRIMARY -> palette.onPrimary; Kind.SECONDARY -> palette.text; Kind.DESTRUCTIVE -> palette.onDanger })
        val shape = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            when (kind) {
                Kind.PRIMARY -> setColor(palette.primary)
                Kind.DESTRUCTIVE -> setColor(palette.danger)
                Kind.SECONDARY -> { setColor(0); setStroke(dp(1), border) }
            }
        }
        background = RippleDrawable(ColorStateList.valueOf(palette.tintPressed), shape, null)
        setOnClickListener { onClick() }
    }

    /** A small square in a status colour: the family's dots, one of them. */
    fun square(color: Int, sizeDp: Int = 8) = android.view.View(context).apply {
        setBackgroundColor(color)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply { marginEnd = dp(8) }
    }

    /** Quiet text action. In the danger text colour, it's the way into something destructive, never the step that confirms it. */
    fun link(label: String, color: Int = palette.muted, onClick: () -> Unit) = TextView(context).apply {
        text = label
        typeface = textSemiBoldFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(color)
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(12), dp(12), dp(12))
        isClickable = true
        isFocusable = true
        background = RippleDrawable(ColorStateList.valueOf(palette.tintPressed), null, GradientDrawable().apply { setColor(-1); cornerRadius = dp(8).toFloat() })
        setOnClickListener { onClick() }
    }

    /**
     * A problem with the whole app: a square in the status colour says how bad, the title stays in the text colour,
     * then what it means and the fix. The action is bordered: two notices can show at once, and the primary belongs to
     * the screen's own job.
     */
    fun notice(danger: Boolean, title: String, body: String, action: String?, onAction: () -> Unit = {}) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = GradientDrawable().apply {
            setColor(if (danger) palette.dangerBg else palette.warnBg)
            cornerRadius = dp(14).toFloat()
        }
        setPadding(dp(16), dp(14), dp(16), dp(16))
        addView(square(if (danger) palette.danger else palette.warn).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10); topMargin = dp(7) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = title
                typeface = textSemiBoldFont
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(palette.text)
            })
            addView(body(muted = true).apply { text = body; setPadding(0, dp(2), 0, 0) })
            if (action != null)
                addView(button(action, Kind.SECONDARY, border = palette.borderHover, onClick = onAction),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    /**
     * One choice of two to four, all visible: a bordered track, the chosen one with the family's selected state (the
     * selected tint and an accent border). Screen readers hear a group of radio buttons. Selecting never changes the weight.
     */
    fun segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) = LinearLayout(context).apply {
        background = GradientDrawable().apply { setStroke(dp(1), palette.borderHover); cornerRadius = dp(8).toFloat() }
        setPadding(dp(3), dp(3), dp(3), dp(3))
        options.forEachIndexed { i, option ->
            val on = i == selected
            addView(TextView(context).apply {
                text = option
                gravity = Gravity.CENTER
                typeface = textSemiBoldFont
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(if (on) palette.text else palette.muted)
                minHeight = dp(38)
                isClickable = true
                isFocusable = true
                val shape = GradientDrawable().apply {
                    cornerRadius = dp(5).toFloat()  // the track's 8 minus its 3 of padding
                    if (on) { setColor(palette.tintSelected); setStroke(dp(1), palette.accent) } else setColor(0)
                }
                background = RippleDrawable(ColorStateList.valueOf(palette.tintPressed), shape, null)
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = RadioButton::class.java.name
                        info.isCheckable = true
                        info.isChecked = on
                    }
                }
                setOnClickListener { if (!on) onSelect(i) }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(3) })
        }
    }

    /**
     * An icon button: a bordered 40 dp square, the glyph in muted text, named for screen readers. The border shows at rest,
     * so the button lines up with the content's edge whether or not it's pressed (borderless, its pressed fill stuck out).
     */
    fun iconButton(icon: Int, description: String, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(palette.muted)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = description
        isClickable = true
        isFocusable = true
        // The mask fills the square: without one, the ripple would only light the 1 dp border it's masked against.
        background = RippleDrawable(ColorStateList.valueOf(palette.tintPressed),
            GradientDrawable().apply { setColor(0); setStroke(dp(1), palette.border); cornerRadius = dp(8).toFloat() },
            GradientDrawable().apply { setColor(-1); cornerRadius = dp(8).toFloat() })
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        setOnClickListener { onClick() }
    }

    /** The step indicator: one square per step, lit up to the current one. */
    fun steps(current: Int, total: Int) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        for (i in 1..total) addView(square(if (i <= current) palette.accentText else palette.borderHover, 8))
        addView(label(context.getString(R.string.step_of, current, total)))
    }

    companion object {
        val DARK = Palette(
            bg = 0xFF101113.toInt(), surface = 0xFF18191C.toInt(), border = 0x14FFFFFF, borderHover = 0x2EFFFFFF,
            text = 0xFFF2F1EE.toInt(), muted = 0xFFA3A19C.toInt(), accentText = 0xFF1FAE78.toInt(),
            accent = 0xFF1FAE78.toInt(), tintSelected = 0x291FAE78,
            primary = 0xFFF2F1EE.toInt(), onPrimary = 0xFF101113.toInt(), tintPressed = 0x1CFFFFFF,
            unlit = 0x12FFFFFF, warn = 0xFFF2B84B.toInt(), warnBg = 0x1FF2B84B, danger = 0xFFF0605A.toInt(),
            dangerBg = 0x1FF0605A, dangerText = 0xFFF58A85.toInt(), onDanger = 0xFF1A0706.toInt(), divider = 0x0FFFFFFF,
        )
        val LIGHT = Palette(
            bg = 0xFFF6F4EF.toInt(), surface = 0xFFFFFFFF.toInt(), border = 0x17000000, borderHover = 0x33000000,
            text = 0xFF161616.toInt(), muted = 0xFF66635D.toInt(), accentText = 0xFF0B6E49.toInt(),
            accent = 0xFF118A5C.toInt(), tintSelected = 0x24118A5C,
            primary = 0xFF161616.toInt(), onPrimary = 0xFFF6F4EF.toInt(), tintPressed = 0x17000000,
            unlit = 0x0D000000, warn = 0xFFB7791F.toInt(), warnBg = 0x1FB7791F, danger = 0xFFC8403A.toInt(),
            dangerBg = 0x1AC8403A, dangerText = 0xFFA3302B.toInt(), onDanger = 0xFFFFFFFF.toInt(), divider = 0x0F000000,
        )
    }
}
