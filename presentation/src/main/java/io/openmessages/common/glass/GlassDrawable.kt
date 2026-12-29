/*
 * Copyright (C) 2026 OpenMessages contributors
 *
 * This file is part of Open Messages.
 *
 * Open Messages is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Open Messages is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Open Messages.  If not, see <http://www.gnu.org/licenses/>.
 */
package io.openmessages.common.glass

import android.content.res.ColorStateList
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import kotlin.math.ceil

/** The side of a panel set against the screen's edges that shows */
enum class GlassPanelEdge { TOP, END }

/**
 * How a piece of glass looks: how round it is, how much of its tint it keeps and how much it blurs.
 * A [panel] is set against the screen's edges, all but the side named, which alone is rounded, bends
 * what is behind and catches the light. The figures are AukDialer's, for the two apps to match.
 */
data class GlassLook(
    val radius: Float,
    val tintAlpha: Float = NEUTRAL_ALPHA,
    val blurDp: Float = BLUR_DP,
    val panel: GlassPanelEdge? = null
) {
    companion object {
        const val NEUTRAL_ALPHA = 0.55f
        /** A coloured piece needs enough of its colour to carry its content */
        const val COLOURED_ALPHA = 0.8f
        const val BLUR_DP = 2f

        /** For what holds text to read: the text behind must not mix with it */
        const val TEXT_ALPHA = 0.7f
        const val TEXT_BLUR_DP = 12f

        fun text(radius: Float) = GlassLook(radius, TEXT_ALPHA, TEXT_BLUR_DP)

        fun panel(edge: GlassPanelEdge, radius: Float) = GlassLook(radius, TEXT_ALPHA, TEXT_BLUR_DP, edge)
    }
}

/**
 * The background of [host] as liquid glass over [source]: what is behind it blurred, bent along its
 * edge from Android 13 on, tinted, and lit along its rim.
 *
 * The look and the shaders are those of Backdrop, which AukDialer draws its glass with, written for
 * views: https://github.com/Kyant0/AndroidLiquidGlass, Copyright 2025 Kyant, Apache License 2.0
 */
@RequiresApi(Build.VERSION_CODES.S)
class GlassDrawable(
    private val host: View,
    private val source: GlassSource,
    private val look: GlassLook,
    private var tint: Int = Color.TRANSPARENT
) : Drawable() {

    private var tintAlpha = look.tintAlpha

    private val density = host.resources.displayMetrics.density
    private val behind = RenderNode("Glass")
    private val shape = Path()

    /** How far past its bounds the glass is worked out: the sides of a panel that don't show */
    private val overflow = Rect()

    /**
     * How large what is behind is drawn before it is blurred, out of its own size: a blur leaves
     * nothing of what the smaller picture lacks, and it is by far the dearest part of the glass
     */
    private val detail = if (look.blurDp > GlassLook.BLUR_DP) 0.25f else 0.5f

    /** How far past the glass what is behind it is drawn, for the blur to have something to take in */
    private val margin = 4 * ceil(look.blurDp * density / 2).toInt()

    /**
     * The shadow and the rim, blurred both, kept as the pictures they come to: they only change with
     * the size of the glass, and drawn anew with every frame they cost more than the glass itself
     */
    private val shadow = RenderNode("GlassShadow").apply { setUseCompositingLayer(true, null) }
    private val rim = RenderNode("GlassRim").apply {
        // Added to the light of what is under it
        setUseCompositingLayer(true, Paint().apply { blendMode = BlendMode.PLUS })
    }

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = SHADOW_COLOR
        maskFilter = BlurMaskFilter(SHADOW_RADIUS_DP * density, BlurMaskFilter.Blur.NORMAL)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        if (look.panel == null) {
            color = RIM_COLOR
            // Half of it falls outside the glass, which cuts it
            strokeWidth = ceil(RIM_WIDTH_DP * density) * 2
            maskFilter = BlurMaskFilter(RIM_WIDTH_DP / 2 * density, BlurMaskFilter.Blur.NORMAL)
        } else {
            color = PANEL_RIM_COLOR
            blendMode = BlendMode.PLUS
            strokeWidth = RIM_WIDTH_DP * density
        }
    }
    private val panelRim = Path()

    private val hostPosition = IntArray(2)
    private val sourcePosition = IntArray(2)
    /** Where the glass was over the source when it was last drawn */
    private var drawnX = 0
    private var drawnY = 0

    /** Whether it is to be drawn again already with the coming frame */
    private var redrawn = false

    /** Follows the host as it moves over the source, which redraws neither */
    private val moveListener = ViewTreeObserver.OnPreDrawListener {
        val x = drawnX
        val y = drawnY
        locate()
        redrawn = false
        if (x != drawnX || y != drawnY) redraw()
        true
    }

    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            source.addWatcher(this@GlassDrawable)
            // The shadow falls outside the view, and over the padding around it
            (view.parent as? ViewGroup)?.apply {
                clipChildren = false
                clipToPadding = false
            }
            view.viewTreeObserver.addOnPreDrawListener(moveListener)
        }

        override fun onViewDetachedFromWindow(view: View) {
            source.removeWatcher(this@GlassDrawable)
            view.viewTreeObserver.removeOnPreDrawListener(moveListener)
        }
    }

    init {
        host.addOnAttachStateChangeListener(attachListener)
        if (host.isAttachedToWindow) attachListener.onViewAttachedToWindow(host)
    }

    /** Draws the glass again with the next frame, once however many of the views behind it changed */
    fun redraw() {
        if (redrawn || !host.isShown || isOutOfSight()) return
        redrawn = true
        host.invalidate()
    }

    /** Whether it is off the source altogether, as a header slid away */
    private fun isOutOfSight(): Boolean =
        drawnX + bounds.width() <= 0 || drawnY + bounds.height() <= 0 || drawnX >= source.width || drawnY >= source.height

    fun setTint(tint: Int, alpha: Float) {
        this.tint = tint
        tintAlpha = alpha
        invalidateSelf()
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint?.defaultColor ?: return
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        val rtl = host.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val radius = minOf(look.radius, minOf(bounds.width(), bounds.height()) / 2f)
        val beyond = (PANEL_OVERFLOW_DP * density).toInt()
        // Clockwise from the top left
        val corners = when (look.panel) {
            null -> booleanArrayOf(true, true, true, true)
            GlassPanelEdge.TOP -> booleanArrayOf(true, true, false, false)
            GlassPanelEdge.END -> booleanArrayOf(rtl, !rtl, !rtl, rtl)
        }.map { rounded -> if (rounded) radius else 0f }
        when (look.panel) {
            null -> overflow.setEmpty()
            GlassPanelEdge.TOP -> overflow.set(beyond, 0, beyond, beyond)
            GlassPanelEdge.END -> overflow.set(if (rtl) 0 else beyond, beyond, if (rtl) beyond else 0, beyond)
        }

        shape.rewind()
        val glass = RectF(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat())
        shape.addRoundRect(glass, corners.flatMap { listOf(it, it) }.toFloatArray(), Path.Direction.CW)
        look.panel?.let { edge -> tracePanelRim(edge, glass, radius, rtl) }

        applyEffects(
            width = (bounds.width() + overflow.left + overflow.right).toFloat(),
            height = (bounds.height() + overflow.top + overflow.bottom).toFloat(),
            corners = corners.toFloatArray()
        )
        if (look.panel == null) recordShadowAndRim()
    }

    private fun recordShadowAndRim() {
        val reach = shadowReach()
        shadow.setPosition(-reach, -reach, bounds.width() + reach, bounds.height() + reach)
        shadow.beginRecording().run {
            translate(reach.toFloat(), reach.toFloat())
            clipOutPath(shape)
            translate(0f, SHADOW_DROP_DP * density)
            drawPath(shape, shadowPaint)
        }
        shadow.endRecording()

        rim.setPosition(0, 0, bounds.width(), bounds.height())
        rim.beginRecording().run {
            clipPath(shape)
            drawPath(shape, rimPaint)
        }
        rim.endRecording()
    }

    /** How far past the glass its shadow goes */
    private fun shadowReach() = ((2 * SHADOW_RADIUS_DP + SHADOW_DROP_DP) * density).toInt()

    private fun applyEffects(width: Float, height: Float, corners: FloatArray) {
        val unit = density * detail
        val blur = look.blurDp * unit
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            behind.setRenderEffect(RenderEffect.createBlurEffect(
                blur, blur, RenderEffect.createColorFilterEffect(VIVID), Shader.TileMode.CLAMP))
            return
        }

        // A light blur is worked out along with the bend: a pass of its own costs more than both
        val blursInBend = look.blurDp <= GlassLook.BLUR_DP
        val smallest = minOf(width, height) * detail
        val bend = RuntimeShader(BEND_SHADER).apply {
            setFloatUniform("size", width * detail, height * detail)
            setFloatUniform("offset", -margin * detail, -margin * detail)
            setFloatUniform("cornerRadii", corners.map { it * detail }.toFloatArray())
            // A small piece bends over a shorter edge than a bar does
            setFloatUniform("bendWidth", minOf(BEND_WIDTH_DP * unit, smallest / 4))
            setFloatUniform("bendAmount", -minOf(BEND_AMOUNT_DP * unit, smallest / 2))
            // The spread Android gives a blur of that radius
            setFloatUniform("spread", if (blursInBend) blur * 0.57735f + 0.5f * detail else 0f)
        }
        val bent = RenderEffect.createRuntimeShaderEffect(bend, "content")
        behind.setRenderEffect(
            if (blursInBend) bent
            else RenderEffect.createChainEffect(bent, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)))

        if (look.panel == null) rimPaint.shader = RuntimeShader(RIM_SHADER).apply {
            setFloatUniform("size", width, height)
            setFloatUniform("cornerRadii", corners)
        }
    }

    /** The side of a panel that shows with its two corners, just inside it */
    private fun tracePanelRim(edge: GlassPanelEdge, bounds: RectF, radius: Float, rtl: Boolean) {
        val inset = rimPaint.strokeWidth / 2
        val rect = RectF(bounds).apply { inset(inset, inset) }
        val round = 2 * (radius - inset)
        panelRim.rewind()
        when {
            edge == GlassPanelEdge.TOP -> {
                panelRim.arcTo(rect.left, rect.top, rect.left + round, rect.top + round, 180f, 90f, true)
                panelRim.arcTo(rect.right - round, rect.top, rect.right, rect.top + round, 270f, 90f, false)
            }
            rtl -> {
                panelRim.arcTo(rect.left, rect.bottom - round, rect.left + round, rect.bottom, 90f, 90f, true)
                panelRim.arcTo(rect.left, rect.top, rect.left + round, rect.top + round, 180f, 90f, false)
            }
            else -> {
                panelRim.arcTo(rect.right - round, rect.top, rect.right, rect.top + round, 270f, 90f, true)
                panelRim.arcTo(rect.right - round, rect.bottom - round, rect.right, rect.bottom, 0f, 90f, false)
            }
        }
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        canvas.withTranslation(bounds.left.toFloat(), bounds.top.toFloat()) { drawGlass(this) }
    }

    private fun drawGlass(canvas: Canvas) {
        // In a bitmap, as the picture a theme change fades out from, the tint stands for the glass
        if (!canvas.isHardwareAccelerated || !source.recording.hasDisplayList()) {
            canvas.withClip(shape) { drawColor(tint) }
            return
        }

        if (look.panel == null) canvas.drawRenderNode(shadow)
        recordBehind()
        canvas.withClip(shape) {
            withTranslation(-overflow.left - margin.toFloat(), -overflow.top - margin.toFloat()) {
                scale(1 / detail, 1 / detail)
                drawRenderNode(behind)
            }
            drawColor(ColorUtils.setAlphaComponent(tint, (tintAlpha * Color.alpha(tint)).toInt()))
        }
        if (look.panel == null) canvas.drawRenderNode(rim) else canvas.drawPath(panelRim, rimPaint)
    }

    private fun recordBehind() {
        locate()
        behind.setPosition(0, 0,
            ceil((bounds.width() + overflow.left + overflow.right + 2 * margin) * detail).toInt(),
            ceil((bounds.height() + overflow.top + overflow.bottom + 2 * margin) * detail).toInt())
        val recorder = behind.beginRecording()
        recorder.scale(detail, detail)
        recorder.drawColor(source.backgroundColor)
        recorder.translate(
            (margin + overflow.left - drawnX).toFloat(),
            (margin + overflow.top - drawnY).toFloat())
        recorder.drawRenderNode(source.recording)
        behind.endRecording()
    }

    /** On the screen rather than in the window: a sheet over the source has a window of its own */
    private fun locate() {
        host.getLocationOnScreen(hostPosition)
        source.getLocationOnScreen(sourcePosition)
        drawnX = hostPosition[0] + bounds.left - sourcePosition[0]
        drawnY = hostPosition[1] + bounds.top - sourcePosition[1]
    }

    /** Clear, so that a raised view keeps its place above the others without a shadow under the glass */
    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, minOf(look.radius, minOf(bounds.width(), bounds.height()) / 2f))
        outline.alpha = 0f
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val BEND_WIDTH_DP = 12f
        const val BEND_AMOUNT_DP = 24f
        const val PANEL_OVERFLOW_DP = 32f

        const val RIM_WIDTH_DP = 0.5f
        const val RIM_COLOR = 0x80FFFFFF.toInt()
        /** As strong as the rim of the other pieces is along a straight edge */
        const val PANEL_RIM_COLOR = 0x59FFFFFF

        const val SHADOW_RADIUS_DP = 24f
        const val SHADOW_DROP_DP = 4f
        const val SHADOW_COLOR = 0x1A000000

        /** As the shader's own, for Android 12 */
        val VIVID = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.5f) })

        /** Where a point stands from the edge of the glass, and which way the edge faces there */
        const val EDGE_FUNCTIONS = """
            uniform float2 size;
            uniform float4 cornerRadii;

            float radiusAt(float2 p) {
                if (p.x >= 0.0) return p.y <= 0.0 ? cornerRadii.y : cornerRadii.z;
                return p.y <= 0.0 ? cornerRadii.x : cornerRadii.w;
            }

            float distanceToEdge(float2 p, float2 halfSize, float radius) {
                float2 corner = abs(p) - (halfSize - float2(radius));
                return length(max(corner, 0.0)) - radius + min(max(corner.x, corner.y), 0.0);
            }

            float2 facing(float2 p, float2 halfSize) {
                float radius = min(radiusAt(p) * 1.5, min(halfSize.x, halfSize.y));
                float2 corner = abs(p) - (halfSize - float2(radius));
                if (corner.x >= 0.0 || corner.y >= 0.0) return sign(p) * normalize(max(corner, 0.0));
                float across = step(corner.y, corner.x);
                return sign(p) * float2(across, 1.0 - across);
            }
        """

        const val BEND_SHADER = """
            uniform shader content;
            uniform float2 offset;
            uniform float bendWidth;
            uniform float bendAmount;
            uniform float spread;
            $EDGE_FUNCTIONS

            half4 blurred(float2 at) {
                if (spread == 0.0) return content.eval(at);
                half4 sum = half4(0.0);
                float weights = 0.0;
                for (int x = -2; x <= 2; x++) {
                    for (int y = -2; y <= 2; y++) {
                        float2 step = float2(float(x), float(y));
                        float weight = exp(-dot(step, step) / 2.0);
                        sum += content.eval(at + step * spread) * weight;
                        weights += weight;
                    }
                }
                return sum / weights;
            }

            /** The colours half as vivid again, for them to show through the tint */
            half4 vivid(half4 color) {
                half grey = dot(color.rgb, half3(0.213, 0.715, 0.072));
                return half4(clamp(mix(half3(grey), color.rgb, 1.5), 0.0, 1.0), color.a);
            }

            half4 main(float2 coord) {
                float2 halfSize = size * 0.5;
                float2 p = coord + offset - halfSize;
                float depth = -distanceToEdge(p, halfSize, radiusAt(p));
                if (depth >= bendWidth) return vivid(blurred(coord));
                float x = 1.0 - max(depth, 0.0) / bendWidth;
                float bend = (1.0 - sqrt(1.0 - x * x)) * bendAmount;
                return vivid(blurred(coord + bend * normalize(facing(p, halfSize))));
            }
        """

        /** The light comes from a corner: a side facing it, or away from it, shines the most */
        const val RIM_SHADER = """
            $EDGE_FUNCTIONS

            half4 main(float2 coord) {
                float2 halfSize = size * 0.5;
                float light = abs(dot(facing(coord - halfSize, halfSize), float2(0.70710678)));
                return half4(light);
            }
        """
    }

}
