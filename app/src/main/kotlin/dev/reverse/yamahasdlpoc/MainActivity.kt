package dev.reverse.yamahasdlpoc

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var logView: TextView

    private val logReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            intent.getStringExtra(SdlNavService.EXTRA_LOG_LINE)?.let(::appendLog)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        root.addView(TextView(this).apply {
            text = "Yamaha SDL Navigation Stream Test"
            textSize = 20f
        })

        val ipInput = EditText(this).apply {
            hint = "Head-unit IP for TCP, e.g. 192.168.0.1"
            setSingleLine(true)
        }
        root.addView(ipInput)

        val buttons = LinearLayout(this).apply { gravity = Gravity.START }
        buttons.addView(Button(this).apply {
            text = "Start TCP"
            setOnClickListener {
                startForegroundServiceCompat(Intent(this@MainActivity, SdlNavService::class.java).apply {
                    action = SdlNavService.ACTION_START_TCP
                    putExtra(SdlNavService.EXTRA_IP_ADDRESS, ipInput.text.toString().trim())
                })
            }
        })
        buttons.addView(Button(this).apply {
            text = "Scan Wi-Fi"
            setOnClickListener {
                startForegroundServiceCompat(Intent(this@MainActivity, SdlNavService::class.java).apply {
                    action = SdlNavService.ACTION_SCAN_TCP
                })
            }
        })
        buttons.addView(Button(this).apply {
            text = "Fake Video"
            setOnClickListener {
                startForegroundServiceCompat(Intent(this@MainActivity, SdlNavService::class.java).apply {
                    action = SdlNavService.ACTION_START_FAKE_VIDEO
                })
            }
        })
        buttons.addView(Button(this).apply {
            text = "Start USB"
            setOnClickListener {
                startForegroundServiceCompat(Intent(this@MainActivity, SdlNavService::class.java).apply {
                    action = SdlNavService.ACTION_START_USB
                })
            }
        })
        buttons.addView(Button(this).apply {
            text = "Stop"
            setOnClickListener {
                startForegroundServiceCompat(Intent(this@MainActivity, SdlNavService::class.java).apply {
                    action = SdlNavService.ACTION_STOP
                })
            }
        })
        root.addView(buttons)

        logView = TextView(this).apply { setTextIsSelectable(true) }
        root.addView(
            ScrollView(this).apply { addView(logView) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        setContentView(root)
        appendLog("Ready. Use only with a Yamaha/SDL unit you own or have permission to test.")
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(SdlNavService.ACTION_LOG)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(logReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(logReceiver, filter)
        }
    }

    override fun onPause() {
        unregisterReceiver(logReceiver)
        super.onPause()
    }

    private fun startForegroundServiceCompat(intent: Intent) {
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun appendLog(line: String) {
        logView.append("$line\n")
    }
}
