package com.github.mytv.music.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import android.os.Build
import android.widget.TextView
import com.github.mytv.music.ui.player.KaraokeUnsungAlpha

/** 跟随 TextView 已经排好的换行、省略号和字体，进度变化时只重绘。 */
internal class FloatingKaraokeText(context: Context) : TextView(context) {
    private var words = emptyList<FloatingLyricWord>()
    private var positionMs = 0L
    private val highlight = Path()
    private val selection = Path()
    private val bounds = RectF()
    private val sweep = Path()

    fun updateHighlight(timeline: List<FloatingLyricWord>, position: Long) {
        if (words === timeline && (timeline.isEmpty() || positionMs == position)) return
        words = timeline
        positionMs = position
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        if (layout == null || words.all { positionMs >= it.endMs }) {
            super.onDraw(canvas)
            return
        }
        highlight.rewind()
        for (word in words) {
            val advanced = (word.end - word.start) * word.progress(positionMs)
            if (advanced <= 0f) continue
            val firstLine = layout.getLineForOffset(word.start)
            val lastLine = layout.getLineForOffset(word.end - 1)
            for (row in firstLine..lastLine) {
                val rowStart = layout.getLineStart(row)
                val visibleEnd = if (layout.getEllipsisCount(row) > 0) rowStart + layout.getEllipsisStart(row)
                    else layout.getLineEnd(row)
                val start = maxOf(word.start, rowStart)
                val end = minOf(word.end, visibleEnd)
                if (start >= end) continue
                val fraction = ((advanced - (start - word.start)) / (end - start)).coerceIn(0f, 1f)
                if (fraction == 0f) continue
                selection.rewind()
                layout.getSelectionPath(start, end, selection)
                if (fraction < 1f) {
                    selection.computeBounds(bounds, true)
                    val width = bounds.width() * fraction
                    sweep.rewind()
                    if (layout.isRtlCharAt(start)) {
                        sweep.addRect(bounds.right - width, bounds.top, bounds.right, bounds.bottom, Path.Direction.CW)
                    } else {
                        sweep.addRect(bounds.left, bounds.top, bounds.left + width, bounds.bottom, Path.Direction.CW)
                    }
                    selection.op(sweep, Path.Op.INTERSECT)
                }
                highlight.addPath(selection)
            }
        }
        highlight.offset(compoundPaddingLeft.toFloat(), extendedPaddingTop.toFloat())
        val dimClip = canvas.save()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 26) canvas.clipOutPath(highlight) else canvas.clipPath(highlight, Region.Op.DIFFERENCE)
        val dim = canvas.saveLayerAlpha(null, (KaraokeUnsungAlpha * 255).toInt())
        super.onDraw(canvas)
        canvas.restoreToCount(dim)
        canvas.restoreToCount(dimClip)
        val bright = canvas.save()
        canvas.clipPath(highlight)
        super.onDraw(canvas)
        canvas.restoreToCount(bright)
    }
}
