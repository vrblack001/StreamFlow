# MuslimTube (StreamFlow) 🎬

تطبيق يوتيوب إسلامي خفيف لأندرويد مبني بـ Kotlin و Jetpack Compose، يحترم الخصوصية ويعمل بواجهة عربية وإنجليزية مع دعم كامل للاتجاه من اليمين إلى اليسار (RTL).
A privacy-first Islamic YouTube client for Android built with Kotlin and Jetpack Compose, with full Arabic/English UI and RTL support.

> **Package:** `dev.streamflow.android` · **Version:** `2.3.1` · **Min Android:** 10 (API 29) · **Target/Compile SDK:** 35

---

## ✨ الميزات | Features

| الميزة | Feature | الحالة |
|---|---|---|
| تشغيل الفيديو عبر Piped مع التبديل التلقائي بين الخوادم | Video streaming via Piped API with automatic failover | ✅ |
| تشغيل في الخلفية عبر خدمة أمامية (`mediaPlayback`) | Background playback via foreground service | ✅ |
| صورة داخل صورة (PiP) يدوية وتلقائية عند مغادرة التطبيق | Manual and automatic Picture-in-Picture | ✅ |
| تخطي مقاطع الرعاية تلقائياً أو يدوياً (SponsorBlock) | SponsorBlock auto/manual skipping | ✅ |
| إخفاء الإعجابات و DeArrow (عناوين وصور مجتمعية) | Return YouTube Dislike + DeArrow | ✅ |
| تنزيل حقيقي داخل مساحة التطبيق الخاصة مع شريط تقدم وإدارة | Real app-private downloads with progress and deletion | ✅ |
| قوائم تشغيل محلية (إنشاء/إضافة/حذف) | Local playlists | ✅ |
| سجل مشاهدة واشتراكات محلية | Watch history and local subscriptions | ✅ |
| موجز اشتراكات مجمّع من القنوات المشترك بها | Aggregated subscriptions feed | ✅ |
| تسجيل دخول حقيقي لحساب Piped (موجز واشتراكات) | Real Piped account login (feed + subscriptions) | ✅ |
| بحث مع اقتراحات وفلاتر وحفظ سجل البحث | Search with suggestions, filters and history | ✅ |
| تعليقات، فصول، ترجمات، جودة، سرعة | Comments, chapters, subtitles, quality, speed | ✅ |
| دبلجة صوتية عبر خادم دبلجة HTTPS يضبطه المستخدم | Dubbing via user-configured HTTPS backend | ✅ |
| حجب مقاطع النساء والموسيقى اختيارياً | Optional blocking of women/music content | ✅ (metadata-based) |
| سمة إسلامية زمردية/ذهبية + Material You | Islamic emerald/gold theme + Material You | ✅ |
| مشاركة الروابط وفتح روابط يوتيوب من تطبيقات أخرى | Share/deep-link handling | ✅ |
| تحديث داخلي يتحقق من اسم الحزمة وبصمة التوقيع | In-app updater with package/signature verification | ✅ |
| اختبارات وحدة + CI لبناء نسخة موقّعة | Unit tests + signed release CI | ✅ |

---

## 🛡️ تصفية المحتوى | Content Moderation

عند تفعيل **حجب محتوى النساء** و/أو **حجب المحتوى الموسيقي** من الإعدادات، يتم استبعاد العناصر المطابقة من:
- نتائج البحث واقتراحاته
- الصفحة الرئيسية وموجز الاتجاهات
- صفحات القنوات والمقاطع ذات الصلة والموجزات وقوائم التشغيل
- البحث المباشر عن فيديو محجوب

**ملاحظة مهمة:** التصفية تعمل محلياً على النصوص فقط (العنوان، الوصف، اسم القناة) مع تطبيع الحروف العربية والتشكيل وحدود الكلمات. لا يمكنها فحص إطارات الفيديو أو الصور المصغرة، لذلك قد تمر بعض المقاطع وقد تُحجب عناوين مشروعة متطرفة. عند حجب قناة يدوياً من شاشة المشغل تُخفى مقاطعها أيضاً.

When enabled, blocking uses on-device Arabic/English keyword heuristics on metadata only (title, description, channel name). It cannot inspect video frames or thumbnails. Toggle both filters in **Settings → Content Moderation**.

---

## 🔐 التحديثات والتوقيع | Updates & Signing

- يتحقق مثبّت التحديث من أن الحزمة الموقّعة تحمل نفس **اسم الحزمة** ونفس **بصمة شهادة SHA-256** للتطبيق المثبّت. عند اختلاف التوقيع يرفض التطبيق التثبيت ويفتح صفحة الإصدار للمستخدم لتثبيت النسخة يدوياً.
- إصدارات CI تُبنى وتُوقّع فقط عند توفير أسرار المستودع التالية (keystore دائم وليس debug):

| Secret | Description |
|---|---|
| `KEYSTORE_BASE64` | Base64-encoded release keystore (JKS/PKCS12) |
| `KEYSTORE_PASSWORD` | Keystore store password |
| `KEY_ALIAS` | Key alias inside the keystore |
| `KEY_PASSWORD` | Key password |

- بدون هذه الأسرار يتم بناء APK للتطوير (debug) فقط ولا يُنشأ إصدار.
- لتفعيل التحديث الداخلي يجب أن تُوقّع الإصدارات الجديدة بنفس keystore المستخدم في النسخة المثبّتة.

---

## 🏗️ البنية | Architecture

```
app/src/main/java/dev/streamflow/android/
├── data/
│   ├── api/          Retrofit: Piped, SponsorBlock, RYD, DeArrow, GitHub Releases, Dubbing
│   ├── local/        Room DB v2 + migrations (history, subscriptions, playlists, downloads, blocked channels)
│   ├── model/        Data classes
│   ├── network/      OkHttp DownloaderImpl + DirectYouTubeExtractor fallback
│   └── repository/   VideoRepository, DubbingRepository (moderation filtering, failover)
├── di/               Hilt modules
├── service/          PlayerService (foreground media playback), BootReceiver
├── ui/
│   ├── MainActivity  Theme, locale/RTL, share intents, PiP
│   ├── navigation/   Compose NavGraph
│   ├── screens/      Home, Search, Trending, Subscriptions, Library, Player, Settings, ...
│   ├── components/   Cards, player controls, Islamic pattern
│   ├── viewmodel/    MVVM ViewModels
│   └── theme/        Material 3 Islamic theme
└── utils/            ContentModeration, DownloadManager, AppUpdateManager, PlaybackSession,
                      PreferencesManager, SecureTokenStore, UrlSecurityValidator, DynamicHostManager
```

**Tech stack:** Kotlin 2.0 · Jetpack Compose · Material 3 · Media3/ExoPlayer · Hilt · Retrofit · Room · DataStore · EncryptedSharedPreferences · Coil · NewPipeExtractor · WorkManager

---

## 🚀 البناء والاختبار | Build & Test

**المتطلبات:** JDK 17، Android SDK Platform 35، Build-Tools 35.0.0.

```bash
# اختبارات الوحدة (تصفية المحتوى والتحقق من الروابط)
./gradlew testDebugUnitTest

# نسخة تطوير
./gradlew assembleDebug

# نسخة الإصدار (تتطلب keystore للإصدار الموقّع؛ عبر keystore.properties أو متغيرات البيئة)
./gradlew assembleRelease
```

يقرأ `app/build.gradle.kts` إعدادات التوقيع من متغيرات البيئة `KEYSTORE_PATH` و`KEYSTORE_PASSWORD` و`KEY_ALIAS` و`KEY_PASSWORD` أو من ملف `keystore.properties` غير المرفوع للمستودع:

```properties
storeFile=/absolute/path/to/release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

ينتج التطبيق APK عالمياً واحداً (لا توجد مكتبات أصلية تتطلب تقسيم ABI).

---

## ⚙️ الإعدادات المهمة | Configuration

- **خوادم Piped:** الافتراضي `https://pipedapi.ducks.party/` مع بديل `https://api.piped.private.coffee/` وتبديل تلقائي عند فشل الخادم. يمكن تغيير الخادم من الإعدادات (HTTPS فقط، مع حظر عناوين الشبكة المحلية).
- **الحساب:** تسجيل الدخول من الإعدادات → الحساب (Piped) عبر اسم المستخدم وكلمة المرور، ويُخزَّن الرمز في تخزين مشفّر.
- **الدبلجة:** تتطلب خادم دبلجة HTTPS خاصاً يضبطه المستخدم في الإعدادات.
- **التشغيل في الخلفية:** فعّل خيار التشغيل في الخلفية من الإعدادات، ويمكن منح إذن الإشعارات لتظهر أزرار التحكم.
- **الصورة داخل صورة:** فعّلها من الإعدادات؛ تُفتح تلقائياً عند الخروج من التطبيق أثناء التشغيل.

### Troubleshooting

| Symptom | Fix |
|---|---|
| فشل التحميل أو التشغيل | جرّب خادم Piped آخر من الإعدادات أو أعد المحاولة |
| توقف التشغيل في الخلفية | اسمح للتطبيق بالعمل دون قيود البطارية + فعّل "التشغيل في الخلفية" |
| عدم فتح PiP تلقائياً | تحقق من تفعيل "صورة داخل صورة" ومن دعم الجهاز للميزة |
| رفض تثبيت تحديث | التحديث موقّع بمفتاح مختلف؛ افتح صفحة الإصدار وثبّت يدوياً أو استخدم keystore الأصلي |
| عدم ظهور نتائج بعد البحث | قد تكون التصفية مفعّلة؛ راجع إعدادات تصفية المحتوى |

---

## 🌍 اللغات | Localization

- 🇸🇦 العربية (`values-ar`) — دعم RTL كامل
- 🇬🇧 English (`values`) — default

---

## 🙏 Credits

- Inspired by [LibreTube](https://github.com/libre-tube/LibreTube) and [Flow](https://github.com/Flow-Tube/Flow)
- [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) — direct stream extraction fallback
- [SponsorBlock](https://sponsor.ajay.app/) — segment skipping
- [Return YouTube Dislike](https://returnyoutubedislike.com/) — dislike counts
- [DeArrow](https://dearrow.ajay.app/) — community titles/thumbnails
- [Piped](https://github.com/TeamPiped/Piped) — privacy-friendly API

## 📄 License

GNU General Public License v3.0 (as inherited from the original StreamFlow project).
