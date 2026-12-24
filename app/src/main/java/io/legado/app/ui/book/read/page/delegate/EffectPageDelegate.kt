package io.legado.app.ui.book.read.page.delegate

import android.graphics.Bitmap
import android.graphics.Canvas
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.ui.book.read.page.ReadView
import io.legado.app.ui.book.read.page.effect.BitmapPageEffect
import io.legado.app.ui.book.read.page.effect.GpuShaderRenderer
import io.legado.app.ui.book.read.page.effect.PageEffect
import io.legado.app.ui.book.read.page.effect.PageEffects
import io.legado.app.ui.book.read.page.entities.PageDirection
import kotlin.math.abs

/**
 * 翻页特效代理。
 *
 * 复用横向翻页那套手势和帧录制：[HorizontalPageDelegate] 已经把当前页和目标页
 * 录进 recorder（EPUB 走它自己的帧快照分支），这里只负责按拖动进度把两页交给
 * [PageEffect] 去画。
 *
 * 能走 GPU 的特效每翻一页备一次两页位图，之后每帧只更新进度；系统低于 Android 13
 * 或特效没有着色器版本时完全不分配位图，直接走 Canvas 实现。
 */
class EffectPageDelegate(readView: ReadView) : HorizontalPageDelegate(readView) {

    private var effect: PageEffect = PageEffects.of(ReadBookConfig.pageEffect)

    /** 当前特效能走 GPU 才有值；为 null 表示不分配任何位图。 */
    private var gpuEffect: BitmapPageEffect? = asGpuEffect(effect)

    private var pageBitmap: Bitmap? = null
    private var otherBitmap: Bitmap? = null
    private var bitmapsDirty = true

    private val bottomFrame = PageEffect.Frame { canvas -> curRecorder.draw(canvas) }

    private val topFrameNext = PageEffect.Frame { canvas -> nextRecorder.draw(canvas) }

    private val topFramePrev = PageEffect.Frame { canvas -> prevRecorder.draw(canvas) }

    private fun asGpuEffect(effect: PageEffect): BitmapPageEffect? =
        if (GpuShaderRenderer.isSupported()) effect as? BitmapPageEffect else null

    override fun setDirection(direction: PageDirection) {
        // 基类会在这里录好当前页和目标页（含 EPUB 帧快照）
        super.setDirection(direction)
        bitmapsDirty = true
    }

    fun refreshEffect() {
        // 先放掉旧特效抓着的纹理和位图，再换新的
        recycleBitmaps()
        effect = PageEffects.of(ReadBookConfig.pageEffect)
        gpuEffect = asGpuEffect(effect)
        bitmapsDirty = true
    }

    override fun onAnimStart(animationSpeed: Int) {
        val distanceX: Float = when (mDirection) {
            PageDirection.NEXT ->
                if (isCancel) {
                    var dis = viewWidth - startX + touchX
                    if (dis > viewWidth) dis = viewWidth.toFloat()
                    viewWidth - dis
                } else {
                    -(touchX + (viewWidth - startX))
                }

            else ->
                if (isCancel) {
                    -(touchX - startX)
                } else {
                    viewWidth - (touchX - startX)
                }
        }
        // 用户开了「自由调节时长」就按倍率走，否则各特效用自己的默认节奏
        val base = if (ReadBookConfig.pageEffectCustomDuration) {
            ReadBookConfig.pageEffectDuration
        } else {
            1.2f
        }
        val speed = (animationSpeed * effect.durationScale * base).toInt().coerceAtLeast(120)
        startScroll(touchX.toInt(), 0, distanceX.toInt(), 0, speed)
    }

    override fun onDraw(canvas: Canvas) {
        if (mDirection == PageDirection.NONE) return
        if (!isRunning) return
        val offsetX = touchX - startX
        val progress = (abs(offsetX) / viewWidth).coerceIn(0f, 1f)
        val forward = mDirection == PageDirection.NEXT

        val gpu = gpuEffect
        if (gpu != null) {
            if (bitmapsDirty) {
                captureBitmaps()
                bitmapsDirty = false
            }
            val old = pageBitmap
            val new = otherBitmap
            if (old != null && new != null && !old.isRecycled && !new.isRecycled &&
                gpu.drawWithBitmaps(
                    canvas, progress, forward, old, new, ReadBookConfig.pageEffectColor
                )
            ) {
                return
            }
        }

        val top = if (forward) topFrameNext else topFramePrev
        effect.draw(canvas, progress, forward, viewWidth, viewHeight, bottomFrame, top)
    }

    /**
     * 把录好的两页拷进自己的位图。
     *
     * 尺寸变了就重开两张；拷失败（内存不足等）就清空位图退回 Canvas，不让它崩。
     */
    private fun captureBitmaps() {
        val w = viewWidth
        val h = viewHeight
        if (w <= 0 || h <= 0) {
            recycleBitmaps()
            return
        }
        if (pageBitmap?.width != w || pageBitmap?.height != h) {
            recycleBitmaps()
            pageBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            otherBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }
        val old = pageBitmap ?: return
        val target = otherBitmap ?: return
        try {
            Canvas(old).let { curRecorder.draw(it) }
            Canvas(target).let {
                if (mDirection == PageDirection.PREV) prevRecorder.draw(it) else nextRecorder.draw(it)
            }
        } catch (e: Throwable) {
            recycleBitmaps()
        }
    }

    private fun recycleBitmaps() {
        // 纹理还抓着这两张位图的话先解掉，否则回收后会画出脏像素
        gpuEffect?.release()
        pageBitmap?.recycle()
        otherBitmap?.recycle()
        pageBitmap = null
        otherBitmap = null
    }

    override fun onAnimStop() {
        if (!isCancel) {
            readView.fillPage(mDirection)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        recycleBitmaps()
    }
}
