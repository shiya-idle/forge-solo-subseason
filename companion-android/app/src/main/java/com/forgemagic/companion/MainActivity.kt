package com.forgemagic.companion

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import javax.net.ssl.HttpsURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var serverUrl: EditText
    private lateinit var pairingCode: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("forge_companion", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 28)
        }
        root.addView(TextView(this).apply {
            text = "FORGE SOLO COMPANION"
            textSize = 22f
        })
        root.addView(TextView(this).apply {
            text = "Connect to your Forge Solo server. In Minecraft, run /fern companion pair and enter the one-time code below."
            textSize = 14f
            setPadding(0, 12, 0, 16)
        })
        serverUrl = EditText(this).apply {
            hint = "https://your-server-domain"
            textSize = 15f
            setSingleLine(true)
            setText(prefs.getString("server_url", ""))
        }
        root.addView(serverUrl, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        pairingCode = EditText(this).apply {
            hint = "8-character pairing code"
            textSize = 15f
            setSingleLine(true)
            setText("")
        }
        root.addView(pairingCode, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        status = TextView(this).apply {
            text = "Pairing codes expire after 90 seconds and can only be used once."
            textSize = 13f
            setPadding(0, 12, 0, 12)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Pair with Minecraft server"
            setOnClickListener { pair() }
        })
        root.addView(Button(this).apply {
            text = "Grant overlay permission"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })
        root.addView(Button(this).apply {
            text = "Start HUD overlay"
            setOnClickListener {
                if (Settings.canDrawOverlays(this@MainActivity)) {
                    startForegroundService(Intent(this@MainActivity, HudOverlayService::class.java))
                    status.text = "HUD overlay started. Return to Minecraft."
                } else {
                    status.text = "Grant overlay permission first."
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            }
        })
        root.addView(Button(this).apply {
            text = "Disconnect companion"
            setOnClickListener { disconnectCompanion() }
        })
        setContentView(root)
    }

    private fun pair() {
        val base = serverUrl.text.toString().trim().trimEnd('/')
        val code = pairingCode.text.toString().trim().uppercase()
        if (!base.startsWith("https://") || base.length > 240 || code.length != 8) {
            status.text = "Enter an HTTPS server URL and the 8-character in-game pairing code."
            return
        }
        status.text = "Pairing…"
        worker.execute {
            try {
                val connection = (URL("$base/pair").openConnection() as HttpsURLConnection).apply {
                    requestMethod = "POST"
                    instanceFollowRedirects = false
                    connectTimeout = 5000
                    readTimeout = 5000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                connection.outputStream.use {
                    it.write(JSONObject().put("code", code).toString().toByteArray(Charsets.UTF_8))
                }
                val responseCode = connection.responseCode
                val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()
                if (responseCode !in 200..299) throw IllegalStateException(JSONObject(response).optString("error", "Pairing rejected"))
                val token = JSONObject(response).getString("token")
                SecureTokenStore.save(this, token)
                getSharedPreferences("forge_companion", MODE_PRIVATE).edit().putString("server_url", base).apply()
                runOnUiThread {
                    pairingCode.setText("")
                    status.text = "Paired securely. Grant overlay permission, then start the HUD."
                }
            } catch (error: Exception) {
                runOnUiThread { status.text = "Pairing failed: ${error.message ?: "connection error"}" }
            }
        }
    }

    private fun disconnectCompanion() {
        status.text = "Revoking companion session…"
        worker.execute {
            try {
                val prefs = getSharedPreferences("forge_companion", MODE_PRIVATE)
                val base = prefs.getString("server_url", null)?.trimEnd('/')
                val token = SecureTokenStore.load(this)
                if (!base.isNullOrBlank() && !token.isNullOrBlank()) {
                    val connection = (URL("$base/revoke").openConnection() as HttpsURLConnection).apply {
                        requestMethod = "POST"
                        instanceFollowRedirects = false
                        connectTimeout = 3500
                        readTimeout = 3500
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                    connection.responseCode
                    connection.disconnect()
                }
            } catch (_: Exception) {
                // Local credentials are still cleared; use /fern companion revoke if the server is unreachable.
            }
            SecureTokenStore.clear(this)
            runOnUiThread {
                stopService(Intent(this, HudOverlayService::class.java))
                status.text = "Companion disconnected. Pair again to reconnect."
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
