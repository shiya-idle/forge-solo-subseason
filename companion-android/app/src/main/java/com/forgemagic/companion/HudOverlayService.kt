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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import org.json.JSONObject
import javax.net.ssl.HttpsURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HudOverlayService : Service() {
    private lateinit var windows: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadScheduledExecutor()
    private var statusView: View? = null
    private var skillsView: View? = null
    private var reopenView: View? = null
    private lateinit var hpLine: TextView
    private lateinit var manaLine: TextView
    private lateinit var thirstLine: TextView
    private lateinit var classLine: TextView
    private lateinit var rankLine: TextView
    private lateinit var upgradeLine: TextView
    private lateinit var connectionLine: TextView
    private lateinit var hpBar: ProgressBar
    private lateinit var manaBar: ProgressBar
    private lateinit var thirstBar: ProgressBar
    private lateinit var skillList: LinearLayout
    private var lastSkillsSignature = ""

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
            .setContentText("Connected companion HUD")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        startForeground(41, notification)
    }

    private fun panel(title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(18, 14, 18, 14)
        setBackgroundColor(Color.argb(242, 8, 19, 39))
        minimumWidth = dp(190)
        addView(TextView(this@HudOverlayService).apply {
            text = title
            setTextColor(Color.rgb(76, 205, 255))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun bar(parent: LinearLayout, color: Int): ProgressBar =
        ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(color)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(34, 52, 76))
            parent.addView(this, LinearLayout.LayoutParams(dp(174), dp(7)).apply {
                topMargin = dp(3)
            })
        }

    private fun line(parent: LinearLayout, value: String, color: Int = Color.WHITE): TextView =
        TextView(this).apply {
            text = value
            setTextColor(color)
            textSize = 12f
            setPadding(0, 7, 0, 0)
            parent.addView(this)
        }

    @Suppress("DEPRECATION")
    private fun legacyWindowType(): Int = WindowManager.LayoutParams.TYPE_PHONE

    private fun params(gravity: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else legacyWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            x = 12
            y = 48
        }

    private fun showStatusPanel() {
        val view = panel("FERN  /  STATUS")
        hpLine = line(view, "HP       -- / --", Color.rgb(255, 110, 125))
        hpBar = bar(view, Color.rgb(255, 91, 112))
        manaLine = line(view, "MANA  -- / --", Color.rgb(92, 175, 255))
        manaBar = bar(view, Color.rgb(70, 155, 255))
        thirstLine = line(view, "THIRST  -- / 100", Color.rgb(70, 215, 220))
        thirstBar = bar(view, Color.rgb(50, 205, 210))
        connectionLine = line(view, "SERVER  DISCONNECTED", Color.LTGRAY)
        statusView = view
        windows.addView(view, params(Gravity.BOTTOM or Gravity.START))
    }

    private fun showSkillsPanel() {
        val view = panel("SKILL LOADOUT")
        classLine = line(view, "CLASS       --")
        rankLine = line(view, "RANK         --")
        upgradeLine = line(view, "POINTS      --", Color.rgb(255, 205, 112))
        skillList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        view.addView(skillList)
        addActionButton(view, "+ COOLDOWN", "upgrade", "cooldown")
        addActionButton(view, "+ MANA", "upgrade", "mana")
        addActionButton(view, "+ STRENGTH", "upgrade", "strength")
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
        windows.addView(view, params(Gravity.END or Gravity.CENTER_VERTICAL).apply { x = 12 })
    }

    private fun addActionButton(parent: LinearLayout, label: String, action: String, target: String) {
        parent.addView(TextView(this).apply {
            text = "[ $label ]"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(40)
            setPadding(dp(10), 0, dp(10), 0)
            setBackgroundColor(Color.rgb(19, 42, 69))
            setOnClickListener { sendAction(action, target) }
        })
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

    private fun startPolling() {
        network.scheduleWithFixedDelay({ fetchSnapshot() }, 0, 1500, TimeUnit.MILLISECONDS)
    }

    private fun fetchSnapshot() {
        val prefs = getSharedPreferences("forge_companion", MODE_PRIVATE)
        val base = prefs.getString("server_url", null)?.trimEnd('/')
        val token = SecureTokenStore.load(this)
        if (base.isNullOrBlank() || token.isNullOrBlank()) {
            main.post { connectionLine.text = "SERVER  NOT PAIRED" }
            return
        }
        try {
            val connection = (URL("$base/snapshot").openConnection() as HttpsURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("Authorization", "Bearer $token")
            }
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            connection.disconnect()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(body).optString("error", "HTTP $code") }.getOrDefault("HTTP $code")
                main.post { connectionLine.text = "SERVER  $message" }
                return
            }
            val data = JSONObject(body)
            main.post { renderSnapshot(data) }
        } catch (_: Exception) {
            main.post { connectionLine.text = "SERVER  RECONNECTING…" }
        }
    }

    private fun renderSnapshot(data: JSONObject) {
        val hp = data.optDouble("health", 0.0)
        val maxHp = data.optDouble("maxHealth", 0.0)
        val mana = data.optDouble("mana", 0.0)
        val maxMana = data.optDouble("maxMana", 0.0)
        val thirst = data.optDouble("thirst", 0.0)
        hpLine.text = "HP       ${hp.toInt()} / ${maxHp.toInt()}"
        manaLine.text = "MANA  ${mana.toInt()} / ${maxMana.toInt()}"
        thirstLine.text = "THIRST  ${thirst.toInt()} / 100"
        hpBar.progress = if (maxHp > 0) ((hp / maxHp) * 100).toInt().coerceIn(0, 100) else 0
        manaBar.progress = if (maxMana > 0) ((mana / maxMana) * 100).toInt().coerceIn(0, 100) else 0
        thirstBar.progress = thirst.toInt().coerceIn(0, 100)
        classLine.text = "CLASS       ${data.optString("classId", "--").uppercase()}"
        rankLine.text = "RANK         ${data.optInt("rank", 0)}"
        upgradeLine.text = "POINTS      ${data.optInt("upgradePoints", 0)}"
        connectionLine.text = "SERVER  CONNECTED"
        val skills = data.optJSONArray("skills") ?: return
        val signature = skills.toString()
        if (signature != lastSkillsSignature) {
            lastSkillsSignature = signature
            skillList.removeAllViews()
            for (i in 0 until skills.length()) {
                val skill = skills.optJSONObject(i) ?: continue
                val id = skill.optString("id")
                val name = skill.optString("name", id)
                val cost = skill.optInt("manaCost", 0)
                val cooldown = skill.optDouble("cooldownSeconds", 0.0)
                skillList.addView(TextView(this).apply {
                    text = "[ CAST ] $name  ·  $cost MP  ·  ${cooldown}s"
                    setTextColor(Color.rgb(165, 215, 255))
                    textSize = 12f
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = dp(42)
                    setPadding(dp(8), 0, dp(8), 0)
                    setBackgroundColor(Color.rgb(15, 34, 58))
                    setOnClickListener { sendAction("cast", id) }
                })
            }
        }
    }

    private fun sendAction(action: String, target: String) {
        network.execute {
            try {
                val prefs = getSharedPreferences("forge_companion", MODE_PRIVATE)
                val base = prefs.getString("server_url", null)?.trimEnd('/') ?: return@execute
                val token = SecureTokenStore.load(this) ?: return@execute
                val connection = (URL("$base/action").openConnection() as HttpsURLConnection).apply {
                    requestMethod = "POST"
                    instanceFollowRedirects = false
                    connectTimeout = 3500
                    readTimeout = 3500
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $token")
                }
                connection.outputStream.use {
                    it.write(JSONObject().put("action", action).put("target", target).toString().toByteArray(Charsets.UTF_8))
                }
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()
                val accepted = code in 200..299 && JSONObject(body).optBoolean("accepted", false)
                main.post { connectionLine.text = if (accepted) "SERVER  ACTION SENT" else "SERVER  ACTION REJECTED" }
            } catch (_: Exception) {
                main.post { connectionLine.text = "SERVER  ACTION FAILED" }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (network.isShutdown) return START_NOT_STICKY
        if (pollingStarted.compareAndSet(false, true)) startPolling()
        return START_STICKY
    }

    override fun onDestroy() {
        network.shutdownNow()
        pollingStarted.set(false)
        listOfNotNull(statusView, skillsView, reopenView).forEach {
            runCatching { windows.removeView(it) }
        }
        statusView = null
        skillsView = null
        reopenView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private val pollingStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    }
}
