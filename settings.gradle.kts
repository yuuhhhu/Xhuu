pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "MahmoudVpnPro"
include(":app")

// مكتبة OpenVPN: انسخ مجلد main من ics-openvpn إلى openvpn/ في جذر المشروع
if (file("openvpn/build.gradle").exists() || file("openvpn/build.gradle.kts").exists()) include(":openvpn")

// ===== DIAG مؤقت: يعرض أسطر openvpn/build.gradle.kts في خطأ البناء ثم يُحذف =====
val ovDiag = file("openvpn/build.gradle.kts")
if (ovDiag.exists()) {
    val ls = ovDiag.readLines()
    val from = maxOf(0, 190)
    val to = minOf(ls.size, 216)
    throw GradleException("OVPN_DIAG total=${ls.size} :: " + (from until to).joinToString(" ## ") { "${it + 1}: ${ls[it].trim()}" })
}
