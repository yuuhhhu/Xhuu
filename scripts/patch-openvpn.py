import re, sys, pathlib

d = pathlib.Path(sys.argv[1])
bf = next((d / n for n in ("build.gradle.kts", "build.gradle") if (d / n).exists()), None)
if bf is None:
    sys.exit("لا يوجد build.gradle في " + str(d))
s = bf.read_text(encoding="utf-8")
orig = s

def drop_block(s, name_re):
    pat = re.compile(r'^[ \t]*(?:' + name_re + r')\s*(?:\([^)]*\))?\s*\{', re.M)
    while True:
        m = pat.search(s)
        if not m:
            return s
        j, depth = m.end(), 1
        while depth and j < len(s):
            depth += (s[j] == '{') - (s[j] == '}')
            j += 1
        s = s[:m.start()] + s[j:]

# 1) من تطبيق إلى مكتبة (بدون أي version يتعارض مع الـ root)
s = re.sub(r'alias\(libs\.plugins\.[\w.\-]*application[\w.\-]*\)', 'id("com.android.library")', s)
s = re.sub(r'alias\(libs\.plugins\.[\w.\-]*kotlin[\w.\-]*android[\w.\-]*\)', 'id("org.jetbrains.kotlin.android")', s)
s = s.replace("com.android.application", "com.android.library")

# 2) إعدادات خاصة بالتطبيق فقط
s = re.sub(r'^[ \t]*(applicationId|versionCode|versionName|testApplicationId)\b.*\n', '', s, flags=re.M)
for blk in (r'bundle', r'dependenciesInfo', r'(?:android\.)?applicationVariants\.\w+'):
    s = drop_block(s, blk)
bf.write_text(s, encoding="utf-8")

# تشخيص: يظهر في سجل خطوة "Fetch OpenVPN library"
import difflib
print("=== diff (orig -> patched) ===")
for l in difflib.unified_diff(orig.splitlines(), s.splitlines(), "orig", "patched", lineterm="", n=1):
    print(l)
lines = s.splitlines()
print("=== last 45 lines of patched build file (total %d) ===" % len(lines))
for i in range(max(0, len(lines) - 45), len(lines)):
    print("%d: %s" % (i + 1, lines[i]))

# 3) المانيفست: إزالة أيقونة الإقلاع وسمات application التي تتعارض مع تطبيقنا
attrs = ("icon", "roundIcon", "label", "theme", "allowBackup", "usesCleartextTraffic", "banner")
for mf in d.rglob("AndroidManifest.xml"):
    t = mf.read_text(encoding="utf-8")
    t = re.sub(r'\s*<category\s+android:name="android\.intent\.category\.(?:LEANBACK_)?LAUNCHER"\s*/>', '', t)
    def fix(m):
        tag = m.group(0)
        for a in attrs:
            tag = re.sub(r'\s+android:' + a + r'="[^"]*"', '', tag)
        return tag
    t = re.sub(r'<application\b[^>]*>', fix, t, count=1)
    mf.write_text(t, encoding="utf-8")
print("patched:", bf)
