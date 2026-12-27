package com.webvault;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.*;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import org.apache.cordova.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

/** محرك التصفح: WebView أصلي لكل تبويب مع حجب الطلبات قبل تحميلها */
public class Engine extends CordovaPlugin {
  static class Tab { WebView web; volatile String host = ""; int blocked; }
  private final Map<Integer, Tab> tabs = new HashMap<>();
  private volatile Set<String> block = new HashSet<>(), third = new HashSet<>(), allow = new HashSet<>(), off = new HashSet<>();
  private volatile boolean enabled = true;
  private CallbackContext events;
  private int current, top, bottom;
  private boolean visible, noImages;
  private View full;
  private WebChromeClient.CustomViewCallback fullDone;

  @Override
  public boolean execute(String action, JSONArray a, CallbackContext cb) throws JSONException {
    if (action.equals("bytes")) {
      long n = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid());
      cb.success(String.valueOf(n));
      return true;
    }
    if (action.equals("listen")) { events = cb; cordova.getThreadPool().execute(this::loadRules); return true; }
    if (action.equals("update")) { JSONArray urls = a.getJSONArray(0); cordova.getThreadPool().execute(() -> update(urls, cb)); return true; }
    if (action.equals("protect")) {
      enabled = a.getBoolean(0);
      Set<String> s = new HashSet<>(); JSONArray h = a.getJSONArray(1);
      for (int i = 0; i < h.length(); i++) s.add(h.getString(i));
      off = s; cb.success(); return true;
    }
    if (action.equals("downloads")) { cordova.getThreadPool().execute(() -> listDownloads(cb)); return true; }
    if (action.equals("dlremove")) { manager().remove(a.getLong(0)); cb.success(); return true; }
    if (action.equals("dlstart")) { download(a.getString(0), null, null, null, null); cb.success(); return true; }
    if (action.equals("dlopen")) {
      try {
        long id = a.getLong(0);
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
        i.setDataAndType(manager().getUriForDownloadedFile(id), manager().getMimeTypeForDownloadedFile(id));
        i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        cordova.getActivity().startActivity(i); cb.success();
      } catch (Exception e) { cb.error("open"); }
      return true;
    }
    cordova.getActivity().runOnUiThread(() -> {
      try { ui(action, a); cb.success(); } catch (Exception e) { cb.error(String.valueOf(e.getMessage())); }
    });
    return true;
  }

  private void ui(String action, JSONArray a) throws JSONException {
    Tab t = tabs.get(current);
    switch (action) {
      case "show": // (id, url, top, bottom)
        current = a.getInt(0); top = a.getInt(2); bottom = a.getInt(3); visible = true;
        t = tabs.get(current);
        if (t == null) { t = create(current); tabs.put(current, t); t.web.loadUrl(a.getString(1)); }
        break;
      case "load": if (t != null) t.web.loadUrl(a.getString(0)); break;
      case "back": if (t != null && t.web.canGoBack()) t.web.goBack(); else emit("home", current, "", 0); break;
      case "forward": if (t != null) t.web.goForward(); break;
      case "reload": if (t != null) t.web.reload(); break;
      case "hide": visible = false; break;
      case "images":
        noImages = a.getBoolean(0);
        for (Tab x : tabs.values()) x.web.getSettings().setBlockNetworkImage(noImages);
        break;
      case "close": Tab c = tabs.remove(a.getInt(0)); if (c != null) { ((ViewGroup) c.web.getParent()).removeView(c.web); c.web.destroy(); } break;
      case "clear":
        CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData();
        for (Tab x : tabs.values()) { x.web.clearCache(true); x.web.clearHistory(); }
        break;
    }
    float d = cordova.getActivity().getResources().getDisplayMetrics().density;
    for (Map.Entry<Integer, Tab> e : tabs.entrySet()) {
      WebView w = e.getValue().web; boolean on = visible && e.getKey() == current;
      FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) w.getLayoutParams();
      p.topMargin = (int) (top * d); p.bottomMargin = (int) (bottom * d); w.setLayoutParams(p);
      w.setVisibility(on ? View.VISIBLE : View.GONE);
      if (on) { w.onResume(); w.requestFocus(); } else w.onPause();
    }
  }

  private Tab create(int id) {
    Tab t = new Tab();
    WebView w = t.web = new WebView(cordova.getActivity());
    WebSettings s = w.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
    s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
    s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false);
    s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setGeolocationEnabled(false);
    s.setSupportMultipleWindows(true);
    s.setBlockNetworkImage(noImages);
    CookieManager.getInstance().setAcceptThirdPartyCookies(w, false);
    w.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        if (!enabled || r.isForMainFrame() || off.contains(t.host)) return null;
        String h = r.getUrl().getHost();
        if (h == null || matches(allow, h) || !(matches(block, h) || (matches(third, h) && !site(h).equals(site(t.host))))) return null;
        v.post(() -> emit("blocked", id, "", ++t.blocked));
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
      }
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        String s = r.getUrl().getScheme();
        if (!("http".equals(s) || "https".equals(s))) return true;
        String h = r.getUrl().getHost();
        if (!enabled || !r.isForMainFrame() || h == null || t.host.isEmpty() || off.contains(t.host) || site(h).equals(site(t.host))) return false;
        boolean bad = matches(block, h) || matches(third, h) || h.matches(".*(1xbet|melbet|linebet|mostbet).*");
        if (!bad && (r.hasGesture() || r.isRedirect())) return false;
        emit("blocked", id, "", ++t.blocked);
        return true;
      }
      @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap f) {
        String h = Uri.parse(url).getHost(); t.host = h == null ? "" : h; t.blocked = 0; emit("page", id, url, 0);
      }
      @Override public void onLoadResource(WebView v, String url) {
        if (!enabled || off.contains(t.host)) return;
        v.evaluateJavascript(
          "if(!window.wvObs&&document.documentElement){"
          + "var busy=0;"
          + "var run=function(){busy=0;"
          + "document.querySelectorAll('img,iframe').forEach(function(m){"
          + "for(var e=m;e&&e!==document.body;e=e.parentElement){"
          + "if(getComputedStyle(e).position=='fixed'){"
          + "if(e.getBoundingClientRect().top>innerHeight/2"
          + "&&!e.querySelector('video,input'))"
          + "e.style.setProperty('display','none','important');"
          + "break;}}});};"
          + "window.wvObs=new MutationObserver(function(){"
          + "if(!busy){busy=1;requestAnimationFrame(run);}});"
          + "window.wvObs.observe(document.documentElement,"
          + "{childList:true,subtree:true,attributes:true});"
          + "run();}", null);
      }
      @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) { emit("page", id, url, t.blocked); }
    });
    w.setWebChromeClient(new WebChromeClient() {
      // النوافذ الجديدة: تُفتح فقط روابط نفس الموقع
      @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, android.os.Message msg) {
        WebView.HitTestResult hit = v.getHitTestResult();
        String url = hit.getExtra();
        if (gesture && url != null && hit.getType() == WebView.HitTestResult.SRC_ANCHOR_TYPE) {
          String h = Uri.parse(url).getHost();
          if (h != null && (!enabled || off.contains(t.host) || site(h).equals(site(t.host)))) v.loadUrl(url);
        }
        return false;
      }
      @Override public void onShowCustomView(View view, CustomViewCallback done) {
        if (full != null) { done.onCustomViewHidden(); return; }
        full = view; fullDone = done;
        view.setBackgroundColor(0xFF000000); view.setKeepScreenOn(true);
        ((ViewGroup) cordova.getActivity().getWindow().getDecorView()).addView(view, new FrameLayout.LayoutParams(-1, -1));
        cordova.getActivity().setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        view.setFocusableInTouchMode(true); view.requestFocus();
        view.setOnKeyListener((v, key, e) -> {
          if (key != KeyEvent.KEYCODE_BACK) return false;
          if (e.getAction() == KeyEvent.ACTION_UP) hideFull();
          return true;
        });
      }
      @Override public void onHideCustomView() { hideFull(); }
    });
    w.setDownloadListener((url, agent, disposition, mime, len) -> download(url, agent, disposition, mime, w.getUrl()));
    w.setOnKeyListener((v, key, e) -> {
      if (key != KeyEvent.KEYCODE_BACK) return false;
      if (e.getAction() == KeyEvent.ACTION_UP) {
        if (full != null) hideFull(); else if (w.canGoBack()) w.goBack(); else emit("home", id, "", 0);
      }
      return true;
    });
    ((ViewGroup) webView.getView().getParent()).addView(w, new FrameLayout.LayoutParams(-1, -1));
    return t;
  }

  private DownloadManager manager() { return (DownloadManager) cordova.getActivity().getSystemService(Context.DOWNLOAD_SERVICE); }

  private void download(String url, String agent, String disposition, String mime, String referer) {
    if (!url.startsWith("http")) return;
    String name = URLUtil.guessFileName(url, disposition, mime);
    String last = Uri.parse(url).getLastPathSegment();
    if (name.endsWith(".bin") && last != null && last.matches("(?i).+\\.(apk|xapk|apks|zip|rar|pdf|mp4|mkv|mp3|jpg|png)")) name = last;
    if (name.toLowerCase().endsWith(".apk")) mime = "application/vnd.android.package-archive";
    DownloadManager.Request q = new DownloadManager.Request(Uri.parse(url)).setTitle(name)
      .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
    if (mime != null) q.setMimeType(mime);
    q.addRequestHeader("User-Agent", agent != null ? agent : System.getProperty("http.agent"));
    if (referer != null) q.addRequestHeader("Referer", referer);
    String cookie = CookieManager.getInstance().getCookie(url);
    if (cookie != null) q.addRequestHeader("Cookie", cookie);
    if (android.os.Build.VERSION.SDK_INT >= 29) q.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
    else q.setDestinationInExternalFilesDir(cordova.getActivity(), Environment.DIRECTORY_DOWNLOADS, name);
    manager().enqueue(q);
  }

  private void listDownloads(CallbackContext cb) {
    JSONArray list = new JSONArray();
    try (android.database.Cursor c = manager().query(new DownloadManager.Query())) {
      while (c.moveToNext()) list.put(new JSONObject()
        .put("id", c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)))
        .put("name", c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)))
        .put("url", c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)))
        .put("status", c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)))
        .put("reason", c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
        .put("done", c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)))
        .put("size", c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))));
      cb.success(list);
    } catch (Exception e) { cb.error("query"); }
  }

  private void hideFull() {
    if (full == null) return;
    ((ViewGroup) full.getParent()).removeView(full);
    full = null;
    cordova.getActivity().setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    fullDone.onCustomViewHidden();
  }

  private static boolean matches(Set<String> set, String h) {
    while (true) {
      if (set.contains(h)) return true;
      int i = h.indexOf('.'); if (i < 0) return false;
      h = h.substring(i + 1);
    }
  }
  private static String site(String h) { String[] p = h.split("\\."); return p.length < 2 ? h : p[p.length - 2] + "." + p[p.length - 1]; }

  private void emit(String type, int id, String url, int n) {
    if (events == null) return;
    try {
      PluginResult r = new PluginResult(PluginResult.Status.OK, new JSONObject().put("type", type).put("id", id).put("url", url).put("n", n));
      r.setKeepCallback(true); events.sendPluginResult(r);
    } catch (JSONException ignored) {}
  }

  /** يدعم صيغة hosts وقواعد النطاقات ||domain^ و @@||domain^ و $third-party */
  private static int parse(Reader in, Set<String> b, Set<String> t, Set<String> al) throws IOException {
    int n = 0; BufferedReader r = new BufferedReader(in);
    for (String l; (l = r.readLine()) != null; ) {
      l = l.trim();
      if (l.startsWith("0.0.0.0 ") || l.startsWith("127.0.0.1 ")) {
        String h = l.split("\\s+")[1]; if (h.contains(".")) { b.add(h); n++; }
      } else if (l.matches("(@@)?\\|\\|[a-z0-9.-]+\\^(\\$(third-party|3p))?")) {
        String h = l.substring(l.indexOf("||") + 2, l.indexOf('^'));
        (l.startsWith("@@") ? al : l.contains("$") ? t : b).add(h); n++;
      }
    }
    return n;
  }

  private File dir() { File f = new File(cordova.getContext().getFilesDir(), "filters"); f.mkdirs(); return f; }

  private synchronized int loadRules() {
    Set<String> b = new HashSet<>(Arrays.asList("doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com", "adnxs.com"));
    Set<String> t = new HashSet<>(), al = new HashSet<>(); int n = b.size();
    for (File f : dir().listFiles()) if (f.getName().endsWith(".txt"))
      try (Reader r = new FileReader(f)) { n += parse(r, b, t, al); } catch (IOException ignored) {}
    block = b; third = t; allow = al; emit("rules", 0, "", n);
    return n;
  }

  /** التحديث الآمن: لا تُستبدل النسخة القديمة إلا بعد تنزيل كامل وصالح */
  private synchronized void update(JSONArray urls, CallbackContext cb) {
    int failed = 0;
    for (File f : dir().listFiles()) if (!urls.toString().replace("\\/", "/").contains(decode(f.getName()))) f.delete();
    for (int i = 0; i < urls.length(); i++) {
      File tmp = new File(dir(), "download.tmp");
      try {
        String url = urls.getString(i);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
        if (c.getResponseCode() != 200) throw new IOException();
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
          byte[] buf = new byte[16384]; for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        try (Reader r = new FileReader(tmp)) { if (parse(r, new HashSet<>(), new HashSet<>(), new HashSet<>()) == 0) throw new IOException(); }
        if (!tmp.renameTo(new File(dir(), URLEncoder.encode(url, "UTF-8") + ".txt"))) throw new IOException();
      } catch (Exception e) { failed++; tmp.delete(); }
    }
    loadRules(); cb.success(failed);
  }
  private static String decode(String name) {
    try { return URLDecoder.decode(name.replaceAll("\\.txt$", ""), "UTF-8"); } catch (Exception e) { return name; }
  }
}
