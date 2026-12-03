package com.manu.txnkeeper.ads

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.libraries.ads.mobile.sdk.nativead.MediaView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView

/*
 * Native ads as cards in the app's colours. The app places the parts; the SDK handles the taps and
 * adds its AdChoices mark in the top right corner. Every card says "Ad".
 *
 * Text sizes are in dp, not sp: very large text settings must not push the button out of a card of
 * fixed height.
 */

/** Video ads are only sent when the picture / video box is at least 120 x 120 dp. */
private const val MEDIA_DP = 128

internal data class AdCardColors(
    val surface: Int,
    val outline: Int,
    val text: Int,
    val quietText: Int,
    val badge: Int,
    val button: Int,
    val buttonText: Int
)

internal enum class AdCardKind {
    /** 50 dp tall: icon, texts and button. No picture / video box, so no video. */
    SMALL,

    /** With a picture or video beside the texts. */
    MEDIA
}

/** The native ad of [slot], filling the space [modifier] gives it. */
@Composable
internal fun NativeAdCard(
    slot: NativeSlot,
    ad: NativeAd,
    kind: AdCardKind,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val colors = AdCardColors(
        surface = scheme.surface.toArgb(),
        outline = scheme.outlineVariant.toArgb(),
        text = scheme.onSurface.toArgb(),
        quietText = scheme.onSurfaceVariant.toArgb(),
        badge = scheme.surfaceVariant.toArgb(),
        button = scheme.primary.toArgb(),
        buttonText = scheme.onPrimary.toArgb()
    )
    key(slot, ad, colors) {
        AndroidView(
            // The slot keeps the finished card, so a list ad scrolled back into view is not built again
            factory = { FrameLayout(it) },
            update = { holder ->
                val card = slot.card(colors) {
                    if (kind == AdCardKind.SMALL) CardBuilder(holder.context, colors).small(ad)
                    else CardBuilder(holder.context, colors).media(ad)
                }
                if (card.parent !== holder) {
                    (card.parent as? ViewGroup)?.removeView(card)
                    holder.removeAllViews()
                    holder.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                }
                card.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            },
            modifier = modifier
        )
    }
}

private class CardBuilder(private val context: Context, private val colors: AdCardColors) {
    private val density = context.resources.displayMetrics.density

    private fun px(dp: Int) = (dp * density).toInt()

    private fun rounded(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = px(radius).toFloat()
        if (stroke != null) setStroke(px(1), stroke)
    }

    private fun label(size: Float, color: Int, lines: Int, bold: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(color)
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun badge() = label(10f, colors.quietText, 1, bold = true).apply {
        text = "Ad"
        gravity = Gravity.CENTER
        minWidth = px(20)
        minHeight = px(15)
        background = rounded(colors.badge, 4)
    }

    private fun optional(view: TextView, value: String?) = view.apply {
        text = value
        visibility = if (value == null) View.GONE else View.VISIBLE
    }

    private fun button(value: String?, radius: Int) =
        optional(label(13f, colors.buttonText, 1, bold = true), value).apply {
            gravity = Gravity.CENTER
            setPadding(px(10), 0, px(10), 0)
            background = rounded(colors.button, radius)
        }

    private fun nativeView(content: View) = NativeAdView(context).apply {
        addView(content, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    fun small(ad: NativeAd): NativeAdView {
        val icon = ImageView(context).apply {
            setImageDrawable(ad.icon?.drawable)
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = if (ad.icon == null) View.GONE else View.VISIBLE
        }
        val headline = optional(label(13f, colors.text, 1, bold = true), ad.headline)
        val body = optional(label(11f, colors.quietText, 1), ad.body)
        val action = button(ad.callToAction, 15).apply { maxWidth = px(96) }

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(badge(), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(headline, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(5) })
        }
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(body, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // The wide right side keeps the AdChoices mark clear of the button
            setPadding(px(6), 0, px(22), 0)
            background = rounded(colors.surface, 10, colors.outline)
            addView(icon, LinearLayout.LayoutParams(px(38), px(38)))
            addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                marginStart = px(8)
                marginEnd = px(8)
            })
            addView(action, LinearLayout.LayoutParams(WRAP_CONTENT, px(32)))
        }
        return nativeView(row).apply {
            iconView = icon
            headlineView = headline
            bodyView = body
            callToActionView = action
            // Last, once every part has its content. Null: this card has no picture / video box
            registerNativeAd(ad, null)
        }
    }

    fun media(ad: NativeAd): NativeAdView {
        val headline = optional(label(14f, colors.text, 2, bold = true), ad.headline)
        val body = optional(label(12f, colors.quietText, 1), ad.body)
        val action = button(ad.callToAction, 18)
        val media = MediaView(context)

        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(badge(), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(headline, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6) })
            addView(body, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })
            addView(Space(context), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(action, LinearLayout.LayoutParams(MATCH_PARENT, px(36)))
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(8), px(8), px(8), px(8))
            background = rounded(colors.surface, 16, colors.outline)
            addView(media, LinearLayout.LayoutParams(px(MEDIA_DP), px(MEDIA_DP)))
            addView(words, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = px(12) })
        }
        return nativeView(row).apply {
            headlineView = headline
            bodyView = body
            callToActionView = action
            registerNativeAd(ad, media)
        }
    }
}
