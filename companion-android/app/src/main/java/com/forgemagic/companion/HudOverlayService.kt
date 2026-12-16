package com.forgemagic.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class HudOverlayService : Service() {
    private lateinit var windows: WindowManager
    private var statusView: View? = null
    private var skillsView: View? = null
    private var reopenView: View? = null

    override fun onCreate() {
        super.onCreate()
        createNotification()
        windows = getSystemService(WINDOW_SERVICE) as WindowManager
        showStatusPanel()
        showSkillsPanel()
    }

    private fun createNotification() {
        val channelId = "forge_hud"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(
                channelId, "Forge Solo HUD", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }.setContentTitle("Forge Solo HUD")
            .setContentText("Floating HUD is active")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        startForeground(41, notification)
    }

    private fun panel(title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(18, 14, 18, 14)
        setBackgroundColor(Color.argb(232, 8, 19, 39))
        addView(TextView(this@HudOverlayService).apply {
            text = title
            setTextColor(Color.rgb(76, 205, 255))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })
    }

    private fun line(parent: LinearLayout, text: String, color: Int = Color.WHITE) {
        parent.addView(TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = 12f
            setPadding(0, 7, 0, 0)
        })
    }

    @Suppress("DEPRECATION")
    private fun legacyWindowType(): Int = WindowManager.LayoutParams.TYPE_PHONE

    private fun params(gravity: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else legacyWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            x = 12
            y = 48
        }

    private fun showStatusPanel() {
        val view = panel("FERN  /  STATUS").apply {
            line(this, "HP       -- / --", Color.rgb(255, 110, 125))
            line(this, "MANA  -- / --", Color.rgb(92, 175, 255))
            line(this, "THIRST  -- / --", Color.rgb(70, 215, 220))
        }
        statusView = view
        windows.addView(view, params(Gravity.BOTTOM or Gravity.START))
    }

    private fun showSkillsPanel() {
        val view = panel("SKILL LOADOUT")
        line(view, "CLASS       --")
        line(view, "RANK         --")
        line(view, "Skills will appear after server pairing.")
        val close = TextView(this).apply {
            text = "×  Close"
            setTextColor(Color.rgb(255, 205, 112))
            textSize = 13f
            setPadding(0, 14, 0, 0)
            setOnClickListener {
                skillsView?.let { windows.removeView(it) }
                skillsView = null
                showReopenChip()
            }
        }
        view.addView(close)
        skillsView = view
        val p = params(Gravity.END or Gravity.CENTER_VERTICAL).apply { x = 12 }
        windows.addView(view, p)
    }

    private fun showReopenChip() {
        if (reopenView != null) return
        val chip = TextView(this).apply {
            text = "SKILLS"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(16, 12, 16, 12)
            setBackgroundColor(Color.rgb(17, 65, 105))
            setOnClickListener {
                reopenView?.let { windows.removeView(it) }
                reopenView = null
                showSkillsPanel()
            }
        }
        reopenView = chip
        windows.addView(chip, params(Gravity.END or Gravity.CENTER_VERTICAL))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

    override fun onDestroy() {
        listOfNotNull(statusView, skillsView, reopenView).forEach {
            runCatching { windows.removeView(it) }
        }
        statusView = null
        skillsView = null
        reopenView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
