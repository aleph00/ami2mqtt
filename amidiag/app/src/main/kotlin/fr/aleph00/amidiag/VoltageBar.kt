package fr.aleph00.amidiag

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import fr.aleph00.amidiag.dashboard.CellScale
import fr.aleph00.amidiag.dashboard.Zone

internal val muted = 0xFFA4B6C7.toInt()
internal val bright = 0xFFF2F7FC.toInt()
internal val accent = 0xFF72DCE1.toInt()
internal val track = 0xFF384856.toInt()

internal val Zone.color: Int
    get() = when (this) {
        Zone.RED -> 0xFFFF646F.toInt()
        Zone.ORANGE -> 0xFFFFAA45.toInt()
        Zone.NEUTRAL -> accent
    }

internal fun volts(raw: Int) = "${raw / 100},${(raw % 100).toString().padStart(2, '0')}"

internal class VoltageBar(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Path()
    private val bounds = RectF()
    private var scale = CellScale()
    private var reading: Int? = null

    fun update(scale: CellScale, reading: Int?) {
        this.scale = scale
        this.reading = reading
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val dp = resources.displayMetrics.density
        val radius = 7 * dp
        bounds.set(radius, height / 2f - radius, width - radius, height / 2f + radius)
        fun x(value: Int) = bounds.left + scale.position(value) * bounds.width()
        outline.rewind()
        outline.addRoundRect(bounds, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(outline)
        canvas.drawColor(track)
        if (reading != null) {
            fun segment(low: Int, high: Int, zone: Zone) {
                paint.color = zone.color
                canvas.drawRect(x(low), bounds.top, x(high), bounds.bottom, paint)
            }
            segment(scale.min, scale.red, Zone.RED)
            segment(scale.red, scale.orange, Zone.ORANGE)
            segment(scale.orange, scale.max, Zone.NEUTRAL)
        }
        canvas.restore()
        reading?.let {
            val center = x(it)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 7 * dp
            paint.color = 0xFF09121C.toInt()
            canvas.drawLine(center, bounds.top - 5 * dp, center, bounds.bottom + 5 * dp, paint)
            paint.strokeWidth = 3 * dp
            paint.color = bright
            canvas.drawLine(center, bounds.top - 5 * dp, center, bounds.bottom + 5 * dp, paint)
        }
    }
}
