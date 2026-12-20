package ai.nexa.personal.ui

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import android.graphics.Typeface
import android.view.ViewGroup

/** Lock-screen-safe caller-ID surface launched only by NEXA's incoming-call notification. */
class NexaCallAlertActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.rgb(8, 10, 18)
        window.navigationBarColor = Color.rgb(8, 10, 18)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 48, 32, 48)
            setBackgroundColor(Color.rgb(8, 10, 18))
        }
        val eyebrow = TextView(this).apply {
            text = "NEXA  •  CALL ASSISTANT"
            setTextColor(Color.rgb(70, 224, 190))
            textSize = 13f
            gravity = Gravity.CENTER
        }
        val title = TextView(this).apply {
            text = "Incoming call"
            setTextColor(Color.WHITE)
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 28, 0, 12)
        }
        val caller = TextView(this).apply {
            text = intent.getStringExtra(EXTRA_CALLER) ?: "Unknown caller"
            setTextColor(Color.WHITE)
            textSize = 23f
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 36)
        }
        val note = TextView(this).apply {
            text = "Caller ID provided by Android Call Screening"
            setTextColor(Color.LTGRAY)
            textSize = 12f
            gravity = Gravity.CENTER
        }
        val dismiss = Button(this).apply {
            text = "Dismiss"
            setOnClickListener { finish() }
        }
        root.addView(eyebrow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(caller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(dismiss, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 40 })
        setContentView(root)
    }

    companion object { const val EXTRA_CALLER = "nexa.extra.CALLER_NUMBER" }
}
