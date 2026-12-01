import re, sys, pathlib, difflib

d = pathlib.Path(sys.argv[1])
bf = next((d / n for n in ("build.gradle.kts", "build.gradle") if (d / n).exists()), None)
if bf is None:
    sys.exit("لا يوجد build.gradle في " + str(d))
s = bf.read_text(encoding="utf-8")
orig = s
(d / "ics-build.orig.txt").write_text(orig, encoding="utf-8")

def skip(s, i):
    """إن بدأ عند i نص/تعليق/محرف فيعيد نهايته، وإلا None."""
    n = len(s)
    if s.startswith('//', i):
        j = s.find('\n', i); return n if j < 0 else j
    if s.startswith('/*', i):
        j = s.find('*/', i + 2); return n if j < 0 else j + 2
    if s.startswith('"""', i):
        j = s.find('"""', i + 3); return n if j < 0 else j + 3
    if s[i] in '"\'':
        q = s[i]; i += 1
        while i < n and s[i] != q:
            i += 2 if s[i] == '\\' else 1
        return i + 1
    return None

def balance(s):
    b = p = i = 0
    while i < len(s):
        j = skip(s, i)
        if j is not None:
            i = j; continue
        c = s[i]
        b += (c == '{') - (c == '}')
        p += (c == '(') - (c == ')')
        i += 1
    return b, p

def find_close(s, open_idx):
    depth, i = 0, open_idx
    while i < len(s):
        j = skip(s, i)
        if j is not None:
            i = j; continue
        c = s[i]
        if c == '{': depth += 1
        elif c == '}':
            depth -= 1
            if depth == 0: return i
        i += 1
    return -1

def drop_block(s, name_re):
    pat = re.compile(r'^[ \t]*(?:' + name_re + r')\s*(?:\([^)]*\))?\s*\{', re.M)
    pos = 0
    while True:
        m = pat.search(s, pos)
        if not m:
            return s
        end = find_close(s, m.end() - 1)
        if end < 0:
            pos = m.end(); continue
        s = s[:m.start()] + s[end + 1:]
        pos = m.start()

# 1) من تطبيق إلى مكتبة (بدون أي version يتعارض مع الـ root)
s = re.sub(r'alias\(libs\.plugins\.[\w.\-]*application[\w.\-]*\)', 'id("com.android.library")', s)
s = re.sub(r'alias\(libs\.plugins\.[\w.\-]*kotlin[\w.\-]*android[\w.\-]*\)', 'id("org.jetbrains.kotlin.android")', s)
s = s.replace("com.android.application", "com.android.library")

# 2) إعدادات خاصة بالتطبيق فقط
s = re.sub(r'^[ \t]*(applicationId|applicationIdSuffix|versionCode|versionName|versionNameSuffix|testApplicationId)\b.*\n', '', s, flags=re.M)
for blk in (r'bundle', r'dependenciesInfo'):
    s = drop_block(s, blk)
# توليد SWIG ضروري للمكتبة: نحوّله إلى libraryVariants بدل حذفه (الحذف كان يكسر الأقواس)
s = s.replace('applicationVariants', 'libraryVariants')
s = re.sub(r'\bApplicationVariant\b', 'LibraryVariant', s)
bf.write_text(s, encoding="utf-8")

# 2.5) اكتشاف أبعاد/نكهات المكتبة تلقائياً ليستخدمها app/build.gradle.kts في missingDimensionStrategy
def detect_flavors(src):
    res = {}
    m = re.search(r'productFlavors\s*\{', src)
    if not m:
        return res
    end = find_close(src, m.end() - 1)
    body = src[m.end():end]
    for fm in re.finditer(r'(?:create|register|maybeCreate|getByName)\(\s*"([\w\-]+)"\s*\)\s*\{', body):
        e = find_close(body, fm.end() - 1)
        blk = body[fm.end():e] if e > 0 else ""
        dm = re.search(r'dimension\s*=\s*"([\w\-]+)"', blk)
        res.setdefault(dm.group(1) if dm else "?", []).append(fm.group(1))
    return res

flv = detect_flavors(s)
prefer = ("ovpn23", "skeleton", "ui")
lines = []
for dim, names in flv.items():
    pick = next((x for x in prefer if x in names), names[0])
    lines.append("%s=%s" % (dim, pick))
(d / "ics-flavors.txt").write_text("\n".join(lines), encoding="utf-8")
print("FLAVORS detected:", flv, "->", lines)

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

# 4) تشخيص: الفرق + توازن الأقواس (يقرؤه settings.gradle.kts المؤقت)
diff = list(difflib.unified_diff(orig.splitlines(), s.splitlines(), "orig", "patched", lineterm="", n=0))
(d / "ics-diff.txt").write_text(
    "BALANCE orig=%s patched=%s\n" % (balance(orig), balance(s)) + "\n".join(diff), encoding="utf-8")
print("patched:", bf, "balance orig/patched:", balance(orig), balance(s))

# 5) R.id في المكتبة يجب أن تكون ثوابت (switch/case في كود ics-openvpn). نضمنها هنا بغض النظر عن gradle.properties
#    (لأن خطوة Unzip قد تستبدل gradle.properties بنسخة من الـ zip)
for gp in (d.parent / "gradle.properties", pathlib.Path.home() / ".gradle" / "gradle.properties"):
    try:
        gp.parent.mkdir(parents=True, exist_ok=True)
        cur = gp.read_text(encoding="utf-8") if gp.exists() else ""
        if "android.nonFinalResIds" not in cur:
            gp.write_text(cur.rstrip("\n") + "\nandroid.nonFinalResIds=false\n", encoding="utf-8")
        print("nonFinalResIds ensured in", gp)
    except Exception as e:
        print("warn:", gp, e)
