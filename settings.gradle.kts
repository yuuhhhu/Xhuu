pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral(); maven("https://jitpack.io") } }
rootProject.name = "MahmoudVpnPro"
include(":app")

// مكتبة OpenVPN: انسخ مجلد main من ics-openvpn إلى openvpn/ في جذر المشروع
if (file("openvpn/build.gradle").exists() || file("openvpn/build.gradle.kts").exists()) include(":openvpn")

// ===== DIAG مؤقت: يفشل فقط إذا اختلّ توازن الأقواس بعد الترقيع، ويعرض الفرق ثم يُحذف =====
val ovDiag = file("openvpn/build.gradle.kts")
if (ovDiag.exists()) {
    val ls = ovDiag.readLines()
    val df = file("openvpn/ics-diff.txt").takeIf { it.exists() }?.readLines() ?: emptyList()
    if (df.firstOrNull()?.contains("patched=(0, 0)") != true) {
        val d1 = df.take(60).joinToString(" ## ") { it.trim().take(110) }
        val d2 = (maxOf(0, 150) until minOf(ls.size, 191)).joinToString(" ## ") { "${it + 1}: ${ls[it].trim().take(90)}" }
        throw GradleException("OVPN_DIAG total=${ls.size} DIFF[" + d1 + "] LINES[" + d2 + "]")
    }
}
