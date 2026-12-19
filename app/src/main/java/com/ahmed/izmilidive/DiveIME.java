package com.ahmed.izmilidive;
import android.inputmethodservice.InputMethodService;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

// Ahmed's keyboard + Muse's writing channel: full Arabic/English/numbers
// keyboard for Ahmed, live status line, and commitText for Muse.
public class DiveIME extends InputMethodService {
    public static volatile DiveIME instance;
    public static volatile String pendingText;
    public static volatile String status="إزميلي جاهز يكتب…";
    private TextView statusView;
    private LinearLayout root;
    private String layer="ar"; // ar | en | num
    private boolean caps=false;

    @Override public void onCreate(){ super.onCreate(); instance=this; }
    @Override public void onDestroy(){ if(instance==this) instance=null; super.onDestroy(); }

    public static void setStatus(String s){
        status=s;
        DiveIME ime=instance;
        if(ime!=null && ime.statusView!=null) ime.statusView.post(()->ime.statusView.setText(s));
    }

    @Override public View onCreateInputView(){
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(8,8,8,8);
        statusView=new TextView(this);
        statusView.setText(status); statusView.setTextSize(14);
        statusView.setPadding(24,16,24,16); statusView.setGravity(Gravity.CENTER);
        root.addView(statusView);
        buildKeys();
        return root;
    }
    @Override public void onStartInputView(EditorInfo info, boolean restarting){
        super.onStartInputView(info, restarting);
        if(statusView!=null) statusView.setText(status);
        commitPending();
    }
    @Override public void onWindowShown(){ super.onWindowShown(); commitPending(); }

    private Button key(String label, float weight, View.OnClickListener l){
        Button b=new Button(this); b.setText(label); b.setTextSize(17);
        b.setAllCaps(false); b.setPadding(0,18,0,18);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(3,3,3,3); b.setLayoutParams(lp);
        b.setOnClickListener(l); return b;
    }
    private void row(String[] labels){
        LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
        for(String s: labels){
            if(s.equals("⌫")) r.addView(key(s,1.4f,v->backspace()));
            else if(s.equals("⇧")) r.addView(key(s,1.4f,v->{caps=!caps; rebuild();}));
            else r.addView(key(caps&&layer.equals("en")?s.toUpperCase():s,1f,v->commit(
                caps&&layer.equals("en")?s.toUpperCase():s)));
        }
        root.addView(r);
    }
    private void rebuild(){ // keep status, rebuild key rows
        while(root.getChildCount()>1) root.removeViewAt(1);
        buildKeys();
    }
    private void buildKeys(){
        if(layer.equals("ar")){
            row(new String[]{"ض","ص","ث","ق","ف","غ","ع","ه","خ","ح","ج","د"});
            row(new String[]{"ش","س","ي","ب","ل","ا","ت","ن","م","ك","ط"});
            row(new String[]{"ئ","ء","ؤ","ر","لا","ى","ة","و","ز","ظ","⌫"});
        } else if(layer.equals("en")){
            row(new String[]{"q","w","e","r","t","y","u","i","o","p"});
            row(new String[]{"a","s","d","f","g","h","j","k","l"});
            row(new String[]{"⇧","z","x","c","v","b","n","m","⌫"});
        } else {
            row(new String[]{"1","2","3","4","5","6","7","8","9","0"});
            row(new String[]{"@","#","$","%","&","-","+","(",")","/"});
            row(new String[]{"*","\"","'",":",";","!","?","_","=","⌫"});
        }
        LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
        r.addView(key("🌐",1.2f,v->switchToNextInputMethod(false)));
        r.addView(key(layer.equals("num")?"حروف":"123",1.4f,v->{
            layer=layer.equals("num")?"ar":"num"; rebuild();}));
        r.addView(key(layer.equals("ar")?"EN":"عربي",1.4f,v->{
            layer=layer.equals("ar")?"en":"ar"; rebuild();}));
        r.addView(key("مسافة",4f,v->commit(" ")));
        r.addView(key(layer.equals("ar")?"،":".",1f,v->commit(layer.equals("ar")?"،":".")));
        r.addView(key("⏎",1.4f,v->enter()));
        root.addView(r);
    }
    private void commit(String s){
        InputConnection ic=getCurrentInputConnection();
        if(ic!=null) ic.commitText(s,1);
    }
    private void backspace(){
        InputConnection ic=getCurrentInputConnection();
        if(ic!=null) ic.deleteSurroundingText(1,0);
    }
    private void enter(){
        InputConnection ic=getCurrentInputConnection();
        if(ic!=null){
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER));
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ENTER));
        }
    }
    public boolean commitPending(){
        String t=pendingText;
        if(t==null) return false;
        InputConnection ic=getCurrentInputConnection();
        if(ic==null) return false;
        pendingText=null;
        return ic.commitText(t,1);
    }
    public static boolean selectAll(){
        DiveIME ime=instance; if(ime==null) return false;
        InputConnection ic=ime.getCurrentInputConnection(); if(ic==null) return false;
        return ic.performContextMenuAction(android.R.id.selectAll);
    }
    public static boolean typeNow(String text){
        pendingText=text;
        DiveIME ime=instance;
        return ime!=null && ime.commitPending();
    }
}
