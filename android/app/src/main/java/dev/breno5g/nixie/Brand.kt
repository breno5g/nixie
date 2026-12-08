package dev.breno5g.nixie

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The app family's tokens on Android (design-system/tokens.css): colours by role for dark and light,
 * Hanken Grotesk for text and Newsreader for titles (both SIL OFL, in assets/fonts with their licences).
 */
class Brand(private val context: Context) {
    class Palette(
        val bg: Int, val surface: Int, val border: Int, val text: Int, val muted: Int,
        val accentText: Int, val primary: Int, val onPrimary: Int, val tintPressed: Int,
    )

    val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val palette = if (dark) DARK else LIGHT

    private val assets = context.assets
    val textFont: Typeface = Typeface.createFromAsset(assets, "fonts/HankenGrotesk-Regular.ttf")
    val textSemiBoldFont: Typeface = Typeface.createFromAsset(assets, "fonts/HankenGrotesk-SemiBold.ttf")
    val displayFont: Typeface = Typeface.createFromAsset(assets, "fonts/Newsreader-Medium.ttf")
    val displayItalicFont: Typeface = Typeface.createFromAsset(assets, "fonts/Newsreader-MediumItalic.ttf")

    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    /** A title with one italic word in the accent: "Pair a *computer*", or a name alone in italics: "*Nixie*". */
    fun title(plain: String, italic: String) = TextView(context).apply {
        val all = if (plain.isEmpty()) italic else "$plain $italic"
        text = SpannableString(all).apply {
            val start = all.length - italic.length
            setSpan(TypefaceSpan(displayItalicFont), start, all.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(palette.accentText), start, all.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        typeface = displayFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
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

    /** The one primary action (jade on dark, near-black on paper), or a bordered secondary one. */
    fun button(label: String, primary: Boolean, onClick: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        typeface = textSemiBoldFont
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        minHeight = dp(44)
        setPadding(dp(16), 0, dp(16), 0)
        isClickable = true
        isFocusable = true
        setTextColor(if (primary) palette.onPrimary else palette.text)
        val shape = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            if (primary) setColor(palette.primary) else { setColor(0); setStroke(dp(1), palette.border) }
        }
        background = RippleDrawable(ColorStateList.valueOf(palette.tintPressed), shape, null)
        setOnClickListener { onClick() }
    }

    companion object {
        val DARK = Palette(
            bg = 0xFF101113.toInt(), surface = 0xFF18191C.toInt(), border = 0x14FFFFFF, text = 0xFFF2F1EE.toInt(),
            muted = 0xFFA3A19C.toInt(), accentText = 0xFF36C48F.toInt(), primary = 0xFF36C48F.toInt(),
            onPrimary = 0xFF032015.toInt(), tintPressed = 0x1CFFFFFF,
        )
        val LIGHT = Palette(
            bg = 0xFFF6F4EF.toInt(), surface = 0xFFFFFFFF.toInt(), border = 0x17000000, text = 0xFF161616.toInt(),
            muted = 0xFF66635D.toInt(), accentText = 0xFF0F7A54.toInt(), primary = 0xFF161616.toInt(),
            onPrimary = 0xFFF6F4EF.toInt(), tintPressed = 0x17000000,
        )
    }
}
