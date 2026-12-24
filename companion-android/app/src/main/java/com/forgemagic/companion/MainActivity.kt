package com.forgemagic.companion

import androidx.fragment.app.FragmentActivity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

class MainActivity : FragmentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var serverUrl: EditText
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var pairingCode: EditText
    private lateinit var status: TextView
    private lateinit var actions: LinearLayout
    private var pendingToken: String? = null
    private val prefs by lazy { getSharedPreferences("forge_companion", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        val savedToken = SecureTokenStore.load(this)
        if (!savedToken.isNullOrBlank()) {
            status.text = "Authenticate to unlock your saved companion session."
            authenticateBiometric { unlockSession(savedToken) }
        }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 28)
        }
        root.addView(TextView(this).apply {
            text = "FORGE SOLO COMPANION"
            textSize = 22f
        })
        root.addView(TextView(this).apply {
            text = "Create an account once, then sign in after app updates or reinstallations. Email verification is currently disabled."
            textSize = 14f
            setPadding(0, 12, 0, 16)
        })
        serverUrl = EditText(this).apply {
            hint = "https://hud.your-domain"
            textSize = 15f
            setSingleLine(true)
            setText(prefs.getString("server_url", "https://hud.thronesauth.asia"))
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(serverUrl, matchWrap())
        email = EditText(this).apply {
            hint = "Email address"
            textSize = 15f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        root.addView(email, matchWrap())
        password = EditText(this).apply {
            hint = "Password (10–128 characters)"
            textSize = 15f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        root.addView(password, matchWrap())
        pairingCode = EditText(this).apply {
            hint = "First-time account link code"
            textSize = 15f
            setSingleLine(true)
            setFilters(arrayOf(android.text.InputFilter.LengthFilter(8)))
        }
        root.addView(pairingCode, matchWrap())
        status = TextView(this).apply {
            text = "New users: register with the one-time code from /fern companion pair. Returning users: sign in without a code."
            textSize = 13f
            setPadding(0, 12, 0, 12)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Create account and link Minecraft"
            setOnClickListener { authenticateAccount(register = true) }
        })
        root.addView(Button(this).apply {
            text = "Log in"
            setOnClickListener { authenticateAccount(register = false) }
        })
        actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        actions.visibility = View.GONE
        root.addView(actions)
        actions.addView(Button(this).apply {
            text = "Grant overlay permission"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })
        actions.addView(Button(this).apply {
            text = "Start HUD overlay"
            setOnClickListener {
                if (Settings.canDrawOverlays(this@MainActivity)) {
                    startForegroundService(Intent(this@MainActivity, HudOverlayService::class.java))
                    status.text = "HUD overlay started. Return to Minecraft."
                } else {
                    status.text = "Grant Display over other apps permission first."
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            }
        })
        actions.addView(Button(this).apply {
            text = "Disconnect this device"
            setOnClickListener { disconnectCompanion() }
        })
        setContentView(root)
    }

    private fun matchWrap() = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun authenticateAccount(register: Boolean) {
        val base = serverUrl.text.toString().trim().trimEnd('/')
        val mail = email.text.toString().trim()
        val pass = password.text.toString()
        val code = pairingCode.text.toString().trim().uppercase()
        if (!base.startsWith("https://") || base.length > 240 || mail.isBlank() || pass.length !in 10..128 ||
            (register && code.length != 8)) {
            status.text = if (register) "Enter an HTTPS URL, email, password (10–128 characters) and 8-character link code."
                else "Enter an HTTPS URL, email and password (10–128 characters)."
            return
        }
        status.text = if (register) "Creating account…" else "Signing in…"
        worker.execute {
            try {
                val body = JSONObject().put("email", mail).put("password", pass)
                if (register) body.put("code", code)
                val endpoint = if (register) "/register" else "/login"
                val response = postJson("$base$endpoint", body)
                val token = response.getString("token")
                prefs.edit().putString("server_url", base).apply()
                runOnUiThread {
                    password.setText("")
                    if (register) pairingCode.setText("")
                    pendingToken = token
                    authenticateBiometric {
                        val value = pendingToken ?: return@authenticateBiometric
                        SecureTokenStore.save(this, value)
                        pendingToken = null
                        unlockSession(value)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Account request failed: ${friendlyError(e)}" }
            }
        }
    }

    private fun postJson(url: String, body: JSONObject): JSONObject {
        val connection = (URL(url).openConnection() as HttpsURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 7000
            readTimeout = 7000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = if (raw.isBlank()) JSONObject() else JSONObject(raw)
            if (code !in 200..299) throw IllegalStateException(json.optString("error", "http_$code"))
            return json
        } finally { connection.disconnect() }
    }

    private fun authenticateBiometric(onSuccess: () -> Unit) {
        val authenticators = if (Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        val manager = BiometricManager.from(this)
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            status.text = "Set up a screen lock, fingerprint or face unlock on this Android device, then try again."
            pendingToken = null
            return
        }
        val executor: Executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                status.text = "Authentication required: $errString"
                pendingToken = null
            }
            override fun onAuthenticationFailed() {
                status.text = "Authentication not recognized. Try again."
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Forge Solo Companion")
            .setSubtitle("Use fingerprint, face unlock or your device screen lock")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun unlockSession(token: String) {
        actions.visibility = View.VISIBLE
        status.text = "Account connected. Biometric/device authentication is enabled for this app session."
        email.visibility = View.GONE
        password.visibility = View.GONE
        pairingCode.visibility = View.GONE
    }

    private fun disconnectCompanion() {
        status.text = "Revoking this device session…"
        worker.execute {
            try {
                val base = prefs.getString("server_url", null)?.trimEnd('/')
                val token = SecureTokenStore.load(this)
                if (!base.isNullOrBlank() && !token.isNullOrBlank()) {
                    val connection = (URL("$base/revoke").openConnection() as HttpsURLConnection).apply {
                        requestMethod = "POST"
                        instanceFollowRedirects = false
                        connectTimeout = 5000
                        readTimeout = 5000
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                    connection.responseCode
                    connection.disconnect()
                }
            } catch (_: Exception) { }
            SecureTokenStore.clear(this)
            runOnUiThread {
                stopService(Intent(this, HudOverlayService::class.java))
                actions.visibility = View.GONE
                email.visibility = View.VISIBLE
                password.visibility = View.VISIBLE
                pairingCode.visibility = View.VISIBLE
                status.text = "This device has been disconnected. Log in again to restore the account."
            }
        }
    }

    private fun friendlyError(error: Exception): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("invalid_credentials") -> "Email or password is incorrect."
            message.contains("email_or_player_already_linked") -> "This email or Minecraft account is already linked."
            message.contains("invalid_or_expired_pairing_code") -> "The in-game link code is invalid or expired."
            message.contains("password_must_be_10_to_128_characters") -> "Password must contain 10–128 characters."
            message.contains("auth_rate_limited") -> "Too many attempts. Wait one minute and try again."
            else -> message.take(120)
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-authentication is required whenever the activity returns to the foreground.
        if (SecureTokenStore.load(this) != null && this::actions.isInitialized && actions.visibility == View.VISIBLE) {
            actions.visibility = View.GONE
            authenticateBiometric { actions.visibility = View.VISIBLE }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
