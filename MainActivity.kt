package com.devxyz123.vpn

import android.app.Activity
import android.content.Intent
import android.net.Uri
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
            text = "Tempel link wireguard:// atau konfigurasi WireGuard, lalu sambungkan."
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
            hint = "wireguard://..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 8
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
            text = "Catatan: link dan konfigurasi berisi PrivateKey, jangan bagikan ke siapa pun."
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

    private fun linkToConfig(link: String): String {
        val uri = Uri.parse(link)
        val privateKey = uri.getQueryParameter("privatekey")
            ?: uri.userInfo
            ?: throw IllegalArgumentException("PrivateKey tidak ditemukan di link")
        val publicKey = uri.getQueryParameter("publickey")
            ?: throw IllegalArgumentException("PublicKey tidak ditemukan di link")
        val address = uri.getQueryParameter("address") ?: "172.16.0.2/32"
        val dns = uri.getQueryParameter("dns") ?: "1.1.1.1"
        val mtu = uri.getQueryParameter("mtu") ?: "1280"
        val allowedIps = uri.getQueryParameter("allowedips") ?: "0.0.0.0/0, ::/0"
        val host = uri.host ?: throw IllegalArgumentException("Server tidak ditemukan di link")
        val port = if (uri.port == -1) 51820 else uri.port
        return """
            [Interface]
            PrivateKey = $privateKey
            Address = $address
            DNS = $dns
            MTU = $mtu

            [Peer]
            PublicKey = $publicKey
            Endpoint = $host:$port
            AllowedIPs = $allowedIps
            PersistentKeepalive = 25
        """.trimIndent()
    }

    private fun connect() {
        val text = configInput.text.toString().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, "Tempel link wireguard:// dulu", Toast.LENGTH_LONG).show()
            return
        }
        getSharedPreferences("devxyz123vpn", MODE_PRIVATE)
            .edit().putString("config", text).apply()
        statusText.text = "Status: Menyambungkan..."
        thread {
            try {
                val configText = if (text.startsWith("wireguard://")) linkToConfig(text) else text
                val config = Config.parse(BufferedReader(StringReader(configText)))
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
