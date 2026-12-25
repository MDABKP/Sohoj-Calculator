package com.mycalc.app;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import androidx.core.content.FileProvider;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/* অ্যাপের ভেতরে নতুন APK নামিয়ে ইনস্টলের পর্দা খোলা */
@CapacitorPlugin(name = "Updater")
public class UpdaterPlugin extends Plugin {
    private volatile boolean busy = false;

    @PluginMethod
    public void install(final PluginCall call) {
        final String url = call.getString("url", "");
        if (!url.startsWith("https://github.com/") || !url.contains("/releases/download/")) {
            call.reject("bad url");
            return;
        }
        if (busy) {
            call.reject("busy");
            return;
        }
        busy = true;
        new Thread(() -> {
            try {
                File apk = new File(getContext().getCacheDir(), "update.apk");
                download(url, apk);
                check(apk);
                /* প্রথমবার "অজানা অ্যাপ ইনস্টল" অনুমতি লাগে */
                if (Build.VERSION.SDK_INT >= 26 && !getContext().getPackageManager().canRequestPackageInstalls()) {
                    Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getContext().getPackageName()));
                    s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    getContext().startActivity(s);
                    JSObject r = new JSObject();
                    r.put("needPermission", true);
                    call.resolve(r);
                    return;
                }
                Uri uri = FileProvider.getUriForFile(getContext(),
                        getContext().getPackageName() + ".fileprovider", apk);
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(i);
                call.resolve(new JSObject());
            } catch (Exception e) {
                call.reject(String.valueOf(e.getMessage()));
            } finally {
                busy = false;
            }
        }).start();
    }

    private void download(String url, File out) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        try {
            if (c.getResponseCode() != 200) throw new Exception("http " + c.getResponseCode());
            long total = c.getContentLength(), got = 0;
            int last = -1, n;
            byte[] buf = new byte[65536];
            try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
                while ((n = in.read(buf)) > 0) {
                    os.write(buf, 0, n);
                    got += n;
                    int pct = total > 0 ? (int) (got * 100 / total) : -1;
                    if (pct != last) {
                        last = pct;
                        JSObject p = new JSObject();
                        p.put("percent", pct);
                        notifyListeners("progress", p);
                    }
                }
            }
            if (total > 0 && got != total) throw new Exception("incomplete");
        } finally {
            c.disconnect();
        }
    }

    /* ফাইলটি এই অ্যাপেরই কিনা (স্বাক্ষর Android ইনস্টলের সময় নিজে যাচাই করে) */
    private void check(File apk) throws Exception {
        PackageInfo p = getContext().getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
        if (p == null || !getContext().getPackageName().equals(p.packageName)) throw new Exception("bad apk");
    }
}
