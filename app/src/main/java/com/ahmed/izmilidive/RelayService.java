package com.ahmed.izmilidive;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class RelayService extends Service {
    private volatile boolean running;
    private Thread thread;
    private Thread wsThread;
    private volatile WsClient wsClient;
    public static volatile boolean wsConnected=false;
    private Button stopBtn;
    public static final String ACTION_STOP = "com.ahmed.izmilidive.STOP";

    @Override public IBinder onBind(Intent i){ return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId){
        if(intent!=null && ACTION_STOP.equals(intent.getAction())){
            Prefs.frozen = true; updateStopBtn(); return START_STICKY;
        }
        startForeground(1, buildNotification());
        if(thread==null || !thread.isAlive()){
            running = true;
            thread = new Thread(this::loop, "izmili-relay");
            thread.start();
        }
        if(wsThread==null || !wsThread.isAlive()){
            wsThread = new Thread(this::wsLoop, "izmili-ws");
            wsThread.start();
        }
        showStopButton();
        return START_STICKY;
    }
    @Override public void onDestroy(){
        running=false; hideStopButton();
        if(wsClient!=null) wsClient.close();
        if(thread!=null) thread.interrupt();
        super.onDestroy();
    }

    private Notification buildNotification(){
        String ch="izmilidive";
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(Build.VERSION.SDK_INT>=26)
            nm.createNotificationChannel(new NotificationChannel(ch,"IzmiliDive",NotificationManager.IMPORTANCE_LOW));
        Intent stop=new Intent(this,RelayService.class).setAction(ACTION_STOP);
        PendingIntent pi=PendingIntent.getService(this,0,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT>=26 ? new Notification.Builder(this,ch) : new Notification.Builder(this);
        return b.setContentTitle("IzmiliDive شغال")
            .setContentText("إزميلي يقدر يشوف الشاشة ويدوس — دوس إيقاف للتجمد فورًا")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .addAction(android.R.drawable.ic_media_pause,"إيقاف فوري",pi)
            .setOngoing(true).build();
    }

    private void showStopButton(){
        if(stopBtn!=null || !Settings.canDrawOverlays(this)) return;
        WindowManager wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        stopBtn=new Button(this);
        stopBtn.setText("⏸ إزميلي");
        stopBtn.setOnClickListener(v->{ Prefs.frozen=!Prefs.frozen; updateStopBtn(); });
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            Build.VERSION.SDK_INT>=26?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity=Gravity.TOP|Gravity.END; lp.x=16; lp.y=120;
        try{ wm.addView(stopBtn,lp); }catch(Exception e){ stopBtn=null; }
        updateStopBtn();
    }
    private void updateStopBtn(){
        if(stopBtn!=null) stopBtn.post(()->stopBtn.setText(Prefs.frozen?"▶ متجمد":"⏸ إزميلي"));
    }
    private void hideStopButton(){
        if(stopBtn!=null){ try{ ((WindowManager)getSystemService(WINDOW_SERVICE)).removeView(stopBtn);}catch(Exception ignored){} stopBtn=null; }
    }

    private void wsLoop(){
        while(running){
            try{
                String hub=Prefs.hub(this), token=Prefs.token(this);
                if(hub.isEmpty()||token.isEmpty()){ Thread.sleep(5000); continue; }
                String url = hub + (hub.contains("?")?"&":"?") + "role=phone";
                wsClient = new WsClient(url, token, new WsClient.Listener(){
                    public void onMessage(String text){
                        if(text.equals("pong")) return;
                        new Thread(()->handleWs(text)).start();
                    }
                    public void onClosed(String why){ wsConnected=false; }
                });
                Thread heartbeat = new Thread(()->{
                    while(running && wsClient!=null && wsClient.isOpen()){
                        try{ Thread.sleep(25000); }catch(InterruptedException e){ return; }
                        if(wsClient!=null) wsClient.send("ping");
                    }
                });
                heartbeat.setDaemon(true);
                // connect blocks in read loop; start heartbeat shortly after
                new Thread(()->{ try{Thread.sleep(2000);}catch(Exception ignored){} heartbeat.start(); }).start();
                wsConnected=true;
                wsClient.connect();
            }catch(Exception e){
                wsConnected=false;
                try{ Thread.sleep(3000); }catch(InterruptedException ie){ return; }
            }
        }
    }
    private void handleWs(String text){
        try{
            JSONObject cmd=new JSONObject(text);
            String type=cmd.optString("type","");
            if(type.startsWith("_")) return;
            String id=cmd.optString("id","");
            JSONObject result=new JSONObject(); result.put("id",id);
            try{
                if(Prefs.frozen) throw new Exception("FROZEN by Ahmed (stop button)");
                DiveAccessibilityService svc=DiveAccessibilityService.instance;
                if(svc==null) throw new Exception("accessibility service not enabled");
                JSONObject data=svc.execute(type,
                    cmd.optJSONObject("args")==null?new JSONObject():cmd.optJSONObject("args"),
                    cmd.optBoolean("confirm",false));
                result.put("ok",true); result.put("data",data);
            }catch(Exception e){
                result.put("ok",false); result.put("error",String.valueOf(e.getMessage()));
            }
            if(wsClient!=null) wsClient.send(result.toString());
        }catch(Exception ignored){}
    }

    private void loop(){
        while(running){
            try{
                String relay=Prefs.relay(this), token=Prefs.token(this);
                if(relay.isEmpty()||token.isEmpty()){ Thread.sleep(3000); continue; }
                JSONObject resp=http("GET", relay+"/poll", token, null);
                JSONObject cmd=resp.optJSONObject("command");
                if(cmd==null){ Thread.sleep(250); continue; }
                String id=cmd.getString("id");
                JSONObject result=new JSONObject(); result.put("id",id);
                try{
                    if(Prefs.frozen) throw new Exception("FROZEN by Ahmed (stop button)");
                    DiveAccessibilityService svc=DiveAccessibilityService.instance;
                    if(svc==null) throw new Exception("accessibility service not enabled");
                    JSONObject data=svc.execute(cmd.getString("type"), cmd.optJSONObject("args")==null?new JSONObject():cmd.optJSONObject("args"),
                            cmd.optBoolean("confirm",false));
                    result.put("ok",true); result.put("data",data);
                }catch(Exception e){
                    result.put("ok",false); result.put("error",String.valueOf(e.getMessage()));
                }
                http("POST", relay+"/result", token, result.toString());
            }catch(InterruptedException e){ return; }
            catch(Exception e){
                try{ Thread.sleep(1000); }catch(InterruptedException ie){ return; }
            }
        }
    }

    private JSONObject http(String method,String url,String token,String body) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(10000); c.setReadTimeout(20000);
        c.setRequestProperty("x-izmili-token",token);
        c.setRequestProperty("Content-Type","application/json");
        if(body!=null){
            c.setDoOutput(true);
            try(OutputStream os=c.getOutputStream()){ os.write(body.getBytes(StandardCharsets.UTF_8)); }
        }
        StringBuilder sb=new StringBuilder();
        try(BufferedReader br=new BufferedReader(new InputStreamReader(
                c.getResponseCode()<400?c.getInputStream():c.getErrorStream(),StandardCharsets.UTF_8))){
            String line; while((line=br.readLine())!=null) sb.append(line);
        }
        if(sb.length()==0) return new JSONObject();
        return new JSONObject(sb.toString());
    }
}
