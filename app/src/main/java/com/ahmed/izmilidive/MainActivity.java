package com.ahmed.izmilidive;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private EditText relayEt, tokenEt, hubEt;
    private TextView status;
    @Override protected void onCreate(Bundle s){
        super.onCreate(s);
        ScrollView sv=new ScrollView(this);
        LinearLayout ll=new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        int pad=48; ll.setPadding(pad,pad,pad,pad);
        sv.addView(ll);

        TextView title=new TextView(this);
        title.setText("IzmiliDive — إزميلي دايف");
        title.setTextSize(24); ll.addView(title);
        TextView sub=new TextView(this);
        sub.setText("بيخلي إزميلي يشوف شاشة موبايلك ويدوس ويكتب بأوامر من الشات.\nصلاحية إمكانية الوصول خطيرة: التطبيق يقدر يشوف كل اللي على الشاشة. زرار الإيقاف العائم بيجمد كل حاجة فورًا.");
        ll.addView(sub);

        relayEt=field(ll,"رابط الـrelay (https://…/izmilidive-relay)");
        relayEt.setText(Prefs.relay(this));
        hubEt=field(ll,"رابط الـhub السريع (wss://…/ws) — اختياري");
        hubEt.setText(Prefs.hub(this));
        tokenEt=field(ll,"المفتاح السري (token)");
        tokenEt.setText(Prefs.token(this));

        Button save=btn(ll,"حفظ");
        save.setOnClickListener(v->{
            Prefs.save(this,relayEt.getText().toString(),tokenEt.getText().toString()); Prefs.saveHub(this,hubEt.getText().toString());
            Toast.makeText(this,"اتحفظ",Toast.LENGTH_SHORT).show(); refresh();
        });
        Button a11y=btn(ll,"١) تفعيل إمكانية الوصول (Accessibility)");
        a11y.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        Button overlay=btn(ll,"٢) السماح بالزرار العائم (Overlay)");
        overlay.setOnClickListener(v->{
            if(Build.VERSION.SDK_INT>=23)
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:"+getPackageName())));
        });
        Button start=btn(ll,"٣) تشغيل الخدمة");
        start.setOnClickListener(v->{
            Prefs.save(this,relayEt.getText().toString(),tokenEt.getText().toString()); Prefs.saveHub(this,hubEt.getText().toString());
            Prefs.frozen=false;
            Intent i=new Intent(this,RelayService.class);
            if(Build.VERSION.SDK_INT>=26) startForegroundService(i); else startService(i);
            refresh();
        });
        Button stop=btn(ll,"إيقاف الخدمة");
        stop.setOnClickListener(v->{ stopService(new Intent(this,RelayService.class)); refresh(); });

        status=new TextView(this); ll.addView(status);
        setContentView(sv);
        refresh();
        UpdateChecker.checkOnOpen(this);
    }
    @Override protected void onResume(){ super.onResume(); refresh(); }
    private void refresh(){
        if(status==null) return;
        boolean a11y=DiveAccessibilityService.instance!=null;
        status.setText("\nالحالة:\n• إمكانية الوصول: "+(a11y?"مفعّلة ✅":"مش مفعّلة ❌")
            +"\n• الزرار العائم: "+(Settings.canDrawOverlays(this)?"مسموح ✅":"مش مسموح ❌")
            +"\n• متجمد: "+(Prefs.frozen?"أيوه ⏸":"لا"));
    }
    private EditText field(LinearLayout ll,String hint){
        EditText et=new EditText(this); et.setHint(hint);
        et.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        ll.addView(et); return et;
    }
    private Button btn(LinearLayout ll,String text){
        Button b=new Button(this); b.setText(text);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        ll.addView(b); return b;
    }
}
