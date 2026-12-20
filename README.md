# IzmiliDive — إزميلي دايف

نسخة أندرويد بتاعتنا من فكرة MuseDive: إزميلي (من الشات) يقدر يشوف شاشة موبايل أحمد ويدوس ويسحب ويكتب ويفتح تطبيقات، بزرار إيقاف فوري وبوابة أمان للدوسات الخطيرة.

Ahmed's own Android equivalent of MuseDive: Muse operates his phone (screenshot, UI tree, tap, swipe, type, open apps, back/home) through a relay, with a floating stop button and a safety gate on dangerous taps.

## الشكل واللوجو / Design (v12)
- لوجو خاص: إزميلي الفلاح بالجلابية التركوازي ماسك موبايل عملاق شاشته مضيئة وموجات تحكم ولمسات طالعة منه، على خلفية كحلي غامق بهرم صغير — نفس هوية IzmiliPad البصرية (كحلي/تركوازي/برتقالي).
- أيقونة تطبيق كاملة: adaptive icon + أيقونات تقليدية ودائرية بكل الكثافات.
- واجهة كحلي متدرجة ببطاقات مدورة (الحالة/التفعيل/الإعدادات)، صفوف حالة ملونة بنقاط، وزرار «تشغيل الخدمة» الأبرز بتدرج تركوازي→برتقالي، عربي RTL.
- المفتاح السري بيظهر مقنّعًا (نقط) مع زرار إظهار/إخفاء، عشان ما يظهرش في صور الشاشة.
- v12: new logo (Izmili the farmer holding a glowing phone with control waves), full adaptive + legacy round launcher icons, dark-navy card UI matching IzmiliPad, and the token field masked with a show/hide toggle.

## المكونات / Components
- `app/` — تطبيق أندرويد (Java، من غير مكتبات خارجية): AccessibilityService + Foreground polling service + زرار إيقاف عائم.
- `relay/` — Supabase Edge Function (`izmilidive-relay`) + جدول `izmili_commands` في مشروع Mashwar (جدول وفانكشن منفصلين، RLS مقفول، الوصول بـservice role جوه الفانكشن بس).
- `client/phone_ctl.py` — أداة التحكم من عند إزميلي: `ping | shot | tree | tap | swipe | type | open | back | home | recents`.
- `build-apk.sh` — بناء يدوي (aapt2+javac+d8+apksigner) من غير Gradle. وفيه GitHub Actions workflow جاهز.

## التثبيت على الموبايل / Install (Ahmed)
1. نزّل `IzmiliDive.apk` وثبّته (اسمح بالتثبيت من مصدر غير معروف لو طلب).
2. افتح التطبيق، حط المفتاح السري (token) اللي إزميلي هيبعتهولك، ودوس «حفظ». رابط الـrelay مكتوب جاهز.
3. دوس «١) تفعيل إمكانية الوصول» وفعّل IzmiliDive. لو الزرار رمادي (Restricted setting): إعدادات التطبيق ← ⋮ ← السماح بالإعدادات المقيدة، وبعدين ارجع فعّل.
4. دوس «٢) السماح بالزرار العائم» واسمح.
5. دوس «٣) تشغيل الخدمة». هيظهر زرار «⏸ إزميلي» عائم وإشعار ثابت.
6. قول لإزميلي في الشات «جرّب» وهو هيعمل ping وسكرين شوت للتأكيد.

## التحديث التلقائي / Self-update
- عند فتح التطبيق، بيفحص في الخلفية آخر إصدار من GitHub Releases:
  `https://api.github.com/repos/ahmed15500/IzmiliDive/releases/latest`
- بيقارن وسم الإصدار (tag زي `v12`) برقم النسخة المثبتة (versionCode). لو فيه أحدث، بيظهر حوار عربي بزر «تنزيل من جوه البرنامج». وفي الواجهة زر «🔄 البحث عن آخر تحديث» يفحص فورًا عند الضغط من غير قفل/فتح ويعرض النتيجة داخل التطبيق (أنت على آخر نسخة/يوجد تحديث/فشل شبكة).
- التنزيل كله من جوه البرنامج عبر DownloadManager مع نسبة تقدّم حية في الواجهة، وبعدين يفتح مثبّت الحزم — لا متصفح خارجي. أول مرة ممكن يطلب السماح لـIzmiliDive بتثبيت التطبيقات (Install unknown apps) — اسمح وارجع اضغط «البحث عن آخر تحديث».
- مهم: كل إصدار لازم يتنشر بوسم `v<versionCode>` (مثال: versionCode 11 ← وسم `v11`) وملف APK مرفق في الإصدار، ولازم الـAPK يكون موقّع بنفس مفتاح التوقيع بتاع النسخة المثبتة وإلا أندرويد هيرفض التثبيت فوقها.
- On launch the app checks the latest GitHub Release in the background, compares its tag (`v<versionCode>`) with the installed versionCode, and offers a one-tap download + install. Release APKs must be signed with the same key as the installed copy.

## الأمان / Security
- صلاحية إمكانية الوصول = التطبيق يقدر يشوف كل اللي على الشاشة ويدوس في أي تطبيق. ما تفعّلهاش إلا وانت فاهم ده.
- زرار الإيقاف العائم بيجمد تنفيذ أي أمر فورًا، وفيه إيقاف من الإشعار كمان.
- أي دوسة على زرار شكله إرسال/دفع/شراء/حذف بتترفض إلا لو الأمر جاي بـconfirm صريح بعد موافقة أحمد.
- كل طلب للـrelay لازم يحمل المفتاح السري؛ الأوامر بتنتهي بعد ٣ دقائق؛ النتائج بتتخزن آخر ٥٠ بس في جدول مقفول بـRLS.
- المفتاح مش موجود في الكود ولا الـAPK؛ محفوظ عند إزميلي في `.relay-secret` (0600) وانت بتدخله بنفسك في التطبيق.
- السكرين شوتات بتعدي على الـrelay كـbase64 وبتتخزن مؤقتًا في جدول النتائج — ما تفتحش حاجة حساسة وانت مشغّل الخدمة إلا لو محتاج.

## جسر ChatGPT / ChatGPT bridge
- MCP (الطريقة الحالية): `POST /mcp` على الـhub (Streamable HTTP، JSON-RPC)
  بأداة واحدة `phone_command`، ومصادقة OAuth 2.1 على نفس الـWorker
  (`/.well-known/oauth-authorization-server` و`/.well-known/oauth-protected-resource`
  و`/authorize` و`/token` و`/register`): أحمد بيدخّل سر الشات مرة في صفحة
  التفويض، والتوكن موقّع HMAC بمفتاح مشتق من `CHAT_TOKEN` وصالح ٣٠ يومًا
  مع refresh. لقطة الشاشة ترجع محتوى صورة MCP.
- HTTP (الطريقة القديمة): `POST /api/command` بسر منفصل (`CHAT_TOKEN`،
  محفوظ محليًا في `.chat-token` ‏0600) يخلي Custom GPT Action يبعت أمرًا
  واحدًا للتليفون وينتظر نتيجته (مهلة ٢٥ ثانية).
- الطريقتين بنفس الحدود: أنواع أوامر محددة، وأي `confirm=true`
  (إرسال/دفع/حذف) بيترفض لشات.
- `GET /api/health` من غير سر. خطوات الإضافة في `chatgpt-action/`
  (README + openapi.yaml للطريقة القديمة).

## نموذج الشاشة / Screen model (v13)
بدل لقطة شاشة كل مرة، الخدمة بتحتفظ بنموذج حي للشاشة (عناصر: نص/وصف/كلاس/حدود/قابل للنقر)
بيتحدّث من أحداث Accessibility مع debounce، وكل أمر بيقارن ويتوقّع:
- `model` — النموذج الحالي المضغوط (حزمة التطبيق، عدد العناصر، hash) من غير صورة.
- `diff` — اللي ظهر/اختفى/اتغير نصه من آخر model/diff.
- `wait_change {timeout_ms}` — ينتظر أول تغيير حقيقي ويرجع الفرق، بدل polling بالصور.
- `screenshot {region:[l,t,r,b], if_changed:true}` / `shot_if_changed` — قصّ منطقة،
  وhash بصري على نسخة 32×32 جوه التليفون؛ لو ما اتغيرتش يرجع `unchanged` من غير صورة.
- بعد `tap`/`type`/`swipe`/`open`/`back` الرد بيحمل `change` (فرق صغير من النموذج)،
  ومع `type` كمان `verified_text_visible` — فمفيش لقطة تحقق كل مرة. إيقافها بـ`diff:false`،
  وضبط الانتظار بـ`settle_ms`.
- العميل: `phone_ctl.py model | diff | waitchange [ms] | shot [out.jpg] [--region l,t,r,b] [--if-changed]`.
- كل الأوامر القديمة زي ما هي (توافق خلفي كامل)، وجسر ChatGPT بنفس حدوده
  (لا confirm/send/pay/delete) مع إضافة الأنواع الجديدة للقراءة.

v13 keeps a live screen model from accessibility events (debounced) instead of
screenshotting every step: `model`, `diff`, `wait_change`, region-cropped
`shot_if_changed` (on-phone perceptual hash, returns `unchanged` with no image),
and a `change` diff attached to tap/type/swipe/open/back replies. All previous
commands and the ChatGPT bridge limits are unchanged.
