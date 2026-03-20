package com.gesturetransfer.util

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.gesturetransfer.R

/**
 * Manages the "Dynamic Island" style capsule overlay for visual feedback.
 */
class VisualFeedbackManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var currentView: View? = null
    private val handler = Handler(Looper.getMainLooper())

    fun showScreenshotCaptured() {
        handler.post {
            showCapsule("Screenshot Captured", "📋 Saved & Copied")
        }
    }

    private fun showCapsule(title: String, subtitle: String) {
        // Remove existing view if any
        currentView?.let {
            try { windowManager.removeView(it) } catch (e: Exception) {}
        }

        val inflater = LayoutInflater.from(context)
        // We'll create a simple capsule view programmatically to avoid needing a new layout file immediately,
        // but for "iPhone style" a layout file is better for rounded corners and padding.
        // Actually, let's look for existing layout files or just create one.
        
        val view = createCapsuleView(title, subtitle)
        currentView = view

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 40 // Small offset from top
            windowAnimations = android.R.style.Animation_Dialog // Simple fade/scale
        }

        try {
            windowManager.addView(view, params)
            
            // Animate in
            view.alpha = 0f
            view.scaleX = 0.8f
            view.scaleY = 0.8f
            view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(300)
                .start()

            // Auto-hide after 2 seconds
            handler.postDelayed({
                hideCapsule(view)
            }, 2500)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun hideCapsule(view: View) {
        view.animate()
            .alpha(0f)
            .scaleX(0.8f)
            .scaleY(0.8f)
            .setDuration(300)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    try {
                        windowManager.removeView(view)
                        if (currentView == view) currentView = null
                    } catch (e: Exception) {}
                }
            })
            .start()
    }

    private fun createCapsuleView(titleText: String, subtitleText: String): View {
        val root = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(60, 20, 60, 20)
            gravity = Gravity.CENTER
            
            // iPhone Dynamic Island look: Deep Black, High Transparency/Blur, Rounded
            val shape = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#EE000000")) // Deep Black with slight transparency
                cornerRadius = 100f // Full pill shape
            }
            background = shape
            elevation = 10f
        }

        val title = TextView(context).apply {
            text = titleText
            setTextColor(android.graphics.Color.WHITE)
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        val subtitle = TextView(context).apply {
            text = subtitleText
            setTextColor(android.graphics.Color.parseColor("#B0B0B0")) // Light Gray
            textSize = 12f
        }

        root.addView(title)
        root.addView(subtitle)
        
        return root
    }
}
