package com.devxyz123.vpn

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanIntentResult
import com.journeyapps.barcodescanner.ScanOptions
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import java.io.BufferedReader
import java.io.StringReader
import java.net.InetAddress
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var backend: Backend
    private lateinit var statusText: TextView
    private lateinit var configInput: EditText
    private lateinit var dnsInput: EditText
    private lateinit var mtuInput: EditText
    private lateinit var keepaliveInput: EditText
    private lateinit var allowedSpinner: Spinner
    private lateinit var protocolSpinner: Spinner
    private lateinit var pingText: TextView
    private lateinit var ipText: TextView
    private lateinit var logText: TextView
    private lateinit var connectButton: Button
    private val protocolSections = mutableListOf<LinearLayout>()
    private val fields = mutableMapOf<String, EditText>()
    private var connected = false
    private var sshSession: Session? = null
    private var pendingSshConnect = false
    private var socksServer: java.net.ServerSocket? = null

    private val tunnel = object : Tunnel {
        override fun getName(): String = "devxyz123"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread {
                val wasConnected = connected
                connected = newState == Tunnel.State.UP
                statusText.text = if (connected) "● TERHUBUNG" else "● TERPUTUS"
                if (connected != wasConnected) {
                    addLog(if (connected) "VPN terhubung" else "VPN terputus")
                }
                connectButton.text = if (connected) "■ PUTUSKAN" else "▶ SAMBUNGKAN"
                if (connected) {
                    showConnectedNotification()
                    ipText.text = "IP VPN: mengecek..."
                    thread {
                        Thread.sleep(2000)
                        checkIp()
                    }
                } else {
                    hideNotification()
                    ipText.text = "IP VPN:\n—"
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = GoBackend(applicationContext)
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001)
        }
        val prefs = getSharedPreferences("devxyz123vpn", MODE_PRIVATE)

        fun rounded(fill: String, stroke: String, radius: Float = 40f): GradientDrawable {
            return GradientDrawable().apply {
                setColor(Color.parseColor(fill))
                setStroke(3, Color.parseColor(stroke))
                cornerRadius = radius
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            setBackgroundColor(Color.parseColor("#160B2E"))
        }
        fun label(text: String) = TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(Color.parseColor("#E9D5FF"))
            setPadding(0, 24, 0, 8)
        }
        fun field(key: String, hint: String, password: Boolean = false): EditText {
            val edit = EditText(this).apply {
                this.hint = hint
                if (password) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                setText("")
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#C4B5FD"))
                background = rounded("#2A1650", "#7C3AED", 24f)
                setPadding(28, 22, 28, 22)
            }
            fields[key] = edit
            return edit
        }

        val title = TextView(this).apply {
            text = "🛡 WARP+3 VPN"
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Secure • Fast • Private"
            textSize = 15f
            setTextColor(Color.parseColor("#D8B4FE"))
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 32)
        }
        statusText = TextView(this).apply {
            text = "● TERPUTUS"
            textSize = 20f
            setTextColor(Color.parseColor("#FF6B6B"))
            gravity = Gravity.CENTER
            background = rounded("#2A1650", "#FF6B6B", 60f)
            setPadding(0, 20, 0, 20)
        }
        protocolSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("WireGuard", "V2Ray VMess", "V2Ray VLESS", "Trojan", "SSH", "SlowDNS")
            )
            setSelection(prefs.getInt("protocol", 0))
        }
        configInput = EditText(this).apply {
            hint = "wireguard://..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 6
            gravity = Gravity.TOP
            setText("")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#C4B5FD"))
            background = rounded("#2A1650", "#7C3AED", 24f)
            setPadding(28, 22, 28, 22)
        }

        fun section(vararg views: View): LinearLayout {
            val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            views.forEach { layout.addView(it) }
            protocolSections.add(layout)
            return layout
        }

        val wireGuardSection = section(label("Link atau konfigurasi WireGuard"), configInput)
        val vmessSection = section(
            label("Server VMess"), field("vmess_server", "domainkamu.com"),
            label("Port"), field("vmess_port", "443"),
            label("UUID"), field("vmess_uuid", "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"),
            label("Path"), field("vmess_path", "/vmess"),
            label("SNI / Host"), field("vmess_sni", "domainkamu.com"),
            label("TLS (tls / kosong)"), field("vmess_tls", "tls")
        )
        val vlessSection = section(
            label("Server VLESS"), field("vless_server", "domainkamu.com"),
            label("Port"), field("vless_port", "443"),
            label("UUID"), field("vless_uuid", "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"),
            label("Path"), field("vless_path", "/vless"),
            label("SNI / Host"), field("vless_sni", "domainkamu.com"),
            label("TLS (tls / kosong)"), field("vless_tls", "tls")
        )
        val trojanSection = section(
            label("Server Trojan"), field("trojan_server", "domainkamu.com"),
            label("Port"), field("trojan_port", "443"),
            label("Password"), field("trojan_password", "password trojan", true),
            label("Path"), field("trojan_path", "/trojan"),
            label("SNI / Host"), field("trojan_sni", "domainkamu.com")
        )
        val sshSection = section(
            label("Server SSH"), field("ssh_server", "domainkamu.com"),
            label("Port SSH"), field("ssh_port", "443"),
            label("Username"), field("ssh_user", "username"),
            label("Password"), field("ssh_password", "password ssh", true),
            label("Payload"), field("ssh_payload", "GET / HTTP/1.1[crlf]Host: domainkamu.com[crlf][crlf]"),
            label("Proxy / Remote Proxy"), field("ssh_proxy", "domainkamu.com:443"),
            label("SNI"), field("ssh_sni", "domainkamu.com")
        )
        val slowDnsSection = section(
            label("Nameserver SlowDNS"), field("slowdns_ns", "ns.domainkamu.com"),
            label("Public Key SlowDNS"), field("slowdns_key", "public key slowdns"),
            label("DNS Server"), field("slowdns_dns", "1.1.1.1"),
            label("Server SSH untuk SlowDNS"), field("slowdns_ssh", "domainkamu.com:443"),
            label("Username SSH"), field("slowdns_user", "username"),
            label("Password SSH"), field("slowdns_password", "password ssh", true)
        )

        protocolSections.forEachIndexed { index, section ->
            section.visibility = if (index == 0) android.view.View.VISIBLE else android.view.View.GONE
        }
        protocolSpinner.setSelection(0)
        protocolSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                protocolSections.forEachIndexed { index, layout ->
                    layout.visibility = if (index == position) View.VISIBLE else View.GONE
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        connectButton = Button(this).apply {
            text = "▶ SAMBUNGKAN"
            textSize = 20f
            setTextColor(Color.WHITE)
            background = rounded("#9333EA", "#C084FC", 36f)
            setPadding(0, 28, 0, 28)
            setOnClickListener {
                if (connected) disconnect() else requestVpnPermission()
            }
        }
        val importButton = Button(this).apply {
            text = "Import File"
            setOnClickListener { importFile() }
        }
        val exportButton = Button(this).apply {
            text = "Export File"
            setOnClickListener { exportFile() }
        }
        val showQrButton = Button(this).apply {
            text = "Tampilkan QR Code"
            setOnClickListener { showQr() }
        }
        val scanQrButton = Button(this).apply {
            text = "Pindai QR Code"
            setOnClickListener { scanQr() }
        }
        val importQrButton = Button(this).apply {
            text = "Import QR dari Gambar"
            setOnClickListener { importQrImage() }
        }
        val pingButton = Button(this).apply {
            text = "Ping Server"
            setOnClickListener { pingServer() }
        }
        ipText = TextView(this).apply {
            text = "IP VPN:\n—"
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 16)
        }
        val checkIpButton = Button(this).apply {
            text = "⌕ Cek IP VPN"
            setTextColor(Color.WHITE)
            background = rounded("#9333EA", "#C084FC", 36f)
            setPadding(0, 24, 0, 24)
            setOnClickListener {
                ipText.text = "IP VPN: mengecek..."
                thread { checkIp() }
            }
        }
        pingText = TextView(this).apply {
            text = "Ping: belum dites"
            textSize = 15f
            setTextColor(Color.parseColor("#E9D5FF"))
            setPadding(0, 12, 0, 0)
        }
        dnsInput = EditText(this).apply {
            hint = "1.1.1.1"
            setText(prefs.getString("dns", "1.1.1.1"))
        }
        mtuInput = EditText(this).apply {
            hint = "1280"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.getString("mtu", "1280"))
        }
        keepaliveInput = EditText(this).apply {
            hint = "25"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.getString("keepalive", "25"))
        }
        allowedSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Semua trafik (IPv4 + IPv6)", "IPv4 saja", "IPv6 saja")
            )
            setSelection(prefs.getInt("allowed", 0))
        }
        val note = TextView(this).apply {
            text = "Catatan: file export dan QR code berisi PrivateKey, UUID, dan password. " +
                "Jangan bagikan ke siapa pun. WireGuard sudah bisa menyambung langsung, " +
                "protokol lain pengaturannya tersimpan dan mesinnya dipasang bertahap."
            textSize = 13f
            setTextColor(Color.parseColor("#E9D5FF"))
            setPadding(0, 24, 0, 0)
        }

        root.addView(title)
        root.addView(subtitle)
        val shield = TextView(this).apply {
            text = "🛡⚡"
            textSize = 90f
            gravity = Gravity.CENTER
            background = rounded("#2A1650", "#C084FC", 300f)
            setPadding(0, 40, 0, 40)
        }
        val shieldText = TextView(this).apply {
            text = "🛡⚡"
            textSize = 110f
            gravity = Gravity.CENTER
            setPadding(0, 30, 0, 10)
        }
        root.addView(shieldText)
        root.addView(statusText)
        root.addView(shield)
        root.addView(ipText)
        root.addView(checkIpButton)
        val configListTitle = TextView(this).apply {
            text = "Default"
            textSize = 16f
            setTextColor(Color.parseColor("#8AB4F8"))
            background = rounded("#1F2A44", "#1F2A44", 40f)
            setPadding(36, 16, 36, 16)
        }
        val configList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun refreshConfigList() {
            configList.removeAllViews()
            val saved = prefs.getStringSet("saved_configs", emptySet())?.toList()?.sorted() ?: emptyList()
            if (saved.isEmpty()) {
                configList.addView(TextView(this).apply {
                    text = "Belum ada konfigurasi tersimpan. Isi konfigurasi di bawah, lalu ketuk Simpan Konfigurasi."
                    setTextColor(Color.parseColor("#B0B0B0"))
                    setPadding(24, 24, 24, 24)
                })
            }
            saved.forEach { item ->
                val parts = item.split("|||")
                val name = parts.getOrNull(0) ?: "Konfigurasi"
                val proto = parts.getOrNull(1) ?: "WireGuard"
                val body = parts.getOrNull(2) ?: ""
                val endpoint = Regex("Endpoint\\s*=\\s*(\\S+)").find(body)?.groupValues?.get(1)
                    ?: Uri.parse(body).let { if (it.host != null) "${it.host}:${if (it.port == -1) 51820 else it.port}" else proto }
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded("#1E1E1E", "#333333", 28f)
                    setPadding(32, 24, 32, 24)
                    setOnClickListener {
                        configInput.setText(body)
                        protocolSpinner.setSelection(0)
                        Toast.makeText(this@MainActivity, "$name dipilih, ketuk SAMBUNGKAN", Toast.LENGTH_LONG).show()
                    }
                }
                card.addView(TextView(this).apply {
                    text = name
                    textSize = 18f
                    setTextColor(Color.WHITE)
                })
                card.addView(TextView(this).apply {
                    text = "$endpoint    (${proto.uppercase()})"
                    textSize = 14f
                    setTextColor(Color.parseColor("#B0B0B0"))
                })
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                actions.addView(Button(this).apply {
                    text = "Bagikan"
                    setOnClickListener {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, body)
                        }
                        startActivity(Intent.createChooser(share, "Bagikan konfigurasi"))
                    }
                })
                actions.addView(Button(this).apply {
                    text = "Edit"
                    setOnClickListener {
                        configInput.setText(body)
                        Toast.makeText(this@MainActivity, "Edit konfigurasi di bawah, lalu Simpan Konfigurasi", Toast.LENGTH_LONG).show()
                    }
                })
                actions.addView(Button(this).apply {
                    text = "Hapus"
                    setOnClickListener {
                        val set = prefs.getStringSet("saved_configs", emptySet())?.toMutableSet() ?: mutableSetOf()
                        set.remove(item)
                        prefs.edit().putStringSet("saved_configs", set).apply()
                        refreshConfigList()
                    }
                })
                card.addView(actions)
                configList.addView(card)
                configList.addView(TextView(this).apply { text = ""; textSize = 8f })
            }
        }
        val saveConfigButton = Button(this).apply {
            text = "+ Simpan Konfigurasi"
            setTextColor(Color.WHITE)
            background = rounded("#E53935", "#E53935", 40f)
            setPadding(0, 24, 0, 24)
            setOnClickListener {
                val body = currentText()
                if (body.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Isi konfigurasi dulu", Toast.LENGTH_LONG).show()
                } else {
                    val proto = protocolSpinner.selectedItem.toString()
                    val name = "$proto ${System.currentTimeMillis() % 10000}"
                    val set = prefs.getStringSet("saved_configs", emptySet())?.toMutableSet() ?: mutableSetOf()
                    set.add("$name|||$proto|||$body")
                    prefs.edit().putStringSet("saved_configs", set).apply()
                    refreshConfigList()
                    Toast.makeText(this@MainActivity, "Konfigurasi tersimpan", Toast.LENGTH_LONG).show()
                }
            }
        }
        val presetWireGuardButton = Button(this).apply {
            text = "▶ SAMBUNGKAN WARP+3"
            setTextColor(Color.WHITE)
            background = rounded("#9333EA", "#C084FC", 40f)
            setPadding(0, 28, 0, 28)
            setOnClickListener {
                protocolSpinner.setSelection(0)
                configInput.setText(PRESET_WIREGUARD_CONFIG)
                addLog("Preset WireGuard dimuat, menyambungkan...")
                requestVpnPermission()
            }
        }
        root.addView(presetWireGuardButton)
        refreshConfigList()
        protocolSpinner.visibility = android.view.View.GONE
        root.addView(protocolSpinner)
        root.addView(vmessSection)
        root.addView(vlessSection)
        root.addView(trojanSection)
        root.addView(sshSection)
        root.addView(slowDnsSection)
        root.addView(connectButton)
        root.addView(pingButton)
        root.addView(pingText)
        root.addView(label("Log Koneksi"))
        logText = TextView(this).apply {
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#E9D5FF"))
            background = rounded("#2A1650", "#7C3AED", 24f)
            setPadding(28, 22, 28, 22)
        }
        root.addView(logText)
        val clearLogButton = Button(this).apply {
            text = "Bersihkan Log"
            setOnClickListener { logText.text = "" }
        }
        root.addView(clearLogButton)
        root.addView(note)
        setContentView(ScrollView(this).apply { addView(root) })

        protocolSections.forEachIndexed { index, layout ->
            layout.visibility = if (index == protocolSpinner.selectedItemPosition) View.VISIBLE else View.GONE
        }
    }

    private fun currentText(): String {
        saveSettings()
        return if (protocolSpinner.selectedItemPosition == 0) {
            configInput.text.toString().trim()
        } else {
            val name = protocolSpinner.selectedItem.toString()
            val lines = mutableListOf("Protokol: $name")
            fields.forEach { (key, edit) ->
                val value = edit.text.toString().trim()
                if (value.isNotEmpty()) lines.add("$key = $value")
            }
            lines.joinToString("\n")
        }
    }

    private fun applyImportedText(text: String) {
        val trimmed = text.trim()
        when {
            trimmed.startsWith("wireguard://") || trimmed.contains("[Interface]") -> {
                protocolSpinner.setSelection(0)
                configInput.setText(trimmed)
            }
            trimmed.startsWith("vmess://") -> {
                protocolSpinner.setSelection(1)
                fields["vmess_server"]?.setText(trimmed)
            }
            trimmed.startsWith("vless://") -> {
                protocolSpinner.setSelection(2)
                fields["vless_server"]?.setText(trimmed)
            }
            trimmed.startsWith("trojan://") -> {
                protocolSpinner.setSelection(3)
                fields["trojan_server"]?.setText(trimmed)
            }
            else -> {
                configInput.setText(trimmed)
            }
        }
        saveSettings()
        Toast.makeText(this, "Import berhasil", Toast.LENGTH_LONG).show()
    }

    private fun importFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, 3001)
    }

    private fun exportFile() {
        val text = currentText()
        if (text.isEmpty()) {
            Toast.makeText(this, "Belum ada konfigurasi untuk diexport", Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "devxyz123-vpn.txt")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, 3002)
    }

    private fun showQr() {
        val text = currentText()
        if (text.isEmpty()) {
            Toast.makeText(this, "Belum ada konfigurasi untuk QR code", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 900, 900)
            val bitmap = android.graphics.Bitmap.createBitmap(
                matrix.width, matrix.height, android.graphics.Bitmap.Config.RGB_565
            )
            for (x in 0 until matrix.width) {
                for (y in 0 until matrix.height) {
                    bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                }
            }
            val image = ImageView(this).apply { setImageBitmap(bitmap) }
            AlertDialog.Builder(this)
                .setTitle("QR Code WARP+3 VPN")
                .setMessage("QR ini berisi kunci rahasia, jangan bagikan ke siapa pun.")
                .setView(image)
                .setPositiveButton("Tutup", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal membuat QR: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun scanQr() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Arahkan kamera ke QR code konfigurasi")
            setBeepEnabled(true)
            setOrientationLocked(false)
        }
        val intent = ScanContract().createIntent(this, options)
        @Suppress("DEPRECATION")
        startActivityForResult(intent, 3003)
    }

    private fun importQrImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, 3004)
    }

    private fun decodeQrImage(uri: Uri) {
        thread {
            try {
                val input = contentResolver.openInputStream(uri)
                val bitmap = BitmapFactory.decodeStream(input)
                input?.close()
                val width = bitmap.width
                val height = bitmap.height
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                val source = RGBLuminanceSource(width, height, pixels)
                val result = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)))
                runOnUiThread { applyImportedText(result.text) }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "QR tidak terbaca: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun saveSettings() {
        val editor = getSharedPreferences("devxyz123vpn", MODE_PRIVATE).edit()
        editor.putString("config", configInput.text.toString().trim())
        editor.putString("dns", dnsInput.text.toString().trim())
        editor.putString("mtu", mtuInput.text.toString().trim())
        editor.putString("keepalive", keepaliveInput.text.toString().trim())
        editor.putInt("allowed", allowedSpinner.selectedItemPosition)
        editor.putInt("protocol", protocolSpinner.selectedItemPosition)
        fields.forEach { (key, edit) -> editor.putString(key, edit.text.toString().trim()) }
        editor.apply()
    }

    private fun allowedIps(): String = when (allowedSpinner.selectedItemPosition) {
        1 -> "0.0.0.0/0"
        2 -> "::/0"
        else -> "0.0.0.0/0, ::/0"
    }

    private fun serverHost(): String? {
        val text = configInput.text.toString().trim()
        return when (protocolSpinner.selectedItemPosition) {
            1 -> fields["vmess_server"]?.text?.toString()?.trim()
            2 -> fields["vless_server"]?.text?.toString()?.trim()
            3 -> fields["trojan_server"]?.text?.toString()?.trim()
            4 -> fields["ssh_server"]?.text?.toString()?.trim()
            5 -> fields["slowdns_ns"]?.text?.toString()?.trim()
            else -> if (text.startsWith("wireguard://")) {
                Uri.parse(text).host
            } else {
                Regex("Endpoint\\s*=\\s*([^:\\s]+)").find(text)?.groupValues?.get(1)
            }
        }
    }

    private fun pingServer() {
        saveSettings()
        val host = serverHost()
        if (host.isNullOrEmpty()) {
            pingText.text = "Ping: server belum diisi"
            return
        }
        pingText.text = "Ping: menguji $host..."
        thread {
            try {
                val start = System.currentTimeMillis()
                val address = InetAddress.getByName(host)
                val reachable = address.isReachable(3000)
                val time = System.currentTimeMillis() - start
                runOnUiThread {
                    pingText.text = if (reachable) {
                        "Ping: $host (${address.hostAddress}) $time ms"
                    } else {
                        "Ping: $host tidak menjawab ping, server tetap bisa jalan"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { pingText.text = "Ping: gagal, ${e.message}" }
            }
        }
    }

    private fun addLog(message: String) {
        runOnUiThread {
            if (::logText.isInitialized) {
                val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                    .format(java.util.Date())
                logText.text = "[$time] $message\n" + logText.text.toString()
            }
        }
    }

    private fun checkIp() {
        val urls = listOf(
            "https://api.ipify.org?format=json",
            "https://ipapi.co/json/",
            "https://ipwho.is/"
        )
        var lastError = ""
        for (url in urls) {
            try {
                val connection = URL(url).openConnection()
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.setRequestProperty("User-Agent", "DevXYZ123VPN")
                val json = connection.getInputStream().bufferedReader().readText()
                fun value(key: String): String =
                    Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1) ?: "-"
                val ip = value("ip")
                if (ip == "-") continue
                val country = value("country_name").let { if (it == "-") value("country") else it }
                val city = value("city")
                val isp = value("org").let { if (it == "-") value("isp") else it }
                runOnUiThread {
                    val place = listOf(city, country).filter { it != "-" && it.isNotEmpty() }.joinToString(", ")
                    val provider = if (isp != "-") isp else ""
                    ipText.text = "IP VPN:\n$ip" +
                        (if (place.isNotEmpty()) "\n$place" else "") +
                        (if (provider.isNotEmpty()) "\n$provider" else "")
                }
                return
            } catch (e: Exception) {
                lastError = e.message ?: "gagal"
            }
        }
        runOnUiThread {
            ipText.text = "IP VPN: gagal dicek, $lastError"
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "devxyz123_vpn",
                "WARP+3 VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Status koneksi WARP+3 VPN" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun showConnectedNotification() {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, "devxyz123_vpn")
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("WARP+3 VPN Terhubung")
            .setContentText("VPN aktif, koneksi kamu terlindungi")
            .setOngoing(true)
            .setContentIntent(openApp)
            .build()
        getSystemService(NotificationManager::class.java).notify(1001, notification)
    }

    private fun hideNotification() {
        getSystemService(NotificationManager::class.java).cancel(1001)
    }

    private fun requestVpnPermission() {
        saveSettings()
        if (protocolSpinner.selectedItemPosition == 4) {
            val vpnIntent = android.net.VpnService.prepare(this)
            if (vpnIntent != null) {
                pendingSshConnect = true
                startActivityForResult(vpnIntent, 2002)
            } else {
                connectSsh()
            }
            return
        }
        if (protocolSpinner.selectedItemPosition != 0) {
            val name = protocolSpinner.selectedItem.toString()
            statusText.text = "● Pengaturan $name tersimpan"
            Toast.makeText(
                this,
                "Pengaturan $name tersimpan. Mesin $name belum terpasang, yang sudah bisa menyambung baru WireGuard.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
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
        when (requestCode) {
            1001 -> {
                if (resultCode == RESULT_OK) connect()
                else Toast.makeText(this, "Izin VPN ditolak", Toast.LENGTH_LONG).show()
            }
            3001 -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    thread {
                        try {
                            val text = contentResolver.openInputStream(uri)
                                ?.bufferedReader()?.readText().orEmpty()
                            runOnUiThread { applyImportedText(text) }
                        } catch (e: Exception) {
                            runOnUiThread {
                                Toast.makeText(this, "Import gagal: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
            3002 -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    thread {
                        try {
                            contentResolver.openOutputStream(uri)?.use {
                                it.write(currentText().toByteArray())
                            }
                            runOnUiThread {
                                Toast.makeText(this, "Export berhasil", Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Exception) {
                            runOnUiThread {
                                Toast.makeText(this, "Export gagal: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
            3003 -> {
                val result: ScanIntentResult = ScanContract().parseResult(resultCode, data)
                if (result.contents != null) applyImportedText(result.contents)
            }
            3004 -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) decodeQrImage(uri)
            }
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
        val host = uri.host ?: throw IllegalArgumentException("Server tidak ditemukan di link")
        val port = if (uri.port == -1) 51820 else uri.port
        return """
            [Interface]
            PrivateKey = $privateKey
            Address = $address
            DNS = ${dnsInput.text.toString().trim().ifEmpty { "1.1.1.1" }}
            MTU = ${mtuInput.text.toString().trim().ifEmpty { "1280" }}

            [Peer]
            PublicKey = $publicKey
            Endpoint = $host:$port
            AllowedIPs = ${allowedIps()}
            PersistentKeepalive = ${keepaliveInput.text.toString().trim().ifEmpty { "25" }}
        """.trimIndent()
    }

    private fun applySettings(config: String): String {
        var result = config
        result = result.replace(
            Regex("(?m)^DNS\\s*=.*$"),
            "DNS = ${dnsInput.text.toString().trim().ifEmpty { "1.1.1.1" }}"
        )
        result = result.replace(
            Regex("(?m)^MTU\\s*=.*$"),
            "MTU = ${mtuInput.text.toString().trim().ifEmpty { "1280" }}"
        )
        result = result.replace(
            Regex("(?m)^AllowedIPs\\s*=.*$"),
            "AllowedIPs = ${allowedIps()}"
        )
        result = result.replace(
            Regex("(?m)^PersistentKeepalive\\s*=.*$"),
            "PersistentKeepalive = ${keepaliveInput.text.toString().trim().ifEmpty { "25" }}"
        )
        return result
    }

    private fun connect() {
        val text = configInput.text.toString().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, "Tempel link wireguard:// dulu", Toast.LENGTH_LONG).show()
            return
        }
        saveSettings()
        statusText.text = "● MENYAMBUNGKAN..."
        addLog("Menyambungkan WireGuard...")
        thread {
            try {
                val configText = if (text.startsWith("wireguard://")) {
                    linkToConfig(text)
                } else {
                    applySettings(text)
                }
                val config = Config.parse(BufferedReader(StringReader(configText)))
                backend.setState(tunnel, Tunnel.State.UP, config)
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "● GAGAL"
                    addLog("Gagal: ${e.message}")
                    Toast.makeText(this, "Gagal: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun startSocksServer(session: Session) {
        thread {
            try {
                if (socksServer != null && !socksServer!!.isClosed) {
                    addLog("Proxy SOCKS5 lokal 127.0.0.1:1080 sudah aktif")
                    return@thread
                }
                val server = java.net.ServerSocket()
                server.reuseAddress = true
                server.bind(java.net.InetSocketAddress("127.0.0.1", 1080), 50)
                socksServer = server
                while (session.isConnected && !server.isClosed) {
                    val client = server.accept()
                    thread { handleSocksClient(session, client) }
                }
            } catch (e: Exception) {
                addLog("Proxy SOCKS5 berhenti: ${e.message}")
            }
        }
    }

    private fun handleSocksClient(session: Session, client: java.net.Socket) {
        try {
            val input = client.getInputStream()
            val output = client.getOutputStream()
            val version = input.read()
            val methods = input.read()
            repeat(methods) { input.read() }
            output.write(byteArrayOf(5, 0))
            output.flush()
            input.read()
            val command = input.read()
            input.read()
            val addressType = input.read()
            val host = when (addressType) {
                1 -> {
                    val bytes = ByteArray(4)
                    input.read(bytes)
                    bytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
                }
                3 -> {
                    val length = input.read()
                    val bytes = ByteArray(length)
                    input.read(bytes)
                    String(bytes)
                }
                else -> {
                    val bytes = ByteArray(16)
                    input.read(bytes)
                    java.net.InetAddress.getByAddress(bytes).hostAddress ?: ""
                }
            }
            val port = (input.read() shl 8) or input.read()
            if (command != 1) {
                output.write(byteArrayOf(5, 7, 0, 1, 0, 0, 0, 0, 0, 0))
                output.flush()
                client.close()
                return
            }
            val channel = session.openChannel("direct-tcpip") as com.jcraft.jsch.ChannelDirectTCPIP
            channel.setHost(host)
            channel.setPort(port)
            channel.setOrgIPAddress("127.0.0.1")
            channel.setOrgPort(client.port)
            val channelInput = channel.inputStream
            val channelOutput = channel.outputStream
            channel.connect(10000)
            output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            output.flush()
            thread {
                try {
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        channelOutput.write(buffer, 0, count)
                        channelOutput.flush()
                    }
                } catch (_: Exception) {}
                try { channel.disconnect() } catch (_: Exception) {}
            }
            val buffer = ByteArray(8192)
            while (true) {
                val count = channelInput.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                output.flush()
            }
            channel.disconnect()
            client.close()
        } catch (e: Exception) {
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun connectSsh() {
        val host = fields["ssh_server"]?.text?.toString()?.trim().orEmpty()
        val port = fields["ssh_port"]?.text?.toString()?.trim()?.toIntOrNull() ?: 443
        val user = fields["ssh_user"]?.text?.toString()?.trim().orEmpty()
        val password = fields["ssh_password"]?.text?.toString().orEmpty()
        if (host.isEmpty() || user.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Isi server, username, dan password SSH dulu", Toast.LENGTH_LONG).show()
            return
        }
        statusText.text = "● MENYAMBUNGKAN SSH..."
        addLog("Menyambungkan SSH ke $host:$port sebagai $user...")
        thread {
            try {
                val sni = fields["ssh_sni"]?.text?.toString()?.trim().orEmpty()
                val useTls = sni.isNotEmpty() || port == 443
                val session = JSch().getSession(user, host, port)
                if (useTls) {
                    val serverName = if (sni.isNotEmpty()) sni else host
                    session.setSocketFactory(object : com.jcraft.jsch.SocketFactory {
                        override fun createSocket(hostName: String, portNumber: Int): java.net.Socket {
                            val factory = javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory
                            val socket = factory.createSocket() as javax.net.ssl.SSLSocket
                            socket.connect(java.net.InetSocketAddress(hostName, portNumber), 15000)
                            val params = socket.sslParameters
                            params.serverNames = listOf(javax.net.ssl.SNIHostName(serverName))
                            socket.sslParameters = params
                            socket.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                            socket.startHandshake()
                            addLog("TLS terhubung, SNI $serverName, protokol ${socket.session.protocol}")
                            return socket
                        }
                        override fun getInputStream(socket: java.net.Socket) = socket.getInputStream()
                        override fun getOutputStream(socket: java.net.Socket) = socket.getOutputStream()
                    })
                    addLog("Menyambungkan SSH lewat TLS SSL 1.3 ke $host:$port, SNI $serverName")
                }
                val payload = fields["ssh_payload"]?.text?.toString()?.trim().orEmpty()
                val proxy = fields["ssh_proxy"]?.text?.toString()?.trim().orEmpty()
                if (!useTls && payload.isNotEmpty()) {
                    session.setSocketFactory(object : com.jcraft.jsch.SocketFactory {
                        override fun createSocket(hostName: String, portNumber: Int): java.net.Socket {
                            val proxyParts = proxy.split(":")
                            val proxyHost = if (proxyParts.size == 2) proxyParts[0] else hostName
                            val proxyPort = if (proxyParts.size == 2) proxyParts[1].toIntOrNull() ?: portNumber else portNumber
                            val socket = java.net.Socket()
                            socket.connect(java.net.InetSocketAddress(proxyHost, proxyPort), 15000)
                            val payloadText = payload
                                .replace("[crlf]", "\r\n")
                                .replace("[lf]", "\n")
                                .replace("[cr]", "\r")
                                .replace("[host_port]", "$hostName:$portNumber")
                                .replace("[host]", hostName)
                                .replace("[port]", portNumber.toString())
                            socket.getOutputStream().write(payloadText.toByteArray())
                            socket.getOutputStream().flush()
                            addLog("Payload terkirim ke $proxyHost:$proxyPort")
                            val response = StringBuilder()
                            val buffer = ByteArray(1024)
                            socket.soTimeout = 5000
                            try {
                                while (!response.contains("\r\n\r\n") && response.length < 8192) {
                                    val count = socket.getInputStream().read(buffer)
                                    if (count < 0) break
                                    response.append(String(buffer, 0, count))
                                }
                            } catch (_: Exception) {}
                            socket.soTimeout = 0
                            addLog("Respons payload: ${response.lineSequence().firstOrNull() ?: "tidak ada"}")
                            return socket
                        }
                        override fun getInputStream(socket: java.net.Socket) = socket.getInputStream()
                        override fun getOutputStream(socket: java.net.Socket) = socket.getOutputStream()
                    })
                    addLog("Mode payload direct aktif")
                }
                session.setPassword(password)
                session.setConfig("StrictHostKeyChecking", "no")
                session.setConfig("PreferredAuthentications", "password")
                session.connect(15000)
                startSocksServer(session)
                sshSession = session
                connected = true
                runOnUiThread {
                    statusText.text = "● TERHUBUNG SSH"
                    addLog("SSH terhubung, proxy SOCKS5 lokal 127.0.0.1:1080 aktif")
                    connectButton.text = "■ PUTUSKAN"
                    showConnectedNotification()
                    startService(Intent(this, SocksVpnService::class.java))
                    ipText.text = "SSH terhubung ke $host:$port\nProxy SOCKS5 lokal 127.0.0.1:1080"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "● GAGAL SSH"
                    addLog("SSH gagal: ${e.message}")
                    Toast.makeText(this, "SSH gagal: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun disconnect() {
        if (sshSession != null) {
            thread {
                try { sshSession?.disconnect() } catch (_: Exception) {}
                try { socksServer?.close() } catch (_: Exception) {}
                try {
                    startService(Intent(this, SocksVpnService::class.java).apply { action = "STOP" })
                } catch (_: Exception) {}
                socksServer = null
                sshSession = null
                connected = false
                runOnUiThread {
                    statusText.text = "● TERPUTUS"
                    connectButton.text = "▶ SAMBUNGKAN"
                    hideNotification()
                    ipText.text = "IP VPN:\n—"
                }
            }
            return
        }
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
    companion object {
        private const val PRESET_WIREGUARD_CONFIG = """wireguard://0MUG9HCB1%2FBpGld9sPul9hiOcoaL6rySZ6jV9%2FZmJ3I%3D@188.114.96.1:2408?address=172.16.0.2%2F32%2C2606%3A4700%3A110%3A859b%3A1a24%3Aba09%3A3ab7%3A78c9%2F128&publickey=bmXOC%2BF1FxEMF9dyiK2H5%2F1SUtzH0JuVo51h2wPfgyo%3D&privatekey=0MUG9HCB1%2FBpGld9sPul9hiOcoaL6rySZ6jV9%2FZmJ3I%3D#%F0%9F%94%A5%E2%98%81%EF%B8%8F%20WARP%2B%202"""
    }
}
