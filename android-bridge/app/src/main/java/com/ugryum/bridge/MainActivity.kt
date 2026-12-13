package com.ugryum.bridge

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        val status = TextView(this).apply {
            textSize = 20f
            gravity = Gravity.CENTER
            text = BleManager.statusText
            setPadding(0, 0, 0, 48)
        }
        val btnPerm = Button(this).apply {
            text = "1. Notification Access"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        val btnConnect = Button(this).apply {
            text = "2. Connect Ugryum"
            setOnClickListener { reqPerms(); BleManager.connect(this@MainActivity) }
        }
        val btnTest = Button(this).apply {
            text = "3. Send Test Note & Track"
            setOnClickListener {
                BleManager.syncTime()
                BleManager.sendLine("note Android|Ugryum Bridge|Connected!")
                BleManager.sendLine("track Test Track|Ugryum|180|15|1")
            }
        }
        layout.addView(status); layout.addView(btnPerm); layout.addView(btnConnect); layout.addView(btnTest)
        setContentView(layout)
        BleManager.onStatus = { status.text = it }
        reqPerms()
    }

    private fun reqPerms() {
        val p = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION)
                else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        ActivityCompat.requestPermissions(this, p, 1)
    }
}
