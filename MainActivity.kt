package com.devxyz123.vpn

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.BufferedReader
import java.io.StringReader
import kotlin.concurrent.thread

/**
 * DevXYZ123 VPN
 * Aplikasi VPN Android berbasis mesin WireGuard resmi.
 * Pengguna menempel konfigurasi WireGuard (.conf) dari VPS sendiri,
 * lalu menekan Sambungkan. Android akan meminta izin VPN.
 */
class MainActivity : Activity() {

    private lateinit var backend: Backend
    private lateinit var statusText: TextView
    private lateinit var configInput: EditText
    private lateinit var connectButton: Button
    private var connected = false

    private val tunnel = object : Tunnel {
        override fun getName(): String = "devxyz123"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread {
                connected = newState == Tunnel.State.UP
                statusText.text = if (connected) "Status: TERHUBUNG" else "Status: Terputus"
                connectButton.text = if (connected) "Putuskan" else "Sambungkan"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = GoBackend(applicationContext)

        val prefs = getSharedPreferences("devxyz123vpn", MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "DevXYZ123 VPN"
            textSize = 28f
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Tempel konfigurasi WireGuard dari VPS kamu, lalu sambungkan."
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 32)
        }
        statusText = TextView(this).apply {
            text = "Status: Terputus"
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        configInput = EditText(this).apply {
            hint = "[Interface]\nPrivateKey = ...\nAddress = 10.0.0.2/32\nDNS = 1.1.1.1\n\n[Peer]\nPublicKey = ...\nEndpoint = domainkamu.com:51820\nAllowedIPs = 0.0.0.0/0"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 10
            gravity = Gravity.TOP
            setText(prefs.getString("config", ""))
        }
        connectButton = Button(this).apply {
            text = "Sambungkan"
            textSize = 18f
            setOnClickListener {
                if (connected) disconnect() else requestVpnPermission()
            }
        }
        val note = TextView(this).apply {
            text = "Catatan: konfigurasi berisi PrivateKey, jangan bagikan ke siapa pun. " +
                "VPN ini memakai server VPS kamu sendiri, bukan server gratis."
            textSize = 13f
            setPadding(0, 24, 0, 0)
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(statusText)
        root.addView(configInput)
        root.addView(connectButton)
        root.addView(note)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun requestVpnPermission() {
        val intent = VpnService.prepare(this)
        if (intent != null) {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, 1001)
        } else {
            connect()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1001 && resultCode == RESULT_OK) {
            connect()
        } else if (requestCode == 1001) {
            Toast.makeText(this, "Izin VPN ditolak", Toast.LENGTH_LONG).show()
        }
    }

    private fun connect() {
        val text = configInput.text.toString().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, "Tempel konfigurasi WireGuard dulu", Toast.LENGTH_LONG).show()
            return
        }
        getSharedPreferences("devxyz123vpn", MODE_PRIVATE)
            .edit().putString("config", text).apply()
        statusText.text = "Status: Menyambungkan..."
        thread {
            try {
                val config = Config.parse(BufferedReader(StringReader(text)))
                backend.setState(tunnel, Tunnel.State.UP, config)
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "Status: Gagal"
                    Toast.makeText(this, "Gagal: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun disconnect() {
        thread {
            try {
                backend.setState(tunnel, Tunnel.State.DOWN, null)
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Gagal memutuskan: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
