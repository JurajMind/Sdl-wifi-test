package dev.reverse.yamahasdlpoc

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.view.Display
import android.view.View
import com.smartdevicelink.streaming.video.SdlRemoteDisplay
import kotlin.math.max

class TestRemoteDisplay(context: Context, display: Display) : SdlRemoteDisplay(context, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(StreamTestView(context))
    }

    override fun onViewResized(width: Int, height: Int) {
        mainView?.requestLayout()
        invalidate()
    }

    private class StreamTestView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
        }
        private val startMs = System.currentTimeMillis()

        override fun onDraw(canvas: Canvas) {
            val width = width
            val height = height
            val elapsed = System.currentTimeMillis() - startMs

            canvas.drawColor(Color.rgb(16, 20, 24))

            val barWidth = max(80, width / 6)
            val offset = ((elapsed / 8) % max(1, width + barWidth)).toInt()
            val colors = intArrayOf(
                Color.rgb(0, 180, 120),
                Color.rgb(245, 178, 50),
                Color.rgb(55, 130, 245),
                Color.rgb(220, 70, 95)
            )
            for (i in -1 until 6) {
                paint.color = colors[Math.floorMod(i, colors.size)]
                val left = i * barWidth + offset - barWidth
                canvas.drawRect(left.toFloat(), 0f, (left + barWidth).toFloat(), height.toFloat(), paint)
            }

            paint.color = Color.argb(210, 0, 0, 0)
            canvas.drawRect(32f, 32f, (width - 32).toFloat(), 190f, paint)

            paint.color = Color.WHITE
            paint.textSize = 38f
            canvas.drawText("SDL NAV H.264 TEST", 56f, 88f, paint)
            paint.textSize = 26f
            canvas.drawText("Garmin appID spoof test pattern", 56f, 132f, paint)
            canvas.drawText("Frame time: $elapsed ms", 56f, 170f, paint)

            postInvalidateDelayed(33)
        }
    }
}
