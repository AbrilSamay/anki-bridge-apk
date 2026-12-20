package com.ankibridge

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val title = TextView(this).apply {
            text = "AnkiBridge"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        }
        val btnPerm = Button(this).apply {
            text = "1. Conceder permiso de AnkiDroid"
            setOnClickListener { requestPermissions(arrayOf(AnkiCounter.ANKI_PERM), 100) }
        }
        val btnCheck = Button(this).apply {
            text = "2. Probar conteo ahora"
            setOnClickListener { refreshStatus() }
        }
        val btnSend = Button(this).apply {
            text = "3. Probar aviso a MacroDroid (/anki_hay)"
            setOnClickListener { testMacroDroid() }
        }
        val btnSettings = Button(this).apply {
            text = "4. Ajustes de la app (batería / permisos)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
        output = TextView(this).apply {
            textSize = 14f
            setPadding(0, pad, 0, 0)
            typeface = Typeface.MONOSPACE
        }
        layout.addView(title); layout.addView(btnPerm); layout.addView(btnCheck)
        layout.addView(btnSend); layout.addView(btnSettings); layout.addView(output)
        scroll.addView(layout)
        setContentView(scroll)
        refreshStatus()
    }

    override fun onResume() { super.onResume(); refreshStatus() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshStatus()
    }

    private fun refreshStatus() {
        val granted = checkSelfPermission(AnkiCounter.ANKI_PERM) == PackageManager.PERMISSION_GRANTED
        val sb = StringBuilder()
        sb.appendLine("Permiso AnkiDroid: ${if (granted) "OK" else "FALTA"}")
        sb.appendLine("Último check en 2do plano:")
        sb.appendLine(AnkiCounter.getLastLog(this))
        sb.appendLine()
        if (granted) {
            val res = AnkiCounter.countPending(this)
            if (res.ok) {
                sb.appendLine("TOTAL PENDIENTES: ${res.totalPending}")
                sb.appendLine("--- Mazos ---")
                for (d in res.decks) {
                    val mark = if (d.counted) "[+]" else "[sub]"
                    sb.appendLine("$mark ${d.name}: ${d.rawCounts} = ${d.sum}")
                }
            } else sb.appendLine("ERROR: ${res.message}")
        } else {
            sb.appendLine("Toca el botón 1 para dar permiso.")
            sb.appendLine("(Si sale gris en Android 15, botón 4 -> 3 puntos -> Permitir ajustes restringidos)")
        }
        output.text = sb.toString()
    }

    private fun testMacroDroid() {
        output.append("\nProbando HTTP 127.0.0.1:8080/anki_hay ...\n")
        val appCtx = applicationContext
        Thread {
            val res = AnkiCounter.notifyMacroDroid()
            AnkiCounter.saveLastLog(appCtx, "Test manual -> $res")
            runOnUiThread { output.append("Resultado: $res\n") }
        }.start()
    }
}
