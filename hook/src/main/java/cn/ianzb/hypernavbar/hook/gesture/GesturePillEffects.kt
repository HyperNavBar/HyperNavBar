package cn.ianzb.hypernavbar.hook.gesture

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.WindowManager
import cn.ianzb.hypernavbar.hook.xposed.Reflect
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Registers a small cross-window blur region with the current window's renderer. */
internal class GesturePillEffects {
    data class Style(val blurDp: Float, val strokeDp: Float, val strokeColor: Int, val strokeOpacity: Float) {
        val active: Boolean get() = blurDp > 0f || strokeDp > 0f
    }

    private val strokeBounds = RectF()
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val regions = WeakHashMap<View, Region>()

    fun draw(view: View, canvas: Canvas, bounds: RectF, dx: Float, dy: Float, corner: Float, fade: Float, radiusDp: Float) {
        if (radiusDp <= 0f || !canvas.isHardwareAccelerated || bounds.isEmpty || fade <= 0f ||
            view.context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled != true
        ) {
            clear(view)
            return
        }
        runCatching {
            val region = regions[view] ?: create(view)?.also { regions[view] = it } ?: return
            val drawable = region.drawable
            val radius = (radiusDp * view.resources.displayMetrics.density).roundToInt()
            if (region.radius != radius) {
                Reflect.callMethod(drawable, "setBlurRadius", radius)
                region.radius = radius
            }
            if (region.corner != corner) {
                Reflect.callMethod(drawable, "setCornerRadius", corner)
                region.corner = corner
            }
            drawable.alpha = (fade * 255f).roundToInt().coerceIn(0, 255)
            drawable.setBounds(
                (bounds.left + dx).roundToInt(), (bounds.top + dy).roundToInt(),
                (bounds.right + dx).roundToInt(), (bounds.bottom + dy).roundToInt(),
            )
            drawable.draw(canvas)
        }.onFailure { clear(view) }
    }

    fun drawStroke(
        view: View,
        canvas: Canvas,
        bounds: RectF,
        dx: Float,
        dy: Float,
        radiusX: Float,
        radiusY: Float,
        fade: Float,
        style: Style,
    ) {
        val alpha = (fade * style.strokeOpacity * 255f).roundToInt().coerceIn(0, 255)
        if (style.strokeDp <= 0f || alpha == 0 || bounds.isEmpty) return
        val width = minOf(style.strokeDp * view.resources.displayMetrics.density, minOf(bounds.width(), bounds.height()) / 2f)
        val inset = width / 2f
        strokeBounds.set(bounds)
        strokeBounds.inset(inset, inset)
        strokeBounds.offset(dx, dy)
        strokePaint.color = style.strokeColor
        strokePaint.alpha = alpha
        strokePaint.strokeWidth = width
        canvas.drawRoundRect(strokeBounds, (radiusX - inset).coerceAtLeast(0f),
            (radiusY - inset).coerceAtLeast(0f), strokePaint)
    }

    fun clear(view: View) {
        regions.remove(view)?.drawable?.setVisible(false, false)
    }

    private fun create(view: View): Region? {
        val root = Reflect.callMethod(view, "getViewRootImpl") ?: return null
        val drawable = Reflect.callMethod(root, "createBackgroundBlurDrawable") as? Drawable ?: return null
        return Region(drawable)
    }

    private class Region(val drawable: Drawable, var corner: Float = -1f, var radius: Int = -1)
}
