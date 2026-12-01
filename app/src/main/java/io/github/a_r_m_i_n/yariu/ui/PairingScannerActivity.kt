package io.github.a_r_m_i_n.yariu.ui

import android.graphics.Color
import android.view.Gravity
import android.view.View.MeasureSpec
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import kotlin.math.roundToInt

class PairingScannerActivity : CaptureActivity() {
    override fun initializeContent(): DecoratedBarcodeView {
        val scanner = object : DecoratedBarcodeView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val side = minOf(
                    MeasureSpec.getSize(widthMeasureSpec),
                    MeasureSpec.getSize(heightMeasureSpec),
                )
                val square = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
                super.onMeasure(square, square)
            }
        }

        val margin = (16 * resources.displayMetrics.density).roundToInt()
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setPadding(margin, margin, margin, margin)
            addView(scanner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        }
        ViewCompat.setOnApplyWindowInsetsListener(container) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.updatePadding(
                left = margin + insets.left,
                top = margin + insets.top,
                right = margin + insets.right,
                bottom = margin + insets.bottom,
            )
            windowInsets
        }
        setContentView(container)
        return scanner
    }
}
