package com.ahmed.izmilidive;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    // نفس لغة IzmiliPad البصرية: كحلي من اللوجو + تركوازي وبرتقالي
    private static final int BG = Color.parseColor("#101952");
    private static final int BG_DEEP = Color.parseColor("#0A1038");
    private static final int CARD = Color.parseColor("#1B2566");
    private static final int CARD_2 = Color.parseColor("#232F7D");
    private static final int STROKE = Color.parseColor("#33409A");
    private static final int TEAL = Color.parseColor("#0FB5A6");
    private static final int TEAL_BRIGHT = Color.parseColor("#1AD6C4");
    private static final int TEAL_DARK = Color.parseColor("#078374");
    private static final int ORANGE_DARK = Color.parseColor("#D95F0E");
    private static final int INK = Color.WHITE;
    private static final int MUTED = Color.parseColor("#C7CDF5");
    private static final int GREEN = Color.parseColor("#2ECC71");
    private static final int RED = Color.parseColor("#FF6B6B");
    private static final int AMBER = Color.parseColor("#FFB340");

    private EditText relayEt, tokenEt, hubEt;
    private TextView updateStatusView;
    private LinearLayout statusBox;
    private boolean tokenShown = false;

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        Window w = getWindow();
        w.setStatusBarColor(BG_DEEP);
        w.setNavigationBarColor(BG_DEEP);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{BG_DEEP, BG, Color.parseColor("#16206B")}));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(32));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ===== الرأس: اللوجو + العنوان =====
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logo.setBackground(round(BG, dp(28), TEAL, dp(2)));
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(28));
            }
        });
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(230), dp(230));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        logoLp.setMargins(0, dp(4), 0, dp(14));
        root.addView(logo, logoLp);

        TextView title = text("IzmiliDive", 34, INK, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView subtitle = text("إزميلي دايف — إزميلي على موبايلك 📱", 19, TEAL_BRIGHT, true);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle);
        TextView intro = text("بيخلي إزميلي يشوف شاشة موبايلك ويدوس ويكتب بأوامر من الشات. "
                + "صلاحية إمكانية الوصول خطيرة: التطبيق يقدر يشوف كل اللي على الشاشة. "
                + "زرار الإيقاف العائم بيجمد كل حاجة فورًا.",
                15, MUTED, false);
        intro.setGravity(Gravity.CENTER);
        intro.setLineSpacing(dp(3), 1f);
        intro.setPadding(dp(6), dp(8), dp(6), dp(2));
        root.addView(intro);

        // ===== بطاقة الحالة =====
        LinearLayout statusCard = card();
        statusCard.addView(text("📊 الحالة دلوقتي", 18, INK, true));
        statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        statusCard.addView(statusBox);
        root.addView(statusCard, cardLp());

        // ===== تشغيل الخدمة: الزر الأبرز =====
        Button start = new Button(this);
        start.setText("▶  تشغيل الخدمة");
        start.setTextSize(19);
        start.setTypeface(Typeface.DEFAULT_BOLD);
        start.setTextColor(INK);
        start.setAllCaps(false);
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, new int[]{TEAL_DARK, ORANGE_DARK});
        grad.setCornerRadius(dp(20));
        start.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#55FFFFFF")), grad, null));
        start.setElevation(dp(6));
        start.setPadding(dp(16), dp(14), dp(16), dp(14));
        start.setOnClickListener(v -> {
            saveAll();
            Prefs.frozen = false;
            Intent i = new Intent(this, RelayService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            refresh();
        });
        LinearLayout.LayoutParams startLp = lp();
        startLp.height = dp(66);
        startLp.setMargins(0, dp(14), 0, dp(4));
        root.addView(start, startLp);

        // ===== بطاقة التفعيل =====
        LinearLayout actCard = card();
        actCard.addView(text("✅ التفعيل", 18, INK, true));
        actCard.addView(button("١) تفعيل إمكانية الوصول (Accessibility)",
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))), lp());
        actCard.addView(button("٢) السماح بالزرار العائم (Overlay)", v -> {
            if (Build.VERSION.SDK_INT >= 23)
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
        }), lp());
        Button stop = button("⏸ إيقاف الخدمة",
                v -> { stopService(new Intent(this, RelayService.class)); refresh(); });
        stop.setBackground(ripple(round(CARD_2, dp(16), RED, dp(1))));
        actCard.addView(stop, lp());
        root.addView(actCard, cardLp());

        // ===== بطاقة الإعدادات =====
        LinearLayout setCard = card();
        setCard.addView(text("⚙️ الإعدادات", 18, INK, true));

        setCard.addView(label("رابط الـrelay"));
        relayEt = input("https://…/izmilidive-relay");
        relayEt.setText(Prefs.relay(this));
        setCard.addView(relayEt, lp());

        setCard.addView(label("رابط الـhub السريع (اختياري)"));
        hubEt = input("wss://…/ws");
        hubEt.setText(Prefs.hub(this));
        setCard.addView(hubEt, lp());

        setCard.addView(label("المفتاح السري (token)"));
        LinearLayout tokenRow = new LinearLayout(this);
        tokenRow.setOrientation(LinearLayout.HORIZONTAL);
        tokenEt = input("المفتاح السري");
        tokenEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenEt.setText(Prefs.token(this));
        LinearLayout.LayoutParams tokenLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tokenRow.addView(tokenEt, tokenLp);
        Button eye = new Button(this);
        eye.setText("👁 إظهار");
        eye.setTextSize(15);
        eye.setAllCaps(false);
        eye.setTextColor(INK);
        eye.setBackground(ripple(round(CARD_2, dp(14), STROKE, dp(1))));
        eye.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eyeLp.setMargins(dp(8), 0, 0, 0);
        eye.setOnClickListener(v -> {
            tokenShown = !tokenShown;
            int sel = tokenEt.getSelectionStart();
            tokenEt.setInputType(InputType.TYPE_CLASS_TEXT | (tokenShown
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            if (sel >= 0) tokenEt.setSelection(Math.min(sel, tokenEt.getText().length()));
            eye.setText(tokenShown ? "🙈 إخفاء" : "👁 إظهار");
        });
        tokenRow.addView(eye, eyeLp);
        LinearLayout.LayoutParams rowLp = lp();
        setCard.addView(tokenRow, rowLp);

        setCard.addView(primaryButton("حفظ الإعدادات", v -> {
            saveAll();
            Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show();
            refresh();
        }), lp());
        root.addView(setCard, cardLp());

        // ===== بطاقة التحديثات =====
        LinearLayout updCard = card();
        updCard.addView(text("🔄 التحديثات", 18, INK, true));
        TextView updHint = text("اضغط الزر في أي وقت للبحث عن آخر تحديث فورًا — "
                + "مش لازم تقفل وتفتح. ولو في نسخة أحدث هتتنزّل من جوه البرنامج "
                + "نفسه ويفتح المثبّت، من غير متصفح.", 15, MUTED, false);
        updHint.setLineSpacing(dp(3), 1f);
        updCard.addView(updHint);
        updateStatusView = text("لسه ما اتعملش بحث يدوي عن تحديث.", 15, TEAL_BRIGHT, false);
        updateStatusView.setLineSpacing(dp(3), 1f);
        updCard.addView(updateStatusView);
        updCard.addView(primaryButton("🔄 البحث عن آخر تحديث", v ->
                UpdateChecker.checkManually(this,
                        text -> updateStatusView.setText(text))), lp());
        root.addView(updCard, cardLp());

        // ===== بطاقة تحذير =====
        LinearLayout warnCard = card();
        warnCard.setBackground(round(Color.parseColor("#2A1E4D"), dp(22), AMBER, dp(1)));
        TextView warn = text("⚠️ المفتاح السري مخفي دلوقتي عشان ما يظهرش في صور الشاشة. "
                + "ما تشاركهوش مع حد، وزرار الإيقاف العائم «إزميلي ⏸» بيجمد كل حاجة فورًا لو احتجت.",
                15, MUTED, false);
        warn.setLineSpacing(dp(3), 1f);
        warnCard.addView(warn);
        root.addView(warnCard, cardLp());

        setContentView(scroll);
        refresh();
        UpdateChecker.checkOnOpen(this);
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    private void saveAll() {
        Prefs.save(this, relayEt.getText().toString(), tokenEt.getText().toString());
        Prefs.saveHub(this, hubEt.getText().toString());
    }

    private void refresh() {
        if (statusBox == null) return;
        statusBox.removeAllViews();
        boolean a11y = DiveAccessibilityService.instance != null;
        statusBox.addView(statusRow("إمكانية الوصول", a11y ? "مفعّلة" : "مش مفعّلة",
                a11y ? GREEN : RED));
        boolean overlay = Settings.canDrawOverlays(this);
        statusBox.addView(statusRow("الزرار العائم", overlay ? "مسموح" : "مش مسموح",
                overlay ? GREEN : RED));
        statusBox.addView(statusRow("التجميد", Prefs.frozen ? "متجمد ⏸" : "شغال",
                Prefs.frozen ? AMBER : GREEN));
    }

    private LinearLayout statusRow(String name, String value, int color) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        TextView dot = text("●", 16, color, true);
        dot.setPadding(dp(6), 0, dp(2), 0);
        row.addView(dot);
        TextView n = text(name + ": ", 16, MUTED, false);
        row.addView(n);
        TextView v = text(value, 16, color, true);
        row.addView(v);
        return row;
    }

    // ===== مكوّنات التصميم =====

    private GradientDrawable round(int fill, int radius, int stroke, int strokeW) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        if (strokeW > 0) d.setStroke(strokeW, stroke);
        return d;
    }

    private RippleDrawable ripple(GradientDrawable base) {
        return new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#33FFFFFF")), base, null);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, dp(22), STROKE, dp(1)));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setElevation(dp(3));
        return c;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(8), 0, dp(8));
        return p;
    }

    private LinearLayout.LayoutParams lp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(6), 0, dp(6));
        return p;
    }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 15, TEAL_BRIGHT, true);
        t.setPadding(dp(4), dp(10), dp(4), dp(2));
        return t;
    }

    private Button baseButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(17);
        b.setAllCaps(false);
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setMinHeight(dp(56));
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    private Button primaryButton(String label, View.OnClickListener l) {
        Button b = baseButton(label, l);
        b.setTextColor(INK);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(ripple(round(TEAL_DARK, dp(16), TEAL_BRIGHT, dp(1))));
        b.setElevation(dp(3));
        return b;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = baseButton(label, l);
        b.setTextColor(INK);
        b.setBackground(ripple(round(CARD_2, dp(16), STROKE, dp(1))));
        return b;
    }

    private EditText input(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setTextColor(INK);
        et.setHintTextColor(MUTED);
        et.setTextSize(16);
        et.setSingleLine(true);
        et.setBackground(round(CARD_2, dp(14), STROKE, dp(1)));
        et.setPadding(dp(16), dp(14), dp(16), dp(14));
        return et;
    }
}
