package com.example.myfinances

import android.app.Application
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*
import kotlin.system.exitProcess

private val inr = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
fun money(d: Double): String = inr.format(d)
val dt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
val dd = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
fun start(p: String): Long {
    if (p == "All") return 0
    return Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (p == "Month" || p == "Year") set(Calendar.DAY_OF_MONTH, 1)
        if (p == "Year") set(Calendar.MONTH, 0)
    }.timeInMillis
}
fun nextMonth(t: Long) = Calendar.getInstance().apply { timeInMillis = t; add(Calendar.MONTH, 1) }.timeInMillis

fun alerts(t: List<Txn>, b: List<Budget>, daily: Double): List<String> {
    val out = mutableListOf<String>(); val ms = start("Month")
    b.forEach { x ->
        val s = t.filter { it.type == "EXPENSE" && it.date >= ms && (x.category == "Overall" || it.category.equals(x.category, true)) }.sumOf { it.amount }
        if (s > x.monthlyLimit) out += "Over budget: ${x.category} by ${money(s - x.monthlyLimit)}"
    }
    if (daily > 0) {
        val s = t.filter { it.type == "EXPENSE" && it.date >= start("Day") }.sumOf { it.amount }
        if (s > daily) out += "Daily limit exceeded by ${money(s - daily)}"
    }
    return out
}

class Vm(private val app: Application) : AndroidViewModel(app) {
    private val db = AppDb.get(app); private val d = db.dao()
    private val prefs = app.getSharedPreferences("p", 0)
    private fun <T> Flow<T>.k(i: T) = stateIn(viewModelScope, SharingStarted.Eagerly, i)
    val accounts = d.accounts().k(emptyList()); val txns = d.txns().k(emptyList()); val budgets = d.budgets().k(emptyList())
    val loans = d.loans().k(emptyList()); val pays = d.pays().k(emptyList()); val bills = d.bills().k(emptyList())
    fun go(b: suspend Fdao.() -> Unit) { viewModelScope.launch { d.b() } }

    var dark by mutableStateOf(prefs.getBoolean("dark", false)); private set
    var bio by mutableStateOf(prefs.getBoolean("bio", false)); private set
    var daily by mutableStateOf(prefs.getFloat("daily", 0f).toDouble()); private set
    var pinHash by mutableStateOf(prefs.getString("pin", null)); private set
    fun setDark(v: Boolean) { dark = v; prefs.edit().putBoolean("dark", v).apply() }
    fun setBio(v: Boolean) { bio = v; prefs.edit().putBoolean("bio", v).apply() }
    fun setDaily(v: Double) { daily = v; prefs.edit().putFloat("daily", v.toFloat()).apply() }
    fun setPin(p: String?) { pinHash = p?.let { sha(it) }; prefs.edit().putString("pin", pinHash).apply(); if (p == null) setBio(false) }

    fun bal(a: Account, t: List<Txn>) = a.opening + t.sumOf { x -> when {
        x.type == "INCOME" && x.accountId == a.id -> x.amount
        x.type == "EXPENSE" && x.accountId == a.id -> -x.amount
        x.type == "TRANSFER" && x.accountId == a.id -> -x.amount
        x.type == "TRANSFER" && x.toAccountId == a.id -> x.amount
        else -> 0.0 } }

    private fun io(b: () -> Unit) { viewModelScope.launch(Dispatchers.IO) { b() } }
    private fun write(u: Uri, b: (OutputStream) -> Unit) { app.contentResolver.openOutputStream(u)?.use(b) }

    fun exportCsv(u: Uri) = io {
        val n = accounts.value.associate { it.id to it.name }
        val sb = StringBuilder("Date,Type,Account,To,Category,Amount,Note\n")
        txns.value.forEach { x ->
            sb.append(listOf(dt.format(Date(x.date)), x.type, n[x.accountId] ?: "", x.toAccountId?.let { k -> n[k] } ?: "", x.category, x.amount, x.note)
                .joinToString(",", postfix = "\n") { "\"" + it.toString().replace("\"", "\"\"") + "\"" })
        }
        write(u) { it.write(sb.toString().toByteArray()) }
    }
    fun exportPdf(u: Uri) = io {
        val doc = PdfDocument(); val paint = Paint().apply { textSize = 10f }
        val rows = listOf("My Finances - Transactions") + txns.value.map { "${dt.format(Date(it.date))}  ${it.type}  ${it.category}  ${it.amount}  ${it.note}" }
        rows.chunked(55).forEachIndexed { i, ch ->
            val pg = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            ch.forEachIndexed { j, s -> pg.canvas.drawText(s, 30f, 40f + j * 14f, paint) }
            doc.finishPage(pg)
        }
        write(u) { doc.writeTo(it) }; doc.close()
    }
    fun backup(u: Uri) = io {
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").close()
        write(u) { o -> app.getDatabasePath("finances.db").inputStream().use { it.copyTo(o) } }
    }
    fun restore(u: Uri) = io {
        db.close(); val f = app.getDatabasePath("finances.db")
        app.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { i.copyTo(it) } }
        File(f.path + "-wal").delete(); File(f.path + "-shm").delete(); exitProcess(0)
    }
}
