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
                if (screen != "home") TopAppBar(title = {}, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    navigationIcon = { IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, null, tint = Cyan) } },
                    actions = { if (screen != "home") IconButton({ screen = "home" }) { Icon(Icons.Default.Home, null, tint = Cyan) } })
            }) { pad ->
                Box(Modifier.padding(pad)) {
                    if (screen == "home") Home(status, selected, { showServers = true },
                        { if (status == Status.Disconnected) connect() },
                        { MahmoudVpnService.stop(ctx); OvpnController.down(ctx); scope.launch { WgController.down(ctx) } }, ctx, { dialog = "code" },
                        configs.firstOrNull { it.name == netSel }, { screen = "configs" },
                        customRev.let { ctx.getSharedPreferences("ssh", 0).contains("host") || OvpnController.saved(ctx) != null } && !showAccount,
                        { on -> if (on) showAccount = true else { ctx.getSharedPreferences("ssh", 0).edit().clear().apply(); OvpnController.clear(ctx); customRev++; scope.launch { snack.showSnackbar("تم إيقاف Custom Setup") } } },
                        { scope.launch { drawer.open() } }, { screen = "configs" })
                    else ConfigsScreen(configs, netSel, { n ->
                        if (n != null && !n.supported()) scope.launch { snack.showSnackbar("هذه الشبكة تحتاج محركاً غير مدعوم بعد (${n.mode})") }
                        else { NetSel.select(ctx, n); netSel = n?.name; scope.launch { snack.showSnackbar(if (n == null) "تم إلغاء الشبكة" else "تم اختيار ${n.name}") } }
                    }, { picker.launch(arrayOf("*/*")) }, { pasteClip() })
                }
            }
        }
    }
    if (showServers) androidx.compose.ui.window.Dialog(onDismissRequest = { showServers = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(28.dp), color = Color(0xFF2B2B30),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(max = 640.dp)) {
            ServerList(servers, selected) { selected = it; showServers = false }
        }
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

private fun fmtBytes(b: Long): String = when {
    b < 1024L -> "$b B"
    b < 1048576L -> "${b / 1024} KB"
    b < 1073741824L -> String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)
    else -> String.format(java.util.Locale.US, "%.2f GB", b / 1073741824.0)
}

@Composable
fun Home(status: Status, sel: Server?, openServers: () -> Unit, onStart: () -> Unit, onStop: () -> Unit,
         ctx: Context, addTime: () -> Unit, net: NetConfig?, openNetworks: () -> Unit,
         customOn: Boolean, onCustom: (Boolean) -> Unit, onMenu: () -> Unit, onFile: () -> Unit) {
    val since by VpnState.since.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    fun fmt(ms: Long) = ms.coerceAtLeast(0).div(1000).let { s -> String.format(java.util.Locale.US, "%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60) }
    val connected = status == Status.Connected
    val connecting = status == Status.Connecting
    val statusColor = when { connected -> Green; connecting -> Amber; else -> Color(0xFFEF4444) }
    val statusText = when { connected -> "Connected"; connecting -> "Connecting"; else -> "Disconnected" }

    var rx by remember { mutableLongStateOf(0L) }
    var tx by remember { mutableLongStateOf(0L) }
    LaunchedEffect(connected) {
        if (!connected) { rx = 0L; tx = 0L } else while (true) {
            val s = withContext(Dispatchers.IO) { runCatching { hev.htproxy.TProxyService.TProxyGetStats() }.getOrNull() }
            if (s != null && s.size >= 4) { tx = s[1]; rx = s[3] }
            delay(1000)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_logo_mark), null, Modifier.size(48.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("MAHMOUD VPN PRO", fontSize = 21.sp, fontWeight = FontWeight.Medium)
                Text(if (connected) "Protected" else "Not protected", color = Muted, fontSize = 14.sp)
            }
            IconButton(onFile) { Icon(Icons.Default.Description, null, tint = Gold, modifier = Modifier.size(34.dp)) }
            IconButton(onMenu) { Icon(Icons.Default.GridView, null, tint = Gold, modifier = Modifier.size(34.dp)) }
        }
        Box(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(14.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF241F55), Color(0xFF3A2E6B), Color(0xFF241F55)))), Alignment.Center) {
            Image(painterResource(R.drawable.ic_logo_mark), null, Modifier.size(110.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CloudDownload, null, tint = Gold)
            Spacer(Modifier.width(6.dp))
            Text(fmtBytes(rx), fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            Text(statusText, fontSize = 24.sp, color = statusColor, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text(fmtBytes(tx), fontSize = 15.sp)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Default.CloudUpload, null, tint = Gold)
        }
        Spacer(Modifier.height(12.dp))
        PickCard(openServers, { Text(sel?.flag ?: "\uD83C\uDF10", fontSize = 34.sp) },
            sel?.name ?: "Auto Select Server", sel?.country?.ifBlank { null } ?: "Random Server")
        Spacer(Modifier.height(12.dp))
        PickCard(openNetworks, { Text(net?.flag ?: "⚡", fontSize = 30.sp) },
            net?.name ?: "Default (بدون شبكة)",
            if (net != null) net.carrier.ifBlank { net.type } else "اضغط لاختيار شبكة / هوست")
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Custom Setup", fontSize = 15.sp, color = Muted)
            Spacer(Modifier.weight(1f))
            Switch(customOn, onCustom)
        }
        Text("Connection time", Modifier.align(Alignment.CenterHorizontally), color = Muted, fontSize = 18.sp)
        Text(fmt(if (connected) now - since else 0L), Modifier.align(Alignment.CenterHorizontally),
            fontSize = 44.sp, color = Gold, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            PowerButton(if (connected) Green else if (connecting) Amber else Gold, connecting, statusText) {
                if (connected || connecting) onStop() else onStart()
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Time Left", color = Muted, fontSize = 13.sp)
                Text(fmt(Repository.expiry(ctx) - now), fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
            Button(addTime, shape = RoundedCornerShape(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color(0xFF1A1500))) {
                Text("Add Time", fontSize = 16.sp)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PickCard(onClick: () -> Unit, lead: @Composable () -> Unit, title: String, sub: String) {
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), color = PanelColor, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(48.dp), Alignment.Center) { lead() }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(sub, color = Muted, fontSize = 13.sp, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF2A2566)), Alignment.Center) {
                Icon(Icons.Default.ChevronRight, null, tint = Gold)
            }
        }
    }
}

@Composable
fun PowerButton(color: Color, busy: Boolean, label: String, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "pw")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spin")
    Box(Modifier.size(250.dp).clip(CircleShape).clickable(onClick = onClick), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center; val r = size.minDimension / 2
            drawCircle(Maroon, radius = r, center = c)
            drawCircle(Color(0xFF1E1A4D), radius = r * 0.90f, center = c)
            drawCircle(Color(0xFF1A1647), radius = r * 0.74f, center = c)
            drawCircle(color, radius = r * 0.74f, center = c, style = Stroke(4.dp.toPx()))
            if (busy) drawArc(color = Color.White, startAngle = spin, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(c.x - r * 0.74f, c.y - r * 0.74f), size = Size(r * 1.48f, r * 1.48f),
                style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.PowerSettingsNew, null, tint = Color(0xFFE8E6FF), modifier = Modifier.size(64.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, fontSize = 18.sp, color = Color(0xFFE8E6FF))
        }
    }
}

@Composable
fun PickRow(selected: Boolean, onClick: () -> Unit, lead: @Composable () -> Unit, title: String, sub: String,
            tag: String = "", dim: Boolean = false) {
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp),
        color = if (selected) Color(0xFF455560) else Color(0xFF2B2B30),
        border = BorderStroke(if (selected) 2.5.dp else 1.5.dp, Gold), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(48.dp), Alignment.Center) { lead() }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, color = Color(0xFFF2F2F2).copy(alpha = if (dim) 0.5f else 1f))
                if (sub.isNotBlank()) Text(sub, fontSize = 13.sp, color = Muted)
            }
            if (tag.isNotBlank()) {
                Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFF1F4D45)) {
                    Text(tag, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = Color(0xFF6EE7B7), fontSize = 14.sp)
                }
                Spacer(Modifier.width(10.dp))
            }
            Box(Modifier.size(30.dp).clip(CircleShape).background(if (selected) Green else Color.Transparent)
                .border(2.dp, if (selected) Green else Color(0xFFBBBBBB), CircleShape), Alignment.Center) {
                if (selected) Icon(Icons.Default.Check, null, tint = Color(0xFF0B2A20), modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
fun ServerList(servers: List<Server>, selected: Server?, pick: (Server?) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PickRow(selected == null, { pick(null) }, { Image(painterResource(R.drawable.ic_logo_mark), null, Modifier.size(44.dp)) },
                "Auto Select Server", "Random Server", "Auto")
        }
        items(servers) { s ->
            PickRow(selected?.id == s.id, { pick(s) }, { Text(s.flag, fontSize = 30.sp) }, s.name, s.country, s.protocol)
        }
    }
}

@Composable
fun ConfigsScreen(all: List<NetConfig>, selected: String?, onPick: (NetConfig?) -> Unit,
                  importFile: () -> Unit, importClip: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    val list = all.filter { it.name.contains(q, true) && (tab == 1 || it.recommended) }
    Column(Modifier.padding(16.dp)) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
            placeholder = { Text("Search network name", color = Color.Gray) },
            trailingIcon = { Icon(Icons.Default.Search, null, tint = Gold) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                focusedTextColor = Color.Black, unfocusedTextColor = Color.Black,
                focusedBorderColor = Gold, unfocusedBorderColor = Gold, cursorColor = Color.Black))
        TabRow(tab, containerColor = Color.Transparent, contentColor = Gold) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Recommended") }); Tab(tab == 1, { tab = 1 }, text = { Text("All Networks") })
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(importFile) { Text("Import file") }; OutlinedButton(importClip) { Text("Clipboard") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                PickRow(selected == null, { onPick(null) }, { Text("⚡", fontSize = 26.sp) }, "Default (بدون شبكة)", "No network")
            }
            items(list) { c ->
                PickRow(selected == c.name, { onPick(c) }, { Text(c.flag, fontSize = 26.sp) }, c.name,
                    c.carrier.ifBlank { c.plan }, if (c.supported()) c.type else "غير مدعوم", dim = !c.supported())
            }
        }
    }
}

@Composable
fun TechBackground() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0E0B26), Color(0xFF130F33))))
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
