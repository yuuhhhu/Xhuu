# MAHMOUD VPN PRO
Kotlin + Jetpack Compose + Material 3. افتح المجلد في Android Studio ثم Build > Build APK.
- `SERVERS_URL` / `SUPABASE_ANON_KEY` في app/build.gradle.kts (الـ anon key عام وآمن مع RLS).
- JSON السيرفرات: [{"id","country","flag","name","protocol","host","port"}]
- JSON الإعدادات: [{"id","name","flag","carrier","plan","type","recommended"}]
- الأنفاق: نفّذ TunnelEngine لكل بروتوكول وسجّله في Engines.register(...).
- Admin Panel: ابنِه كموقع ويب منفصل (Supabase Auth + جداول servers/configs/subscriptions/notifications/app_versions)
  مع Row Level Security بحيث يكتب المدير فقط. لا تضع لوحة الإدارة داخل APK.

## تحديث السيرفرات والهوستات عبر JSON
الاستيراد: Network Config > Import file / Clipboard، أو الصق رابط `https://...` يشير إلى ملف JSON.
- الجذر يحتوي `Servers` و/أو `Networks` (أو `Hosts`)، ويكفي أحدهما؛ ما لم يُذكر لا يتغير.
- الدمج بالاسم (`Name`): الجديد يُضاف، الموجود تتحدّث الحقول المذكورة فقط، و`"delete": true` يحذف العنصر.
- `"replace": true` في الجذر يستبدل القائمة المذكورة بالكامل بدل الدمج.
- القيم التي تحتوي `REDACTED` تُتجاهل ولا تمسح بيانات صحيحة محفوظة.
- عند الاستيراد من رابط يُحفظ الرابط ويُحدَّث تلقائياً (بصمت) عند كل تشغيل للتطبيق.
- أسماء الحقول غير حساسة لحالة الأحرف. مثال كامل: `update-sample.json`.

### التحديث من GitHub
1. ضع ملف JSON في المستودع (مثل `update.json`) واستخدم رابط الصفحة أو الرابط الخام؛ التطبيق يحوّل `github.com/.../blob/...` إلى `raw.githubusercontent.com` تلقائياً.
2. لتفعيله دون إدخال يدوي عند كل تثبيت، مرّر الرابط وقت البناء: في GitHub Actions عيّن `env: UPDATE_URL: https://raw.githubusercontent.com/USER/REPO/main/update.json` (أو `updateUrl=` في supabase.properties محلياً).
3. بعد أي commit على الملف يتحدّث التطبيق عند التشغيل التالي. ملاحظة: GitHub raw يخزّن مؤقتاً نحو 5 دقائق، والمستودعات الخاصة غير مدعومة (يجب أن يكون المستودع عاماً).
