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
import android.view.MotionEvent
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
    private var statusParams: WindowManager.LayoutParams? = null
    private var skillsView: View? = null
    private var quickSkillsSignature = ""
    private val quickSkillButtons = mutableMapOf<String, TextView>()
    private val gameplayControls = mutableMapOf<String, View>()
    private val gameplayParams = mutableMapOf<String, WindowManager.LayoutParams>()
    private val gameplayHeartbeats = mutableListOf<Runnable>()
    private var joystickActive = false
    private var joystickStrafe = 0.0
    private var joystickForward = 0.0
    private var joystickSprintActive = false
    private var joystickHeartbeat: Runnable? = null
    private var reopenView: View? = null
    private var settingsView: View? = null
    private var settingsParams: WindowManager.LayoutParams? = null
    private var upgradeButton: View? = null
    private var menuButton: View? = null
    private var upgradeParams: WindowManager.LayoutParams? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var tabsView: LinearLayout? = null
    private var layoutToolbar: View? = null
    private var layoutEditMode = false
    private var selectedLayoutKey = "skills"
    private lateinit var layoutStore: HudLayoutStore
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
        layoutStore = HudLayoutStore(this)
        showStatusPanel()
        showSkillsPanel()
        showSettingsButton()
        showTopActions()
        showGameplayControls()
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
        setPadding(dp(2), dp(2), dp(2), dp(2))
        background = GradientDrawable().apply {
            setColor(Color.argb(218, 8, 12, 18))
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), Color.argb(155, 90, 110, 130))
        }
        minimumWidth = dp(120)
        addView(TextView(this@HudOverlayService).apply {
            text = title
            setTextColor(accent)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
        })
    }


    private fun minecraftButtonBackground(): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.rgb(58, 58, 58))
            cornerRadius = 0f
        }

    private fun minecraftTabBackground(selected: Boolean): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (selected) Color.rgb(82, 82, 82) else Color.rgb(43, 43, 43))
            cornerRadius = 0f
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
            setShadowLayer(dp(2).toFloat(), 1f, 1f, Color.BLACK)
            setPadding(0, dp(5), 0, 0)
            parent.addView(this)
        }

    @Suppress("DEPRECATION")
    private fun legacyWindowType(): Int = WindowManager.LayoutParams.TYPE_PHONE

    private fun params(gravity: Int, touchable: Boolean = true): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH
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

    private fun compactBar(parent: LinearLayout, color: Int) =
        ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(color)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(150, 18, 24, 34))
            parent.addView(this, LinearLayout.LayoutParams(0, dp(5), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
        }

    private fun showStatusPanel() {
        // Keep data sinks initialized for the existing snapshot/action status pipeline;
        // these text views are deliberately not attached to the visible overlay.
        hpLine = TextView(this)
        manaLine = TextView(this)
        thirstLine = TextView(this)
        connectionLine = TextView(this)
        // Minimal, touch-through resource bars: no labels, numbers, or status text.
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(4), dp(5), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.argb(105, 8, 12, 18))
                cornerRadius = dp(5).toFloat()
            }
        }
        hpBar = compactBar(view, Color.rgb(255, 76, 94))
        manaBar = compactBar(view, Color.rgb(64, 145, 255))
        thirstBar = compactBar(view, Color.rgb(42, 205, 205))
        statusView = view
        val defaultStatusX = ((resources.displayMetrics.widthPixels - dp(270)) / 2).coerceAtLeast(0)
        statusParams = addPositionedWindow(view, "status", defaultStatusX, dp(5), 270, touchable = false)
        windows.addView(view, statusParams)
        installDragHandle(view, view, "status", statusParams!!)
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(180).start()
    }

    private fun renderQuickSkills(data: JSONObject) {
        val skills = data.optJSONArray("skills") ?: return
        val signature = skills.toString()
        if (signature == quickSkillsSignature) return
        quickSkillsSignature = signature
        quickSkillButtons.values.forEach { runCatching { windows.removeView(it) } }
        quickSkillButtons.clear()

        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val defaultPositions = listOf(
            (screenWidth - dp(206)).coerceAtLeast(0) to (screenHeight - dp(94)).coerceAtLeast(0),
            (screenWidth - dp(140)).coerceAtLeast(0) to (screenHeight - dp(142)).coerceAtLeast(0),
            (screenWidth - dp(74)).coerceAtLeast(0) to (screenHeight - dp(94)).coerceAtLeast(0)
        )
        for (i in 0 until minOf(3, skills.length())) {
            val skill = skills.optJSONObject(i) ?: continue
            val skillId = skill.optString("id")
            val key = "skill${i + 1}"
            val default = defaultPositions[i]
            val defaultMaxX = (screenWidth - dp(58)).coerceAtLeast(1)
            val defaultMaxY = (screenHeight - dp(100)).coerceAtLeast(1)
            val item = layoutStore.load(
                key,
                (default.first.toFloat() / defaultMaxX).coerceIn(0f, 1f),
                (default.second.toFloat() / defaultMaxY).coerceIn(0f, 1f),
                58
            )
            val size = dp(item.widthDp)
            val p = params(Gravity.TOP or Gravity.LEFT).apply {
                width = size
                height = size
                x = (item.x * (screenWidth - size).coerceAtLeast(0)).toInt()
                y = (item.y * (screenHeight - dp(100)).coerceAtLeast(0)).toInt()
            }
            val button = TextView(this).apply {
                text = (i + 1).toString()
                gravity = Gravity.CENTER
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(225, 28, 37, 51))
                    setStroke(dp(2), when (i) {
                        0 -> Color.rgb(77, 167, 255)
                        1 -> Color.rgb(163, 115, 255)
                        else -> Color.rgb(66, 205, 171)
                    })
                }
                contentDescription = skill.optString("name", "Skill ${i + 1}")
                setOnClickListener { sendAction("cast", skillId) }
            }
            quickSkillButtons[key] = button
            windows.addView(button, p)
            installDragHandle(button, button, key, p)
        }
    }

    private fun addGameplayButton(
        key: String, label: String, defaultX: Int, defaultY: Int, sizeDp: Int, accent: Int
    ): TextView {
        val button = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = if (label.length > 4) 9f else 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(225, 24, 32, 45))
                setStroke(dp(2), accent)
            }
            contentDescription = label
        }
        val p = addPositionedWindow(button, key, defaultX, defaultY, sizeDp).apply {
            height = width
        }
        windows.addView(button, p)
        gameplayControls[key] = button
        gameplayParams[key] = p
        return button
    }

    private fun showGameplayControls() {
        if (gameplayControls.isNotEmpty()) return
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val bottom = screenHeight
        val joystick = addGameplayButton(
            "joystick", "MOVE", dp(16), (bottom - dp(184)).coerceAtLeast(dp(8)),
            116, Color.rgb(77, 167, 255)
        )
        installGameplayTouch(joystick, "joystick", gameplayParams.getValue("joystick"),
            onDown = { event ->
                joystickActive = true
                updateJoystickAxis(joystick, event)
                sendJoystickInput()
                startJoystickHeartbeat()
            },
            onMove = { event ->
                updateJoystickAxis(joystick, event)
                sendJoystickInput()
            },
            onUp = { stopJoystickInput() }
        )

        joystick.contentDescription = "Move. Push forward to sprint."

        val sprint = addGameplayButton(
            "sprint", "RUN", dp(18), (bottom - dp(250)).coerceAtLeast(dp(8)),
            52, Color.rgb(255, 190, 72)
        )
        installHoldControl(sprint, "sprint", gameplayParams.getValue("sprint"), "sprint")

        val crouch = addGameplayButton(
            "crouch", "SNEAK", dp(80), (bottom - dp(250)).coerceAtLeast(dp(8)),
            52, Color.rgb(145, 190, 220)
        )
        crouch.contentDescription = "Double-tap to toggle crouch"
        installDoubleTapToggle(crouch, "crouch", gameplayParams.getValue("crouch"), "crouch")

        val attack = addGameplayButton(
            "attack", "ATK", (screenWidth - dp(184)).coerceAtLeast(0),
            (bottom - dp(238)).coerceAtLeast(dp(8)), 58, Color.rgb(255, 88, 88)
        )
        attack.setOnClickListener { sendAction("attack", "target") }
        installDragHandle(attack, attack, "attack", gameplayParams.getValue("attack"))

        val mine = addGameplayButton(
            "break", "MINE", (screenWidth - dp(116)).coerceAtLeast(0),
            (bottom - dp(238)).coerceAtLeast(dp(8)), 58, Color.rgb(190, 190, 190)
        )
        mine.setOnClickListener { sendAction("break", "target") }
        installDragHandle(mine, mine, "break", gameplayParams.getValue("break"))
    }

    private fun updateJoystickAxis(view: View, event: MotionEvent) {
        val radius = (minOf(view.width, view.height) / 2f).coerceAtLeast(1f)
        val dx = ((event.x - radius) / radius).coerceIn(-1f, 1f)
        val dy = ((event.y - radius) / radius).coerceIn(-1f, 1f)
        val length = kotlin.math.sqrt(dx * dx + dy * dy)
        val scale = if (length > 1f) 1f / length else 1f
        joystickStrafe = (dx * scale).toDouble()
        joystickForward = (-dy * scale).toDouble()
        val shouldSprint = joystickForward >= 0.86 && kotlin.math.abs(joystickStrafe) <= 0.48
        if (shouldSprint != joystickSprintActive) {
            joystickSprintActive = shouldSprint
            sendAction("sprint", if (shouldSprint) "1" else "0")
        }
    }

    private fun sendJoystickInput() {
        val strafe = "%.3f".format(java.util.Locale.ROOT, joystickStrafe)
        val forward = "%.3f".format(java.util.Locale.ROOT, joystickForward)
        sendAction("move", "$strafe,$forward")
    }

    private fun startJoystickHeartbeat() {
        if (joystickHeartbeat != null) return
        joystickHeartbeat = object : Runnable {
            override fun run() {
                if (!joystickActive) {
                    joystickHeartbeat = null
                    return
                }
                sendJoystickInput()
                if (joystickSprintActive) sendAction("sprint", "1")
                main.postDelayed(this, 220)
            }
        }
        main.postDelayed(joystickHeartbeat!!, 220)
    }

    private fun stopJoystickInput() {
        joystickActive = false
        joystickHeartbeat?.let { main.removeCallbacks(it) }
        joystickHeartbeat = null
        joystickStrafe = 0.0
        joystickForward = 0.0
        if (joystickSprintActive) sendAction("sprint", "0")
        joystickSprintActive = false
        sendAction("move", "0,0")
    }

    private fun installHoldControl(
        view: View, key: String, params: WindowManager.LayoutParams, action: String
    ) {
        var active = false
        val heartbeat = object : Runnable {
            override fun run() {
                if (!active) return
                sendAction(action, "1")
                main.postDelayed(this, 240)
            }
        }
        gameplayHeartbeats += heartbeat
        installGameplayTouch(
            view, key, params,
            onDown = {
                active = true
                sendAction(action, "1")
                main.postDelayed(heartbeat, 240)
            },
            onMove = {},
            onUp = {
                active = false
                main.removeCallbacks(heartbeat)
                sendAction(action, "0")
            }
        )
    }

    private fun installDoubleTapToggle(
        view: View, key: String, params: WindowManager.LayoutParams, action: String
    ) {
        var lastTapAt = 0L
        var enabled = false
        val heartbeat = object : Runnable {
            override fun run() {
                if (!enabled) return
                sendAction(action, "1")
                main.postDelayed(this, 240)
            }
        }
        gameplayHeartbeats += heartbeat
        installGameplayTouch(
            view, key, params,
            onDown = {},
            onMove = {},
            onUp = {
                val now = android.os.SystemClock.uptimeMillis()
                if (lastTapAt != 0L && now - lastTapAt <= 330L) {
                    enabled = !enabled
                    if (enabled) {
                        sendAction(action, "1")
                        main.postDelayed(heartbeat, 240)
                    } else {
                        main.removeCallbacks(heartbeat)
                        sendAction(action, "0")
                    }
                    lastTapAt = 0L
                } else {
                    lastTapAt = now
                }
            }
        )
    }

    private fun installGameplayTouch(
        view: View,
        key: String,
        params: WindowManager.LayoutParams,
        onDown: (MotionEvent) -> Unit,
        onMove: (MotionEvent) -> Unit,
        onUp: () -> Unit
    ) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        view.setOnTouchListener { target, event ->
            if (layoutEditMode) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        selectedLayoutKey = key
                        downX = event.rawX
                        downY = event.rawY
                        startX = params.x
                        startY = params.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = (startX + event.rawX - downX).toInt()
                        params.y = (startY + event.rawY - downY).toInt()
                        params.x = params.x.coerceIn(0, (resources.displayMetrics.widthPixels - target.width).coerceAtLeast(0))
                        params.y = params.y.coerceIn(0, (resources.displayMetrics.heightPixels - target.height).coerceAtLeast(0))
                        windows.updateViewLayout(target, params)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        saveLayout(key, params, target)
                        true
                    }
                    else -> true
                }
            } else {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { onDown(event); true }
                    MotionEvent.ACTION_MOVE -> { onMove(event); true }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { onUp(); true }
                    else -> true
                }
            }
        }
    }

    private fun showSettingsButton() {
        if (settingsView != null) return
        val button = TextView(this).apply {
            text = "⚙"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = roundedBackground(Color.argb(205, 22, 28, 38), Color.rgb(90, 110, 130))
            setOnClickListener { toggleLayoutEditor() }
        }
        settingsView = button
        settingsParams = addPositionedWindow(button, "settings", dp(8), dp(8), 46).apply {
            height = width
        }
        windows.addView(button, settingsParams)
        installDragHandle(button, button, "settings", settingsParams!!)
    }

    private fun showTopActions() {
        fun addTopButton(label: String, key: String, defaultX: Int, action: () -> Unit): Pair<View, WindowManager.LayoutParams> {
            val button = TextView(this).apply {
                text = label
                textSize = if (label.length > 2) 9f else 12f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = roundedBackground(Color.argb(215, 18, 25, 36), Color.rgb(88, 112, 142))
                setOnClickListener { action() }
            }
            val p = addPositionedWindow(button, key, defaultX, dp(8), 46).apply {
                height = width
            }
            windows.addView(button, p)
            installDragHandle(button, button, key, p)
            return button to p
        }
        val width = resources.displayMetrics.widthPixels
        val upgrade = addTopButton("UPG", "upgrade", (width - dp(108)).coerceAtLeast(0)) {
            openPanelTab(TAB_UPGRADES)
        }
        upgradeButton = upgrade.first
        upgradeParams = upgrade.second
        val menu = addTopButton("MENU", "menu", (width - dp(54)).coerceAtLeast(0)) {
            openPanelTab(TAB_MENU)
        }
        menuButton = menu.first
        menuParams = menu.second
    }

    private fun openPanelTab(tab: String) {
        if (skillsView == null) {
            reopenView?.let { runCatching { windows.removeView(it) } }
            reopenView = null
            showSkillsPanel()
        }
        currentTab = tab
        tabsView?.let { refreshTabStyles(it) }
        renderCurrentTab(force = true)
    }

    private fun toggleLayoutEditor() {
        layoutEditMode = !layoutEditMode
        settingsView?.background = roundedBackground(
            if (layoutEditMode) Color.rgb(34, 93, 135) else Color.argb(205, 22, 28, 38),
            if (layoutEditMode) Color.rgb(120, 210, 255) else Color.rgb(90, 110, 130)
        )
        statusParams?.let { p ->
            if (layoutEditMode) p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            else p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            statusView?.let { runCatching { windows.updateViewLayout(it, p) } }
        }
        if (layoutEditMode) showLayoutToolbar()
        else {
            layoutToolbar?.let { runCatching { windows.removeView(it) } }
            layoutToolbar = null
        }
    }

    private fun showLayoutToolbar() {
        if (layoutToolbar != null) return
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(4), dp(5), dp(4))
            background = roundedBackground(Color.argb(225, 12, 18, 27), Color.rgb(90, 110, 130))
        }
        fun tool(label: String, action: () -> Unit) {
            toolbar.addView(TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 11f
                setTextColor(Color.WHITE)
                minWidth = dp(42)
                minHeight = dp(38)
                setOnClickListener { action() }
            })
        }
        tool("−") { resizeSelected(-12) }
        tool("+") { resizeSelected(12) }
        tool("SAVE") { toggleLayoutEditor() }
        tool("RESET") { resetLayout() }
        layoutToolbar = toolbar
        windows.addView(toolbar, params(Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { y = dp(54) })
    }

    private fun resizeSelected(deltaDp: Int) {
        gameplayControls[selectedLayoutKey]?.let { target ->
            val p = gameplayParams[selectedLayoutKey] ?: return
            val current = (p.width / resources.displayMetrics.density).toInt()
            val next = (current + deltaDp).coerceIn(44, if (selectedLayoutKey == "joystick") 156 else 88)
            p.width = dp(next)
            p.height = dp(next)
            windows.updateViewLayout(target, p)
            saveLayout(selectedLayoutKey, p, target)
            return
        }
        if (selectedLayoutKey.matches(Regex("skill[1-3]"))) {
            val button = quickSkillButtons[selectedLayoutKey] ?: return
            val p = button.layoutParams as? WindowManager.LayoutParams ?: return
            val current = (p.width / resources.displayMetrics.density).toInt()
            val next = (current + deltaDp).coerceIn(44, 88)
            p.width = dp(next)
            p.height = dp(next)
            windows.updateViewLayout(button, p)
            saveLayout(selectedLayoutKey, p, button)
            return
        }
        val target = when (selectedLayoutKey) {
            "skills" -> skillsView
            "reopen" -> reopenView
            "status" -> statusView
            "settings" -> settingsView
            "upgrade" -> upgradeButton
            "menu" -> menuButton
            else -> null
        } ?: return
        val old = target.layoutParams as? WindowManager.LayoutParams ?: return
        val current = if (old.width > 0) (old.width / resources.displayMetrics.density).toInt() else 190
        val isTopIcon = selectedLayoutKey in setOf("settings", "upgrade", "menu")
        val limits = when {
            isTopIcon -> 36 to 72
            selectedLayoutKey == "reopen" -> 72 to 140
            else -> 120 to 360
        }
        val nextWidth = (current + deltaDp).coerceIn(limits.first, limits.second)
        old.width = dp(nextWidth)
        if (isTopIcon) old.height = dp(nextWidth)
        windows.updateViewLayout(target, old)
        saveLayout(selectedLayoutKey, old, target)
    }

    private fun resetLayout() {
        layoutStore.reset()
        gameplayControls.values.forEach { view -> runCatching { windows.removeView(view) } }
        gameplayControls.clear()
        gameplayParams.clear()
        gameplayHeartbeats.forEach { main.removeCallbacks(it) }
        gameplayHeartbeats.clear()
        stopJoystickInput()
        skillsView?.let { view ->
            val p = view.layoutParams as WindowManager.LayoutParams
            p.width = dp(190)
            p.x = (resources.displayMetrics.widthPixels - dp(206)).coerceAtLeast(dp(8))
            p.y = dp(60)
            windows.updateViewLayout(view, p)
            saveLayout("skills", p, view)
        }
        reopenView?.let { view ->
            val p = view.layoutParams as WindowManager.LayoutParams
            p.width = dp(92)
            p.x = (resources.displayMetrics.widthPixels - dp(100)).coerceAtLeast(0)
            p.y = ((resources.displayMetrics.heightPixels - dp(40)) / 2).coerceAtLeast(0)
            windows.updateViewLayout(view, p)
        }
        statusView?.let { view ->
            val p = statusParams ?: return@let
            p.width = dp(270)
            p.x = ((resources.displayMetrics.widthPixels - dp(270)) / 2).coerceAtLeast(0)
            p.y = dp(5)
            windows.updateViewLayout(view, p)
            saveLayout("status", p, view)
        }
        settingsView?.let { view ->
            val p = settingsParams ?: return@let
            p.width = dp(46)
            p.height = dp(46)
            p.x = dp(8)
            p.y = dp(8)
            windows.updateViewLayout(view, p)
            saveLayout("settings", p, view)
        }
        upgradeButton?.let { view ->
            val p = upgradeParams ?: return@let
            p.width = dp(46); p.height = dp(46)
            p.x = (resources.displayMetrics.widthPixels - dp(108)).coerceAtLeast(0); p.y = dp(8)
            windows.updateViewLayout(view, p); saveLayout("upgrade", p, view)
        }
        menuButton?.let { view ->
            val p = menuParams ?: return@let
            p.width = dp(46); p.height = dp(46)
            p.x = (resources.displayMetrics.widthPixels - dp(54)).coerceAtLeast(0); p.y = dp(8)
            windows.updateViewLayout(view, p); saveLayout("menu", p, view)
        }
        showGameplayControls()
        quickSkillsSignature = ""
        latestSnapshot?.let { renderQuickSkills(it) }
        selectedLayoutKey = "skills"
    }

    private fun saveLayout(key: String, p: WindowManager.LayoutParams, view: View) {
        val maxX = (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(1)
        val maxY = (resources.displayMetrics.heightPixels - dp(100)).coerceAtLeast(1)
        val widthDp = if (p.width > 0) (p.width / resources.displayMetrics.density).toInt() else 190
        layoutStore.save(key, HudLayoutStore.Item(
            (p.x.toFloat() / maxX).coerceIn(0f, 1f),
            (p.y.toFloat() / maxY).coerceIn(0f, 1f),
            widthDp
        ))
    }

    private fun installDragHandle(handle: View, target: View, key: String, p: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        handle.setOnTouchListener { _, event ->
            if (!layoutEditMode) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    selectedLayoutKey = key
                    downX = event.rawX
                    downY = event.rawY
                    startX = p.x
                    startY = p.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = (startX + event.rawX - downX).toInt()
                    p.y = (startY + event.rawY - downY).toInt()
                    val maxX = (resources.displayMetrics.widthPixels - target.width).coerceAtLeast(0)
                    val maxY = (resources.displayMetrics.heightPixels - target.height).coerceAtLeast(0)
                    p.x = p.x.coerceIn(0, maxX)
                    p.y = p.y.coerceIn(0, maxY)
                    windows.updateViewLayout(target, p)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    saveLayout(key, p, target)
                    true
                }
                else -> true
            }
        }
    }

    private fun addPositionedWindow(view: View, key: String, defaultX: Int, defaultY: Int, defaultWidthDp: Int, touchable: Boolean = true): WindowManager.LayoutParams {
        val defaultMaxX = (resources.displayMetrics.widthPixels - dp(defaultWidthDp)).coerceAtLeast(1)
        val defaultMaxY = (resources.displayMetrics.heightPixels - dp(100)).coerceAtLeast(1)
        val item = layoutStore.load(
            key,
            (defaultX.toFloat() / defaultMaxX).coerceIn(0f, 1f),
            (defaultY.toFloat() / defaultMaxY).coerceIn(0f, 1f),
            defaultWidthDp
        )
        val width = dp(item.widthDp)
        val p = params(Gravity.TOP or Gravity.LEFT, touchable = touchable).apply {
            this.width = width
            x = (item.x * (resources.displayMetrics.widthPixels - width).coerceAtLeast(0)).toInt()
            y = (item.y * (resources.displayMetrics.heightPixels - dp(100)).coerceAtLeast(0)).toInt()
        }
        return p
    }

    private fun showSkillsPanel() {
        if (skillsView != null) return
        currentTab = TAB_SKILLS
        val view = panel("SKILL LOADOUT", Color.rgb(93, 171, 255))
        classLine = line(view, "CLASS  --")
        rankLine = line(view, "RANK  --")
        upgradeLine = line(view, "UPGRADE POINTS  --", Color.rgb(255, 205, 112))

        val title = view.getChildAt(0) as TextView
        view.removeViewAt(0)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        val close = TextView(this).apply {
            text = "×"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 23f
            minWidth = dp(44)
            minHeight = dp(44)
            background = minecraftButtonBackground()
            setOnClickListener {
                skillsView?.let { windows.removeView(it) }
                skillsView = null
                tabsView = null
                showReopenChip()
            }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(44), dp(44)))
        view.addView(header, 0)

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, dp(3))
        }
        addTab(tabs, "SKILLS", TAB_SKILLS)
        addTab(tabs, "UPGRADES", TAB_UPGRADES)
        addTab(tabs, "MENU", TAB_MENU)
        tabsView = tabs
        view.addView(tabs)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        contentHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(contentHost)
        val availableScrollHeight = (resources.displayMetrics.heightPixels - dp(150))
            .coerceAtLeast(dp(100)).coerceAtMost(dp(220))
        view.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, availableScrollHeight))
        skillsView = view
        val defaultSkillX = (resources.displayMetrics.widthPixels - dp(206)).coerceAtLeast(dp(8))
        val skillParams = addPositionedWindow(view, "skills", defaultSkillX, dp(60), 190)
        windows.addView(view, skillParams)
        installDragHandle(title, view, "skills", skillParams)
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
            background = minecraftTabBackground(currentTab == tab)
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
            child.background = minecraftTabBackground(selected)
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
            background = minecraftButtonBackground()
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
                    background = minecraftButtonBackground()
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
            "ARCANA" to "arcana",
            "CLASS STATUS" to "class",
            "PLAYER MENU" to "fern",
            "RETURN MENU" to "fern return",
            "LEADERBOARD" to "leaderboard",
            "MUSIC MENU" to "fern music",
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
            background = minecraftButtonBackground()
            setOnClickListener {
                reopenView?.let { windows.removeView(it) }
                reopenView = null
                showSkillsPanel()
            }
        }
        reopenView = chip
        val reopenX = (resources.displayMetrics.widthPixels - dp(100)).coerceAtLeast(0)
        val reopenY = ((resources.displayMetrics.heightPixels - dp(40)) / 2).coerceAtLeast(0)
        val chipParams = addPositionedWindow(chip, "reopen", reopenX, reopenY, 92)
        chipParams.width = dp(92)
        windows.addView(chip, chipParams)
        installDragHandle(chip, chip, "reopen", chipParams)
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
        hpLine.text = "HP       ${hp.toInt()} / ${maxHp.toInt()}"
        manaLine.text = "MANA  ${mana.toInt()} / ${maxMana.toInt()}"
        thirstLine.text = "THIRST  ${thirst.toInt()} / 100"
        hpBar.progress = if (maxHp > 0) ((hp / maxHp) * 100).toInt().coerceIn(0, 100) else 0
        manaBar.progress = if (maxMana > 0) ((mana / maxMana) * 100).toInt().coerceIn(0, 100) else 0
        thirstBar.progress = thirst.toInt().coerceIn(0, 100)
        classLine.text = "CLASS  ${data.optString("classId", "--").uppercase()}"
        rankLine.text = "RANK  ${data.optInt("rank", 0)}"
        upgradeLine.text = "UPGRADE POINTS  ${data.optInt("upgradePoints", 0)}"
        connectionLine.text = "SERVER  CONNECTED"
        if (currentTab == TAB_SKILLS && skillsView != null) renderSkills(force = false)
        renderQuickSkills(data)
    }

    private fun sendAction(action: String, target: String) {
        if (network.isShutdown) return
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
        main.removeCallbacksAndMessages(null)
        network.shutdownNow()
        pollingStarted.set(false)
        (listOfNotNull(
            statusView, skillsView, reopenView, settingsView,
            upgradeButton, menuButton, layoutToolbar
        ) + quickSkillButtons.values.toList() + gameplayControls.values.toList()).forEach { view ->
            runCatching { windows.removeView(view) }
        }
        quickSkillButtons.clear()
        gameplayControls.clear()
        gameplayParams.clear()
        stopJoystickInput()
        statusView = null
        skillsView = null
        reopenView = null
        settingsView = null
        upgradeButton = null
        menuButton = null
        tabsView = null
        layoutToolbar = null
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
