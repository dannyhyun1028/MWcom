package com.hatch.mwkeymapper;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Base64;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * GitHub 저장소에서 새 버전을 확인하고, 있으면 내려받아 스스로 업데이트합니다.
 * APK는 base64 텍스트(.b64)로 저장소에 올라가 있으며, SHA-256을 검증한 뒤에만 설치합니다.
 */
public class Updater {

    static final String BASE_URL =
            "https://raw.githubusercontent.com/dannyhyun1028/MWcom/main/";
    private static final String VERSION_URL = BASE_URL + "version.json";
    private static final String PREFS = "mw_updater";
    private static final String KEY_AUTO = "auto_update";
    private static final String KEY_PENDING = "pending_apk";

    private static boolean running = false;

    public static boolean autoEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AUTO, true);
    }

    public static void setAutoEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_AUTO, enabled).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static long currentVersionCode(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String currentVersionName(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "?";
        } catch (Exception e) {
            return "?";
        }
    }

    /** 새 버전 확인 → 있으면 다운로드·검증·설치까지 진행합니다. */
    public static synchronized void checkAndUpdate(final Activity activity,
                                                   final TextView status,
                                                   final boolean manual) {
        if (running) {
            return;
        }
        running = true;
        setStatus(activity, status, "업데이트 확인 중…");
        new Thread(() -> {
            try {
                String jsonText = fetchText(VERSION_URL + "?t=" + System.currentTimeMillis());
                JSONObject json = new JSONObject(jsonText);
                long remoteCode = json.optLong("versionCode", 0);
                String remoteName = json.optString("versionName", "");
                String apkUrl = json.optString("apkB64Url", "");
                String expectedSha = json.optString("sha256", "").trim().toLowerCase();
                long current = currentVersionCode(activity);

                if (remoteCode <= current) {
                    setStatus(activity, status,
                            "최신 버전입니다 (v" + currentVersionName(activity) + ")");
                    if (manual) {
                        toast(activity, "최신 버전입니다.");
                    }
                    return;
                }
                if (!apkUrl.startsWith(BASE_URL) || expectedSha.length() != 64) {
                    setStatus(activity, status, "업데이트 정보가 올바르지 않아 중단했습니다.");
                    return;
                }

                setStatus(activity, status,
                        "새 버전 v" + remoteName + " 다운로드 중…");
                String b64 = fetchText(apkUrl + "?t=" + System.currentTimeMillis());
                byte[] apkBytes = Base64.decode(b64, Base64.DEFAULT);
                String actualSha = sha256Hex(apkBytes);
                if (!expectedSha.equals(actualSha)) {
                    setStatus(activity, status, "파일 검증에 실패해 업데이트를 중단했습니다.");
                    toast(activity, "업데이트 파일 검증 실패");
                    return;
                }

                File apkFile = new File(activity.getCacheDir(), "update-v" + remoteCode + ".apk");
                try (FileOutputStream out = new FileOutputStream(apkFile)) {
                    out.write(apkBytes);
                }

                if (Build.VERSION.SDK_INT >= 26
                        && !activity.getPackageManager().canRequestPackageInstalls()) {
                    prefs(activity).edit().putString(KEY_PENDING, apkFile.getAbsolutePath()).apply();
                    setStatus(activity, status,
                            "새 버전 v" + remoteName + " 준비 완료. 아래 '자동 업데이트 허용하기'를 눌러주세요.");
                    toast(activity, "자동 업데이트 허용이 필요합니다.");
                    activity.runOnUiThread(() -> {
                        if (activity instanceof MainActivity) {
                            ((MainActivity) activity).refreshUpdateUi();
                        }
                    });
                    return;
                }

                setStatus(activity, status, "새 버전 v" + remoteName + " 설치 중…");
                install(activity, apkFile);
            } catch (Exception e) {
                setStatus(activity, status, "업데이트 확인 실패 (인터넷 연결을 확인해주세요)");
                if (manual) {
                    toast(activity, "업데이트 확인 실패: " + e.getMessage());
                }
            } finally {
                synchronized (Updater.class) {
                    running = false;
                }
            }
        }).start();
    }

    /** 허용 후 돌아왔을 때, 받아둔 업데이트가 있으면 이어서 설치합니다. */
    public static void installPendingIfAllowed(Activity activity, TextView status) {
        String path = prefs(activity).getString(KEY_PENDING, null);
        if (path == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 26
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            return;
        }
        File apkFile = new File(path);
        prefs(activity).edit().remove(KEY_PENDING).apply();
        if (!apkFile.exists()) {
            return;
        }
        setStatus(activity, status, "받아둔 업데이트 설치 중…");
        try {
            install(activity, apkFile);
        } catch (Exception e) {
            setStatus(activity, status, "업데이트 설치 실패: " + e.getMessage());
        }
    }

    private static void install(Context ctx, File apkFile) throws Exception {
        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(ctx.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(
                    PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int sessionId = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(sessionId);
        try {
            byte[] buffer = new byte[8192];
            try (InputStream in = new java.io.FileInputStream(apkFile);
                 java.io.OutputStream out = session.openWrite("update.apk", 0, apkFile.length())) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                session.fsync(out);
            }
            Intent intent = new Intent(ctx, UpdateReceiver.class);
            intent.setAction("com.hatch.mwkeymapper.UPDATE_RESULT");
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pending = PendingIntent.getBroadcast(ctx, sessionId, intent, flags);
            session.commit(pending.getIntentSender());
        } finally {
            session.close();
        }
    }

    private static String fetchText(String urlString) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlString).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "MW-KeyMapper-Updater");
        conn.setRequestProperty("Cache-Control", "no-cache");
        try {
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code);
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static String sha256Hex(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static void setStatus(Activity activity, TextView status, String text) {
        activity.runOnUiThread(() -> {
            if (status != null) {
                status.setText(text);
            }
        });
    }

    private static void toast(Activity activity, String text) {
        activity.runOnUiThread(() ->
                Toast.makeText(activity, text, Toast.LENGTH_LONG).show());
    }
}
