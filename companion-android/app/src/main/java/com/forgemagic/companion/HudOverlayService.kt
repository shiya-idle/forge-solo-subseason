package com.forgemagic.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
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
    private lateinit var contentHost: LinearLayout
    private var latestSnapshot: JSONObject? = null
    private var lastSkillsSignature = ""
    private var currentTab = TAB_SKILLS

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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun roundedBackground(color: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun panel(title: String, accent: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(11), dp(9), dp(11), dp(9))
        background = roundedBackground(Color.argb(178, 7, 17, 34), accent)
        minimumWidth = dp(166)
        addView(TextView(this@HudOverlayService).apply {
            text = title
            setTextColor(accent)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
        })
    }

    private fun bar(parent: LinearLayout, color: Int): ProgressBar =
        ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(color)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(34, 52, 76))
            parent.addView(this, LinearLayout.LayoutParams(dp(148), dp(6)).apply {
                topMargin = dp(2)
            })
        }

    private fun line(parent: LinearLayout, value: String, color: Int = Color.WHITE): TextView =
        TextView(this).apply {
            text = value
            setTextColor(color)
            textSize = 11f
            setPadding(0, dp(5), 0, 0)
            parent.addView(this)
        }

    @Suppress("DEPRECATION")
    private fun legacyWindowType(): Int = WindowManager.LayoutParams.TYPE_PHONE

    private fun params(gravity: Int, touchable: Boolean = true): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else legacyWindowType(),
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            x = dp(8)
            y = dp(36)
            if (!touchable) alpha = 0.72f
        }
    }

    private fun showStatusPanel() {
        val view = panel("PLAYER  /  STATUS", Color.rgb(76, 205, 255))
        hpLine = line(view, "HP       -- / --", Color.rgb(255, 125, 137))
        hpBar = bar(view, Color.rgb(255, 91, 112))
        manaLine = line(view, "MANA  -- / --", Color.rgb(112, 185, 255))
        manaBar = bar(view, Color.rgb(70, 155, 255))
        thirstLine = line(view, "THIRST  -- / 100", Color.rgb(90, 220, 220))
        thirstBar = bar(view, Color.rgb(50, 205, 210))
        connectionLine = line(view, "SERVER  DISCONNECTED", Color.LTGRAY)
        statusView = view
        windows.addView(view, params(Gravity.BOTTOM or Gravity.START, touchable = false))
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(180).start()
    }

    private fun showSkillsPanel() {
        if (skillsView != null) return
        currentTab = TAB_SKILLS
        val view = panel("SKILL LOADOUT", Color.rgb(93, 171, 255))
        classLine = line(view, "CLASS  --")
        rankLine = line(view, "RANK  --")
        upgradeLine = line(view, "UPGRADE POINTS  --", Color.rgb(255, 205, 112))

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(7), 0, dp(5))
        }
        addTab(tabs, "SKILLS", TAB_SKILLS)
        addTab(tabs, "UPGRADES", TAB_UPGRADES)
        addTab(tabs, "MENU", TAB_MENU)
        view.addView(tabs)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        contentHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(contentHost)
        view.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(220)))
        val close = TextView(this).apply {
            text = "×  CLOSE"
            setTextColor(Color.rgb(255, 205, 112))
            textSize = 11f
            setPadding(0, dp(8), 0, 0)
            setOnClickListener {
                skillsView?.let { windows.removeView(it) }
                skillsView = null
                showReopenChip()
            }
        }
        view.addView(close)
        skillsView = view
        windows.addView(view, params(Gravity.END or Gravity.CENTER_VERTICAL))
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(180).start()
        renderCurrentTab(force = true)
        latestSnapshot?.let { renderSnapshot(it) }
    }

    private fun addTab(parent: LinearLayout, label: String, tab: String) {
        val button = TextView(this).apply {
            text = label
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(if (currentTab == tab) Color.rgb(112, 205, 255) else Color.LTGRAY)
            setPadding(dp(5), dp(7), dp(5), dp(7))
            background = roundedBackground(
                if (currentTab == tab) Color.argb(120, 25, 68, 105) else Color.argb(70, 20, 35, 54),
                if (currentTab == tab) Color.rgb(58, 139, 205) else Color.argb(70, 120, 150, 180))
            setOnClickListener {
                currentTab = tab
                refreshTabStyles(parent)
                renderCurrentTab(force = true)
            }
        }
        parent.addView(button, LinearLayout.LayoutParams(0, dp(32), 1f).apply {
            marginEnd = dp(3)
        })
    }

    private fun refreshTabStyles(tabs: LinearLayout) {
        for (i in 0 until tabs.childCount) {
            val child = tabs.getChildAt(i) as? TextView ?: continue
            val tab = when (i) {
                0 -> TAB_SKILLS
                1 -> TAB_UPGRADES
                else -> TAB_MENU
            }
            val selected = currentTab == tab
            child.setTextColor(if (selected) Color.rgb(112, 205, 255) else Color.LTGRAY)
            child.background = roundedBackground(
                if (selected) Color.argb(120, 25, 68, 105) else Color.argb(70, 20, 35, 54),
                if (selected) Color.rgb(58, 139, 205) else Color.argb(70, 120, 150, 180))
        }
    }

    private fun addActionButton(parent: LinearLayout, label: String, action: String, target: String) {
        parent.addView(TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(36)
            setPadding(dp(9), 0, dp(9), 0)
            background = roundedBackground(Color.argb(145, 16, 43, 70), Color.argb(110, 75, 140, 190))
            setOnClickListener { sendAction(action, target) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply {
            topMargin = dp(3)
        })
    }

    private fun renderCurrentTab(force: Boolean = false) {
        if (!::contentHost.isInitialized) return
        contentHost.removeAllViews()
        when (currentTab) {
            TAB_SKILLS -> renderSkills(force)
            TAB_UPGRADES -> renderUpgrades()
            TAB_MENU -> renderMenu()
        }
    }

    private fun renderSkills(force: Boolean) {
        val skills = latestSnapshot?.optJSONArray("skills")
        if (skills == null) {
            contentHost.addView(TextView(this).apply {
                text = "Waiting for player skills…"
                setTextColor(Color.LTGRAY)
                textSize = 11f
            })
            return
        }
        val signature = skills.toString()
        if (force || signature != lastSkillsSignature) {
            lastSkillsSignature = signature
            contentHost.removeAllViews()
            for (i in 0 until skills.length()) {
                val skill = skills.optJSONObject(i) ?: continue
                val id = skill.optString("id")
                val name = skill.optString("name", id)
                val cost = skill.optInt("manaCost", 0)
                val cooldown = skill.optDouble("cooldownSeconds", 0.0)
                val description = skill.optString("description", "")
                contentHost.addView(TextView(this).apply {
                    text = name + "\n" + description + "\n" + cost + " MP · " + cooldown + "s cooldown · TAP TO CAST"
                    setTextColor(Color.rgb(175, 218, 255))
                    textSize = 10f
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    background = roundedBackground(Color.argb(120, 13, 34, 57), Color.argb(75, 67, 123, 166))
                    setOnClickListener { sendAction("cast", id) }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(3)
                })
            }
        }
    }

    private fun renderUpgrades() {
        contentHost.addView(TextView(this).apply {
            text = "Spend your available upgrade points."
            setTextColor(Color.LTGRAY)
            textSize = 10f
            setPadding(0, 0, 0, dp(5))
        })
        addActionButton(contentHost, "+  COOLDOWN", "upgrade", "cooldown")
        addActionButton(contentHost, "+  MANA EFFICIENCY", "upgrade", "mana")
        addActionButton(contentHost, "+  STRENGTH", "upgrade", "strength")
    }

    private fun renderMenu() {
        contentHost.addView(TextView(this).apply {
            text = "SERVER FEATURES"
            setTextColor(Color.rgb(255, 205, 112))
            textSize = 10f
            setPadding(0, 0, 0, dp(4))
        })
        val commands = listOf(
            "WAYPOINTS" to "waypoints",
            "QUEST BOARD" to "quests",
            "GACHA" to "gacha",
            "ARCANA" to "arcana",
            "CLASS STATUS" to "class",
            "PLAYER MENU" to "fern",
            "RETURN MENU" to "fern return",
            "LEADERBOARD" to "leaderboard",
            "MUSIC MENU" to "music",
            "CRAFTSMAN MENU" to "craftsman"
        )
        commands.forEach { (label, command) ->
            addActionButton(contentHost, label, "command", command)
        }
        contentHost.addView(TextView(this).apply {
            text = "Commands run as your paired Minecraft player; server permission checks still apply."
            setTextColor(Color.LTGRAY)
            textSize = 9f
            setPadding(0, dp(7), 0, 0)
        })
    }

    private fun showReopenChip() {
        if (reopenView != null) return
        val chip = TextView(this).apply {
            text = "SKILLS"
            setTextColor(Color.WHITE)
            textSize = 10f
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedBackground(Color.argb(175, 17, 65, 105), Color.rgb(76, 170, 230))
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
        latestSnapshot = data
        val hp = data.optDouble("health", 0.0)
        val maxHp = data.optDouble("maxHealth", 0.0)
        val mana = data.optDouble("mana", 0.0)
        val maxMana = data.optDouble("maxMana", 0.0)
        val thirst = data.optDouble("thirst", 0.0)
        hpLine.text = "HP       \${hp.toInt()} / \${maxHp.toInt()}"
        manaLine.text = "MANA  \${mana.toInt()} / \${maxMana.toInt()}"
        thirstLine.text = "THIRST  \${thirst.toInt()} / 100"
        hpBar.progress = if (maxHp > 0) ((hp / maxHp) * 100).toInt().coerceIn(0, 100) else 0
        manaBar.progress = if (maxMana > 0) ((mana / maxMana) * 100).toInt().coerceIn(0, 100) else 0
        thirstBar.progress = thirst.toInt().coerceIn(0, 100)
        classLine.text = "CLASS  \${data.optString("classId", "--").uppercase()}"
        rankLine.text = "RANK  \${data.optInt("rank", 0)}"
        upgradeLine.text = "UPGRADE POINTS  \${data.optInt("upgradePoints", 0)}"
        connectionLine.text = "SERVER  CONNECTED"
        if (currentTab == TAB_SKILLS && skillsView != null) renderSkills(force = false)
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
                main.post {
                    connectionLine.text = if (accepted) "SERVER  ACTION SENT" else "SERVER  ACTION REJECTED"
                }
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
        latestSnapshot = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAB_SKILLS = "skills"
        private const val TAB_UPGRADES = "upgrades"
        private const val TAB_MENU = "menu"
        private val pollingStarted = java.util.concurrent.atomic.AtomicBoolean(false)
    }
}
