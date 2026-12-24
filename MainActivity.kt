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
import java.io.BufferedReader
import java.io.StringReader
import java.net.InetAddress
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
    private lateinit var connectButton: Button
    private val protocolSections = mutableListOf<LinearLayout>()
    private val fields = mutableMapOf<String, EditText>()
    private var connected = false

    private val tunnel = object : Tunnel {
        override fun getName(): String = "devxyz123"
        override fun onStateChange(newState: Tunnel.State) {
            runOnUiThread {
                connected = newState == Tunnel.State.UP
                statusText.text = if (connected) "Status: TERHUBUNG" else "Status: Terputus"
                connectButton.text = if (connected) "Putuskan" else "Sambungkan"
                if (connected) showConnectedNotification() else hideNotification()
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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        fun label(text: String) = TextView(this).apply {
            this.text = text
            textSize = 15f
            setPadding(0, 24, 0, 8)
        }
        fun field(key: String, hint: String, password: Boolean = false): EditText {
            val edit = EditText(this).apply {
                this.hint = hint
                if (password) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
