package io.legado.app.ui.book.read.page.effect

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * AGSL 着色器渲染器（Android 13 / API 33 起可用）。
 *
 * 两张页面纹理在翻页开始时各备一次，之后每帧只更新 uProgress 并绘制一个
 * 整屏矩形，像素计算交给 GPU。没有 saveLayer，也没有逐帧位图分配。
 *
 * 着色器公式里水墨、柔边、云雾三条取自 ch6vip/novel-sound 的片元着色器
 * （该项目与 Legado 同为 GPL-3.0），其余按各自形态单独写。
 */
@RequiresApi(33)
internal class GpuShaderRenderer(private val agsl: String) {

    private val shader = RuntimeShader(agsl)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }

    private var cachedOld: Bitmap? = null
    private var cachedNew: Bitmap? = null
    private var oldShader: BitmapShader? = null
    private var newShader: BitmapShader? = null

    fun draw(
        canvas: Canvas,
        progress: Float,
        forward: Boolean,
        old: Bitmap,
        new: Bitmap,
        color: Int
    ) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        // 端点直接贴原图，保证动画起止和静态页面完全一致，不会有一帧压暗或叠色
        if (progress <= 0.001f) {
            canvas.drawBitmap(old, null, android.graphics.RectF(0f, 0f, w, h), paint)
            return
        }
        if (progress >= 0.999f) {
            canvas.drawBitmap(new, null, android.graphics.RectF(0f, 0f, w, h), paint)
            return
        }
        if (cachedOld !== old) {
            oldShader = BitmapShader(old, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            cachedOld = old
        }
        if (cachedNew !== new) {
            newShader = BitmapShader(new, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            cachedNew = new
        }
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uProgress", progress)
        shader.setFloatUniform("uForward", if (forward) 1f else 0f)
        shader.setFloatUniform("uOriginY", 0.5f)
        shader.setFloatUniform("uPaperColor", 1f, 1f, 1f)
        shader.setFloatUniform(
            "uTint",
            android.graphics.Color.red(color) / 255f,
            android.graphics.Color.green(color) / 255f,
            android.graphics.Color.blue(color) / 255f,
            0.85f
        )
        shader.setInputShader("uOutgoing", oldShader!!)
        shader.setInputShader("uIncoming", newShader!!)
        paint.shader = shader
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    /** 位图换了就把纹理uniform 一起换掉，避免抓着已回收的纹理。 */
    fun release() {
        cachedOld = null
        cachedNew = null
        oldShader = null
        newShader = null
        paint.shader = null
    }

    companion object {
        /** 是否具备走 AGSL 的条件。分配任何位图前先问一次。 */
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }
}
