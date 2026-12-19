package com.example.myfinances

import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.util.*

private val Green = Color(0xFF2E7D32); private val Red = Color(0xFFC62828)
private val types = listOf("Cash", "Bank", "UPI", "Wallet", "Credit Card", "Custom")
private val kinds = listOf("Rent", "Electricity", "Mobile recharge", "EMI", "Insurance", "Subscription", "Other")
private val tabs = listOf("Home", "Accounts", "Transactions", "Budgets", "Ledger", "Bills", "Reports", "Settings")

class MainActivity : FragmentActivity() {
    private val vm: Vm by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App(vm, this) }
    }
}

fun bio(a: FragmentActivity, ok: () -> Unit) {
    val cb = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { ok() }
    }
    BiometricPrompt(a, ContextCompat.getMainExecutor(a), cb).authenticate(
        BiometricPrompt.PromptInfo.Builder().setTitle("Unlock My Finances").setNegativeButtonText("Use PIN").build())
}

@Composable
fun App(vm: Vm, act: FragmentActivity) {
    var locked by remember { mutableStateOf(vm.pinHash != null) }
    MaterialTheme(if (vm.dark) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) { if (locked) Lock(vm, act) { locked = false } else Main(vm) }
    }
}

@Composable
fun Lock(vm: Vm, act: FragmentActivity, ok: () -> Unit) {
    var pin by remember { mutableStateOf("") }; var bad by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (vm.bio) bio(act, ok) }
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(Icons.Default.Lock, null); Text("Enter PIN", fontSize = 20.sp)
        OutlinedTextField(pin, { pin = it; bad = false }, singleLine = true, isError = bad,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        Button({ if (sha(pin) == vm.pinHash) ok() else bad = true }) { Text("Unlock") }
        if (vm.bio) TextButton({ bio(act, ok) }) { Text("Use fingerprint") }
    }
}

@Composable
fun Main(vm: Vm) {
    var t by remember { mutableIntStateOf(0) }; var dlg by remember { mutableStateOf<Any?>(null) }
    val close = { dlg = null }
    Scaffold(
        topBar = { Column {
            Text("MY FINANCES", Modifier.padding(16.dp, 12.dp), fontWeight = FontWeight.Bold, fontSize = 20.sp)
            ScrollableTabRow(t, edgePadding = 8.dp) { tabs.forEachIndexed { i, n -> Tab(t == i, { t = i }, text = { Text(n) }) } }
        } },
        floatingActionButton = { if (t in 1..5) FloatingActionButton({ dlg = listOf("", "acc", "txn", "bud", "loan", "bill")[t] }) { Icon(Icons.Default.Add, "Add") } }
    ) { p ->
        Box(Modifier.padding(p).padding(horizontal = 16.dp)) {
            when (t) {
                0 -> Home(vm); 1 -> Accounts(vm) { dlg = it }; 2 -> Transactions(vm) { dlg = it }
                3 -> Budgets(vm); 4 -> Ledger(vm) { dlg = it }; 5 -> Bills(vm) { dlg = it }
                6 -> Reports(vm); else -> Settings(vm)
            }
        }
    }
    when (val d = dlg) {
        "acc" -> AccForm(vm, null, close); is Account -> AccForm(vm, d, close)
        "txn" -> TxnForm(vm, null, close); is Txn -> TxnForm(vm, d, close)
        "bud" -> Form("New budget", listOf("Category (blank = overall)" to "", "Monthly limit" to ""), emptyList(), close) { x, _ ->
            vm.go { up(Budget(category = x[0].ifBlank { "Overall" }, monthlyLimit = x[1].toDoubleOrNull() ?: 0.0)) } }
        "loan" -> Form("New ledger entry", listOf("Person" to "", "Amount" to "", "Due (yyyy-MM-dd)" to dd.format(Date()), "Note" to ""),
            listOf(Triple("Direction", listOf("Lent", "Borrowed"), "Lent")), close) { x, p ->
            vm.go { up(Loan(person = x[0], amount = x[1].toDoubleOrNull() ?: 0.0, lent = p[0] == "Lent",
                due = runCatching { dd.parse(x[2])!!.time }.getOrDefault(System.currentTimeMillis()), note = x[3])) } }
        is Loan -> Form("Payment: ${d.person}", listOf("Amount" to ""), emptyList(), close) { x, _ ->
            vm.go { up(LoanPay(loanId = d.id, amount = x[0].toDoubleOrNull() ?: 0.0, date = System.currentTimeMillis())) } }
        "bill" -> Form("New bill", listOf("Name" to "", "Amount" to "", "Due (yyyy-MM-dd)" to dd.format(Date())),
            listOf(Triple("Kind", kinds, kinds[0]), Triple("Repeat", listOf("Monthly", "One-time"), "Monthly")), close) { x, p ->
            vm.go { up(Bill(name = x[0], kind = p[0], amount = x[1].toDoubleOrNull() ?: 0.0,
                due = runCatching { dd.parse(x[2])!!.time }.getOrDefault(System.currentTimeMillis()), monthly = p[1] == "Monthly")) } }
        is Bill -> AlertDialog(close, title = { Text("Mark ${d.name} paid?") },
            text = { Text("Records a ${money(d.amount)} expense in your first account.") },
            confirmButton = { TextButton({
                val a = vm.accounts.value.firstOrNull()
                if (a != null) vm.go {
                    up(Txn(type = "EXPENSE", accountId = a.id, amount = d.amount, category = d.kind, note = d.name, date = System.currentTimeMillis()))
                    if (d.monthly) up(d.copy(due = nextMonth(d.due))) else del(d)
                }
                close() }) { Text("Mark paid") } },
            dismissButton = { TextButton(close) { Text("Cancel") } })
    }
}

@Composable
fun Pick(label: String, opts: List<String>, sel: String, on: (String) -> Unit) {
    var o by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ o = true }) { Text("$label: $sel", maxLines = 1) }
        DropdownMenu(o, { o = false }) { opts.forEach { DropdownMenuItem({ Text(it) }, { on(it); o = false }) } }
    }
}

@Composable
fun Form(title: String, texts: List<Pair<String, String>>, picks: List<Triple<String, List<String>, String>>,
         dismiss: () -> Unit, save: (List<String>, List<String>) -> Unit) {
    val tv = remember { mutableStateListOf(*texts.map { it.second }.toTypedArray()) }
    val pv = remember { mutableStateListOf(*picks.map { it.third }.toTypedArray()) }
    AlertDialog(dismiss, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            picks.forEachIndexed { i, p -> Pick(p.first, p.second, pv[i]) { pv[i] = it } }
            texts.forEachIndexed { i, x -> OutlinedTextField(tv[i], { tv[i] = it }, label = { Text(x.first) }, singleLine = true) }
        } },
        confirmButton = { TextButton({ save(tv.toList(), pv.toList()); dismiss() }) { Text("Save") } },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}

@Composable
fun AccForm(vm: Vm, a: Account?, dismiss: () -> Unit) = Form(if (a == null) "New account" else "Edit account",
    listOf("Name" to (a?.name ?: ""), "Opening balance" to (a?.opening?.toString() ?: "")),
    listOf(Triple("Type", types, a?.type ?: types[0])), dismiss) { x, p ->
    vm.go { up(Account(a?.id ?: 0, x[0], p[0], x[1].toDoubleOrNull() ?: 0.0)) } }

@Composable
fun TxnForm(vm: Vm, x: Txn?, dismiss: () -> Unit) {
    val acc = vm.accounts.collectAsState().value
    if (acc.isEmpty()) { AlertDialog(dismiss, confirmButton = { TextButton(dismiss) { Text("OK") } }, text = { Text("Add an account first.") }); return }
    val names = acc.map { it.name }
    fun n(id: Long?) = acc.firstOrNull { it.id == id }?.name ?: names[0]
    Form(if (x == null) "New transaction" else "Edit transaction",
        listOf("Amount" to (x?.amount?.toString() ?: ""), "Category" to (x?.category ?: ""), "Note" to (x?.note ?: ""),
            "Date & time (yyyy-MM-dd HH:mm)" to dt.format(Date(x?.date ?: System.currentTimeMillis()))),
        listOf(Triple("Type", listOf("INCOME", "EXPENSE", "TRANSFER"), x?.type ?: "EXPENSE"),
            Triple("Account", names, n(x?.accountId)), Triple("To (transfer)", names, n(x?.toAccountId))), dismiss) { t, p ->
        val from = acc.first { it.name == p[1] }; val to = acc.first { it.name == p[2] }; val tr = p[0] == "TRANSFER"
        vm.go { up(Txn(x?.id ?: 0, p[0], from.id, if (tr) to.id else null, t[0].toDoubleOrNull() ?: 0.0,
            if (tr) "Transfer" else t[1].ifBlank { "General" }, t[2],
            runCatching { dt.parse(t[3])!!.time }.getOrDefault(System.currentTimeMillis()))) }
    }
}

@Composable
fun Stat(label: String, value: String, c: Color, m: Modifier = Modifier) = Card(m) {
    Column(Modifier.padding(14.dp)) { Text(label, color = Color.Gray, fontSize = 12.sp); Text(value, color = c, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
}

@Composable
fun Bars(d: List<Pair<String, Double>>) {
    val m = d.maxOfOrNull { it.second } ?: 1.0
    if (d.isEmpty()) Text("No data yet", color = Color.Gray)
    d.forEach { (n, v) -> Column(Modifier.padding(vertical = 3.dp)) {
        Row { Text(n, Modifier.weight(1f)); Text(money(v)) }
        LinearProgressIndicator({ (v / m).toFloat() }, Modifier.fillMaxWidth())
    } }
}
fun byCat(l: List<Txn>) = l.filter { it.type == "EXPENSE" }.groupBy { it.category }.map { it.key to it.value.sumOf { x -> x.amount } }.sortedByDescending { it.second }

@Composable
fun TxnRow(x: Txn, names: Map<Long, String>, edit: ((Txn) -> Unit)? = null, del: ((Txn) -> Unit)? = null) {
    val c = when (x.type) { "INCOME" -> Green; "EXPENSE" -> Red; else -> Color.Gray }
    ListItem(modifier = Modifier.clickable(enabled = edit != null) { edit?.invoke(x) },
        headlineContent = { Text(x.category + if (x.note.isBlank()) "" else " · " + x.note) },
        supportingContent = { Text(dt.format(Date(x.date)) + " · " + (names[x.accountId] ?: "?") + (x.toAccountId?.let { " → " + names[it] } ?: "")) },
        trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (x.type == "INCOME") "+" else if (x.type == "EXPENSE") "-" else "") + money(x.amount), color = c, fontWeight = FontWeight.Bold)
            if (del != null) IconButton({ del(x) }) { Icon(Icons.Default.Delete, "Delete") }
        } })
}

@Composable
fun Home(vm: Vm) {
    val a = vm.accounts.collectAsState().value; val t = vm.txns.collectAsState().value; val b = vm.budgets.collectAsState().value
    val mt = t.filter { it.date >= start("Month") }
    val inc = mt.filter { it.type == "INCOME" }.sumOf { it.amount }; val exp = mt.filter { it.type == "EXPENSE" }.sumOf { it.amount }
    fun sum(ty: String) = a.filter { it.type == ty }.sumOf { vm.bal(it, t) }
    val names = a.associate { it.id to it.name }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(alerts(t, b, vm.daily)) { Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))) {
            Row(Modifier.padding(12.dp)) { Icon(Icons.Default.Warning, null, tint = Red); Spacer(Modifier.width(8.dp)); Text(it, color = Red) } } }
        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp)) {
            Text("Total available balance", color = Color.Gray); Text(money(a.sumOf { vm.bal(it, t) }), fontSize = 30.sp, fontWeight = FontWeight.Bold) } } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Income (month)", money(inc), Green, Modifier.weight(1f)); Stat("Expenses (month)", money(exp), Red, Modifier.weight(1f)) } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Monthly savings", money(inc - exp), if (inc >= exp) Green else Red, Modifier.weight(1f))
            Stat("Cash in hand", money(sum("Cash")), Color.Unspecified, Modifier.weight(1f)) } }
        item { Stat("Bank balance", money(sum("Bank")), Color.Unspecified, Modifier.fillMaxWidth()) }
        item { Text("Expense chart (this month)", fontWeight = FontWeight.Bold); Bars(byCat(mt).take(5)) }
        item { Text("Recent transactions", fontWeight = FontWeight.Bold) }
        items(t.take(5)) { TxnRow(it, names) }
    }
}

@Composable
fun Accounts(vm: Vm, on: (Any) -> Unit) {
    val a = vm.accounts.collectAsState().value; val t = vm.txns.collectAsState().value
    LazyColumn {
        if (a.isEmpty()) item { Text("No accounts yet. Tap + to add Cash, Bank, UPI, Wallet, Credit Card or a custom account.") }
        items(a) { x -> ListItem(modifier = Modifier.clickable { on(x) }, headlineContent = { Text(x.name) }, supportingContent = { Text(x.type) },
            trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) {
                Text(money(vm.bal(x, t)), fontWeight = FontWeight.Bold)
                IconButton({ vm.go { delTx(x.id); del(x) } }) { Icon(Icons.Default.Delete, "Delete") } } }); HorizontalDivider() }
    }
}

@Composable
fun Transactions(vm: Vm, on: (Any) -> Unit) {
    val a = vm.accounts.collectAsState().value; val t = vm.txns.collectAsState().value; val names = a.associate { it.id to it.name }
    var q by remember { mutableStateOf("") }; var ac by remember { mutableStateOf("All") }
    var ct by remember { mutableStateOf("All") }; var pr by remember { mutableStateOf("All") }
    val list = t.filter { (q.isBlank() || it.note.contains(q, true) || it.category.contains(q, true)) &&
        (ac == "All" || names[it.accountId] == ac) && (ct == "All" || it.category == ct) && it.date >= start(pr) }
    LazyColumn {
        item {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Search note or category") }, singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pick("Account", listOf("All") + names.values, ac) { ac = it }
                Pick("Category", listOf("All") + t.map { it.category }.distinct(), ct) { ct = it }
                Pick("Period", listOf("All", "Day", "Month", "Year"), pr) { pr = it }
            }
        }
        items(list) { TxnRow(it, names, { x -> on(x) }, { x -> vm.go { del(x) } }); HorizontalDivider() }
    }
}

@Composable
fun Budgets(vm: Vm) {
    val b = vm.budgets.collectAsState().value; val t = vm.txns.collectAsState().value; val ms = start("Month")
    var dl by remember { mutableStateOf(if (vm.daily > 0) vm.daily.toString() else "") }
    val todaySpent = t.filter { it.type == "EXPENSE" && it.date >= start("Day") }.sumOf { it.amount }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(dl, { dl = it; vm.setDaily(it.toDoubleOrNull() ?: 0.0) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Daily spending limit (₹)") }, supportingText = { Text("Spent today: ${money(todaySpent)}") })
            if (b.isEmpty()) Text("Tap + to add an overall monthly or category budget.", color = Color.Gray)
        }
        items(b) { x ->
            val s = t.filter { it.type == "EXPENSE" && it.date >= ms && (x.category == "Overall" || it.category.equals(x.category, true)) }.sumOf { it.amount }
            val over = s > x.monthlyLimit
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(x.category, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    IconButton({ vm.go { del(x) } }, Modifier.size(28.dp)) { Icon(Icons.Default.Delete, "Delete") } }
                LinearProgressIndicator({ (s / x.monthlyLimit).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = if (over) Red else Green)
                Text(if (over) "Overspent by ${money(s - x.monthlyLimit)}" else "${money(x.monthlyLimit - s)} remaining of ${money(x.monthlyLimit)}",
                    color = if (over) Red else Color.Gray, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun Ledger(vm: Vm, on: (Any) -> Unit) {
    val l = vm.loans.collectAsState().value; val ps = vm.pays.collectAsState().value
    fun pend(x: Loan) = x.amount - ps.filter { it.loanId == x.id }.sumOf { it.amount }
    LazyColumn {
        item { Text("To receive: ${money(l.filter { it.lent }.sumOf { pend(it) })}   |   To pay: ${money(l.filter { !it.lent }.sumOf { pend(it) })}", fontWeight = FontWeight.Bold) }
        items(l) { x -> val h = ps.filter { it.loanId == x.id }; val p = pend(x)
            ListItem(modifier = Modifier.clickable { on(x) },
                headlineContent = { Text("${x.person} · ${if (x.lent) "Lent" else "Borrowed"}") },
                supportingContent = { Column {
                    Text(if (p <= 0) "Settled (${money(x.amount)})" else "Pending ${money(p)} of ${money(x.amount)} · due ${dd.format(Date(x.due))}",
                        color = if (p > 0 && x.due < System.currentTimeMillis()) Red else Color.Unspecified)
                    h.forEach { Text("• ${dd.format(Date(it.date))}: ${money(it.amount)}", fontSize = 12.sp) } } },
                trailingContent = { IconButton({ vm.go { delPays(x.id); del(x) } }) { Icon(Icons.Default.Delete, "Delete") } })
            HorizontalDivider() }
    }
}

@Composable
fun Bills(vm: Vm, on: (Any) -> Unit) {
    val b = vm.bills.collectAsState().value; val now = System.currentTimeMillis()
    LazyColumn {
        item { Text("Monthly subscriptions: ${money(b.filter { it.kind == "Subscription" }.sumOf { it.amount })}", fontWeight = FontWeight.Bold)
            Text("Tap a bill to mark it paid.", color = Color.Gray, fontSize = 12.sp) }
        items(b) { x ->
            val soon = x.due - now < 3 * 86400000L
            ListItem(modifier = Modifier.clickable { on(x) }, headlineContent = { Text("${x.name} · ${x.kind}") },
                supportingContent = { Text((if (x.due < now) "OVERDUE · " else if (soon) "Due soon · " else "") + "due ${dd.format(Date(x.due))}" + if (x.monthly) " · monthly" else "",
                    color = if (soon) Red else Color.Unspecified) },
                trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) { Text(money(x.amount), fontWeight = FontWeight.Bold)
                    IconButton({ vm.go { del(x) } }) { Icon(Icons.Default.Delete, "Delete") } } })
            HorizontalDivider() }
    }
}

@Composable
fun Reports(vm: Vm) {
    val t = vm.txns.collectAsState().value; var p by remember { mutableStateOf("Month") }
    val l = t.filter { it.date >= start(p) }
    val inc = l.filter { it.type == "INCOME" }.sumOf { it.amount }; val exp = l.filter { it.type == "EXPENSE" }.sumOf { it.amount }
    val rate = if (inc > 0) (inc - exp) / inc * 100 else 0.0
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Pick("Report", listOf("Day", "Month", "Year"), p) { p = it } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("Income", money(inc), Green, Modifier.weight(1f)); Stat("Expenses", money(exp), Red, Modifier.weight(1f)) } }
        item { Text("Income vs expense", fontWeight = FontWeight.Bold); Bars(listOf("Income" to inc, "Expense" to exp)) }
        item { Text("Category-wise spending", fontWeight = FontWeight.Bold); Bars(byCat(l)) }
        item { Text("Savings analysis", fontWeight = FontWeight.Bold)
            Text("Saved ${money(inc - exp)} (${"%.0f".format(rate)}% of income). " +
                if (inc == 0.0) "Add income to see your savings rate." else if (rate >= 20) "Great, you're above the 20% rule of thumb." else "Try to save at least 20% of income.") }
    }
}

@Composable
fun Settings(vm: Vm) {
    var pin by remember { mutableStateOf(false) }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { u -> u?.let { vm.exportCsv(it) } }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { u -> u?.let { vm.exportPdf(it) } }
    val bk = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u -> u?.let { vm.backup(it) } }
    val rs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.restore(it) } }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Dark mode", Modifier.weight(1f)); Switch(vm.dark, { vm.setDark(it) }) }
        Row(verticalAlignment = Alignment.CenterVertically) { Text("PIN lock", Modifier.weight(1f))
            Button({ pin = true }) { Text(if (vm.pinHash == null) "Set PIN" else "Change") }
            if (vm.pinHash != null) TextButton({ vm.setPin(null) }) { Text("Remove") } }
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Fingerprint lock (needs PIN)", Modifier.weight(1f))
            Switch(vm.bio, { vm.setBio(it) }, enabled = vm.pinHash != null) }
        HorizontalDivider()
        Text("Export", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ csv.launch("transactions.csv") }) { Text("CSV / Excel") }; Button({ pdf.launch("transactions.pdf") }) { Text("PDF") } }
        HorizontalDivider()
        Text("Backup (saved wherever you choose on the device)", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ bk.launch("myfinances-backup.db") }) { Text("Backup") }; OutlinedButton({ rs.launch(arrayOf("*/*")) }) { Text("Restore") } }
        Text("Restore replaces all current data and closes the app; reopen it afterwards.", color = Color.Gray, fontSize = 12.sp)
    }
    if (pin) Form("Set PIN", listOf("PIN (4-6 digits)" to ""), emptyList(), { pin = false }) { x, _ -> if (x[0].length >= 4) vm.setPin(x[0]) }
}
