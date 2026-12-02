@file:OptIn(ExperimentalMaterial3Api::class)
package com.mahmoud.vpnpro

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun act(f: () -> Unit) = f

/** السيرفر قد يحوي عدة هوستات مفصولة بـ ; فيُختار واحد عشوائياً عند كل اتصال. */
private fun pickHost(h: String) = Parser.hostList(h).randomOrNull() ?: h

@Composable
fun App(dark: Boolean, setDark: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val snack = remember { SnackbarHostState() }
    var screen by remember { mutableStateOf("home") }
    var servers by remember { mutableStateOf(emptyList<Server>()) }
    var configs by remember { mutableStateOf(Imported.networks(ctx).ifEmpty { Repository.sampleConfigs() }) }
    var netSel by remember { mutableStateOf(NetSel.name(ctx)) }
    var selected by remember { mutableStateOf<Server?>(null) } // null = Auto
    var showServers by remember { mutableStateOf(false) }
    var showAccount by remember { mutableStateOf(false) }
    var customRev by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var infoTitle by remember { mutableStateOf("") }
    var infoText by remember { mutableStateOf("") }
    var updateUrl by remember { mutableStateOf<String?>(null) }
    val status by VpnState.status.collectAsState()
    val err by VpnState.error.collectAsState()

    fun syncAll() {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { Backend.syncExpiry() } }
            servers = Repository.servers(ctx)
            selected = selected?.let { s -> servers.firstOrNull { it.id == s.id } ?: s }
        }
    }
    LaunchedEffect(Unit) {
        syncAll()
        val v = withContext(Dispatchers.IO) { runCatching { Backend.latestVersion() }.getOrNull() }
        if (v != null && v.optInt("version_code") > BuildConfig.VERSION_CODE) {
            infoTitle = "تحديث جديد " + v.optString("version_name"); infoText = v.optString("notes")
            updateUrl = v.optString("apk_url"); dialog = "update"
        }
    }
    LaunchedEffect(err) { err?.let { snack.showSnackbar(it) } }

    fun target() = selected ?: servers.firstOrNull()
    fun startTunnel() {
        val wg = ctx.getSharedPreferences("wg", 0).getString("conf", null)
        val s = target()
        val v2net = ctx.getSharedPreferences("net", 0).getString("v2ray", "").orEmpty()
        if (v2net.isNotBlank() || s?.protocol == "V2Ray") {
            val link = V2Ray.resolve(v2net, s)
            if (link == null) { scope.launch { snack.showSnackbar("هذه الشبكة تحتاج سيرفر V2Ray — اختر سيرفراً من نوع V2Ray") }; return }
            ctx.getSharedPreferences("v2ray", 0).edit().putString("uri", link).apply()
            MahmoudVpnService.start(ctx, Server("v2ray", "", "", "V2Ray", "V2Ray", "", 0))
            return
        }
        if (s != null && s.protocol == "OpenVPN") { scope.launch { OvpnController.upServer(ctx, s) }; return }
        if (wg != null) { scope.launch { WgController.up(ctx, wg) }; return }
        val ov = OvpnController.saved(ctx)
        if (ov != null) { scope.launch { OvpnController.up(ctx, ov, s?.user.orEmpty(), s?.pass.orEmpty()) }; return }
        if (!Backend.enabled && s != null && s.user.isNotBlank()) {
            if (s.protocol != "SSH" && s.protocol != "WebSocket") {
                scope.launch { snack.showSnackbar("بروتوكول ${s.protocol} غير مدعوم بعد") }; return
            }
            ctx.getSharedPreferences("ssh", 0).edit().putString("host", pickHost(s.host)).putInt("port", s.port).putInt("sslport", s.sslPort)
                .putString("user", s.user).putString("pass", s.pass).putString("payload", s.payload.ifBlank { null }).apply()
            MahmoudVpnService.start(ctx, Server("ssh", "", "", "SSH", "SSH", "", 0))
            return
        }
        if (Backend.enabled && s != null) {
            if (s.protocol != "SSH" && s.protocol != "WebSocket") {
                scope.launch { snack.showSnackbar("بروتوكول ${s.protocol} غير مدعوم بعد") }; return
            }
            scope.launch {
                try {
                    val sec = withContext(Dispatchers.IO) { Backend.secrets(s.id) }
                    ctx.getSharedPreferences("ssh", 0).edit().putString("host", pickHost(s.host)).putInt("port", s.port).putInt("sslport", s.sslPort)
                        .putString("user", sec.optString("username")).putString("pass", sec.optString("password"))
                        .putString("payload", sec.optString("payload").ifBlank { null }).apply()
                    MahmoudVpnService.start(ctx, Server("ssh", "", "", "SSH", "SSH", "", 0))
                } catch (e: Exception) { snack.showSnackbar(e.message ?: "فشل جلب بيانات السيرفر") }
            }
        } else if (ctx.getSharedPreferences("ssh", 0).contains("host"))
            MahmoudVpnService.start(ctx, Server("ssh", "", "", "SSH", "SSH", "", 0))
        else s?.let { MahmoudVpnService.start(ctx, it) }
    }
    val vpnPerm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) startTunnel()
    }
    fun connect() {
        if (System.currentTimeMillis() > Repository.expiry(ctx)) { scope.launch { snack.showSnackbar("انتهى الاشتراك") }; return }
        val i = VpnService.prepare(ctx)
        if (i != null) vpnPerm.launch(i) else startTunnel()
    }
    fun importText(t: String, src: String? = null, silent: Boolean = false) {
        val tt = Parser.fixBraces(t)
        // رابط JSON (https فقط): يُحمَّل ويُدمج ويُحفظ للتحديث التلقائي عند كل تشغيل
        if (tt.startsWith("https://")) {
            scope.launch {
                val body = runCatching { Imported.fetch(tt) }.getOrNull()
                if (body == null) snack.showSnackbar("تعذّر تحميل الرابط — تأكد أنه raw وأن المستودع عام") else importText(body, tt, silent)
            }
            return
        }
        if (tt.startsWith("http://")) { scope.launch { snack.showSnackbar("الرابط يجب أن يبدأ بـ https") }; return }
        // JSON فيه خطأ: اعرض موضع الخطأ بدل رسالة عامة
        if (tt.startsWith("{")) {
            val err = runCatching { org.json.JSONObject(tt) }.exceptionOrNull()
            if (err != null) {
                val pos = Regex("at character (\\d+)").find(err.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                val msg = if (pos != null && pos <= tt.length) {
                    val line = tt.substring(0, pos).count { it == '\n' } + 1
                    val ctxs = tt.substring(maxOf(0, pos - 25), minOf(tt.length, pos + 25)).replace('\n', ' ')
                    "JSON غير صالح عند السطر $line: …$ctxs…"
                } else "JSON غير صالح: " + err.message.orEmpty().substringBefore(" of ").take(80)
                scope.launch { snack.showSnackbar(msg) }
                return
            }
        }
        // JSON تحديث: Servers و/أو Networks (يُدمج بالاسم، لا يمسح الباقي)
        if (Parser.isUpdate(tt)) {
            runCatching {
                val r = Imported.merge(ctx, tt)
                if (src != null) Imported.setUrl(ctx, src)
                configs = Imported.networks(ctx).ifEmpty { Repository.sampleConfigs() }
                // أعد تطبيق الشبكة المختارة كي تصل قيم SNI/Payload/Proxy الجديدة للمحرك
                configs.firstOrNull { it.name == netSel }?.let { NetSel.select(ctx, it) }
                syncAll()
                if (!silent || r.sAdd + r.sUpd + r.sDel + r.nAdd + r.nUpd + r.nDel > 0) scope.launch {
                    snack.showSnackbar("سيرفرات: +${r.sAdd} جديد / ${r.sUpd} محدّث / ${r.sDel} محذوف — شبكات: +${r.nAdd} / ${r.nUpd} / ${r.nDel} — السيرفرات المدعومة المعروضة: ${Imported.servers(ctx).size}")
                }
            }.onFailure { scope.launch { snack.showSnackbar("ملف JSON غير صالح (تحقق من الفواصل والأقواس)") } }
            return
        }
        if (OvpnController.looksLikeOvpn(t)) {
            OvpnController.save(ctx, t)
            ctx.getSharedPreferences("ssh", 0).edit().clear().apply()
            ctx.getSharedPreferences("wg", 0).edit().clear().apply()
            scope.launch { snack.showSnackbar("تم حفظ إعداد OpenVPN") }
            return
        }
        val m = Regex("""^\s*(\S+?):(\d+)@(\S+?):(\S+)\s*$""").matchEntire(t)
        if (m != null) {
            val (h, po, u, pw) = m.destructured
            ctx.getSharedPreferences("ssh", 0).edit().putString("host", h).putInt("port", po.toInt())
                .putString("user", u).putString("pass", pw).apply()
            ctx.getSharedPreferences("wg", 0).edit().clear().apply(); OvpnController.clear(ctx)
            scope.launch { snack.showSnackbar("تم حفظ حساب SSH: $h") }
            return
        }
        if (t.contains("[Interface]")) {
            ctx.getSharedPreferences("ssh", 0).edit().clear().apply(); OvpnController.clear(ctx)
            ctx.getSharedPreferences("wg", 0).edit().putString("conf", t).apply()
            scope.launch { snack.showSnackbar("تم حفظ إعداد WireGuard") }
            return
        }
        runCatching { Parser.configs(t) }
            .onSuccess { configs = it; scope.launch { snack.showSnackbar("تم استيراد ${it.size} إعداد") } }
            .onFailure { scope.launch { snack.showSnackbar("ملف غير صالح") } }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importText(ctx.contentResolver.openInputStream(it)!!.bufferedReader().readText()) }
    }
    fun pasteClip() {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        importText(cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty())
    }
    LaunchedEffect(Unit) { // تحديث تلقائي صامت من الرابط المحفوظ
        Imported.url(ctx)?.let { u ->
            val body = runCatching { Imported.fetch(u) }.getOrNull()
            if (body == null) snack.showSnackbar("تعذّر جلب التحديث من GitHub") else importText(body, u, silent = true)
        }
    }
    fun soon(n: String) { scope.launch { drawer.close(); snack.showSnackbar("$n — قريباً") } }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            Text("MAHMOUD VPN PRO", Modifier.padding(20.dp), color = Cyan, fontWeight = FontWeight.Bold)
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Enable Dark Theme", Modifier.weight(1f)); Switch(dark, setDark)
            }
            listOf<Pair<String, () -> Unit>>(
                "Account" to act { dialog = "login"; scope.launch { drawer.close() } },
                "SSH Account" to act { showAccount = true; scope.launch { drawer.close() } },
                "Network Config" to act { screen = "configs"; scope.launch { drawer.close() } },
                "IP Hunt" to act { soon("IP Hunt") },
                "Tethering" to act { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) },
                "Online Update" to act { syncAll(); scope.launch { drawer.close(); snack.showSnackbar("جارٍ التحديث") } },
                "Settings" to act { soon("Settings") },
                "Offline Update" to act { picker.launch(arrayOf("*/*")) },
                "Update from Clipboard" to act { pasteClip() },
                "Clear Data" to act { ctx.getSharedPreferences("cache", 0).edit().clear().apply(); soon("تم المسح") },
                "Earn More Time" to act { dialog = "code"; scope.launch { drawer.close() } },
                "Beginner Tutorial" to act { soon("Tutorial") },
                "Updates Notes" to act { scope.launch {
                    drawer.close()
                    val l = withContext(Dispatchers.IO) { runCatching { Backend.notifications() }.getOrDefault(emptyList()) }
                    infoTitle = "الإشعارات"; infoText = if (l.isEmpty()) "لا توجد إشعارات" else l.joinToString("\n\n"); updateUrl = null; dialog = "info"
                } },
            ).forEach { (t, a) -> NavigationDrawerItem(label = { Text(t) }, selected = false, onClick = a) }
        }
    }) {
        Box(Modifier.fillMaxSize()) {
            TechBackground()
            Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground, snackbarHost = { SnackbarHost(snack) }, topBar = {
                TopAppBar(title = {}, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = { IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, null, tint = Cyan) } },
                    actions = { if (screen != "home") IconButton({ screen = "home" }) { Icon(Icons.Default.Home, null, tint = Cyan) } })
            }) { pad ->
                Box(Modifier.padding(pad)) {
                    if (screen == "home") Home(status, selected, { showServers = true },
                        { if (status == Status.Disconnected) connect() },
                        { MahmoudVpnService.stop(ctx); OvpnController.down(ctx); scope.launch { WgController.down(ctx) } }, ctx, { dialog = "code" },
                        configs.firstOrNull { it.name == netSel }, { screen = "configs" },
                        customRev.let { ctx.getSharedPreferences("ssh", 0).contains("host") || OvpnController.saved(ctx) != null } && !showAccount,
                        { on -> if (on) showAccount = true else { ctx.getSharedPreferences("ssh", 0).edit().clear().apply(); OvpnController.clear(ctx); customRev++; scope.launch { snack.showSnackbar("تم إيقاف Custom Setup") } } })
                    else ConfigsScreen(configs, netSel, { n ->
                        if (n != null && !n.supported()) scope.launch { snack.showSnackbar("هذه الشبكة تحتاج محركاً غير مدعوم بعد (${n.mode})") }
                        else { NetSel.select(ctx, n); netSel = n?.name; scope.launch { snack.showSnackbar(if (n == null) "تم إلغاء الشبكة" else "تم اختيار ${n.name}") } }
                    }, { picker.launch(arrayOf("*/*")) }, { pasteClip() })
                }
            }
        }
    }
    if (showServers) ModalBottomSheet({ showServers = false }) {
        ServerList(servers, { selected = it; showServers = false })
    }
    if (showAccount) AccountDialog(ctx) { msg ->
        showAccount = false
        msg?.let { scope.launch { snack.showSnackbar(it) } }
    }
    when (dialog) {
        "login" -> LoginDialog { msg -> dialog = null; msg?.let { scope.launch { snack.showSnackbar(it) }; syncAll() } }
        "code" -> CodeDialog { msg -> dialog = null; msg?.let { scope.launch { snack.showSnackbar(it) } } }
        "info" -> InfoDialog(infoTitle, infoText, null) { dialog = null }
        "update" -> InfoDialog(infoTitle, infoText, updateUrl) { dialog = null }
    }
}

@Composable
fun Home(status: Status, sel: Server?, openServers: () -> Unit, onStart: () -> Unit, onStop: () -> Unit,
         ctx: Context, addTime: () -> Unit, net: NetConfig?, openNetworks: () -> Unit,
         customOn: Boolean, onCustom: (Boolean) -> Unit) {
    val since by VpnState.since.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    fun fmt(ms: Long) = ms.coerceAtLeast(0).div(1000).let { s -> String.format(java.util.Locale.US, "%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60) }
    val connected = status == Status.Connected
    val connecting = status == Status.Connecting
    val accent = when { connected -> Green; connecting -> Amber; else -> Cyan }
    val statusColor = when { connected -> Green; connecting -> Amber; else -> Color(0xFFEF4444) }
    val cardShape = RoundedCornerShape(50.dp)
    val panel = MaterialTheme.colorScheme.surface

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Image(painterResource(R.drawable.ic_logo_mark), null, Modifier.size(56.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text("MAHMOUD", fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                Text("VPN PRO", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Cyan, letterSpacing = 8.sp)
            }
        }
        Surface(shape = RoundedCornerShape(24.dp), color = panel, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                // 1) السيرفر (فوق)
                Surface(onClick = openServers, shape = cardShape, color = Color.Transparent,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(sel?.flag ?: "\uD83C\uDF10", fontSize = 34.sp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text("⚡ " + (sel?.name ?: "Auto Select Server"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(sel?.country?.ifBlank { null } ?: "Best available", color = Muted, fontSize = 12.sp)
                        }
                        Surface(shape = RoundedCornerShape(10.dp), color = Green.copy(alpha = 0.18f), border = BorderStroke(1.dp, Green)) {
                            Text(sel?.protocol ?: "AUTO", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                color = Green, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                // 2) الحالة + Custom Setup
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Status: ", fontWeight = FontWeight.SemiBold)
                    Text(when { connected -> "Connected"; connecting -> "Connecting"; else -> "Disconnected" }, color = statusColor)
                    Spacer(Modifier.weight(1f))
                    Text("Custom Setup", fontSize = 16.sp)
                    Spacer(Modifier.width(8.dp))
                    Switch(customOn, onCustom)
                }
                Spacer(Modifier.height(12.dp))
                // 3) الشبكة / الهوست (تحت السيرفر)
                Surface(onClick = openNetworks, shape = cardShape, color = Color.Transparent,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(net?.flag ?: "⚡", fontSize = 30.sp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(net?.name ?: "Default (بدون شبكة)", fontWeight = FontWeight.SemiBold)
                            Text(if (net != null) "${net.carrier} | ${net.plan} | ${net.type}" else "اضغط لاختيار شبكة / هوست",
                                color = Muted, fontSize = 12.sp)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = Muted)
                    }
                }
                Spacer(Modifier.height(16.dp))
                // 4) START
                Button(onClick = { if (connected || connecting) onStop() else onStart() },
                    modifier = Modifier.fillMaxWidth().height(60.dp), shape = cardShape,
                    colors = ButtonDefaults.buttonColors(containerColor = if (connected || connecting) Color(0xFFEF4444) else Green,
                        contentColor = Color(0xFF04121A))) {
                    Text(if (connected || connecting) "STOP" else "START", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(14.dp))
                // 5) الوقت المتبقي + إضافة وقت
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Time Left :", color = Muted, fontSize = 13.sp)
                        Text(fmt(Repository.expiry(ctx) - now), fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        if (connected) Text("Connected: " + fmt(now - since), color = accent, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                    Button(addTime, shape = cardShape, colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color(0xFF04121A))) {
                        Text("Add Time", fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun PowerButton(color: Color, active: Boolean, busy: Boolean, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "pw")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "pulse")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spin")
    Box(Modifier.size(270.dp), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center; val r = size.minDimension / 2
            drawCircle(brush = Brush.radialGradient(listOf(color.copy(alpha = if (active || busy) 0.38f else 0.18f), Color.Transparent), c, r),
                radius = r, center = c)
            if (active) drawCircle(color = color.copy(alpha = 0.5f * (1f - pulse)), radius = r * (0.55f + 0.45f * pulse), center = c,
                style = Stroke(3.dp.toPx()))
            drawCircle(color = color.copy(alpha = 0.35f), radius = r * 0.55f, center = c, style = Stroke(2.dp.toPx()))
            if (busy) drawArc(color = color, startAngle = spin, sweepAngle = 100f, useCenter = false,
                topLeft = Offset(c.x - r * 0.55f, c.y - r * 0.55f), size = Size(r * 1.1f, r * 1.1f),
                style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
        }
        Box(Modifier.size(132.dp).clip(CircleShape)
            .background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.6f))))
            .clickable(onClick = onClick), Alignment.Center) {
            Icon(Icons.Default.PowerSettingsNew, null, tint = Color(0xFF04121A), modifier = Modifier.size(58.dp))
        }
    }
}

@Composable
fun ServerList(servers: List<Server>, pick: (Server?) -> Unit) {
    LazyColumn(Modifier.padding(horizontal = 16.dp)) {
        item { ListItem({ Text("Auto Select Server") }, Modifier.clickable { pick(null) }, leadingContent = { Text("⚡") }) }
        servers.groupBy { it.country }.forEach { (c, list) ->
            item { Text("${list[0].flag} $c", Modifier.padding(top = 12.dp), color = Cyan, fontWeight = FontWeight.Bold) }
            items(list) { s -> ListItem({ Text(s.name) }, Modifier.clickable { pick(s) }, trailingContent = { AssistChip({}, { Text(s.protocol) }) }) }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
fun ConfigsScreen(all: List<NetConfig>, selected: String?, onPick: (NetConfig?) -> Unit,
                  importFile: () -> Unit, importClip: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    val list = all.filter { it.name.contains(q, true) && (tab == 1 || it.recommended) }
    Column(Modifier.padding(16.dp)) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search network") }, singleLine = true)
        TabRow(tab, containerColor = Color.Transparent) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Recommended") }); Tab(tab == 1, { tab = 1 }, text = { Text("All Networks") })
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(importFile) { Text("Import file") }; OutlinedButton(importClip) { Text("Clipboard") }
        }
        LazyColumn {
            item {
                ListItem({ Text("Default (بدون شبكة)") }, Modifier.clickable { onPick(null) },
                    leadingContent = { Text("⚡", fontSize = 24.sp) },
                    trailingContent = { if (selected == null) Icon(Icons.Default.Check, null, tint = Cyan) })
            }
            items(list) { c ->
                ListItem({ Text(c.name) }, Modifier.clickable { onPick(c) },
                    supportingContent = { Text("${c.carrier} • ${c.plan} • ${c.type}" + if (c.supported()) "" else " • غير مدعوم") },
                    leadingContent = { Text(c.flag, fontSize = 26.sp) },
                    trailingContent = { if (selected == c.name) Icon(Icons.Default.Check, null, tint = Cyan) })
            }
        }
    }
}

@Composable
fun TechBackground() {
    val t = rememberInfiniteTransition(label = "bg")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Reverse), label = "p")
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF04070D), Color(0xFF081826))))
        for (i in 0..12) { val x = size.width / 12 * i; drawLine(Cyan.copy(alpha = 0.05f), Offset(x, 0f), Offset(x, size.height)) }
        for (i in 0..24) { val y = size.height / 24 * i; drawLine(Cyan.copy(alpha = 0.05f), Offset(0f, y), Offset(size.width, y)) }
        drawCircle(Brush.radialGradient(listOf(Cyan.copy(alpha = 0.25f), Color.Transparent),
            Offset(size.width * p, size.height * 0.3f), size.width * 0.6f), size.width * 0.6f, Offset(size.width * p, size.height * 0.3f))
    }
}


@Composable
fun AccountDialog(ctx: Context, onDone: (String?) -> Unit) {
    val p = remember { ctx.getSharedPreferences("ssh", 0) }
    var host by remember { mutableStateOf(p.getString("host", "") ?: "") }
    var port by remember { mutableStateOf(p.getInt("port", 443).toString()) }
    var user by remember { mutableStateOf(p.getString("user", "") ?: "") }
    var pass by remember { mutableStateOf(p.getString("pass", "") ?: "") }
    var payload by remember { mutableStateOf(p.getString("payload", "") ?: "") }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("SSH Account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(host, { host = it.trim() }, label = { Text("Host / IP") }, singleLine = true)
                OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port (443 = TLS, 80 = WebSocket)") }, singleLine = true)
                OutlinedTextField(user, { user = it.trim() }, label = { Text("Username") }, singleLine = true)
                OutlinedTextField(pass, { pass = it.trim() }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(payload, { payload = it }, label = { Text("Payload (optional)") })
            }
        },
        confirmButton = {
            TextButton({
                val pt = port.toIntOrNull()
                if (host.isBlank() || pt == null || pt !in 1..65535) { onDone("أدخل Host و Port صحيحين"); return@TextButton }
                val e = p.edit().putString("host", host).putInt("port", pt).putString("user", user).putString("pass", pass)
                if (payload.isBlank()) e.remove("payload") else e.putString("payload", payload)
                e.apply()
                ctx.getSharedPreferences("wg", 0).edit().clear().apply(); OvpnController.clear(ctx)
                onDone("تم حفظ الحساب: $host")
            }) { Text("Save") }
        },
        dismissButton = { TextButton({ onDone(null) }) { Text("Cancel") } }
    )
}
