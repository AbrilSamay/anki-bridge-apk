package com.ankibridge

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DeckRow(val name: String, val rawCounts: String, val sum: Int, val counted: Boolean)
data class CheckResult(val ok: Boolean, val totalPending: Int, val decks: List<DeckRow>, val message: String)

object AnkiCounter {
    const val ANKI_PERM = "com.ichi2.anki.permission.READ_WRITE_DATABASE"
    private const val DECKS_URI = "content://com.ichi2.anki.flashcards/decks"
    private const val MACRO_URL = "http://127.0.0.1:8080/anki_hay"
    private const val PREFS = "anki_bridge"
    private const val KEY_LOG = "last_log"

    fun countPending(context: Context): CheckResult {
        if (context.checkSelfPermission(ANKI_PERM) != PackageManager.PERMISSION_GRANTED) {
            return CheckResult(false, 0, emptyList(), "Falta permiso de AnkiDroid")
        }
        return try {
            val cursor = context.contentResolver.query(
                Uri.parse(DECKS_URI),
                arrayOf("deck_id", "deck_name", "deck_counts"),
                null, null, null
            ) ?: return CheckResult(false, 0, emptyList(), "Respuesta nula (revisa Enable AnkiDroid API)")

            val rawEntries = mutableListOf<Pair<String, String>>()
            cursor.use { c ->
                val nameIdx = c.getColumnIndex("deck_name")
                val countsIdx = c.getColumnIndex("deck_counts")
                if (nameIdx < 0 || countsIdx < 0) {
                    return CheckResult(false, 0, emptyList(), "Columnas no encontradas en AnkiDroid")
                }
                while (c.moveToNext()) {
                    val name = c.getString(nameIdx) ?: continue
                    val raw = c.getString(countsIdx) ?: "[]"
                    rawEntries.add(name to raw)
                }
            }

            val allNames = rawEntries.map { it.first }.toSet()
            val rows = mutableListOf<DeckRow>()
            var total = 0
            for ((name, raw) in rawEntries) {
                val sum = parseCountsSum(raw)
                val counted = !hasAncestor(name, allNames)
                if (counted) total += sum
                rows.add(DeckRow(name, raw, sum, counted))
            }
            CheckResult(true, total, rows, "OK")
        } catch (e: SecurityException) {
            CheckResult(false, 0, emptyList(), "Permiso denegado: ${e.message}")
        } catch (e: Exception) {
            CheckResult(false, 0, emptyList(), "Error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun hasAncestor(name: String, allNames: Set<String>): Boolean {
        var idx = name.indexOf("::")
        while (idx > 0) {
            if (allNames.contains(name.substring(0, idx))) return true
            idx = name.indexOf("::", idx + 2)
        }
        return false
    }

    private fun parseCountsSum(raw: String): Int = try {
        val arr = JSONArray(raw)
        var s = 0
        for (i in 0 until arr.length()) {
            val v = arr.optInt(i, 0)
            if (v > 0) s += v
        }
        s
    } catch (_: Exception) { 0 }

    fun notifyMacroDroid(): String {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(MACRO_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
                useCaches = false
            }
            "HTTP ${conn.responseCode}"
        } catch (e: Exception) {
            "Error HTTP: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            conn?.disconnect()
        }
    }

    fun saveLastLog(context: Context, text: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LOG, "[$ts] $text").apply()
    }

    fun getLastLog(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LOG, "Aún ninguno") ?: "Aún ninguno"
}
