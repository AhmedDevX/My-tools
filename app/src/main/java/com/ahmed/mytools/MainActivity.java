package com.ahmed.mytools;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.webkit.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.Locale;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private static final int FILE_REQ = 42;
    private static final String CURRENT_VERSION = "1.0.0";
    private static final String RELEASES_API = "https://api.github.com/repos/AhmedDevX/my-tools/releases/latest";
    private boolean ar() { return Locale.getDefault().getLanguage().startsWith("ar"); }
    private String t(String ar, String en) { return ar() ? ar : en; }

    public class UpdaterBridge {
        @JavascriptInterface public void checkForUpdate() { runOnUiThread(() -> checkUpdate(true)); }
        @JavascriptInterface public void downloadAndInstall(String url) { runOnUiThread(() -> downloadApk(url)); }
        @JavascriptInterface public String currentVersion() { return CURRENT_VERSION; }
    }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        web = new WebView(this);
        setContentView(web);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        web.addJavascriptInterface(new UpdaterBridge(), "AndroidUpdater");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (u.startsWith("file:///android_asset/")) return false;
                // Never send Ahmed to GitHub for updates: APK links download inside the app.
                if (u.endsWith(".apk")) { downloadApk(u); return true; }
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception e) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest req) {
                runOnUiThread(() -> req.grant(req.getResources()));
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try { startActivityForResult(p.createIntent(), FILE_REQ); }
                catch (Exception e) { fileCallback = null; return false; }
                return true;
            }
        });
        web.setDownloadListener((url, ua, cd, mime, len) -> {
            if (url.endsWith(".apk")) downloadApk(url);
            else try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) {}
        });
        if (s == null) web.loadUrl("file:///android_asset/www/index.html");
        else web.restoreState(s);
        checkUpdate(false);
    }

    private void checkUpdate(boolean manual) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(RELEASES_API).openConnection();
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "MyTools-Android");
                c.setConnectTimeout(10000); c.setReadTimeout(10000);
                if (c.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject rel = new JSONObject(sb.toString());
                String tag = rel.optString("tag_name", "").replaceFirst("^v", "");
                String apk = null;
                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break; }
                }
                if (apk == null || tag.isEmpty()) return;
                if (isNewer(tag, CURRENT_VERSION)) {
                    final String url = apk, ver = tag;
                    runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle(t("فيه تحديث دلوقتي", "An update is available now"))
                        .setMessage(t("نسخة جديدة " + ver + " جاهزة. هيتنزل التحديث من جوه التطبيق، وأندرويد هيطلب منك تأكيد التثبيت بس.",
                                      "Version " + ver + " is ready. It downloads inside the app; Android will only ask you to confirm the install."))
                        .setPositiveButton(t("نزّل وحدّث", "Download & update"), (d, w) -> downloadApk(url))
                        .setNegativeButton(t("بعدين", "Later"), null)
                        .show());
                } else if (manual) {
                    runOnUiThread(() -> Toast.makeText(this, t("إنت على أحدث نسخة", "You are on the latest version"), Toast.LENGTH_SHORT).show());
                }
            } catch (Exception ignored) { /* offline: stay silent */ }
        }).start();
    }

    private boolean isNewer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int xi = i < x.length ? parseInt(x[i]) : 0;
            int yi = i < y.length ? parseInt(y[i]) : 0;
            if (xi != yi) return xi > yi;
        }
        return false;
    }
    private int parseInt(String s) { try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; } }

    private void downloadApk(String url) {
        ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle(t("بينزل التحديث…", "Downloading update…"));
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100); pd.setCancelable(false); pd.show();
        new Thread(() -> {
            try {
                File dir = new File(getExternalFilesDir(null), "updates");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, "my-tools-update.apk");
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "MyTools-Android");
                int total = c.getContentLength();
                try (InputStream in = c.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[16384]; int n; long done = 0;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n); done += n;
                        if (total > 0) { int pct = (int) (done * 100 / total); runOnUiThread(() -> pd.setProgress(pct)); }
                    }
                }
                runOnUiThread(() -> { pd.dismiss(); installApk(out); });
            } catch (Exception e) {
                runOnUiThread(() -> { pd.dismiss();
                    Toast.makeText(this, t("التنزيل فشل، جرّب تاني", "Download failed, try again"), Toast.LENGTH_LONG).show(); });
            }
        }).start();
    }

    private void installApk(File apk) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                .setTitle(t("اسمح بالتثبيت", "Allow installing"))
                .setMessage(t("أندرويد محتاج إذنك مرة واحدة عشان التطبيق يثبّت تحديثاته من جوه. فعّل «السماح من هذا المصدر» وارجع حدّث تاني.",
                              "Android needs your one-time permission for the app to install its own updates. Enable \u201cAllow from this source\u201d, then update again."))
                .setPositiveButton(t("افتح الإعدادات", "Open settings"), (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()))); } catch (Exception e) {}
                })
                .setNegativeButton(t("إلغاء", "Cancel"), null).show();
            return;
        }
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i); // Android shows its own install confirmation (OS requirement)
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == FILE_REQ && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCallback = null;
        }
    }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
