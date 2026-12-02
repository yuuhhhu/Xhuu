import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// ضع url و key في ملف supabase.properties بجذر المشروع (غير موجود في الـ zip فلا يُمحى عند التحديث)
val sbProps = Properties().apply {
    rootProject.file("supabase.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

val hasOvpn = rootProject.file("openvpn/build.gradle").exists() || rootProject.file("openvpn/build.gradle.kts").exists()

android {
    namespace = "com.mahmoud.vpnpro"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.mahmoud.vpnpro"
        minSdk = 24; targetSdk = 35
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        if (hasOvpn) {
            // الأبعاد/النكهات تُكتشف تلقائياً من مكتبة OpenVPN (scripts/patch-openvpn.py يكتب ics-flavors.txt)
            val ff = rootProject.file("openvpn/ics-flavors.txt")
            val pairs = if (ff.exists()) ff.readLines().map { it.trim() }.filter { it.contains("=") && !it.startsWith("?") } else emptyList()
            if (pairs.isEmpty()) {
                missingDimensionStrategy("implementation", "skeleton", "ui")
                missingDimensionStrategy("ovpnimpl", "ovpn23")
            } else {
                pairs.forEach { missingDimensionStrategy(it.substringBefore("="), it.substringAfter("=")) }
            }
        }
        versionCode = 1; versionName = "1.0.0"
        buildConfigField("String", "SERVERS_URL", "\"${sbProps.getProperty("serversUrl", "").trim()}\"")
        // رابط JSON للتحديث التلقائي: متغير بيئة UPDATE_URL (GitHub Actions) أو updateUrl في supabase.properties
        buildConfigField("String", "UPDATE_URL", "\"${(System.getenv("UPDATE_URL") ?: sbProps.getProperty("updateUrl", "https://raw.githubusercontent.com/yuuhhhu/Xhuu/main/update-sample.json")).trim()}\"")
        buildConfigField("String", "SUPABASE_URL", "\"${sbProps.getProperty("url", "").trim()}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${sbProps.getProperty("key", "").trim()}\"")
    }
    System.getenv("ANDROID_NDK_HOME")?.let { ndkPath = it; ndkVersion = file(it).name }
    externalNativeBuild { ndkBuild { path = file("src/main/jni/Android.mk") } }
    packaging {
        jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/libxray.so" }
        resources { excludes += setOf("META-INF/versions/**", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/INDEX.LIST") } }
    sourceSets.getByName("main").java.srcDir(if (hasOvpn) "src/ovpn/java" else "src/stub/java")
    buildFeatures { compose = true; buildConfig = true }
    buildTypes { release { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
    compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    if (hasOvpn) implementation(project(":openvpn"))
    implementation("com.hierynomus:sshj:0.38.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    implementation("com.wireguard.android:tunnel:1.0.20230706")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
