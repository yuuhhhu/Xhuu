package com.mahmoud.vpnpro

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ErrColor = Color(0xFFF87171)

@Composable
fun LoginDialog(onDone: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    val inside = remember { Backend.loggedIn }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    fun run(msg: String, block: () -> Unit) {
        scope.launch {
            busy = true; err = null
            try { withContext(Dispatchers.IO) { block() }; onDone(msg) } catch (e: Exception) { err = e.message ?: "خطأ" }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(if (inside) "الحساب" else "تسجيل الدخول") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!Backend.enabled) Text("الخادم غير مُعدّ (ملف supabase.properties)")
                else if (inside) Text("أنت مسجّل الدخول")
                else {
                    OutlinedTextField(email, { email = it.trim() }, label = { Text("Email") }, singleLine = true)
                    OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation())
                }
                err?.let { Text(it, color = ErrColor) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && Backend.enabled, onClick = {
                if (inside) { Backend.logout(); onDone("تم تسجيل الخروج") }
                else run("تم تسجيل الدخول") { Backend.login(email, pass) }
            }) { Text(if (inside) "تسجيل الخروج" else "دخول") }
        },
        dismissButton = {
            Row {
                if (!inside && Backend.enabled) TextButton(enabled = !busy, onClick = { run("تم إنشاء الحساب") { Backend.signUp(email, pass) } }) { Text("حساب جديد") }
                TextButton({ onDone(null) }) { Text("إغلاق") }
            }
        }
    )
}

@Composable
fun CodeDialog(onDone: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("إضافة وقت") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!Backend.enabled) Text("الخادم غير مُعدّ (ملف supabase.properties)")
                else if (!Backend.loggedIn) Text("سجّل الدخول أولاً من القائمة الجانبية ← Account")
                else OutlinedTextField(code, { code = it.trim().uppercase() }, label = { Text("كود التفعيل") }, singleLine = true)
                err?.let { Text(it, color = ErrColor) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && Backend.enabled && Backend.loggedIn && code.isNotBlank(), onClick = {
                scope.launch {
                    busy = true; err = null
                    try { withContext(Dispatchers.IO) { Backend.redeem(code) }; onDone("تمت إضافة الوقت") }
                    catch (e: Exception) { err = e.message ?: "خطأ" }
                    busy = false
                }
            }) { Text("تفعيل") }
        },
        dismissButton = { TextButton({ onDone(null) }) { Text("إغلاق") } }
    )
}

@Composable
fun InfoDialog(title: String, text: String, url: String?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val canOpen = url != null && url.startsWith("https://")
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            if (canOpen) TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))); onClose() }) { Text("تحميل") }
            else TextButton(onClose) { Text("حسناً") }
        },
        dismissButton = { if (canOpen) TextButton(onClose) { Text("لاحقاً") } }
    )
}
