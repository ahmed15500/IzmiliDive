package com.ahmed.izmilidive;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Self-update from GitHub Releases (no libraries).
 * On app open: GET the latest release of ahmed15500/IzmiliDive, compare its
 * tag (e.g. "v12") with the installed versionCode, and if newer offer an
 * Arabic dialog. "تحديث" downloads the APK asset via DownloadManager and
 * opens the package installer through UpdateProvider (framework
 * ContentProvider, since AndroidX FileProvider is unavailable in the
 * manual no-Gradle build).
 */
public class UpdateChecker {
    private static final String LATEST_RELEASE_API =
        "https://api.github.com/repos/ahmed15500/IzmiliDive/releases/latest";

    public static void checkOnOpen(Activity activity) {
        new Thread(() -> {
            try {
                JSONObject release = fetchLatestRelease();
                if (release == null) return;
                String tag = release.optString("tag_name", "");
                int latest = parseTagVersion(tag);
                int current = currentVersionCode(activity);
                if (latest <= current) return;
                String apkUrl = findApkUrl(release);
                if (apkUrl == null) return;
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    new AlertDialog.Builder(activity)
                        .setTitle("فيه تحديث جديد")
                        .setMessage("نزل إصدار أحدث من IzmiliDive (" + tag + ")، وانت على v" + current
                            + ".\nتحب تنزّله وتثبّته دلوقتي؟")
                        .setPositiveButton("تحديث", (d, w) -> downloadAndInstall(activity, apkUrl, tag))
                        .setNegativeButton("بعدين", null)
                        .show();
                });
            } catch (Exception ignored) {
                // Update check is best-effort: never bother the user on failure.
            }
        }, "update-check").start();
    }

    private static JSONObject fetchLatestRelease() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(LATEST_RELEASE_API).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "IzmiliDive-Android");
        if (c.getResponseCode() != 200) return null;
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return new JSONObject(sb.toString());
    }

    /** "v12" / "v12.0" / "12" -> 12 ; anything else -> -1 */
    static int parseTagVersion(String tag) {
        if (tag == null) return -1;
        String t = tag.trim();
        if (t.startsWith("v") || t.startsWith("V")) t = t.substring(1);
        int end = 0;
        while (end < t.length() && Character.isDigit(t.charAt(end))) end++;
        if (end == 0) return -1;
        try { return Integer.parseInt(t.substring(0, end)); }
        catch (NumberFormatException e) { return -1; }
    }

    static int currentVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            return (int) code;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String findApkUrl(JSONObject release) {
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null) return null;
        String fallback = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a == null) continue;
            String name = a.optString("name", "");
            String url = a.optString("browser_download_url", "");
            if (url.isEmpty() || !name.toLowerCase().endsWith(".apk")) continue;
            if (name.toLowerCase().contains("izmilidive")) return url;
            if (fallback == null) fallback = url;
        }
        return fallback;
    }

    private static void downloadAndInstall(Activity activity, String apkUrl, String tag) {
        // Android 8+: the app needs the per-app "install unknown apps" grant.
        if (Build.VERSION.SDK_INT >= 26
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity, "اسمح لـIzmiliDive بتثبيت التطبيقات وبعدين دوس تحديث تاني",
                Toast.LENGTH_LONG).show();
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + activity.getPackageName())));
            return;
        }
        String fileName = "IzmiliDive-" + tag + ".apk";
        File dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = activity.getFilesDir();
        File dest = new File(dir, fileName);
        if (dest.exists()) dest.delete();

        DownloadManager dm = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl));
        req.setTitle("IzmiliDive " + tag);
        req.setDescription("بينزّل التحديث…");
        req.setMimeType("application/vnd.android.package-archive");
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        req.setDestinationUri(Uri.fromFile(dest));
        final long downloadId = dm.enqueue(req);
        Toast.makeText(activity, "بينزّل التحديث…", Toast.LENGTH_SHORT).show();

        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != downloadId) return;
                try { ctx.unregisterReceiver(this); } catch (Exception ignored) {}
                boolean ok = false;
                try (Cursor cur = dm.query(new DownloadManager.Query().setFilterById(downloadId))) {
                    if (cur != null && cur.moveToFirst()) {
                        int status = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                        ok = status == DownloadManager.STATUS_SUCCESSFUL;
                    }
                } catch (Exception ignored) {}
                if (ok && dest.exists()) {
                    openInstaller(activity, dest);
                } else {
                    Toast.makeText(activity, "تنزيل التحديث فشل، جرّب تاني",
                        Toast.LENGTH_LONG).show();
                }
            }
        };
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) {
            activity.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            activity.registerReceiver(receiver, filter);
        }
    }

    private static void openInstaller(Activity activity, File apk) {
        Uri uri = new Uri.Builder()
            .scheme("content")
            .authority(activity.getPackageName() + ".updateprovider")
            .appendPath(apk.getName())
            .build();
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(uri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(install);
    }
}
