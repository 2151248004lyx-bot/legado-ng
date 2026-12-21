package io.legado.app.ui.book.read.page.delegate

import android.graphics.Canvas
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.ui.book.read.page.ReadView
import io.legado.app.ui.book.read.page.effect.PageEffect
import io.legado.app.ui.book.read.page.effect.PageEffects
import io.legado.app.ui.book.read.page.entities.PageDirection
import kotlin.math.abs

/**
 * 翻页特效代理。
 *
 * 复用横向翻页的手势与位图快照，把「旧页 / 新页」两张帧交给
 * [PageEffect] 去画，进度取手指横向拖动比例。
 */
class EffectPageDelegate(readView: ReadView) : HorizontalPageDelegate(readView) {

    private var effect: PageEffect = PageEffects.of(ReadBookConfig.pageEffect)

    private val bottomFrame = PageEffect.Frame { canvas ->
        val frames = readView.externalPageFrames
        if (frames != null) frames.first.draw(canvas) else curRecorder.draw(canvas)
    }

    private val topFrameNext = PageEffect.Frame { canvas ->
        val frames = readView.externalPageFrames
        if (frames != null) frames.second.draw(canvas) else nextRecorder.draw(canvas)
    }

    private val topFramePrev = PageEffect.Frame { canvas ->
        val frames = readView.externalPageFrames
        if (frames != null) frames.second.draw(canvas) else prevRecorder.draw(canvas)
    }

    fun refreshEffect() {
        effect = PageEffects.of(ReadBookConfig.pageEffect)
    }

    override fun setBitmap() {
        if (readView.externalPageFrames != null) return
        super.setBitmap()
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
        // 特效需要更长的时长才看得出层次，取 1.4 倍动画速度
        startScroll(touchX.toInt(), 0, distanceX.toInt(), 0, animationSpeed * 7 / 5)
    }

    override fun onDraw(canvas: Canvas) {
        val offsetX = touchX - startX
        if (mDirection == PageDirection.NONE) return
        if (!isRunning) return
        val progress = (abs(offsetX) / viewWidth).coerceIn(0f, 1f)
        val forward = mDirection == PageDirection.NEXT
        val top = if (forward) topFrameNext else topFramePrev
        effect.draw(canvas, progress, forward, viewWidth, viewHeight, bottomFrame, top)
    }

    override fun onAnimStop() {
        if (!isCancel) {
            readView.fillPage(mDirection)
        }
    }
}