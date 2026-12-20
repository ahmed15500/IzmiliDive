package com.ahmed.izmilidive;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class DiveAccessibilityService extends AccessibilityService {
    public static volatile DiveAccessibilityService instance;
    private static final String[] DANGER = {"send","pay","buy","delete","submit","transfer","purchase","order",
        "إرسال","ارسال","دفع","شراء","حذف","تحويل","تأكيد الشراء","اطلب"};
    // ---- v13 screen model: live snapshot maintained from a11y events ----
    static class Elem {
        String text="", desc="", cls=""; int l,t,r,b; boolean clickable, editable;
        String key(){ return cls+"|"+l+","+t+","+r+","+b; }
        String label(){ return !text.isEmpty()?text:desc; }
        JSONObject json() throws Exception {
            JSONObject o=new JSONObject();
            if(!text.isEmpty()) o.put("text", text.length()>160?text.substring(0,160)+"…":text);
            if(!desc.isEmpty()) o.put("desc", desc.length()>160?desc.substring(0,160)+"…":desc);
            o.put("bounds", new JSONArray().put(l).put(t).put(r).put(b));
            o.put("clickable",clickable); o.put("editable",editable);
            if(!cls.isEmpty()) o.put("class",cls);
            return o;
        }
    }
    static class Snapshot {
        long ts; String pkg=""; List<Elem> elems=new ArrayList<>(); String hash="";
    }
    private final Object modelLock=new Object();
    private volatile Snapshot currentModel, baselineModel;
    private final Map<String,String> lastShotHash=new HashMap<>();
    private final Handler mainHandler=new Handler(Looper.getMainLooper());
    private final Runnable refreshRunnable=()->{ try{ refreshModel(); }catch(Exception ignored){} };

    @Override public void onServiceConnected(){ instance = this; scheduleRefresh(300); }
    @Override public void onDestroy(){ if(instance==this) instance=null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(e==null) return;
        int t=e.getEventType();
        if(t==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            || t==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            || t==AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
            || t==AccessibilityEvent.TYPE_VIEW_SCROLLED
            || t==AccessibilityEvent.TYPE_VIEW_FOCUSED
            || t==AccessibilityEvent.TYPE_VIEW_CLICKED)
            scheduleRefresh(250);
    }
    @Override public void onInterrupt(){}
    private void scheduleRefresh(int delayMs){
        mainHandler.removeCallbacks(refreshRunnable);
        mainHandler.postDelayed(refreshRunnable, delayMs);
    }
    private Snapshot readSnapshot() throws Exception {
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null) throw new Exception("no active window");
        Snapshot sn=new Snapshot(); sn.ts=System.currentTimeMillis();
        if(root.getPackageName()!=null) sn.pkg=root.getPackageName().toString();
        collectElems(root, sn.elems, 0);
        StringBuilder hb=new StringBuilder(sn.pkg);
        for(Elem e: sn.elems) hb.append('\n').append(e.key()).append('|').append(e.label());
        sn.hash=Integer.toHexString(hb.toString().hashCode());
        return sn;
    }
    private void collectElems(AccessibilityNodeInfo n, List<Elem> out, int depth){
        if(n==null || depth>30 || out.size()>2000) return;
        Rect b=new Rect(); n.getBoundsInScreen(b);
        CharSequence t=n.getText(), d=n.getContentDescription();
        if((t!=null&&t.length()>0)||(d!=null&&d.length()>0)||n.isClickable()){
            Elem e=new Elem();
            e.text=t==null?"":t.toString(); e.desc=d==null?"":d.toString();
            e.cls=n.getClassName()==null?"":n.getClassName().toString();
            e.l=b.left; e.t=b.top; e.r=b.right; e.b=b.bottom;
            e.clickable=n.isClickable(); e.editable=n.isEditable();
            out.add(e);
        }
        for(int i=0;i<n.getChildCount();i++) collectElems(n.getChild(i),out,depth+1);
    }
    private Snapshot refreshModel() throws Exception {
        Snapshot sn=readSnapshot();
        synchronized(modelLock){
            currentModel=sn; modelLock.notifyAll();
        }
        return sn;
    }
    private JSONObject diffJson(Snapshot from, Snapshot to, int cap) throws Exception {
        JSONObject o=new JSONObject();
        Map<String,Elem> a=new LinkedHashMap<>(), b=new LinkedHashMap<>();
        if(from!=null) for(Elem e:from.elems) a.put(e.key(),e);
        if(to!=null) for(Elem e:to.elems) b.put(e.key(),e);
        JSONArray appeared=new JSONArray(), disappeared=new JSONArray(), changed=new JSONArray();
        for(Map.Entry<String,Elem> en:b.entrySet()){
            Elem old=a.get(en.getKey());
            if(old==null){ if(appeared.length()<cap) appeared.put(en.getValue().json()); }
            else if(!old.label().equals(en.getValue().label()) && changed.length()<cap){
                JSONObject c=en.getValue().json(); c.put("was",old.label()); changed.put(c);
            }
        }
        for(Map.Entry<String,Elem> en:a.entrySet())
            if(!b.containsKey(en.getKey()) && disappeared.length()<cap)
                disappeared.put(en.getValue().json());
        o.put("appeared",appeared); o.put("disappeared",disappeared); o.put("changed",changed);
        o.put("package", to==null?"":to.pkg);
        o.put("from_package", from==null?"":from.pkg);
        o.put("unchanged", appeared.length()==0&&disappeared.length()==0&&changed.length()==0
            && (from!=null&&to!=null&&from.hash.equals(to.hash)));
        return o;
    }
    private JSONObject modelJson(Snapshot sn, boolean setBaseline) throws Exception {
        JSONObject o=new JSONObject();
        o.put("package",sn.pkg); o.put("ts",sn.ts);
        o.put("age_ms",System.currentTimeMillis()-sn.ts);
        o.put("count",sn.elems.size()); o.put("hash",sn.hash);
        JSONArray arr=new JSONArray();
        for(Elem e:sn.elems){ if(arr.length()>=400) break; arr.put(e.json()); }
        o.put("elements",arr);
        if(setBaseline) synchronized(modelLock){ baselineModel=sn; }
        return o;
    }

    public JSONObject execute(String type, JSONObject args, boolean confirm) throws Exception {
        return execute(type,args,confirm,false);
    }
    JSONObject execute(String type, JSONObject args, boolean confirm, boolean inBatch) throws Exception {
        DiveIME.setStatus(statusFor(type,args));
        boolean mutating = type.equals("tap")||type.equals("tap_text")||type.equals("type")
            ||type.equals("swipe")||type.equals("open")||type.equals("back")
            ||type.equals("home")||type.equals("recents")||type.equals("select_all");
        Snapshot before=null;
        if(mutating && !inBatch && args.optBoolean("diff",true)){
            try{ before=currentModel!=null?currentModel:refreshModel(); }catch(Exception ignored){}
        }
        try{
            JSONObject r=executeInner(type,args,confirm);
            if(before!=null){
                int settle=args.optInt("settle_ms",350);
                if(settle>0) Thread.sleep(Math.min(settle,3000));
                try{
                    Snapshot after=refreshModel();
                    r.put("change",diffJson(before,after,20));
                    if(type.equals("type")){
                        String want=args.optString("text","");
                        boolean seen=false;
                        for(Elem e:after.elems) if(e.label().contains(want)) seen=true;
                        r.put("verified_text_visible",seen);
                    }
                }catch(Exception ignored){}
            }
            return r;
        }
        finally{ if(!type.equals("screenshot")&&!type.equals("tree")&&!type.equals("ping")
                &&!type.equals("model")&&!type.equals("diff")&&!type.equals("wait_change"))
            DiveIME.setStatus("خلصت ✓ — إزميلي جاهز"); }
    }
    private String statusFor(String type, JSONObject args){
        switch(type){
            case "type": { String t=args.optString("text","");
                String prev=t.length()>60?t.substring(0,60)+"…":t;
                return "✍️ إزميلي بيكتب: "+prev.replace("\n"," ⏎ "); }
            case "tap": case "tap_text": return "👆 إزميلي بيدوس…";
            case "swipe": return "↕️ إزميلي بيمرّر…";
            case "open": return "📱 إزميلي بيفتح تطبيق…";
            case "select_all": return "🔤 إزميلي بيحدد النص كله…";
            case "batch": return "⚙️ إزميلي بينفّذ خطوات…";
            case "back": return "⬅️ إزميلي بيرجع…";
            case "home": return "🏠 إزميلي رايح للرئيسية…";
            default: return "إزميلي شغال…";
        }
    }
    private JSONObject executeInner(String type, JSONObject args, boolean confirm) throws Exception {
        JSONObject out = new JSONObject();
        switch(type){
            case "ping": out.put("pong", true); out.put("frozen", Prefs.frozen); return out;
            case "screenshot": case "shot": return screenshot(args);
            case "shot_if_changed": { JSONObject a=new JSONObject(args.toString());
                a.put("if_changed",true); return screenshot(a); }
            case "tree": out.put("tree", tree()); return out;
            case "model": {
                Snapshot sn=currentModel;
                if(sn==null || System.currentTimeMillis()-sn.ts>1500 || args.optBoolean("fresh",false))
                    sn=refreshModel();
                return modelJson(sn,true); }
            case "diff": {
                Snapshot from=baselineModel!=null?baselineModel:currentModel;
                Snapshot to=refreshModel();
                JSONObject d=diffJson(from,to,args.optInt("cap",40));
                synchronized(modelLock){ baselineModel=to; }
                return d; }
            case "wait_change": return waitChange(args.optInt("timeout_ms",15000));
            case "tap": return tap(args.getInt("x"), args.getInt("y"), confirm);
            case "swipe": return swipe(args.getInt("x1"),args.getInt("y1"),args.getInt("x2"),args.getInt("y2"),
                    args.optInt("ms",300));
            case "type": return typeText(args.getString("text"));
            case "select_all": out.put("ok", DiveIME.selectAll()); return out;
            case "open": return openApp(args.getString("package"));
            case "batch": return batch(args);
            case "tap_text": return tapText(args.getString("text"), confirm);
            case "wait_text": return waitText(args.getString("text"), args.optInt("timeout_ms",15000));
            case "wait": Thread.sleep(args.optInt("ms",1000)); out.put("ok",true); return out;
            case "back": out.put("ok", performGlobalAction(GLOBAL_ACTION_BACK)); return out;
            case "home": out.put("ok", performGlobalAction(GLOBAL_ACTION_HOME)); return out;
            case "recents": out.put("ok", performGlobalAction(GLOBAL_ACTION_RECENTS)); return out;
            default: throw new Exception("unknown command: "+type);
        }
    }

    private JSONObject waitChange(int timeoutMs) throws Exception {
        long t0=System.currentTimeMillis();
        Snapshot start;
        try{ start=refreshModel(); }catch(Exception e){ start=currentModel; }
        String startHash=start==null?"":start.hash;
        while(System.currentTimeMillis()-t0<timeoutMs){
            if(Prefs.frozen) throw new Exception("FROZEN by Ahmed (stop button)");
            synchronized(modelLock){
                try{ modelLock.wait(400); }catch(InterruptedException ie){ break; }
            }
            Snapshot now;
            try{ now=refreshModel(); }catch(Exception e){ continue; }
            if(!now.hash.equals(startHash)){
                JSONObject o=diffJson(start,now,40);
                o.put("changed",true);
                o.put("waited_ms",System.currentTimeMillis()-t0);
                synchronized(modelLock){ baselineModel=now; }
                return o;
            }
        }
        JSONObject o=new JSONObject(); o.put("changed",false); o.put("unchanged",true);
        o.put("waited_ms",System.currentTimeMillis()-t0);
        return o;
    }

    private JSONObject screenshot() throws Exception { return screenshot(new JSONObject()); }
    private JSONObject screenshot(JSONObject args) throws Exception {
        if(Build.VERSION.SDK_INT < 30) throw new Exception("screenshot needs Android 11+");
        final JSONObject[] result = new JSONObject[1];
        final Exception[] error = new Exception[1];
        CountDownLatch latch = new CountDownLatch(1);
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback(){
            @Override public void onSuccess(ScreenshotResult r){
                try{
                    HardwareBuffer hb = r.getHardwareBuffer();
                    Bitmap bmp = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                    if(bmp==null) throw new Exception("null bitmap");
                    bmp = bmp.copy(Bitmap.Config.ARGB_8888, false);
                    int w = bmp.getWidth(), h = bmp.getHeight();
                    // v13: optional region crop in screen coords [l,t,r,b]
                    String regionKey="full";
                    JSONArray reg=args.optJSONArray("region");
                    if(reg!=null && reg.length()==4){
                        int l=Math.max(0,reg.optInt(0)), t=Math.max(0,reg.optInt(1));
                        int rr=Math.min(w,reg.optInt(2)), bt=Math.min(h,reg.optInt(3));
                        if(rr>l && bt>t){
                            bmp=Bitmap.createBitmap(bmp,l,t,rr-l,bt-t);
                            regionKey=l+","+t+","+rr+","+bt;
                        }
                    }
                    // v13: perceptual hash on a 32x32 downscale, computed on-phone
                    Bitmap small=Bitmap.createScaledBitmap(bmp,32,32,true);
                    long bits=0; int prev=0;
                    for(int y=0;y<32;y++) for(int x=0;x<32;x++){
                        int px=small.getPixel(x,y);
                        int gray=((px>>16&255)*30+(px>>8&255)*59+(px&255)*11)/100;
                        if(x>0 && (x%4==0)) bits=(bits<<1)|(gray>prev?1:0);
                        prev=gray;
                    }
                    String hash=Long.toHexString(bits)+"-"+regionKey;
                    JSONObject o = new JSONObject();
                    o.put("hash",hash); o.put("region",regionKey);
                    o.put("screen_width", w); o.put("screen_height", h);
                    synchronized(lastShotHash){
                        if(args.optBoolean("if_changed",false)
                                && hash.equals(lastShotHash.get(regionKey))){
                            o.put("unchanged",true); result[0]=o;
                            latch.countDown(); return;
                        }
                        lastShotHash.put(regionKey,hash);
                    }
                    o.put("unchanged",false);
                    int cw=bmp.getWidth(), ch=bmp.getHeight();
                    if(cw > 720){ bmp = Bitmap.createScaledBitmap(bmp, 720, ch*720/cw, true); }
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    bmp.compress(Bitmap.CompressFormat.JPEG, 55, bos);
                    o.put("jpeg_base64", Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP));
                    o.put("width", bmp.getWidth()); o.put("height", bmp.getHeight());
                    result[0] = o;
                }catch(Exception e){ error[0]=e; }
                latch.countDown();
            }
            @Override public void onFailure(int code){ error[0]=new Exception("screenshot failed code "+code); latch.countDown(); }
        });
        if(!latch.await(15, TimeUnit.SECONDS)) throw new Exception("screenshot timeout");
        if(error[0]!=null) throw error[0];
        return result[0];
    }

    private JSONArray tree() throws Exception {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if(root==null) throw new Exception("no active window");
        JSONArray arr = new JSONArray();
        walk(root, arr, 0);
        return arr;
    }
    private void walk(AccessibilityNodeInfo n, JSONArray arr, int depth){
        if(n==null || depth>30 || arr.length()>2000) return;
        Rect b = new Rect(); n.getBoundsInScreen(b);
        CharSequence t = n.getText(), d = n.getContentDescription();
        if((t!=null && t.length()>0) || (d!=null && d.length()>0) || n.isClickable()){
            try{
                JSONObject o = new JSONObject();
                if(t!=null) o.put("text", t.toString());
                if(d!=null) o.put("desc", d.toString());
                o.put("bounds", new JSONArray().put(b.left).put(b.top).put(b.right).put(b.bottom));
                o.put("clickable", n.isClickable());
                o.put("editable", n.isEditable());
                if(n.getClassName()!=null) o.put("class", n.getClassName().toString());
                arr.put(o);
            }catch(Exception ignored){}
        }
        for(int i=0;i<n.getChildCount();i++) walk(n.getChild(i), arr, depth+1);
    }

    private String nodeTextAt(int x,int y){
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if(root==null) return "";
        StringBuilder sb = new StringBuilder();
        collectAt(root,x,y,sb,0);
        return sb.toString().toLowerCase();
    }
    private void collectAt(AccessibilityNodeInfo n,int x,int y,StringBuilder sb,int depth){
        if(n==null||depth>30) return;
        Rect b=new Rect(); n.getBoundsInScreen(b);
        if(b.contains(x,y)){
            if(n.getText()!=null) sb.append(n.getText()).append(' ');
            if(n.getContentDescription()!=null) sb.append(n.getContentDescription()).append(' ');
            for(int i=0;i<n.getChildCount();i++) collectAt(n.getChild(i),x,y,sb,depth+1);
        }
    }

    private JSONObject tap(int x,int y,boolean confirm) throws Exception {
        String at = nodeTextAt(x,y);
        if(!confirm){
            for(String w: DANGER) if(at.contains(w))
                throw new Exception("SAFETY: tap target looks dangerous ('"+at.trim()+"') — resend with confirm=true if Ahmed approved");
        }
        gesture(x,y,x,y,80);
        JSONObject o=new JSONObject(); o.put("ok",true); o.put("at",at.trim()); return o;
    }
    private JSONObject swipe(int x1,int y1,int x2,int y2,int ms) throws Exception {
        gesture(x1,y1,x2,y2,Math.max(50,ms));
        JSONObject o=new JSONObject(); o.put("ok",true); return o;
    }
    private void gesture(int x1,int y1,int x2,int y2,int ms) throws Exception {
        Path p=new Path(); p.moveTo(x1,y1); p.lineTo(x2,y2);
        GestureDescription g=new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p,0,ms)).build();
        CountDownLatch latch=new CountDownLatch(1);
        final boolean[] ok={false};
        dispatchGesture(g,new GestureResultCallback(){
            @Override public void onCompleted(GestureDescription gd){ ok[0]=true; latch.countDown(); }
            @Override public void onCancelled(GestureDescription gd){ latch.countDown(); }
        },null);
        if(!latch.await(10,TimeUnit.SECONDS)||!ok[0]) throw new Exception("gesture failed/cancelled");
    }

    private JSONObject typeText(String text) throws Exception {
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null) throw new Exception("no active window");
        AccessibilityNodeInfo focus=root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if(focus!=null && focus.isEditable()){
            Bundle b=new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            boolean ok=focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b);
            JSONObject o=new JSONObject(); o.put("ok",ok); o.put("via","set_text"); return o;
        }
        // Custom editors (e.g. Word): write through our own keyboard if selected.
        if(DiveIME.typeNow(text)){
            JSONObject o=new JSONObject(); o.put("ok",true); o.put("via","ime"); return o;
        }
        DiveIME.pendingText=text;
        // Fallback: clipboard + paste.
        ClipboardManager cm=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("izmili", text));
        Thread.sleep(300);
        boolean pasted=false;
        if(focus!=null) pasted=focus.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        if(!pasted) pasted=pasteWalk(root,0);
        JSONObject o=new JSONObject(); o.put("ok",pasted); o.put("via","clipboard_paste");
        if(!pasted) o.put("hint","select IzmiliDive Keyboard as the keyboard, then text will be written");
        return o;
    }
    private boolean pasteWalk(AccessibilityNodeInfo n,int depth){
        if(n==null||depth>30) return false;
        if(n.isFocused() && n.performAction(AccessibilityNodeInfo.ACTION_PASTE)) return true;
        for(int i=0;i<n.getChildCount();i++) if(pasteWalk(n.getChild(i),depth+1)) return true;
        return false;
    }

    private JSONObject openApp(String pkg) throws Exception {
        Intent i=getPackageManager().getLaunchIntentForPackage(pkg);
        if(i==null) throw new Exception("app not found: "+pkg);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        JSONObject o=new JSONObject(); o.put("ok",true); return o;
    }

    // --- speed: batch + find-by-text ---
    private JSONObject batch(JSONObject args) throws Exception {
        JSONArray steps=args.getJSONArray("steps");
        JSONArray results=new JSONArray();
        for(int i=0;i<steps.length();i++){
            if(Prefs.frozen) throw new Exception("FROZEN by Ahmed (stop button) at step "+i);
            JSONObject st=steps.getJSONObject(i);
            String t=st.getString("type");
            JSONObject a=st.optJSONObject("args")==null?new JSONObject():st.optJSONObject("args");
            try{
                JSONObject r=execute(t,a,st.optBoolean("confirm",false),true);
                r.put("step",i); r.put("type",t); results.put(r);
            }catch(Exception e){
                JSONObject r=new JSONObject(); r.put("step",i); r.put("type",t);
                r.put("ok",false); r.put("error",String.valueOf(e.getMessage())); results.put(r);
                JSONObject out=new JSONObject(); out.put("ok",false); out.put("failed_step",i);
                out.put("results",results);
                if(args.optBoolean("shot",false)){ try{ out.put("shot",screenshot()); }catch(Exception ignored){} }
                return out;
            }
            int w=st.optInt("wait_ms",0); if(w>0) Thread.sleep(w);
        }
        JSONObject out=new JSONObject(); out.put("ok",true); out.put("results",results);
        if(args.optBoolean("shot",false)) out.put("shot",screenshot());
        else if(args.optBoolean("diff",true)){
            try{ Thread.sleep(350); Snapshot after=refreshModel();
                out.put("change",diffJson(baselineModel,after,20));
                synchronized(modelLock){ baselineModel=after; }
            }catch(Exception ignored){}
        }
        return out;
    }
    private AccessibilityNodeInfo findByText(String needle){
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null) return null;
        AccessibilityNodeInfo[] best={null}; long[] bestArea={Long.MAX_VALUE};
        findWalk(root,needle.toLowerCase(),best,bestArea,0);
        return best[0];
    }
    private void findWalk(AccessibilityNodeInfo n,String needle,AccessibilityNodeInfo[] best,long[] bestArea,int depth){
        if(n==null||depth>30) return;
        CharSequence t=n.getText(), d=n.getContentDescription();
        String hay=((t==null?"":t.toString())+" "+(d==null?"":d.toString())).toLowerCase();
        if(hay.contains(needle)){
            Rect b=new Rect(); n.getBoundsInScreen(b);
            long area=(long)Math.max(1,b.width())*Math.max(1,b.height());
            if(area<bestArea[0]){ bestArea[0]=area; best[0]=n; }
        }
        for(int i=0;i<n.getChildCount();i++) findWalk(n.getChild(i),needle,best,bestArea,depth+1);
    }
    private JSONObject tapText(String text,boolean confirm) throws Exception {
        AccessibilityNodeInfo n=findByText(text);
        if(n==null) throw new Exception("text not found on screen: "+text);
        Rect b=new Rect(); n.getBoundsInScreen(b);
        int x=b.centerX(), y=b.centerY();
        JSONObject r=tap(x,y,confirm);
        r.put("x",x); r.put("y",y); return r;
    }
    private JSONObject waitText(String text,int timeoutMs) throws Exception {
        long t0=System.currentTimeMillis();
        while(System.currentTimeMillis()-t0<timeoutMs){
            if(Prefs.frozen) throw new Exception("FROZEN by Ahmed (stop button)");
            if(findByText(text)!=null){
                JSONObject o=new JSONObject(); o.put("ok",true);
                o.put("waited_ms",System.currentTimeMillis()-t0); return o;
            }
            Thread.sleep(300);
        }
        throw new Exception("wait_text timeout: "+text);
    }
}
