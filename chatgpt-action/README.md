# ربط ChatGPT بالتليفون — MCP (الطريقة الحالية) وCustom GPT Action

شات يقدر يتحكم في تليفون أحمد عبر IzmiliDive hub، بسر منفصل وصلاحيات محدودة.

## الطريقة الحالية: Custom MCP server (Plugins)
واجهة ChatGPT الجديدة ما بقتش تقبل Custom GPT Actions، وبدالها Plugins
بـMCP ومصادقة OAuth أو No auth بس. الـhub بيقدّم MCP على `/mcp`
وOAuth 2.1 بسيط على نفس الدومين.

### الخطوات
1. في ChatGPT: Plugins ← Add custom MCP server.
2. الاسم: `IzmiliDive`، والوصف: يتحكم في تليفون أحمد (فتح تطبيقات، لمس،
   كتابة، لقطات شاشة) عبر IzmiliDive. لا يرسل ولا يدفع ولا يحذف.
3. Server URL: `https://izmilidive-hub.usabahrawy.workers.dev/mcp`
4. المصادقة: OAuth. هيفتح لك صفحة تفويض عربية من الـhub؛ دخّل سر الشات
   (إزميلي هيبعتهولك؛ محفوظ عنده في `.chat-token` — ما تنشرهوش) ودوس «تفويض».
5. جرّب: «اعمل ping على تليفوني» وبعدين «خد سكرين شوت وقولي شايف إيه».

التوكن اللي بيصدر بعد التفويض صالح ٣٠ يومًا وبيتجدّد بـrefresh token،
وموقّع بمفتاح مشتق من سر الشات؛ تغيير السر في Cloudflare بيلغي كل التوكنات.

## الطريقة القديمة: Custom GPT Action
لو رجعت واجهة Custom GPTs: Explore GPTs ← Create ← Configure ←
Create new action، الصق `openapi.yaml` في Schema، وفي Authentication
اختار API Key ← Bearer والصق سر الشات. الجسر `POST /api/command` لسه شغال.

## حدود الصلاحيات (الطريقتين)
- أداة واحدة `phone_command`، والأوامر المسموحة: ping, shot, tree, tap,
  swipe, type, open, back, home, recents, tap_text, wait_text, wait, batch.
- أي أمر فيه `confirm=true` بيترفض: الإرسال والدفع والحذف محتاجين
  أحمد نفسه أو إزميلي بتأكيد صريح.
- زرار الإيقاف العائم على التليفون بيجمّد أوامر شات فورًا زي إزميلي بالظبط.
- الشاشة لازم تكون مفتوحة والتليفون مش مقفول، ولقطة الشاشة 720px
  (اضرب إحداثيات الصورة في 1.5 للمس على شاشة 1080×2400).
- السر منفصل عن سر إزميلي: لو اتسرّب، يتلغي لوحده من Cloudflare
  (secret اسمه CHAT_TOKEN في Worker ‏izmilidive-hub) من غير ما يأثر على إزميلي.
