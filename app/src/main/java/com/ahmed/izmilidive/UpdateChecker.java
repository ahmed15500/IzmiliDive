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
 * On app open it checks once silently; the «البحث عن آخر تحديث» button
 * checks immediately on tap (no close/reopen needed) and always shows the
 * result inside the app. Downloading happens entirely in-app via
 * DownloadManager with live progress, then the installer opens through
 * UpdateProvider — no external browser ever.
 */
public class UpdateChecker {
    private static final String LATEST_RELEASE_API =
        "https://api.github.com/repos/ahmed15500/IzmiliDive/releases/latest";

    public interface StatusListener { void onStatus(String text); }
    private static StatusListener statusListener;
    private static boolean checking = false;
    private static boolean downloading = false;

    private static void status(Activity activity, String text) {
        StatusListener l = statusListener;
        if (l != null) activity.runOnUiThread(() -> l.onStatus(text));
    }

    /** Manual immediate check from the button; result always shown in-app. */
    public static void checkManually(Activity activity, StatusListener listener) {
        statusListener = listener;
        if (downloading) { status(activity, "⏳ التحديث بيتنزّل دلوقتي… استنى لما يخلص."); return; }
        if (checking) { status(activity, "⏳ جارٍ البحث عن آخر تحديث…"); return; }
        checking = true;
        status(activity, "⏳ جارٍ البحث عن آخر تحديث على GitHub…");
        new Thread(() -> {
            try {
                JSONObject release = fetchLatestRelease();
                checking = false;
                if (release == null) {
                    status(activity, "⚠ ما قدرتش أوصل لGitHub — اتأكد من النت وجرّب تاني.");
                    return;
                }
                String tag = release.optString("tag_name", "");
                int latest = parseTagVersion(tag);
                int current = currentVersionCode(activity);
                if (latest <= current) {
                    status(activity, "✅ أنت على آخر نسخة (v" + current + ").");
                    return;
                }
                String apkUrl = findApkUrl(release);
                if (apkUrl == null) {
                    status(activity, "⚠ في تحديث " + tag + " بس مفيش ملف APK مرفق في الإصدار.");
                    return;
                }
                status(activity, "🆕 يوجد تحديث " + tag + " (نسختك v" + current
                        + ") — اضغط «تنزيل» وهيتنزّل من جوه البرنامج.");
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    new AlertDialog.Builder(activity)
                        .setTitle("فيه تحديث جديد")
                        .setMessage("نزل إصدار أحدث من IzmiliDive (" + tag + ")، وانت على v" + current
                            + ".\nهيتنزّل من جوه البرنامج ويفتح المثبّت، من غير متصفح.")
                        .setPositiveButton("تنزيل من جوه البرنامج",
                            (d, w) -> downloadAndInstall(activity, apkUrl, tag))
                        .setNegativeButton("بعدين", null)
                        .show();
                });
            } catch (Exception e) {
                checking = false;
                status(activity, "⚠ البحث عن التحديث فشل — اتأكد من النت وجرّب تاني.");
            }
        }, "update-check-manual").start();
    }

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
                        .setPositiveButton("تنزيل من جوه البرنامج", (d, w) -> downloadAndInstall(activity, apkUrl, tag))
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
            status(activity, "⚠ اسمح لـIzmiliDive بتثبيت التطبيقات من الإعدادات، وبعدين ارجع واضغط «البحث عن آخر تحديث» تاني.");
            Toast.makeText(activity, "اسمح لـIzmiliDive بتثبيت التطبيقات وبعدين ارجع واضغط الزر تاني",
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
        final long downloadId;
        try {
            downloadId = dm.enqueue(req);
        } catch (Exception e) {
            status(activity, "⚠ بدء التنزيل فشل — جرّب تاني.");
            return;
        }
        downloading = true;
        status(activity, "⏳ بيتنزّل التحديث " + tag + " من جوه البرنامج… 0%");
        Toast.makeText(activity, "بينزّل التحديث…", Toast.LENGTH_SHORT).show();
        pollDownloadProgress(activity, dm, downloadId, tag);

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
                downloading = false;
                if (ok && dest.exists()) {
                    status(activity, "✅ خلص التنزيل — بيفتح المثبّت دلوقتي.");
                    openInstaller(activity, dest);
                } else {
                    status(activity, "⚠ تنزيل التحديث فشل — اتأكد من النت واضغط الزر تاني.");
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

    private static void pollDownloadProgress(Activity activity, DownloadManager dm,
                                             long downloadId, String tag) {
        new Thread(() -> {
            while (downloading) {
                try (Cursor cur = dm.query(
                        new DownloadManager.Query().setFilterById(downloadId))) {
                    if (cur == null || !cur.moveToFirst()) break;
                    int st = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                    if (st == DownloadManager.STATUS_SUCCESSFUL
                            || st == DownloadManager.STATUS_FAILED) break;
                    long done = cur.getLong(cur.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                    long total = cur.getLong(cur.getColumnIndexOrThrow(
                            DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    if (total > 0)
                        status(activity, "⏳ بيتنزّل التحديث " + tag
                                + " من جوه البرنامج… " + (done * 100 / total) + "%");
                } catch (Exception e) { break; }
                try { Thread.sleep(600); } catch (InterruptedException e) { break; }
            }
        }, "update-download-progress").start();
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
