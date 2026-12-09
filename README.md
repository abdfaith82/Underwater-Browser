# Underwater — متصفح أندرويد على نواة فايرفوكس الحقيقية

متصفح أندرويد أصلي مبني على **GeckoView 141** (محرك فايرفوكس الحقيقي)،
وفيه كل تبويب بيئة منفصلة فعلاً: عملية أندرويد خاصة، ملف تعريف
(profile) خاص، بروكسي خاص، وبصمة خاصة فيه — إضافة إلى VPN مدمج
للمتصفح كله مع Kill Switch.

- الحزمة: `com.abd.underwater`
- الإصدار: 1.8 (versionCode 9)
- الواجهة: عربية، Jetpack Compose
- البناء: GitHub Actions دائماً، لا بناء محلي

## v1.8 — سوق إضافات فايرفوكس + الحدّ الصادق لمتجري كروم/إيدج

- **الحدّ المُتحقق منه (لا محوّل ولا متجر كروم):** محرك
  GeckoView لا يعرف حزم كروم (.crx) أصلاً — كلمة "crx" لا
  تظهر إطلاقاً في ملف classes الخاص بـ AAR (فُحص بمحلّل
  ملفات صنف + strings)، والتثبيت يفرض ملف ‎.xpi موقَّعاً
  من Mozilla (`ERROR_SIGNEDSTATE_REQUIRED` من
  `InstallException`). ومحوّل Chrome Store Foxified ميت
  منذ 2018: توقف مؤلفه في أيلول 2018، وخدمة foxify.org
  أُغلقت، وكان يعتمد على واجهات فايرفوكس المكتبي + رفع
  الإضافة المحوَّلة إلى AMO للتوقيع بحساب مسجَّل. لذلك لا
  يُشحن محوّل CRX ولا يُدَّعى متجر كروم/إيدج — الشاشة
  نفسها تشرح ذلك بصراحة، والمتجر العامل هو متجر فايرفوكس
  AMO وحده.
- **شاشة «سوق الإضافات»:** زر ظاهر في مدير التبويبات
  (بجانب «خيارات فايرفوكس») وصف «سوق الإضافات» في قائمة
  ⋮ داخل التبويب ← «الإضافات». زر المدير يفتح (أو يعيد
  استخدام) تبويباً برابط AMO ويمرّر `open_store` فيفتح
  التبويب الشاشة فوق الصفحة — التثبيت يحتاج محرك تبويب،
  والمدير نفسه بلا محرك GeckoView.
- **تصفّح AMO داخل تبويب:** صندوق بحث يفتح بحث AMO
  (`addons.mozilla.org/en-US/android/search/?q=…`) في
  التبويب نفسه، وزر «فتح المتجر» يفتح
  `addons.mozilla.org/en-US/android/`. حوار التثبيت
  (PromptDelegate من v1.7) يتدفق كما هو عند ضغط «Add to
  Firefox»؛ وإن وصلت الإضافة كتنزيل ‎.xpi عادي، يعترضها
  `onExternalResponse` في التبويب ويوجّهها إلى
  `ExtStore.installLocalXpi` بدل مجلد التنزيلات.
- **قائمة مختارة بتثبيت بنقرة واحدة (مُتحقق منها عبر
  AMO API v5 بتاريخ 2026-12-08، الحالة "public" للكل):**
  uBlock Origin ‏(`ublock-origin`، 1.77.4، 6.1 م.ب)‏،
  Dark Reader ‏(`darkreader`، 4.9.136)‏، Privacy Badger
  ‏(`privacy-badger17`، 2026.9.15)‏، Bitwarden
  ‏(`bitwarden-password-manager`، 2026.11.0)‏،
  SponsorBlock ‏(`sponsorblock`، 6.1.7)‏، Tampermonkey
  ‏(`tampermonkey`، 5.5.0)‏. الضغطة تحلّ رابط التنزيل عند
  الطلب عبر `GET /api/v5/addons/addon/{slug}/` (حقل
  `current_version.file.url`)، فإن فشل الاستدعاء استُخدم
  الرابط المسجَّل في 2026-12-08. يُتحقق أن الملف يبدأ بـ
  PK (ZIP) قبل التثبيت، وتُتحقق بصمة SHA-256 المسجَّلة
  عندما يكون الرابط هو المسجَّل (رابط API أحدث قد يكون
  إصداراً أجدد ببصمة مختلفة). التثبيت عبر مسار v1.7 نفسه
  (`install` + `INSTALLATION_METHOD_FROM_FILE`)، وأي فشل
  يظهر نصه الحقيقي (توقيع/توافق) — لا نجاح صامت أبداً.
  وحالة «مثبّتة» تُقرأ من `ExtStore` (قائمة التبويب
  الفعلية).
- **تحذير Bitwarden بصراحة:** AMO لا تسجّل توافق أندرويد
  لهذه الإضافة (فايرفوكس مكتبي 91.0 فقط) — سلوكها على
  أندرويد غير مُتحقق منه، والشاشة تقول ذلك تحتها، وإن رفض
  التثبيت ظهرت رسالة الخطأ الحقيقية.
- **بلا تغيير في سلوك v1.7:** الإضافات لكل تبويب على حدة
  (ملف تعريف مستقل)، وملف ‎.xpi موقَّع فقط، وحالة
  التفعيل المحلية كما هي.

## v1.7 — اتصال Mysterium الكامل + مجموعات تبويبات + إضافات من ملف + لقطات حية + مصادر SOCKS5 إضافية + إصلاح حالة VPN

- **اتصال Mysterium الكامل (الميزة التي كانت ناقصة):** رد نداء
  `WireguardTunnelSetup` مُنفَّذ الآن في خدمة VPN الخاصة
  بالتطبيق (نفس نمط تطبيق mysterium-vpn-mobile الرسمي:
  `overrideWireguardConnection` ثم `node.connect()` مع
  `ConnectRequest` — الهوية + المزوّد + `wireguard` +
  DNS ‏`auto`‏). النفق يُبنى عبر `VpnService.Builder` مع
  `addAllowedApplication("com.abd.underwater")` (يغطي
  Underwater فقط كباقي المحركات)، و`establish()` يعيد واصف
  TUN إلى العقدة، و`protect()` يحمي مقابس WireGuard، وحارس
  يبتلع الاستثناءات الخارجة من ردّ النداء حتى لا تُسقط
  العملية (الدرس الرسمي في `NativeCallbackGuard`). زر
  «اتصال» يعمل فعلاً عند وجود هوية مسجَّلة + رصيد MYST > 0،
  وحالة الاتصال («جارٍ الاتصال…» / «متصل» / خطأ) تُعرض من
  رد نداء حالة العقدة، مع زر «قطع».
- **الشحن خارج التطبيق — بصراحة:** شحن قناة الدفع (top-up)
  غير مُنفَّذ عمداً في هذه الشريحة. إن كان الرصيد صفراً يبقى
  زر الاتصال يعرض «يحتاج رصيد MYST» مع عنوان الهوية كاملاً
  على الشاشة: اشترِ MYST من أي منصة تداول وأرسله إلى ذلك
  العنوان.
- **مجموعات التبويبات:** زر ❐ في الشريط العلوي يفتح إدارة
  المجموعات (إنشاء باسم ولون، إعادة تسمية، حذف — وحذف
  المجموعة يفك ارتباط تبويباتها). كل تبويب يُسند لمجموعة من
  حوار التعديل، والشبكة تُصفَّى بشرائط (الكل + كل مجموعة)،
  ونقطة لون المجموعة تظهر على بطاقتها، وكل شيء محفوظ في
  `tab-groups.json` فيبقى بعد إعادة التشغيل. بلا سحب وإفلات.
- **تثبيت إضافات من ملف ‎.xpi:** قائمة ⋮ داخل التبويب →
  «الإضافات» تعرض الآن المثبتة فعلاً في هذا التبويب (من
  `WebExtensionController.list()` في GeckoView 141)، مع زر
  «تثبيت إضافة من ملف ‎.xpi» (يُنسخ الملف أولاً إلى مجلد
  التطبيق ثم `install(uri, INSTALLATION_METHOD_FROM_FILE)`)،
  وحوار تأكيد بالأذونات المطلوبة (PromptDelegate — بلا
  موافقة تلقائية)، وتفعيل/تعطيل/إلغاء تثبيت. حد صادق:
  الإضافات لكل تبويب على حدة (ملف تعريف مستقل)، ويجب أن
  يكون الملف موقَّعاً من Mozilla، ولا تثبيت من متجر AMO
  (قبل v1.8 — أضاف السوق).
- **لقطات حية مصغّرة على بطاقات التبويبات:** عند مغادرة
  التبويب يلتقط `GeckoView.capturePixels()` (موجودة في
  GeckoView 141 على GeckoView نفسه) لقطة تُحفظ مصغّرة
  (360 بكسل) في `filesDir/thumbs`، فيعرضها مدير التبويبات
  (عملية أخرى) على البطاقة. فشل الالتقاط لا يكسر شيئاً —
  البطاقة تعود للنص. تُحذف اللقطة مع حذف التبويب.
- **مصادر SOCKS5 إضافية:** TheSpeedX/PROXY-List
  (`socks5.txt` — مُتحقق منه: 3446 سطراً) و monosans/
  proxy-list (`proxies/socks5.txt` — مُتحقق منه: 282
  سطراً؛ أسطر `user:pass@host:port` تُتخطى لأن فاحصنا بلا
  مصادقة) انضمتا إلى ProxyScrape و Geonode في نفس وحدة
  الجلب المشتركة (زر شاشة VPN + نافذة اختيار بروكسي
  التبويب). إزالة مكررات عبر كل المصادر، وخلط بالتناوب حتى
  40 مرشحاً (حصة عادلة لكل مصدر)، ونفس الفحص الصارم
  (IP الظاهر يساوي IP البروكسي، وزمن < 3 ثوانٍ، أفضل 10)،
  واسم المصدر يُحفظ مع كل خادم ويُعرض بجانبه، مع إحصاء
  لكل مصدر (مرشحون/عمل منهم). PubProxy لم يُوصَل: جلب
  نقطة نهايته فشل بخطأ شبكة من بيئة البناء ولم يُتحقق منه.
  قياس 2026-12-07 (فاحص مستقل يطابق فحص التطبيق): 0 من
  40 عمل في كل مصدر — القائمة الفارغة ما زالت النتيجة
  المتوقعة غالباً.
- **إصلاح حالة VPN القديمة (خلل v1.3):** كان ملف الحالة
  المشتركة يقول «متصل» بعد إعادة إنشاء عملية المدير بينما
  النفق ميت فعلاً. الآن تُصالَح الحالة مع النفق الحقيقي
  عند بدء المدير وكل ثانيتين في قسم VPN: يُفحص المحرك
  المالك حياً (OpenVPN / WireGuard / tun2socks /
  Mysterium) فإن لم يكن حياً صُحّح الملف إلى «غير متصل».
- **فحص ذاتي في الإعدادات:** صف «فحص ذاتي» يعرض قراءة
  فقط: إصدار GeckoView المضمّن، وجود مكتبات المحركات
  الست (libxul / libtor / libovpn3 / libwg-go /
  libhev-socks5-tunnel / libgojni)، حالة Tor والعقدة، وعمر
  ذاكرة الخوادم المجانية — مع زر «إعادة الفحص». بلا
  اتصالات شبكية جديدة.
- **شارة الوضع الاحترافي حيّة:** بطاقة التبويب الاحترافي
  تعرض الآن «VPN: متصل/غير متصل • Tor: يعمل/متوقف»
  بدل نص ثابت.

## v1.6 — زر جلب الخوادم المجانية في إعدادات بروكسي التبويب

في v1.5 كان زر «جلب خوادم مجانية» موجوداً في شاشة VPN فقط —
أما إعدادات SOCKS5 لكل تبويب فكانت تتطلب كتابة المضيف والمنفذ
يدوياً. في v1.6:

- **زر في حوار التبويب:** في وضع SOCKS5 داخل حوار «تعديل
  التبويب»، زر «🌐 جلب خوادم مجانية» يفتح نافذة اختيار تعرض
  الخوادم المفحوصة (IP:المنفذ + زمن الاستجابة) وزر «اختيار»
  يملأ حقلي المضيف والمنفذ لهذا التبويب. التطبيق يتم عند حفظ
  التبويب وإعادة فتحه — كالإدخال اليدوي تماماً.
- **لا تكرار لمنطق الجلب:** النافذة تعيد استخدام
  `FreeServers` نفسها (v1.5) عبر دالة جديدة `fetchSocksOnly`
  تجلب وتفحص SOCKS5 فقط (ProxyScrape v4 + Geonode، إزالة
  مكررات، فحص بالتزامن عبر api.ipify.org، مهلة 8 ثوانٍ،
  تحقق من الشهادة، يُقبل فقط من يعيد IP يساوي IP البروكسي
  وزمن < 3 ثوانٍ، أفضل 10) وتحتفظ بقائمة OpenVPN المحفوظة.
  النتائج في `filesDir/free-servers.json` نفسه، والزر هو
  المحفّز الوحيد.
- **تحذيرات صادقة في النافذة نفسها** (5–12% يعمل، يموت خلال
  دقائق — قيس 0 من 40 في 2026-12-05؛ صفحات عامة فقط؛
  SOCKS5 غير مشفّر). وإن كانت القائمة فارغة تقول ذلك صراحة
  («لا توجد خوادم مجانية تعمل الآن — جرّب لاحقاً») بدل
  دوّار لا ينتهي.
- **WireGuard — بلا زر جلب، بملاحظة صادقة:** بُحث عن مصدر
  عام موثوق لملفات .conf مجانية (2026-12-06): لا يوجد مصدر
  يمكن جلبه برمجياً — VPNBook يولّد الإعداد عبر نموذج وتحقّق
  بشري وينتهي بعد 7 أيام، وNordVPN يحتاج اشتراكاً مدفوعاً،
  وحزم «إعدادات مجانية» على GitHub تخفي التنزيل خلف فحص
  بوتات. شاشة WireGuard تعرض الملاحظة بدل زر جلب وهمي.
- **بروز زر شاشة VPN:** زر «جلب خوادم مجانية» في قسم محركات
  VPN نُقل من أسفل القسم إلى أعلاه ليكون ظاهراً دون تمرير
  (القسم نفسه قابل للطي لكنه مفتوح افتراضياً).

## v1.5 — خدمة VPN خاصة + WireGuard + tun2socks + Mysterium + زر الخوادم المجانية

### البنية

```
التطبيقات → UnderwaterVpnService (TUN) → المحرك → الإنترنت
                     │
                     ├─ OpenVPN (tim06) — النفق الكامل (من v1)
                     ├─ WireGuard (GoBackend) — من إعداد .conf
                     ├─ tun2socks (hev) → مرحّل SOCKS5 محلي 127.0.0.1 → بروكسي SOCKS5
                     └─ Mysterium (عقدة) — اقتراحات ورصيد فقط في v1.5
```

- نفق واحد فقط على الجهاز في كل لحظة: تشغيل أي محرك يوقف
  المحركات الأخرى تلقائياً (`VpnEngineController`).
- التوجيه لكل تطبيق (per-app): النفق يغطي Underwater فقط —
  `addAllowedApplication("com.abd.underwater")` في خدمة
  tun2socks، وحقن `IncludedApplications = com.abd.underwater`
  في قسم `[Interface]` عند اتصال WireGuard. بقية التطبيقات
  تبقى على اتصالها المباشر.
- Kill Switch يغطي كل المحركات: أي سقوط غير متوقع لأي نفق
  يسجَّل `vpnDropped` فتظهر طبقة الحظر في التبويبات، إضافة
  إلى زر إعدادات Always-on VPN في النظام.

### المحركات — المصدر والإصدار والرخصة

| المحرك | المصدر | الإصدار | الرخصة |
|---|---|---|---|
| OpenVPN | `io.github.tim06:openvpn` + `basevpnprotocols` (Maven Central) | 1.1.3 / 1.1.1 | Apache-2.0 |
| WireGuard | `com.wireguard.android:tunnel` (Maven Central — الحزمة الصحيحة، ليست `wireguard-android`) | 1.0.20260102 | Apache-2.0 |
| tun2socks | hev-socks5-tunnel — ملف AAR مورَّد في `app/libs/hev-socks5-tunnel-2.20.0.aar` (من إصدار GitHub الموسوم) | 2.20.0 | MIT |
| Mysterium | `network.mysterium:mobile-node` (Maven Central) | 1.30.3 (أيلول 2024) | GPL-3.0 |

### tun2socks — كيف يُتجنَّب الانعكاس (loop)

hev يقرأ حزم IP من واصف TUN، وواصف TUN لا يمكن حمايته بـ
`protect()` (الحماية تعمل على المقابس لا على واصف الملف).
الحل المعتمد — من التطبيق المرجعي الرسمي SocksTun — أن hev
يتصل بمرحّل SOCKS5 محلي على 127.0.0.1 (`LocalSocksRelay`)،
والمرحّل هو الذي يفتح المقابس نحو البروكسي البعيد، وكل مقبس
منها يُحمى بـ `VpnService.protect()` (أو يُربط بالشبكة
النشطة إن فشلت الحماية، ويُعرض تحذير في الواجهة). المرحّل
يدعم CONNECT (مع حفظ اسم النطاق ليحلّه البروكسي البعيد — بلا
تسريب DNS) و UDP ASSOCIATE، ومصادقة SOCKS5 الصاعدة
(user:pass) — بخلاف تفضيلات Gecko التي لا تعرفها. وDNS يُحل
عبر خادم mapdns الداخلي في hev (198.18.0.2 → عناوين وهمية
100.64.0.0/10).

### زر «جلب الخوادم المجانية»

يجلب بالتوازي: (أ) قائمة VPNGate OpenVPN عبر `VpnGateStore`
(المصدر الأساسي + مرآة jsDelivr)؛ (ب) قوائم SOCKS5 من
ProxyScrape v4 و Geonode، تُزال مكرراتها وتُفحص صحتها
بالتزامن (GET إلى api.ipify.org عبر كل مرشح، مهلة 8 ثوانٍ،
والتحقق من الشهادة مفعّل — يُقبل فقط من يعيد IP يساوي IP
البروكسي نفسه وزمن < 3 ثوانٍ، أفضل 10). الجلب يدوي فقط
بهذا الزر — لا جلب في الخلفية — والنتائج تُخزَّن في
`filesDir/free-servers.json`.

تحذيرات تظهر على الشاشة نفسها: بروكسي SOCKS5 المجاني يعمل
في ~5–12% من الحالات فقط ويموت خلال دقائق؛ الخوادم المجانية
للصفحات العامة فقط — لا حسابات ولا كلمات سر ولا مدفوعات؛
بروكسي SOCKS5 نفسه غير مشفّر — ما يحمي المحتوى هو TLS
داخل الصفحة فقط.

**قياس حقيقي (2026-12-05، من جهاز البناء):** 0 من 40
مرشحاً عمل — قوائم SOCKS5 المجانية الآن شبه فارغة من
الخوادم الحقيقية (أغلبها يرد ببايتات غير SOCKS5). الشاشة
تعرض «لم يُعثر على خادم يعمل» بصراحة بدل عرض خوادم غير
مُتحقق منها.

### Mysterium — ما هو مُنفَّذ وما هو غير مُنفَّذ

- مُنفَّذ: بدء العقدة (`newNode` + `defaultNodeOptions`)،
  الهوية (`getIdentity`)، الرصيد (`getBalance`)، قائمة
  الاقتراحات (`getProposals` — دولة/سعر/مزوّد/جودة).
- غير مُنفَّذ: الاتصال الكامل — لا يُستدعى `node.connect()`
  إطلاقاً في v1.5. يحتاج تنفيذ رد نداء `WireguardTunnelSetup`
  (يبني نفق أندرويد الفعلي — بدونه لا يمكن للعقدة تمرير حركة
  مرور حقيقية) + تدفق شحن قناة الدفع (top-up). زر الاتصال
  يعرض سبب القيد: «يحتاج رصيد MYST» عند الرصيد صفر، أو
  شرح ما ينقص عند توفر الرصيد.
- ملاحظة الحجم: مكتبة Mysterium تضيف ~54 ميغا (arm64
  `libgojni.so`) فيكبر الـ APK من ~205 إلى ~260 ميغا.
- minSdk صار 29 (كان 26): مكتبة hev-socks5-tunnel 2.20.0
  تعلن minSdk 29 في manifest الـ AAR، ودمج الـ manifest يرفض
  أي أقل منها — أندرويد 10+ فما فوق (هواتف عبد أعلى بكثير).

## v1.3 — نوافذ فايرفوكس ومميزاته (بشكل هندسي)

بناءً على 3 لقطات من فايرفوكس أندرويد الحقيقي أرسلها عبد (شاشة
الإعدادات، القائمة السفلية، نظرة التبويبات الشبكية):

- **نظرة التبويبات — شبكة بعمودين** بدل القائمة: بطاقة لكل تبويب
  (عنوان + رابط + شارات الوضع وIP والبصمة + أيقونة «خاص» عند الوضع
  الخاص)، نقرة تفتح، زر X يحذف (مع تأكيد)، شارة عدد التبويبات،
  حقل بحث بالعنوان/الرابط، وزر «+ تبويب جديد». البطاقات ليست
  لقطات حية للصفحات — لقطة حية لكل تبويب غير ممكنة عبر العمليات
  المنفصلة في v1.3.
- **قائمة ⋮ السفلية داخل التبويب** بأسلوب فايرفوكس: رجوع / تقدم /
  مشاركة (نية مشاركة نظامية بالرابط) / تحديث؛ صف VPN بمفتاح حقيقي
  (يُبدَّل من المدير ثم يُعاد فتح التبويب) مع الحالة وIP؛ حفظ
  الصفحة في الإشارات؛ البحث في الصفحة؛ مفتاح موقع سطح المكتب الحي؛
  صف الإضافات؛ بلاطات السجل / الإشارات / التنزيلات / كلمات المرور؛
  صف الإعدادات.
- **شاشة إعدادات كاملة** بترتيب فايرفوكس: عام (الصفحة الرئيسية:
  مدير/آخر تبويب + محرك البحث Google/DuckDuckGo/Bing لشريط
  العناوين)، التبويبات (إغلاق يدوي/عند الخروج — يُطبَّق فعلاً عند
  خروج حقيقي من المدير)، الصفحة الرئيسية (نفس الإعداد)، التخصيص
  (فاتح/داكن/نظام — يُطبَّق فعلاً)، كلمات المرور والملء التلقائي
  (يفتحان إعدادات النظام — Underwater لا يخزّن كلمات مرور أبداً)،
  إمكانية الوصول (حجم نص واجهة المدير فقط)، اللغة (افتراضي
  التبويبات الجديدة).
- **إشارات + سجل حقيقيان** (ملفا JSON في filesDir؛ السجل بحد 200
  إدخال والأحدث أولاً، مع زر مسح؛ النقرة تفتح الرابط في تبويب).
- **تنزيلات حقيقية**: `ContentDelegate.onExternalResponse`
  (تم التحقق من وجوده في GeckoView 141 من الـ AAR) يبثّ جسم
  الاستجابة عبر بروكسي التبويب نفسه إلى مجلد التنزيلات عبر
  MediaStore ويُسجَّل في سجل التنزيلات؛ وإن لم يأتِ جسم قابل
  للبث يعيد مدير تنزيلات النظام الجلب عبر شبكة النظام (وتُذكر
  الطريقة في السجل).
- **بحث في الصفحة حقيقي**: `SessionFinder.find(query, flags)`
  مع ثوابت `FINDER_FIND_FORWARD=0` / `BACKWARDS=1` (تم التحقق من
  قيمها في الـ AAR) + عدّاد «النتيجة N من M» وزر السابق ومسح
  التمييز — بلا أي حقن JavaScript.
- **موقع سطح المكتب حي**: يبدّل `userAgentMode` و
  `userAgentOverride` في إعدادات الجلسة ويعيد التحميل، ويُحفظ في
  سجل التبويب.
- **الإضافات**: الصف يقرأ العدد الحقيقي من
  `WebExtensionController.list()` (تم التحقق من وجودها في الـ
  AAR)؛ لا إضافات مدمجة في Underwater فالعدد 0، والصف يقول
  بصراحة إنه لا يوجد متجر إضافات في GeckoView.

### v1.3 — Firefox windows and features (English)

Tab overview as a 2-column grid (title/URL/mode+IP+fingerprint
badges, private badge, X to close, search field, + new tab; cards,
not live screenshots — not feasible across processes); Firefox-style
bottom menu sheet in tabs (back/forward/share/refresh, real VPN
toggle delegated to the manager, bookmark save, real in-page find
via `SessionFinder`, live desktop-site switch, extensions count
from `WebExtensionController.list()`, History/Bookmarks/Downloads/
Passwords tiles, Settings row); full Settings screen in Firefox
order (homepage, search engine, close-on-exit, theme, system
Autofill for passwords, manager text size, default language); real
bookmarks + history (JSON stores, 200-entry cap); real downloads
via `onExternalResponse` (streamed through the tab's proxy into
MediaStore, DownloadManager re-fetch fallback recorded honestly).

## v1.2 — إصلاح الانهيار عند إعادة الفتح

**السبب (مؤكد من الكود):** كان `TabActivity.onCreate()` يستدعي
`GeckoRuntime.create()` دون شرط، وكان `onDestroy()` يغلق الجلسة
فقط دون إغلاق المحرك. و`create()` يرمي استثناءً إن كان محرك ما زال
نشطاً في العملية نفسها (محرك واحد لكل عملية — javadoc موزيلا +
Bug 1615292)، وأندرويد يعيد استخدام عملية `:tabN` عند إغلاق
التبويب وإعادة فتحه، فكان الإنشاء الثاني ينهار.

**الإصلاح:**
- حامل محرك لكل عملية (`TabRuntime`): إعادة استخدام المحرك الحي
  بدل إنشاء ثانٍ، وإغلاقه في `onDestroy` باستدعاء `shutdown()` على
  نسخة المحرك نفسها (في GeckoView 141 ليست static — تحققنا من
  الـ AAR بعد فشل أول بناء على استدعاء ثابت).
- `android:configChanges` على التبويبات الست حتى لا يعيد تدوير
  الهاتف إنشاء النشاط (والمحرك) في العملية نفسها.
- شبكة أمان: فشل الإنشاء يعرض شاشة خطأ عربية مع زر إعادة تشغيل
  التبويب بدل الانهيار.
- سجل انهيار محلي (`underwater_crash.txt`، آخر انهيار فقط، لا
  يُرفع لأي مكان) + بطاقة «آخر خطأ» في المدير حتى يصوّرها
  المستخدم إن تكرر انهيار.
- `FLAG_ACTIVITY_CLEAR_TOP` عند فتح تبويب حتى لا توجد نسختان
  حيّتان منه في العملية نفسها، وحارس ضد تشغيل Tor مزدوج أثناء
  التمهيد.
- الثمن الصادق: خيارات YAML المتغيرة لا تسري على محرك معاد
  استخدامه حتى زر «إعادة تشغيل» الذي يقتل العملية.

### v1.2 — crash-on-reopen fix (English)

**Cause:** `TabActivity.onCreate()` called `GeckoRuntime.create()`
unconditionally while `onDestroy()` only closed the session and
never shut the runtime down. `create()` throws if a runtime is
already active in the process (one runtime per process), and Android
reuses the `:tabN` process on reopen — so the second create crashed.
**Fix:** per-process runtime holder (reuse, don't re-create),
instance `runtime.shutdown()` in `onDestroy` (in GeckoView 141
`shutdown()` is public but not static — verified against the AAR), `configChanges` on all
six tab activities, an Arabic error screen instead of crashing, a
local-only last-crash log + "last error" card, `CLEAR_TOP` on tab
open, and a double-start guard for Tor.

## الوضع الاحترافي المدمج (v1.1)

وضع واحد لكل تبويب يدمج الخيارات الاحترافية بدل اختيار واحد منها:

- **VPN الكامل يتصل تلقائياً** عند فتح التبويب الاحترافي (أفضل خادم
  VPNGate عبر محرك OpenVPN3 المضمّن)؛ إن فشل الاتصال يبقى التبويب
  عبر Tor فقط وتظهر شارة صادقة «VPN غير متصل — التبويب يعمل عبر
  Tor فقط» — ولا يدّعي أبداً أن VPN متصل وهو ليس كذلك.
- **Tor الخاص بالتبويب**: بروكسي SOCKS إلى شيطان Tor على المنفذ
  `9049+N` — أي أن حركة Tor تمر داخل نفق VPN (Tor-over-VPN،
  قفزتان: VPN ثم Tor).
- **أقصى تشديد للبصمة**: `privacy.resistFingerprinting=true`
  مفروضة، حماية تتبع مفروضة، وحظر WebRTC عبر
  `media.peerconnection.enabled=false` (تفضيل فايرفوكس القياسي
  لمنع تسرب الـ IP الحقيقي عبر WebRTC).
- **العزل الكامل** نفسه: عملية منفصلة وملف تعريف منفصل لكل تبويب.
- **Kill Switch ملزِم**: إن كان مفتاح Kill Switch مفعّلاً والنفق
  متوقف، يُحجب التبويب الاحترافي بشاشة «VPN انقطع — التصفح متوقف»
  بدل التصفح عبر Tor وحده (حالة «جارٍ الاتصال» مهلة سماح حتى
  يستقر النفق).
- **شارة مميزة**: بطاقة بنفسجية «احترافي • VPN+Tor» في المدير وفي
  شريط التبويب، و«فحص IP» يظهر IP خروج Tor (هو الظاهر للمواقع).
- **تدوير VPN عند فتح تبويب احترافي جديد** (مفتاح في بطاقة VPN،
  افتراضياً متوقف، مهلة 20 ثانية بين كل تدوير): يبدّل IP المتصفح
  كله دفعة واحدة — نفق واحد على مستوى الجهاز، وليس IP تبويب واحد.

### حدّ الوضع الاحترافي (صادق)

- **لا يمكن دمجه مع SOCKS5 مخصص**: إعداد بروكسي واحد فقط لكل
  محرك Gecko، فالتبويب إما احترافي (VPN+Tor) أو SOCKS5 مخصص —
  أبداً الاثنان معاً.
- **أبطأ بقفزتين** (VPN ثم Tor)، وCloudflare قد تتحدى مخارج Tor.

### Professional mode (v1.1, English)

One mode per tab that merges the professional options: whole-app
VPN auto-connects when a professional tab opens (best VPNGate server
via the embedded OpenVPN3 engine); if it fails the tab keeps working
over Tor only with an honest "VPN غير متصل — التبويب يعمل عبر Tor
فقط" badge. Tor proxy per tab (Tor-over-VPN, two hops). Maximum
fingerprint hardening forced on: `privacy.resistFingerprinting=true`,
tracking protection on, WebRTC blocked via
`media.peerconnection.enabled=false` (the standard Firefox pref
against real-IP leaks). Full per-tab isolation unchanged. Kill Switch
is enforced: with Kill Switch ON and the tunnel down, a professional
tab shows the block overlay instead of browsing ("connecting" is a
grace period while the tunnel settles). A purple "احترافي • VPN+Tor"
badge marks professional tabs. Optional "rotate VPN on opening a
new professional tab" toggle (default OFF, 20 s cooldown) — rotation
changes the IP for the whole browser at once (one tunnel
device-wide), never one tab only.

**Honest limit:** Professional mode cannot stack with a custom
SOCKS5 proxy — one proxy setting per GeckoRuntime, so a tab is
either Professional (VPN+Tor) or custom SOCKS5, never both. It is
slower (double hop) and Cloudflare may still challenge Tor exits.

## خيارات فايرفوكس (v1.1)

زر «خيارات فايرفوكس» في الشاشة الرئيسية يفتح كل خيار حقيقي على
مستوى محرك GeckoView، باسمه الحقيقي في فايرفوكس وشرح عربي من سطر:

- مقاومة البصمة `privacy.resistFingerprinting`، حماية التتبع
  `privacy.trackingprotection.enabled` (+ الجلسة)، وضع HTTPS فقط
  `dom.security.https_only_mode`، رأس عدم التتبع
  `privacy.donottrackheader.enabled`، رفض كوكيز الطرف الثالث
  `network.cookie.cookieBehavior=1`، حظر WebRTC
  `media.peerconnection.enabled=false`، تعطيل القياس
  `toolkit.telemetry.enabled=false`، حظر التشغيل التلقائي المسموع
  `media.autoplay.default=1`، تعطيل Pocket
  `extensions.pocket.enabled=false`، التصفح الآمن
  `browser.safebrowsing.malware/phishing.enabled`، وضع القراءة
  `reader.parse-on-load.enabled`.
- خيارات الجلسة: JavaScript (`allowJavascript`)، الوضع الخاص
  (`usePrivateMode`)، وكيل مستخدم سطح المكتب (`userAgentMode`)،
  إيقاف الوسائط عند عدم النشاط (`suspendMediaWhenInactive`).

تسري التغييرات عند فتح التبويب التالي (تفضيلات YAML تُقرأ عند
إنشاء المحرك فقط) — وللتبويبات المفتوحة زر «إعادة تشغيل» داخل
التبويب يعيد فتحه في عملية جديدة بالإعدادات الجديدة. الوضع
الاحترافي يفرض كل حماية تشغيلها حتى لو أطفأها المستخدم.

غير مشمول — بصراحة: Firefox Sync، متجر الإضافات، واجهة Pocket،
Firefox View، ومدير كلمات المرور المدمج — ميزات تطبيق فايرفوكس
نفسه وليست تفضيلات محرك، ولا يمكن تفعيلها من GeckoView.

### Firefox options (v1.1, English)

A "خيارات فايرفوكس" screen exposes every real engine-level Firefox
option by its real pref name (resistFingerprinting, tracking
protection, HTTPS-Only, DNT, third-party cookie rejection, WebRTC
block, telemetry off, autoplay block, Pocket off, Safe Browsing,
Reader mode, plus session toggles: JavaScript, private mode,
desktop UA mode, suspend media). Settings apply on the next tab
open (YAML prefs are creation-time only); open tabs have a
"إعادة تشغيل" button that reopens them in a fresh process.
Professional mode forces all protections on. Not included, honestly:
Firefox Sync, add-ons store, Pocket UI, Firefox View, built-in
password manager — Firefox-app features, not engine prefs.

## البنية

### لماذا عملية لكل تبويب؟

GeckoView لا يملك أي API للبروكسي لكل جلسة/تبويب، ولا يسمح بأكثر
من `GeckoRuntime` واحد في العملية الواحدة (موثق في javadoc موزيلا
وBug 1615292). إعدادات البروكسي (`network.proxy.*`) تُضبط فقط عبر
ملف YAML عند إنشاء المحرك وتسري على المحرك كله. لذلك الطريقة
الوحيدة لتبويبات بـ IP مختلفة في نفس اللحظة هي:

- **عملية أندرويد منفصلة لكل تبويب** (`android:process=":tabN"`)
- كل عملية تنشئ `GeckoRuntime` خاصاً بها بملف YAML خاص (`configFilePath`)
  يشير إلى بروكسي مختلف وملف تعريف (`--profile`) مستقل

هذا هو تصميم v1 — وليس ادعاءً بأن بروكسي كل تبويب يعمل في عملية واحدة.

### التبويبات (حد أقصى 6)

كل تبويب له سجل في `tabs.json`: الاسم، الرابط، وضع البروكسي
(DIRECT / TOR / SOCKS5 / VPN_ONLY)، مضيف ومنفذ SOCKS5، بصمة
وكيل المستخدم، اللغة، مقاومة البصمة، حماية التتبع، واللون.

- **DIRECT**: بلا بروكسي (يمر عبر VPN الكامل إن كان متصلاً، وإلا مباشرة).
- **TOR**: بروكسي SOCKS إلى شيطان Tor المضمّن على المنفذ `9049+N`
  (التبويب 1 → 9050 … التبويب 6 → 9055) مع `socks_remote_dns=true`.
  تيارات كل منفذ معزولة في Tor فتأخذ دوائر مختلفة وبالتالي IP خروج
  مختلفاً غالباً.
- **SOCKS5**: مضيف ومنفذ يدخلهما المستخدم (بلا مصادقة — انظر الحدود).
- **VPN_ONLY**: بلا بروكسي، يعتمد على نفق VPN الكامل فقط.

العزل الحقيقي للكوكيز والتخزين وتسجيلات الدخول يأتي من ملف التعريف
المنفصل لكل عملية (`files/gecko-profile-tabN`).

البصمة لكل تبويب (حقيقية، على مستوى المحرك):
`privacy.resistFingerprinting` و`intl.accept_languages` في YAML،
إضافة إلى `userAgentOverride` في إعدادات الجلسة (فايرفوكس أندرويد
الافتراضي، أو سطح مكتب، أو متغير أندرويد مختلف لكل تبويب).

### VPN المدمج + Kill Switch

- محرك OpenVPN3 المضمّن (tim06) + خوادم VPNGate المجانية
  (`vpngate.net/api/iphone/` مع مرآة jsDelivr احتياطاً).
- **نفق واحد للمتصفح كله** — أندرويد يسمح بنفق VPN واحد فقط على
  مستوى الجهاز كله، فلا يوجد «VPN لكل تبويب».
- اتصال بأفضل خادم حسب النقاط، تدوير IP (عشوائي من أفضل 30 وبعنوان
  مختلف)، وعرض IP العام الحالي عبر `api.ipify.org`.
- **Kill Switch داخل التطبيق**: إن انقطع النفق فجأة أثناء تفعيل
  المفتاح، تُحجب واجهة التصفح في كل تبويب بشاشة كاملة
  «VPN انقطع — التصفح متوقف» مع زر إعادة اتصال، ولا يعود التطبيق
  للاتصال المباشر بصمت أبداً. والـ Kill Switch الحقيقي في أندرويد
  هو خيار النظام «Always-on VPN + حظر الاتصالات بدون VPN» — وفي
  التطبيق زر يفتح إعدادات VPN في النظام لتفعيله.

### Tor المضمّن

شيطان Tor واحد (tor-android 0.4.8.22) في العملية الرئيسية يستمع
على 6 منافذ SOCKS (9050–9055). زر «اختبر المنافذ» يجلب IP الخروج
عبر كل منفذ بدون متصفح ليثبت العزل قبل فتح التبويبات.

## حدود صادقة في v1

- **6 تبويبات كحد أقصى** — كل تبويب محرك GeckoView كامل في عملية
  منفصلة فيستهلك ذاكرة كبيرة؛ أكثر من ذلك يخاطر بقتل النظام للعمليات.
- **مصادقة SOCKS5 غير مدعومة**: Gecko لا يملك أي تفضيل لاسم مستخدم
  وكلمة مرور SOCKS. إن أدخل المستخدم بيانات، تُحفظ وتظهر تحذيراً
  واضحاً بأنها لن تُستخدم في v1 — ولا تُسقط بصمت.
- **Tor بطيء ومحجوب أحياناً**: الاتصال الأول 30–60 ثانية، وCloudflare
  ومواقع كثيرة تحجب مخارج Tor أو تتحداها.
- **دائرة مختلفة ≠ IP مختلف مضمون**: قد تختار دائرتا Tor نفس عقدة
  الخروج صدفة؛ التطبيق يعرض IP الفعلي لكل تبويب حتى يقارنه المستخدم.
- **البروكسيات العامة المجانية غير آمنة للجلسات المسجّلة** (38% منها
  عدّل المحتوى في دراسة NDSS 2018) — للصفحات العامة فقط، أبداً
  للحسابات وكلمات المرور.
- **تعدد عمليات GeckoView غير مدعوم رسمياً من Mozilla** (Bug 1615292
  وBug 1844829) وقد يكون غير مستقر على بعض الأجهزة — v1 يبنيه كما
  أثبت النموذج الأولي (Tor-Tab-Prototype) أنه يبني ويعمل، والاختبار
  على الهاتف هو الحكم النهائي.
- **VPN نفق واحد** للمتصفح كله؛ IP مختلف لكل تبويب في نفس اللحظة
  يأتي فقط من Tor أو من SOCKS5 خاص بكل تبويب.

## اختبار الهاتف

1. شغّل Tor من البطاقة وانتظر «متصل — Tor جاهز»، ثم «اختبر المنافذ»
   وتأكد أن المنافذ الستة تعطي IPs مختلفة.
2. افتح تبويبين بوضع Tor على `https://api.ipify.org` وقارن الرقمين —
   يجب أن يختلفا في نفس اللحظة.
3. فعّل VPN (اتصال)، وتأكد أن IP العام تغيّر؛ ثم فعّل Kill Switch
   واقطع VPN (أو بدّل الشبكة) وتأكد من ظهور شاشة «VPN انقطع».
4. أنشئ تبويب SOCKS5 ببروكسي تعرفه وتأكد من ظهور IP البروكسي فيه.
5. سجّل دخولك في تبويب، ثم افتح تبويباً آخر — يجب ألا يجد تسجيل
   الدخول (عزل ملفات التعريف).

## البناء

ادفع إلى `main` — يعمل GitHub Actions (`gradle assembleDebug`) ويرفع
`Underwater.apk` (~190–200 ميغا: GeckoView + Tor + OpenVPN).
مفتاح التوقيع هو مفتاح التصحيح الشخصي نفسه المستخدم في تطبيقات عبد
الأخرى (`app/debug.keystore`) فيثبّت التحديث فوق v1.

---

# Underwater — a native Android browser on real GeckoView

A native Android browser built on **GeckoView 141** (the real Firefox
engine), where every tab is a genuinely separate environment: its own
Android process, its own profile, its own proxy, and its own
fingerprint — plus a whole-app VPN with Kill Switch.

- Package: `com.abd.underwater`
- Version: 1.0 (versionCode 1)
- UI: Arabic, Jetpack Compose
- Builds: always on GitHub Actions, never locally

## Architecture

GeckoView has no per-session/per-tab proxy API and allows only one
`GeckoRuntime` per Android process (Mozilla javadoc, Bug 1615292).
Proxy prefs (`network.proxy.*`) are set only via a YAML file at engine
creation and apply to the whole runtime. So the only way to get
simultaneous different IPs per tab is one Android process per tab
(`android:process=":tabN"`), each creating its own `GeckoRuntime`
with its own YAML config (different proxy) and its own `--profile`.

- **Tabs (max 6):** registry in `tabs.json`; modes DIRECT / TOR /
  SOCKS5 / VPN_ONLY. Tor tab N uses SOCKS port `9049+N` (9050–9055)
  on one embedded Tor daemon (tor-android 0.4.8.22). Cookies/storage
  isolation comes from the per-process profile dir.
- **Fingerprint per tab (real, per runtime):**
  `privacy.resistFingerprinting`, `intl.accept_languages` in YAML,
  plus per-tab `userAgentOverride` in session settings.
- **VPN:** embedded OpenVPN3 engine (tim06) + free VPNGate servers;
  one tunnel for the whole app (Android allows exactly one VPN
  tunnel device-wide). Connect to best-score server, rotate IP,
  public IP via `api.ipify.org`.
- **Kill Switch:** if the tunnel drops unexpectedly while enabled,
  every tab shows a full-screen "VPN disconnected — browsing stopped"
  overlay with a Reconnect button, never silently falling back to
  direct. The real Android kill switch is the system "Always-on VPN +
  Block connections without VPN" option (in-app button opens system
  VPN settings).

## Honest limits in v1

- Max 6 tabs (each is a full Gecko engine in its own process — RAM).
- SOCKS5 username/password auth is **not supported** by Gecko (no
  pref exists); credentials are saved and shown with an explicit
  warning that they are unused in v1 — never silently dropped.
- Tor is slow (30–60 s first bootstrap) and Tor exits are often
  blocked/challenged by Cloudflare.
- Different Tor circuits do not guarantee different exit IPs; the app
  shows each tab's real IP for comparison.
- Free public proxies are unsafe for logged-in sessions — public
  pages only.
- Multi-process GeckoView is not officially supported by Mozilla
  (Bugs 1615292, 1844829) and may be unstable on some devices.
- The VPN is one tunnel for the whole app; simultaneous per-tab IPs
  come only from Tor or per-tab SOCKS5.

## Honest limits added in v1.3

- No Firefox account / Sync (no Mozilla account in this app); no
  add-ons store (GeckoView cannot install from AMO — the Extensions
  row shows the real installed count from `WebExtensionController`,
  which is 0 in this build); no built-in Translations or Page
  summaries (Firefox-app AI features, not engine features); no
  password storage anywhere in Underwater (system Autofill only).
- Tab cards in the overview grid are not live screenshots.
- Downloads streamed through the tab go through that tab's proxy
  (Tor/SOCKS5/VPN); the DownloadManager fallback re-fetch uses the
  system network instead — each download record states which path
  was used. Gecko does not send the original filename in
  `WebResponse`, so the filename is derived from the URL.
- The VPN toggle in the tab menu is delegated to the manager and
  the tab reopens — the tunnel is owned by the manager process.
- "Close tabs on exit" only clears tabs on a real exit from the
  manager (back press after a launcher start), not on internal
  manager recreation.
- Text size in Settings applies to the manager UI only; GeckoView
  exposes no web-page text zoom from here.


## What changed in v1.4 (Firefox theme + interface arrangement)

Reference: Abd's 3 screenshots of real Firefox Android (tab grid,
bottom menu sheet, Settings screen) — the arrangement follows them.

- **Firefox theme (`FirefoxTheme.kt`):** real Firefox Android
  palettes, wired to the existing v1.3 theme setting (system /
  light / dark), so Customize now changes the whole app.
  Light: background #F9F9FB, surface #FFFFFF, on-surface #15141A,
  secondary text #5B5B66, divider #E0E0E6. Dark: background
  #2B2A33, surface #42414D, on-surface #FBFBFE, secondary #CFCFD8,
  divider #52525E. Accents: Firefox blue #0060DF, Firefox purple
  #9059FF (the + button / professional badge), success #2E7D32,
  warning #B26A00. Shapes: cards 16dp, pills full-round, sheet
  top corners 24dp. Typography: titles 16sp medium, body 14sp.
- **Tab toolbar (one pill row):** shield + address pill (Go on the
  keyboard) + ★ bookmark + "+" (opens the manager with the new-tab
  dialog) + tab-count badge n/6 + ⋮. Back/Forward/Refresh moved
  into the menu sheet; a status line below keeps proxy mode, IP,
  fingerprint, "إعادة تشغيل" and "فحص IP".
- **Manager top bar:** private-mode indicator (only when global
  private mode is on), tab-count badge n/6 in a rounded square,
  grid/list toggle, groups icon — tapping groups shows the honest
  note "مجموعات التبويبات غير متوفرة بعد" (no fake groups).
  Bottom bar (fixed): search pill on the left, lavender + button
  on the right. VPN + Tor cards sit above the grid in a collapsible
  "VPN و Tor" section (default expanded).
- **Menu sheet (exact Firefox order):** Back / Forward / Share /
  Refresh (icon over label) → VPN (globe, Off/مفعّل pill + chevron)
  → Bookmark page → Find in page → Desktop site (pill) →
  Extensions (subtitle "جرّب إضافة موصى بها", expandable) → tiles
  History / Bookmarks / Downloads / Passwords → More (expandable,
  holds the honest notes) → Settings. No account row (Underwater
  has no Firefox account). Drag handle on top, rounded top corners.
- **Settings screen:** back arrow + "الإعدادات" + search icon that
  filters the rows by text; rows with title + grey subtitle, thin
  dividers, generous spacing; exact Firefox order (General, Search,
  Tabs, Homepage, Customize, Passwords, Autofill, Accessibility,
  Language). Translations + Page summaries stay omitted (see below).

## Honest limits added in v1.4

- Tab groups: the icon is present but shows a note — groups are
  not implemented (no fake groups UI).
- Tab cards are still not live screenshots (stated in v1.3).
- No account row anywhere (no Firefox account / Sync).
- Translations + Page summaries stay omitted: Firefox-app AI
  features, not engine features.

## ما تغيّر في v1.4 (ثيم فايرفوكس وترتيب الواجهات)

- ثيم فايرفوكس الحقيقي (فاتح #F9F9FB / داكن #2B2A33، أزرق
  #0060DF، بنفسجي #9059FF) مربوط بخيار المظهر الموجود — يغيّر
  التطبيق كله.
- شريط تبويب واحد: درع + حبة عنوان + نجمة + زر + عدّاد + ⋮.
- شريط مدير علوي (خاص، عدّاد، شبكة/قائمة، مجموعات بملاحظة
  صادقة) وشريط سفلي ثابت (بحث + زر + لافندر).
- قائمة ⋮ بنفس ترتيب فايرفوكس تماماً، وشاشة إعدادات ببحث
  يصفّي الصفوف وترتيب فايرفوكس نفسه.

## What changed in v1.8 (Firefox Add-ons store + honest Chrome/Edge store boundary)

- **Verified boundary (no converter, no Chrome store):**
  the GeckoView engine has no Chrome-package support at all —
  the string "crx" occurs zero times in the AAR's classes.jar
  (checked with a class-file parser + strings), and install
  enforces a Mozilla-signed .xpi (`ERROR_SIGNEDSTATE_REQUIRED`
  in `InstallException`). Chrome Store Foxified is dead since
  2018: its author stopped work in September 2018, the
  foxify.org converter service is gone, and it relied on
  desktop-Firefox APIs plus uploading the converted add-on to
  AMO for signing through a logged-in AMO account. So no CRX
  converter ships and no Chrome/Edge store is claimed — the
  store screen itself states this plainly, and the working
  store is Firefox AMO alone.
- **"سوق الإضافات" (Add-ons store) screen:** a visible button
  in the tab manager (next to "خيارات فايرفوكس") and a row in
  the tab's ⋮ menu → "الإضافات". The manager button opens (or
  reuses) a tab on the AMO URL and passes `open_store`, so the
  tab opens the store screen over the page — installs need a
  tab engine, and the manager process has no GeckoView.
- **Browse AMO inside a tab:** a search box opens the AMO
  search URL (`addons.mozilla.org/en-US/android/search/?q=…`)
  in the same tab, and an "open store" button opens
  `addons.mozilla.org/en-US/android/`. The v1.7 install-prompt
  flow (PromptDelegate) flows as-is for AMO's "Add to Firefox";
  if an add-on instead arrives as a plain .xpi download, the
  tab's `onExternalResponse` intercepts it and routes it to
  `ExtStore.installLocalXpi` instead of the Downloads folder.
- **Curated one-tap list (verified via AMO API v5 on
  2026-12-08, all status "public"):** uBlock Origin
  (`ublock-origin`, 1.77.4, 6.1 MB), Dark Reader
  (`darkreader`, 4.9.136), Privacy Badger
  (`privacy-badger17`, 2026.9.15), Bitwarden
  (`bitwarden-password-manager`, 2026.11.0), SponsorBlock
  (`sponsorblock`, 6.1.7), Tampermonkey (`tampermonkey`,
  5.5.0). A tap resolves the download URL at tap time via
  `GET /api/v5/addons/addon/{slug}/`
  (`current_version.file.url`), falling back to the URL
  recorded on 2026-12-08 if the API call fails. The file is
  verified to start with PK (ZIP) before installing, and the
  recorded SHA-256 is verified when the resolved URL is the
  recorded one (a newer API URL may be a newer version with a
  different hash). Install goes through the same v1.7 path
  (`install` + `INSTALLATION_METHOD_FROM_FILE`), and any
  failure surfaces its real error text (signature /
  incompatibility) — never a silent success. The "installed"
  state is read from `ExtStore` (the tab's real list).
- **Bitwarden caveat, stated honestly:** AMO lists no Android
  compatibility for it (desktop Firefox 91.0 only) — its
  Android behaviour is unverified, the screen says so under
  the entry, and a refused install shows the real error.
- **v1.7 behaviour unchanged:** extensions stay per-tab
  (separate profiles), signed .xpi only, same local
  enabled-state store.

## What changed in v1.7 (real Mysterium connect + tab groups + extensions from file + live thumbnails + more SOCKS5 sources + VPN state fix)

- **Real Mysterium connect (the unfinished feature):** the
  `WireguardTunnelSetup` callback is now implemented inside the
  app's own `UnderwaterVpnService`, following the official
  mysterium-vpn-mobile pattern (`overrideWireguardConnection`,
  then `node.connect()` with a `ConnectRequest` — identity +
  provider + `wireguard` + DNS `auto`). The tunnel is built
  with `VpnService.Builder` + `addAllowedApplication(
  "com.abd.underwater")` (Underwater only, like the other
  engines), `establish()` hands the TUN fd to the node,
  `protect()` shields the WireGuard sockets, and a guard
  swallows exceptions escaping native callbacks so they cannot
  abort the process (the official `NativeCallbackGuard` lesson).
  The connect button really works with a registered identity +
  MYST balance > 0; connection status (connecting / connected /
  error) comes from the node's status callback, with a
  disconnect button.
- **Top-up stays out of the app, honestly:** payment-channel
  funding is not implemented in this slice. With zero balance
  the connect button keeps showing "needs MYST balance" with
  the full identity address on screen: buy MYST on any exchange
  and send it to that address.
- **Tab groups:** the ❐ button opens group management (create
  with name + colour, rename, delete — deleting a group
  unassigns its tabs). Each tab is assigned to a group from the
  edit dialog, the grid filters by group chips (All + each
  group), the group colour dot shows on the tab card, and groups
  persist in `tab-groups.json` across restarts. No drag-and-drop.
- **Install extensions from a .xpi file:** the tab's ⋮ menu →
  "Extensions" now lists what's really installed in that tab
  (`WebExtensionController.list()`, GeckoView 141), with an
  "install from .xpi file" button (copies the file into the app
  first, then `install(uri, INSTALLATION_METHOD_FROM_FILE)`), a
  permission-confirmation dialog (PromptDelegate — never
  auto-allowed), and enable/disable/uninstall. Honest limit:
  extensions are per-tab (separate profiles), the file must be
  Mozilla-signed, and there is no AMO store install (before v1.8,
  which adds the store).
- **Live tab thumbnails:** when a tab is left,
  `GeckoView.capturePixels()` (exists in GeckoView 141 on
  `GeckoView` itself) captures a frame, saved scaled to 360 px
  in `filesDir/thumbs`, so the tab manager (another process)
  shows it on the tab card. A failed capture falls back to the
  text card silently. Thumbnails are deleted with their tab.
- **More SOCKS5 sources:** TheSpeedX/PROXY-List (`socks5.txt`
  — verified: 3446 lines) and monosans/proxy-list
  (`proxies/socks5.txt` — verified: 282 lines; `user:pass@
  host:port` lines skipped, our checker has no auth) join
  ProxyScrape and Geonode in the same shared fetch module (VPN
  screen button + per-tab picker). Deduped across all sources,
  round-robin interleaved to 40 candidates (fair share per
  source), same strict health check (returned IP == proxy IP,
  latency < 3 s, top 10); each working server keeps its source
  name, shown next to it, with per-source counts (candidates /
  passed). PubProxy was NOT wired: fetching its endpoint failed
  with a network error from the build environment and was never
  verified. Measured 2026-12-07 (independent checker matching
  the app's): 0 of 40 worked from every source — an empty list
  is still the expected result most of the time.
- **Stale VPN state fixed (v1.3 bug):** the shared state file
  used to say "connected" after the manager process was
  recreated while the tunnel was actually dead. State is now
  reconciled against the real tunnel on manager start and every
  2 s in the VPN section: the owning engine is checked live
  (OpenVPN / WireGuard / tun2socks / Mysterium) and a dead
  "connected" is corrected to "disconnected".
- **Self-check in Settings:** a read-only "self-check" row
  shows the bundled GeckoView version, presence of all six
  engine libraries (libxul / libtor / libovpn3 / libwg-go /
  libhev-socks5-tunnel / libgojni), Tor and node status, and the
  free-servers cache age — with a re-check button. No new
  network calls.
- **Live Professional badge:** the professional tab card now
  shows "VPN: connected/disconnected • Tor: running/stopped"
  instead of static text.

## What changed in v1.6 (free-servers fetch in per-tab SOCKS5 settings)

- **Per-tab SOCKS5 fetch button** — in the tab edit dialog's
  SOCKS5 mode, "🌐 جلب خوادم مجانية" opens a picker sheet with
  health-checked servers (IP:port + latency) and a "اختيار"
  button that fills host/port for that tab. Applies on save +
  tab reopen, exactly like manual entry.
- **No duplicated fetch logic** — the picker reuses the v1.5
  `FreeServers` module via a new `fetchSocksOnly` (SOCKS5
  only: ProxyScrape v4 + Geonode, dedupe, concurrent ipify
  health-check, 8 s timeout, cert verification, keep only
  returned-IP == proxy-IP and latency < 3 s, top 10), keeping
  the cached OpenVPN list. Same cache file, button-only trigger.
  Empty list is stated plainly instead of an endless spinner.
- **WireGuard — no fetch button, honest note instead:** web
  research (2026-12-06) found no reliable, programmatically
  fetchable source of free WireGuard `.conf` files — VPNBook
  generates configs behind a web form + human check (7-day
  expiry), NordVPN needs a paid subscription, and "free config
  pack" repos hide downloads behind bot checks. The WireGuard
  screen says so instead of a fake fetch button.
- **VPN-screen button prominence** — the existing free-servers
  button moved from the bottom of the VPN engines section to
  its top (the section is collapsible but open by default).

## What changed in v1.5 (own VpnService + WireGuard + tun2socks + Mysterium + free-servers button)

- **Own `UnderwaterVpnService : VpnService`** with per-app routing
  (`addAllowedApplication("com.abd.underwater")`) — the tunnel
  covers only Underwater; other apps keep their direct connection.
  One tunnel device-wide: starting any engine stops the others
  (`VpnEngineController`). Kill Switch now covers all engines.
- **WireGuard** — official `com.wireguard.android:tunnel:1.0.20260102`
  (Apache-2.0, Maven Central). Import a `.conf` file or paste one;
  `IncludedApplications = com.abd.underwater` is injected into
  `[Interface]` automatically so only Underwater is routed.
- **tun2socks → SOCKS5** — hev-socks5-tunnel 2.20.0 (MIT), vendored
  AAR in `app/libs/`. Loop avoidance follows the official SocksTun
  reference: hev talks to a local SOCKS5 relay on 127.0.0.1
  (`LocalSocksRelay`), and every upstream socket the relay opens
  is protected with `VpnService.protect()` (fallback: bind to the
  active network, with a UI warning). DNS resolves through the
  proxy (hev mapdns, 198.18.0.2 → fake IPs 100.64.0.0/10), no leak
  to the system resolver. SOCKS5 username/password auth IS
  supported here (unlike Gecko tab proxies).
- **Mysterium dVPN** — `network.mysterium:mobile-node:1.30.3`
  (GPL-3.0, Maven Central). v1.5 ships node start + identity +
  balance + proposals list; the full connect flow is NOT
  implemented (needs a `WireguardTunnelSetup` callback to build
  a real Android tunnel + payment-channel top-up), so
  `node.connect()` is never called and the connect button shows
  the honest gate ("يحتاج رصيد MYST" when balance is zero).
  **v1.7 completes the connect flow** (see above); top-up is
  still out of the app. The library adds ~54 MB (arm64
  `libgojni.so`) — the APK grows from ~205 MB to ~260 MB.
- **Free-servers button** — fetches VPNGate OpenVPN + free SOCKS5
  lists (ProxyScrape v4, Geonode), health-checks each SOCKS5
  candidate (ipify through the proxy, 8 s timeout, cert
  verification on; keep only returned-IP == proxy-IP and
  latency < 3 s, top 10), caches in `filesDir/free-servers.json`.
  Manual trigger only. Measured 2026-12-05 from the build VM:
  **0 of 40** free SOCKS5 candidates worked — the screen says so
  plainly instead of listing unverified servers.

## Honest limits added in v1.5

- One tunnel at a time (Android allows exactly one VPN tunnel
  device-wide) — switching engines stops the running one.
- Mysterium connect was gated and not implemented in v1.5
  (see above) — completed in v1.7; top-up is still out of
  the app and the button still gates on MYST balance.
- Free SOCKS5 lists are nearly empty of working servers right now
  (0/40 measured); the button will often return an empty SOCKS5
  section — that is the honest result.
- The APK is now ~260 MB (Mysterium's native library).

## ما تغيّر في v1.9 (إصلاح تداخل شاشة المتجر + واجهة احترافية بأيقونات متجهة)

- **خلل التداخل في v1.8 — السبب والإصلاح:** كانت شاشة «سوق الإضافات»
  تُرسم كشقيق أخير داخل `Box(Modifier.fillMaxSize())` في `TabActivity`،
  وجذرها `Column` بملء الشاشة بلا خلفية وبلا إزاحة علوية — فبدأ عنوانها
  «سوق الإضافات» وفقرتها التمهيدية من y=0 فوق شريط التبويب (الدرع +
  حبة العنوان + ★ + + + العدّاد + ⋮) وفوق صفحة الويب معاً، وتداخلت
  سطور الفقرة المختلطة الاتجاه (عربي + AMO / ‎.crx / Gecko) بعضها مع
  بعض. الإصلاح: تُرسم الشاشة الآن داخل عمود التبويب نفسه، تحت الشريط
  وصفوف الحالة، مكان عرض الويب (`weight 1f`)، بسطح معتم خاص بها
  (`Surface` بلون الخلفية)، وقائمتها `LazyColumn` بحواف 16dp — فلا
  عنصر فيها يستطيع الوصول تحت الشريط. والفقرة التمهيدية مقسّمة إلى
  فقرات قصيرة منفصلة، وكل رمز لاتيني (AMO / ‎.xpi / ‎.crx / Gecko /
  Add to Firefox) في `Text` مستقل داخل `Row` حتى لا يدمجه اتجاه RTL
  مع النص العربي. والشاشات الأخرى من الفئة نفسها مُدقَّقة: شاشة الحجب
  (Kill Switch) طبقة ملء شاشة مقصودة بخلفية معتمة ومحتوى خاص بها،
  وقائمة ⋮ ورقة سفلية، وحوارات التعديل `AlertDialog` — لا شيء منها
  يرسم نصاً تحت شريط.
- **أيقونات متجهة حقيقية:** أُضيفت `androidx.compose.material:material-icons-extended`
  (تُدار من Compose BOM 2024.02.00 → الإصدار 1.6.1، مُتحقق منه على
  Maven Central)، واستُبدلت كل الأيقونات الحرفية النصية (★ ⋮ ◈ ◍ ⌕
  ▭ ⊞ ⋯ ⚙ ← → ↗ ↻ ◷ ↓ ● ✕ ⌃ › ▲ ▼ ☰ ▦ ❐ ◑ 🛡 🌐) بأيقونات `ImageVector`
  في كل الشاشات: `FirefoxMenuRow` و`FirefoxMenuAction` تأخذان الآن
  `ImageVector` بدل `String`.
- **شريط التبويب:** درع متجه أزرق + حبة عنوان بأيقونة قفل وزوايا 16dp +
  زر نجمة (حفظ) + زر + + شارة عدّاد تبويبات جديدة `FirefoxTabCountBadge`
  (مربع مستدير بأسلوب فايرفوكس) + زر ⋮ — بتباعد منتظم ولا تداخل مع
  المحتوى تحته.
- **المدير / شبكة التبويبات:** شارة «خاص» بأيقونة، عدّاد بالشارة الجديدة،
  تبديل شبكة/قائمة وزر مجموعات بأيقونات متجهة، عنوان قسم `FirefoxSectionHeader`
  (أيقونة + عنوان + فاصل)، بطاقات بتباعد 12dp وحشو 12dp مع اللقطة والعنوان
  والرابط ونقطة لون المجموعة، وحبة البحث السفلية + زر + بأيقونة.
- **قائمة ⋮:** نفس الترتيب، بأيقونات متجهة (رجوع/تقدم/مشاركة/تحديث،
  VPN، إشارات، بحث في الصفحة، سطح مكتب، إضافات، سجل/إشارات/تنزيلات/
  كلمات مرور، المزيد، إعدادات) وأسهم `ChevronRight`/`ExpandLess`.
- **الإعدادات:** عناوين أقسام موحّدة بأيقونات (`FirefoxSectionHeader`:
  عام، التبويبات، الصفحة الرئيسية، التخصيص، كلمات المرور، الملء التلقائي،
  إمكانية الوصول، اللغة، فحص ذاتي) مع فواصل، وزرا رجوع وبحث بأيقونات،
  والبحث المصفّي كما هو.
- **المتجر:** بطاقات إضافات احترافية — مربع أيقونة بنفسجي بأيقونة إضافة،
  الاسم العربي + الإنجليزي، الوصف، سطر الإصدار + الحجم + حد أندرويد،
  زر تثبيت بأيقونة تنزيل يتحول بعد التثبيت إلى صف «مثبّتة في هذا التبويب ✓»
  بأيقونة صح خضراء؛ وحقل بحث بأيقونة وزرا «بحث في المتجر» / «فتح المتجر»
  متوازيان بلا تصادم نص.
- بلا تغيير في السلوك: نفس الميزات والنصوص والمحركات والتبويبات
  والمجموعات ومنطق المتجر — الإصلاح تجميلي وتنظيمي فقط. ولم يُمسّ
  إصلاح انهيار v1.2 (حامل `TabRuntime`، الإغلاق في `onDestroy`،
  `configChanges`).

## What changed in v1.9 (store-screen overlap fix + professional vector-icon UI)

- **v1.8 overlap bug — cause and fix:** the «سوق الإضافات» screen was
  rendered as the last sibling inside `Box(Modifier.fillMaxSize())` in
  `TabActivity`, its root a full-screen `Column` with no background and
  no top offset — so its title and intro paragraph started at y=0 on
  top of the tab toolbar (shield + address pill + ★ + + + tab count +
  ⋮) and the web page, and the mixed-direction intro lines (Arabic +
  AMO / .crx / Gecko) collided with each other. Fix: the screen is now
  rendered inside the tab's own `Column`, below the toolbar and status
  rows, in place of the web view (`weight 1f`), with its own opaque
  `Surface` and a `LazyColumn` with 16dp padding — nothing in it can
  reach under the toolbar. The intro is split into short separate
  paragraphs, and every Latin token (AMO / .xpi / .crx / Gecko /
  Add to Firefox) sits in its own `Text` inside a `Row` so RTL bidi
  cannot merge it into the Arabic. Other screens of the same class were
  audited: the kill-switch block screen is an intentional opaque
  full-screen layer with its own content, the ⋮ menu is a bottom sheet,
  and edit dialogs are `AlertDialog`s — none draws text under a toolbar.
- **Real vector icons:** added `androidx.compose.material:material-icons-extended`
  (BOM 2024.02.00 manages it to 1.6.1, verified on Maven Central), and
  every text-glyph icon (★ ⋮ ◈ ◍ ⌕ ▭ ⊞ ⋯ ⚙ ← → ↗ ↻ ◷ ↓ ● ✕ ⌃ › ▲ ▼ ☰ ▦ ❐ ◑ 🛡 🌐)
  was replaced with an `ImageVector` on every screen; `FirefoxMenuRow`
  and `FirefoxMenuAction` now take `ImageVector` instead of `String`.
- **Tab toolbar:** blue vector shield + address pill with lock icon and
  16dp corners + bookmark star + + button + new `FirefoxTabCountBadge`
  (Firefox-style rounded-square tab counter) + ⋮ menu, evenly spaced,
  never overlapping the content below.
- **Manager / tab grid:** private badge with icon, new count badge,
  grid/list and groups buttons as vector icons, `FirefoxSectionHeader`
  (icon + title + divider), cards at 12dp spacing/padding with thumbnail,
  title, URL and group colour dot, bottom search pill + + button with icon.
- **⋮ menu:** same order, vector icons throughout (back/forward/share/
  refresh, VPN, bookmarks, find-in-page, desktop site, extensions,
  history/bookmarks/downloads/passwords, more, settings) with
  `ChevronRight`/`ExpandLess` chevrons.
- **Settings:** unified icon section headers (`FirefoxSectionHeader`:
  General, Tabs, Homepage, Customise, Passwords, Autofill, Accessibility,
  Language, Self-check) with dividers, vector back/search buttons, same
  filtering search.
- **Store:** professional add-on cards — purple icon tile with extension
  icon, Arabic + English names, description, version + size + Android-min
  line, install button with download icon turning into a green-check
  «مثبّتة في هذا التبويب ✓» row; search field with icon and aligned
  «بحث في المتجر» / «فتح المتجر» buttons, no text collisions.
- No behaviour change: same features, strings, engines, tabs, groups and
  store logic — a look-and-layout fix only. The v1.2 crash fix
  (`TabRuntime` holder, shutdown in `onDestroy`, `configChanges`) was not
  touched.
