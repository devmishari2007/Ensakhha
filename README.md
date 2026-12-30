# انسخها — Ensakhha

**استخرج النص من الشاشة أو الصور، انسخه أو ترجمه — الاستخراج دائمًا على جهازك**
**Extract text from your screen or images, copy or translate it — extraction always stays on your phone**


تطبيق أندرويد عربي (RTL): زر عائم فوق التطبيقات يلتقط الشاشة
بموافقتك ويعرض مربعات فوق كل سطر — اضغط ما تريد نسخه أو ترجمته.
التعرف الضوئي يعمل دون إنترنت من أول تشغيل، والترجمة أوفلاين بحزم
لغات تنزّلها بضغطتك.

An Arabic (RTL) Android app: a floating button over other apps
captures the screen with your consent and boxes every line — tap what
you want to copy or translate. OCR works offline from first launch;
translation works offline with language packs you download yourself.

## المزايا / Features

- **عدسة شاشة**: التقاط بموافقة MediaProjection لكل جلسة، مربعات
  مظللة فوق الأسطر، نسخ المحدد أو الكل، تحديد منطقة صغيرة بمقابض
  وعدسة مكبرة، واستخراج بتمريرات متعددة مدمجة بالثقة لرفع الدقة.
- **Screen lens**: per-session MediaProjection consent, shaded boxes
  over lines, copy selection or all, small-region selection with
  handles and a magnifier, multi-pass confidence-merged OCR.
- **OCR عربي/إنجليزي دون نت** (Tesseract، بيانات مضمنة) — لا صورة
  تغادر الجوال أبدًا.
- **Offline Arabic/English OCR** (Tesseract, bundled data) — no image
  ever leaves the phone.
- **ترجمة موحدة في كل المواضع**: ٥٩ لغة مع بحث، تبديل ⇄، تذكّر آخر
  زوج؛ أوفلاين إن كانت الحزمتان منزّلتين، وإلا تختار بنفسك ترجمة
  نص بالإنترنت (النص فقط، بضغطتك الصريحة) أو تنزيل الحزمة.
- **One translation sheet everywhere**: 59 languages with search, ⇄
  swap, remembered pair; offline when both packs are downloaded,
  otherwise you explicitly choose online text translation (text only,
  your tap) or downloading the pack.
- **حزم لغة قابلة للمشاركة**: تصدير/استيراد ملف واحد ببصمات
  SHA-256 واختبار فعلي بعد الاستيراد، دون نت.
- **Shareable language packs**: export/import one file with SHA-256
  checks and a real test after import, fully offline.
- **سجل ومكتبة** مع بحث وتثبيت وتصدير وأدوات نص ونطق، إجراء تحديد
  النص «انسخها» (PROCESS_TEXT)، استقبال مشاركة نص/صورة، وبلاطة
  إعدادات سريعة.
- **History/library** with search, pinning, export, text tools and
  speech; a PROCESS_TEXT action, share-target for text/images, and a
  Quick Settings tile.
- **«حفظ ما أنسخه» اختياري ومطفأ افتراضيًا**، يُفحص فقط عند فتح
  التطبيق أو ضغط الزر العائم، مع مرشح محتوى حساس مفعّل افتراضيًا.
- **"Save what I copy" is opt-in and off by default**, checked only
  when you open the app or tap the floating button, with a sensitive
  content filter on by default.

## الخصوصية وحدود بصراحة / Privacy and honest limits

استخراج النص على الجهاز دائمًا. الإنترنت يُستخدم فقط لتنزيل حزم
اللغات بضغطتك، أو لترجمة نص بالإنترنت بضغطتك الصريحة (يُرسل النص
وحده إلى MyMemory، لا صورة أبدًا). الشاشات المحمية تظهر سوداء بنظام
أندرويد ولا يمكن تجاوزها؛ خط اليد والنص المزخرف أو الصغير جدًا
دقته أضعف؛ لا مراقبة صامتة للحافظة بالخلفية (حد أندرويد).

Text extraction is always on-device. The internet is used only to
download language packs on your tap, or for online text translation
on your explicit tap (text only to MyMemory, never an image).
Protected screens render black by Android design and cannot be
bypassed; handwriting and decorative or tiny text are less accurate;
no silent background clipboard monitoring (an Android limit).

## المطوّر / Developer

**Dev Mishari** — داخل التطبيق قسم «معلوماتي» فيه روابط التواصل:
واتساب، تيليغرام [@TheLoneSpider](https://t.me/TheLoneSpider)،
القناة [TheLoneSpiderDev](https://t.me/TheLoneSpiderDev)، إنستغرام
[@dev_mishari](https://instagram.com/dev_mishari)، يوتيوب
[@thelonespiderdev](https://youtube.com/@thelonespiderdev)، وزر
GitHub يربط هذا المستودع.

Inside the app, the «معلوماتي» (My info) section links the developer's
public contact channels and this GitHub repository.

## البناء / Build

المتطلبات: JDK 17، Android SDK ‏(`platforms;android-34` +
`build-tools;34.0.0`)، و`curl` و`python3` لأول بناء فقط.

```bash
./build.sh            # ينتج Ensakhha.apk
./tests/run.sh        # اختبارات المنطق على JVM
```

لا Gradle: البناء بأدوات أندرويد مباشرة (aapt2 + javac + d8 +
zipalign + apksigner). المكتبات الثنائية وبيانات اللغة والخطوط **ليست
في هذا المستودع** (لقطة نصية فقط)؛ `fetch-deps.sh` يجلبها أول مرة من
مصادرها الرسمية (Maven Central / Google Maven / JitPack / GitHub)
ويتحقق من بصمة SHA-256 لكل ملف قبل استخدامه، ثم تُحفظ محليًا
ويُتخطى جلبها بعد ذلك.

أول بناء يولّد مفتاح توقيع خاصًا بالباني
(`*-release.p12` + `signing.properties`) — احتفظ بهما سرًا وبنسخة
احتياطية، فالنسخ القادمة يجب أن تُوقَّع بالمفتاح نفسه لتثبت فوق
هذه النسخة. البناء من هذا السورس **ليس** موقّعًا بمفتاح المطوّر
الرسمي ولا يحدّث تثبيتًا رسميًا.

Requirements: JDK 17, Android SDK (`platforms;android-34` +
`build-tools;34.0.0`), plus `curl` and `python3` for the first build.
No Gradle — the build uses the Android tools directly. Binary
libraries, language data and fonts are **not stored in this
repository** (text-only snapshot); `fetch-deps.sh` downloads them once
from their official sources (Maven Central / Google Maven / JitPack /
GitHub), verifying a pinned SHA-256 for every file. The first build
generates your own builder signing key — keep it private and backed
up. Builds from this source are not signed with the developer's
official key and cannot update an official install.

## المكتبات والرخص / Libraries and licenses

كود التطبيق نفسه برخصة MIT (انظر [LICENSE](LICENSE)). المكتبات
الثنائية تُجلب وقت البناء ولا تُرفع هنا: Tesseract وTesseract4Android
وبيانات tessdata وAndroidX وOkHttp/Okio (Apache-2.0)، وأيقونات
Simple Icons (CC0-1.0). أما **Google ML Kit Translate** وخدمات
Google Play وDataTransport وFirebase Components فهي مكوّنات Google
تخضع لشروطها — ML Kit:
<https://developers.google.com/ml-kit/terms> — ولا يشملها ترخيص MIT
الخاص بهذا التطبيق؛ من يبني ويوزّع يلتزم بشروط Google تلك. التفاصيل
والمصادر والبصمات في
[THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt) ومجلد
[licenses/](licenses/)، وتبقى مع أي بناء.

The app code is MIT-licensed (see [LICENSE](LICENSE)). Binary
libraries are fetched at build time, not stored here: Tesseract,
Tesseract4Android, tessdata, AndroidX and OkHttp/Okio (Apache-2.0),
Simple Icons brand marks (CC0-1.0). **Google ML Kit Translate**,
Google Play services, DataTransport and Firebase Components are
Google components under Google's terms — ML Kit:
<https://developers.google.com/ml-kit/terms> — and are not covered by
this app's MIT license; anyone building and distributing must comply
with those terms. Details, sources and hashes are in
[THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt) and
[licenses/](licenses/) and must stay with any build.
