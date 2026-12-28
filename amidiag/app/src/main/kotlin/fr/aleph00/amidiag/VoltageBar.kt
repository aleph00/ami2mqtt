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
internal val accent = 0xFF53E0CA.toInt()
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
    private val pointer = Path()
    private val bounds = RectF()
    private var scale = CellScale()
    private var reading: Int? = null

    fun update(scale: CellScale, reading: Int?) {
        if (this.scale == scale && this.reading == reading) return
        this.scale = scale
        this.reading = reading
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val dp = resources.displayMetrics.density
        val radius = 9 * dp
        val inset = 14 * dp // keep both arrowheads visible at the ends
        bounds.set(inset, height / 2f - radius, width - inset, height / 2f + radius)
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
            pointer.rewind()
            for (sign in listOf(-1, 1)) {
                val edge = height / 2f + sign * 24 * dp
                pointer.moveTo(center - 11 * dp, edge)
                pointer.lineTo(center + 11 * dp, edge)
                pointer.lineTo(center, height / 2f + sign * 8 * dp)
                pointer.close()
            }
            paint.strokeJoin = Paint.Join.ROUND
            paint.style = Paint.Style.FILL_AND_STROKE
            paint.color = 0xFF09121C.toInt()
            paint.strokeWidth = 8 * dp
            canvas.drawLine(center, bounds.top - dp, center, bounds.bottom + dp, paint)
            paint.strokeWidth = 4 * dp
            canvas.drawPath(pointer, paint)
            paint.color = bright
            paint.style = Paint.Style.FILL
            canvas.drawPath(pointer, paint)
            canvas.drawLine(center, bounds.top - 2 * dp, center, bounds.bottom + 2 * dp, paint)
        }
    }
}

/** Same visual scale as the portrait prototype. The text always shows unclipped power. */
internal class PowerBar(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var watts: Double? = null
        set(value) {
            if (value != field) { field = value; invalidate() }
        }

    override fun onDraw(canvas: Canvas) {
        val zero = width / 3f
        val middle = height / 2f
        val x = zero + ((watts ?: 0.0).coerceIn(-6000.0, 12000.0) * width / 18000).toFloat()
        paint.strokeWidth = height * 0.5f
        paint.color = track
        canvas.drawLine(0f, middle, width.toFloat(), middle, paint)
        paint.color = if (x < zero) accent else 0xFF97BBD3.toInt()
        canvas.drawLine(zero, middle, x, middle, paint)
        paint.strokeWidth = 2 * resources.displayMetrics.density
        paint.color = bright
        canvas.drawLine(zero, 0f, zero, height.toFloat(), paint)
    }
}
