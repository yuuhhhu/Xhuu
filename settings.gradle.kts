pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "MahmoudVpnPro"
include(":app")

// مكتبة OpenVPN: انسخ مجلد main من ics-openvpn إلى openvpn/ في جذر المشروع
if (file("openvpn/build.gradle").exists() || file("openvpn/build.gradle.kts").exists()) include(":openvpn")
