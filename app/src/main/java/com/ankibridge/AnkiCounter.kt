package com.ankibridge

import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DeckRow(val name: String, val rawCounts: String, val sum: Int, val counted: Boolean)
data class CheckResult(val ok: Boolean, val totalPending: Int, val decks: List<DeckRow>, val message: String)

private data class RawDeck(val id: Long, val name: String, val rawCounts: String, val countsFromApi: Int?)
private data class SchedResult(val count: Int?, val label: String)

object AnkiCounter {
    const val ANKI_PERM = "com.ichi2.anki.permission.READ_WRITE_DATABASE"
    private const val DECKS_URI = "content://com.ichi2.anki.flashcards/decks"
    private const val SCHEDULE_URI = "content://com.ichi2.anki.flashcards/schedule"
    private const val MACRO_URL = "http://127.0.0.1:8080/anki_hay"
    private const val PREFS = "anki_bridge"
    private const val KEY_LOG = "last_log"
    private const val SCHEDULE_LIMIT = 100

    fun countPending(context: Context): CheckResult {
        if (context.checkSelfPermission(ANKI_PERM) != PackageManager.PERMISSION_GRANTED) {
            return CheckResult(false, 0, emptyList(), "Falta permiso de AnkiDroid")
        }
        return try {
            val cursor = context.contentResolver.query(
                Uri.parse(DECKS_URI),
                arrayOf("deck_id", "deck_name", "deck_counts"),
                null,
                null,
                null
            ) ?: return CheckResult(false, 0, emptyList(), "Respuesta nula (revisa Enable AnkiDroid API)")

            val rawEntries = mutableListOf<RawDeck>()
            cursor.use { c ->
                val idIdx = c.getColumnIndex("deck_id")
                val nameIdx = c.getColumnIndex("deck_name")
                val countsIdx = c.getColumnIndex("deck_counts")
                if (nameIdx < 0) {
                    return CheckResult(false, 0, emptyList(), "Columnas: ${c.columnNames.joinToString()}")
                }
                while (c.moveToNext()) {
                    val name = c.getString(nameIdx) ?: continue
                    val id = if (idIdx >= 0 && !c.isNull(idIdx)) c.getLong(idIdx) else -1L
                    val (rawDesc, parsed) = readCountsColumn(c, countsIdx)
                    rawEntries.add(RawDeck(id, name, rawDesc, parsed))
                }
            }

            val allNames = rawEntries.map { it.name }.toSet()
            val rows = mutableListOf<DeckRow>()
            var total = 0

            for (entry in rawEntries) {
                val counted = !hasAncestor(entry.name, allNames)
                var sum = entry.countsFromApi ?: 0
                var display = entry.rawCounts

                if (entry.countsFromApi == null && entry.id >= 0L) {
                    val single = querySingleDeckCounts(context, entry.id)
                    val singleCount = single.second
                    if (singleCount != null) {
                        sum = singleCount
                        display = "single:${single.first}"
                    }
                }

                if (entry.id >= 0L && (entry.countsFromApi == null || sum == 0)) {
                    val sched = queryScheduledCount(context, entry.id)
                    val schedCount = sched.count
                    if (schedCount != null && schedCount > sum) {
                        sum = schedCount
                    }
                    display = "$display | ${sched.label}"
                }

                if (counted) total += sum
                rows.add(DeckRow(entry.name, display, sum, counted))
            }

            CheckResult(true, total, rows, "OK")
        } catch (e: SecurityException) {
            CheckResult(false, 0, emptyList(), "Permiso denegado: ${e.message}")
        } catch (e: Exception) {
            CheckResult(false, 0, emptyList(), "Error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun readCountsColumn(c: Cursor, idx: Int): Pair<String, Int?> {
        if (idx < 0) return "sin_col" to null
        return when (c.getType(idx)) {
            Cursor.FIELD_TYPE_NULL -> "NULL" to null
            Cursor.FIELD_TYPE_STRING -> {
                val s = c.getString(idx) ?: return "NULL" to null
                val parsed = parseCountsSumOrNull(s)
                (if (s.isBlank()) "VACIO" else s) to parsed
            }
            Cursor.FIELD_TYPE_BLOB -> "BLOB(${c.getBlob(idx)?.size ?: 0}B)" to null
            Cursor.FIELD_TYPE_INTEGER -> "INT(${c.getLong(idx)})" to c.getInt(idx)
            Cursor.FIELD_TYPE_FLOAT -> "FLOAT(${c.getDouble(idx)})" to null
            else -> "UNKNOWN" to null
        }
    }

    private fun querySingleDeckCounts(context: Context, deckId: Long): Pair<String, Int?> {
        return try {
            val c = context.contentResolver.query(
                Uri.parse("$DECKS_URI/$deckId"),
                arrayOf("deck_id", "deck_name", "deck_counts"),
                null,
                null,
                null
            ) ?: return "null" to null
            c.use {
                if (!it.moveToFirst()) return "sin_fila" to null
                val idx = it.getColumnIndex("deck_counts")
                readCountsColumn(it, idx)
            }
        } catch (e: Exception) {
            "err:${e.javaClass.simpleName}" to null
        }
    }

    private fun queryScheduledCount(context: Context, deckId: Long): SchedResult {
        val attempts = listOf(
            "limit=?, deckID=?" to arrayOf(SCHEDULE_LIMIT.toString(), deckId.toString()),
            "deckID=?, limit=?" to arrayOf(deckId.toString(), SCHEDULE_LIMIT.toString()),
            "deckID=?" to arrayOf(deckId.toString())
        )
        var lastError = "sin_resp"
        for ((sel, args) in attempts) {
            try {
                val c = context.contentResolver.query(
                    Uri.parse(SCHEDULE_URI),
                    null,
                    sel,
                    args,
                    null
                )
                if (c != null) {
                    c.use {
                        val n = it.count
                        return SchedResult(n, "sched=$n")
                    }
                }
            } catch (e: Exception) {
                lastError = "${e.javaClass.simpleName}: ${e.message ?: ""}".trim()
            }
        }
        return SchedResult(null, "sched_err($lastError)")
    }

    private fun hasAncestor(name: String, allNames: Set<String>): Boolean {
        var idx = name.indexOf("::")
        while (idx > 0) {
            if (allNames.contains(name.substring(0, idx))) return true
            idx = name.indexOf("::", idx + 2)
        }
        return false
    }

    private fun parseCountsSumOrNull(raw: String): Int? = try {
        val arr = JSONArray(raw)
        if (arr.length() == 0) {
            null
        } else {
            var s = 0
            for (i in 0 until arr.length()) {
                val v = arr.optInt(i, 0)
                if (v > 0) s += v
            }
            s
        }
    } catch (_: Exception) {
        null
    }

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
