# رسائل alpha — تطبيق سطح المكتب والأندرويد

تطبيقان مستقلان (Windows EXE و Android APK) لصندوق رسائل مجتمع **alpha**، يفتحان التطبيق في **نافذة مستقلة** بأيقونته واسمه وبدون متصفح، مع إشعارات أصلية للرسائل الجديدة.

- خدمة الصندوق: <https://alpha-form-to-discord.mmoalabri01.workers.dev/>
- صفحة التنزيلات (Releases): <https://github.com/mmoalabri01-hash/alpha-inbox-app/releases/latest>

## التنزيل

| النظام | الملف | الرابط |
|---|---|---|
| Android 6.0+ | `alpha-Inbox-1.0.0.apk` | [تحميل APK](https://github.com/mmoalabri01-hash/alpha-inbox-app/releases/download/v1.0.0/alpha-Inbox-1.0.0.apk) |
| Windows 10/11 (x64) | `alpha-Inbox-Setup-1.0.0.exe` | [تحميل EXE](https://github.com/mmoalabri01-hash/alpha-inbox-app/releases/download/v1.0.0/alpha-Inbox-Setup-1.0.0.exe) |

### التثبيت
- **Android:** افتح ملف APK، واسمح بالتثبيت من مصادر غير معروفة عند طلب النظام (لأن التطبيق موقّع بشهادة مطوّر خاصة وليس عبر Google Play).
- **Windows:** شغّل ملف EXE (تثبيت تلقائي). إذا ظهرت رسالة حماية Windows فاختر **More info** ثم **Run anyway** (التطبيق غير موقّع بشهادة مدفوعة).

## الإشعارات

1. سجّل الدخول إلى الصندوق داخل التطبيق.
2. اضغط زر **تفعيل الإشعارات** (أيقونة الجرس) في أعلى الصفحة، ثم اسمح بالإشعارات عند طلب النظام.
3. عند وصول رسالة جديدة ستظهر إشعارًا في نظام التشغيل (Windows: إشعار سطح المكتب، Android: إشعار في شريط الحالة) مع تحديث عدّاد الرسائل غير المقروءة في عنوان النافذة.
4. على Android 13+ يُطلب إذن `POST_NOTIFICATIONS` مرة واحدة تلقائيًا عند أول ضغطة على الجرس.

> ملاحظة: الإشعارات تعتمد على فحص الصندوق كل 15 ثانية داخل التطبيق؛ لذلك تصلك الإشعارات ما دام التطبيق قيد التشغيل (حتى لو كانت النافذة مصغّرة على Windows). إذا أغلقت التطبيق تمامًا على Android فلن يستمر الفحص حتى تفتحه مجددًا.

## البنية

```
windows/   تطبيق Electron (نافذة مستقلة + إذن الإشعارات + حفظ جلسة الدخول)
android/   تطبيق Android WebView (جسر Notification أصلي + قناة إشعارات + إذن Android 13)
```

- **Windows:** Electron 44، يحمّل صفحة الصندوق داخل نافذة التطبيق فقط، ويفتح الروابط الخارجية في المتصفح الافتراضي، ويحفظ كوكي الجلسة بين التشغيلات.
- **Android:** WebView مع `addDocumentStartJavaScript` لتعريف `Notification` داخل الصفحة وربطه بإشعارات Android الأصلية عبر جسر `AlphaNotify`، بدون متصفح خارجي.

## البناء من المصدر

### Windows
```bash
cd windows
npm install
npm run build
```
الناتج: `windows/dist/alpha-Inbox-Setup-1.0.0.exe`

### Android
```bash
cd android
# أنشئ keystore.properties و keystore خاص بك (انظر keystore.properties.example)
gradle assembleRelease
```
الناتج: `app/build/outputs/apk/release/app-release.apk`

> ملفات التوقيع الخاصة (keystore و keystore.properties و local.properties) غير مرفوعة في المستودع.

## License
MIT
