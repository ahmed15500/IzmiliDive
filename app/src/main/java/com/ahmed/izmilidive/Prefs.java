package com.ahmed.izmilidive;
import android.content.Context;
import android.content.SharedPreferences;
public class Prefs {
    public static volatile boolean frozen = false;
    private static SharedPreferences sp(Context c){ return c.getSharedPreferences("izmilidive", Context.MODE_PRIVATE); }
    public static String relay(Context c){ return sp(c).getString("relay","https://giratslcptyvxcldecfe.supabase.co/functions/v1/izmilidive-relay"); }
    public static String token(Context c){ return sp(c).getString("token",""); }
    public static String hub(Context c){ String h=sp(c).getString("hub",""); return h.isEmpty()?"wss://izmilidive-hub.usabahrawy.workers.dev/ws":h; }
    public static void save(Context c,String relay,String token){ sp(c).edit().putString("relay",relay.trim()).putString("token",token.trim()).apply(); }
    public static void saveHub(Context c,String hub){ sp(c).edit().putString("hub",hub.trim()).apply(); }
}
