package com.umut.smartroof

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.method.ScrollingMovementMethod
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var btAdapter: BluetoothAdapter? = null
    private var btSocket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null
    private var inputStream: InputStream? = null
    @Volatile private var isConnected = false

    private lateinit var tvBtStatus: TextView
    private lateinit var tvPirStatus: TextView
    private lateinit var tvSwitchStatus: TextView
    private lateinit var tvLog: TextView
    private lateinit var btnModeAuto: Button
    private lateinit var btnModeManual: Button
    private lateinit var btnTabControl: Button
    private lateinit var btnTabCamera: Button
    private lateinit var layoutControl: View
    private lateinit var layoutCamera: View
    private lateinit var webCamera: WebView
    private lateinit var tvCameraPlaceholder: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btAdapter = BluetoothAdapter.getDefaultAdapter()

        tvBtStatus = findViewById(R.id.tvBtStatus)
        tvPirStatus = findViewById(R.id.tvPirStatus)
        tvSwitchStatus = findViewById(R.id.tvSwitchStatus)
        tvLog = findViewById(R.id.tvLog)
        tvLog.movementMethod = ScrollingMovementMethod()

        btnModeAuto = findViewById(R.id.btnModeAuto)
        btnModeManual = findViewById(R.id.btnModeManual)
        btnTabControl = findViewById(R.id.btnTabControl)
        btnTabCamera = findViewById(R.id.btnTabCamera)
        layoutControl = findViewById(R.id.layoutControl)
        layoutCamera = findViewById(R.id.layoutCamera)
        webCamera = findViewById(R.id.webCamera)
        tvCameraPlaceholder = findViewById(R.id.tvCameraPlaceholder)

        webCamera.settings.javaScriptEnabled = true
        webCamera.webViewClient = WebViewClient()

        // Sekme Geçişleri
        btnTabControl.setOnClickListener {
            layoutControl.visibility = View.VISIBLE
            layoutCamera.visibility = View.GONE
            btnTabControl.setBackgroundColor(Color.parseColor("#1E1B7A"))
            btnTabControl.setTextColor(Color.WHITE)
            btnTabCamera.setBackgroundColor(Color.parseColor("#CBD5E1"))
            btnTabCamera.setTextColor(Color.parseColor("#0F172A"))
        }

        btnTabCamera.setOnClickListener {
            layoutControl.visibility = View.GONE
            layoutCamera.visibility = View.VISIBLE
            btnTabCamera.setBackgroundColor(Color.parseColor("#1E1B7A"))
            btnTabCamera.setTextColor(Color.WHITE)
            btnTabControl.setBackgroundColor(Color.parseColor("#CBD5E1"))
            btnTabControl.setTextColor(Color.parseColor("#0F172A"))
        }

        // Bluetooth Bağlantı
        findViewById<Button>(R.id.btnConnect).setOnClickListener { checkPermissionAndShowDevices() }
        findViewById<Button>(R.id.btnDisconnect).setOnClickListener { disconnectBluetooth() }

        // Mod Seçimi
        btnModeAuto.setOnClickListener {
            sendCommand("AUTO\n", "Mod: Otomatik")
            btnModeAuto.setBackgroundColor(Color.parseColor("#16A34A"))
            btnModeManual.setBackgroundColor(Color.parseColor("#94A3B8"))
        }
        btnModeManual.setOnClickListener {
            sendCommand("MANUAL\n", "Mod: Manuel")
            btnModeManual.setBackgroundColor(Color.parseColor("#1E1B7A"))
            btnModeAuto.setBackgroundColor(Color.parseColor("#94A3B8"))
        }

        // Mekanizma Kontrolleri
        findViewById<Button>(R.id.btnStart).setOnClickListener { sendCommand("START\n", "Motor başlatıldı") }
        findViewById<Button>(R.id.btnStop).setOnClickListener { sendCommand("STOP\n", "Motor durduruldu") }
        findViewById<Button>(R.id.btnReverse).setOnClickListener { sendCommand("REV\n", "Yön değiştirildi") }

        // Kamera Sekmesi Hızlı Kontroller
        findViewById<Button>(R.id.btnCamStart).setOnClickListener { sendCommand("START\n", "Kamera ekranından motor başlatıldı") }
        findViewById<Button>(R.id.btnCamStop).setOnClickListener { sendCommand("STOP\n", "Kamera ekranından motor durduruldu") }
        findViewById<Button>(R.id.btnOpenCamera).setOnClickListener {
            val url = findViewById<EditText>(R.id.etCameraUrl).text.toString().trim()
            if (url.startsWith("http://") || url.startsWith("https://")) {
                tvCameraPlaceholder.visibility = View.GONE
                webCamera.visibility = View.VISIBLE
                webCamera.loadUrl(url)
                addLog("Kamera açıldı: $url")
            } else {
                Toast.makeText(this, "Geçerli bir http:// kamera adresi girin", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnClearLog).setOnClickListener {
            tvLog.text = ""
        }
    }

    private fun checkPermissionAndShowDevices() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN), 100)
                return
            }
        }
        showPairedDevices()
    }

    @SuppressLint("MissingPermission")
    private fun showPairedDevices() {
        val paired: Set<BluetoothDevice>? = btAdapter?.bondedDevices
        if (paired.isNullOrEmpty()) {
            Toast.makeText(this, "Önce telefon ayarlarından HC-05'i eşleştirin.", Toast.LENGTH_LONG).show()
            return
        }
        val list = paired.toList()
        val names = list.map { "${it.name} (${it.address})" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("HC-05 Cihazı Seç")
            .setItems(names) { _, which -> connectToDevice(list[which]) }
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun connectToDevice(device: BluetoothDevice) {
        addLog("${device.name} bağlanıyor...")
        Thread {
            try {
                btSocket = device.createRfcommSocketToServiceRecord(sppUuid)
                btSocket?.connect()
                outputStream = btSocket?.outputStream
                inputStream = btSocket?.inputStream
                isConnected = true

                runOnUiThread {
                    tvBtStatus.text = "Bağlı"
                    tvBtStatus.setBackgroundColor(Color.parseColor("#16A34A"))
                    addLog("Bağlantı başarılı: ${device.name}")
                }
                listenForData()
            } catch (e: Exception) {
                runOnUiThread {
                    addLog("Bağlantı hatası: ${e.message}")
                    disconnectBluetooth()
                }
            }
        }.start()
    }

    private fun listenForData() {
        val buffer = ByteArray(1024)
        val sb = StringBuilder()
        while (isConnected) {
            try {
                val bytes = inputStream?.read(buffer) ?: break
                if (bytes > 0) {
                    sb.append(String(buffer, 0, bytes))
                    while (sb.contains("\n")) {
                        val idx = sb.indexOf("\n")
                        val line = sb.substring(0, idx).trim()
                        sb.delete(0, idx + 1)
                        if (line.isNotEmpty()) {
                            runOnUiThread { handleIncomingLine(line) }
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { disconnectBluetooth() }
                break
            }
        }
    }

    private fun handleIncomingLine(line: String) {
        when {
            line.contains("PIR:1") -> {
                tvPirStatus.text = "PIR Hareket Sensörü: HAREKET ALGILANDI"
                tvPirStatus.setBackgroundColor(Color.parseColor("#FEE2E2"))
                addLog("PIR: Hareket algılandı, motor durduruldu.")
            }
            line.contains("PIR:0") -> {
                tvPirStatus.text = "PIR Hareket Sensörü: Hareket Yok"
                tvPirStatus.setBackgroundColor(Color.parseColor("#DCFCE7"))
            }
            line.contains("SW:X+") -> {
                tvSwitchStatus.text = "Limit Switch (X+/X-): X+ Tetiklendi"
                tvSwitchStatus.setBackgroundColor(Color.parseColor("#FEF3C7"))
                addLog("Switch X+ tetiklendi.")
            }
            line.contains("SW:X-") -> {
                tvSwitchStatus.text = "Limit Switch (X+/X-): X- Tetiklendi"
                tvSwitchStatus.setBackgroundColor(Color.parseColor("#FEF3C7"))
                addLog("Switch X- tetiklendi.")
            }
            line.contains("SW:0") -> {
                tvSwitchStatus.text = "Limit Switch (X+/X-): Beklemede"
                tvSwitchStatus.setBackgroundColor(Color.parseColor("#E2E8F0"))
            }
            else -> addLog("Arduino: $line")
        }
    }

    private fun sendCommand(cmd: String, logMsg: String) {
        if (!isConnected || outputStream == null) {
            Toast.makeText(this, "Önce HC-05 bağlantısı yapın", Toast.LENGTH_SHORT).show()
            return
        }
        Thread {
            try {
                outputStream?.write(cmd.toByteArray())
                outputStream?.flush()
                runOnUiThread { addLog(logMsg) }
            } catch (e: Exception) {
                runOnUiThread { addLog("Gönderme hatası: ${e.message}") }
            }
        }.start()
    }

    private fun disconnectBluetooth() {
        isConnected = false
        try {
            btSocket?.close()
        } catch (_: Exception) {}
        tvBtStatus.text = "Bağlı Değil"
        tvBtStatus.setBackgroundColor(Color.parseColor("#DC2626"))
        addLog("Bağlantı kesildi.")
    }

    private fun addLog(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        tvLog.append("[$time] $message\n")
        val scrollAmount = tvLog.layout?.let {
            it.getLineTop(tvLog.lineCount) - tvLog.height
        } ?: 0
        if (scrollAmount > 0) tvLog.scrollTo(0, scrollAmount)
    }

    override fun onDestroy() {
        super.onDestroy()
        disconnectBluetooth()
    }
}
