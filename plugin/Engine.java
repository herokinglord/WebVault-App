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
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** محرك التصفح: WebView أصلي لكل تبويب مع حجب الطلبات قبل تحميلها */
public class Engine extends CordovaPlugin {
  static class Tab {
    WebView web;
    volatile String host = "";
    int blocked;
    final Map<String, String> videos = Collections.synchronizedMap(new LinkedHashMap<>());
  }

  private final Map<Integer, Tab> tabs = new HashMap<>();
  private volatile Set<String> block = new HashSet<>(), third = new HashSet<>(), allow = new HashSet<>(), off = new HashSet<>();
  private volatile boolean enabled = true;
  private CallbackContext events;
  private int current, top, bottom;
  private boolean visible, noImages;
  private View full;
  private android.widget.TextView videoButton;
  private android.widget.ProgressBar loading;
  private WebChromeClient.CustomViewCallback fullDone;

  /** سكربت يُحقن داخل الصفحة: يرصد روابط الفيديو حتى لو كانت بلا امتداد (m3u8 عبر fetch/XHR) */
  private static final String CAPTURE_JS =
    "(function(){if(window.__wvCap)return;window.__wvCap=1;"
    + "var P=window.prompt;"
    + "function send(t,u){try{P.call(window,'wv:'+JSON.stringify({t:t,u:u?String(u):''}));}catch(e){}}"
    + "function isM(u){return typeof u==='string'&&/(\\.m3u8|\\.mp4|\\.webm|\\.m4v|\\.mov)(\\?|#|$)/i.test(u);}"
    + "function ct(ct){return /mpegurl/i.test(ct||'');}"
    + "var f=window.fetch;"
    + "if(f){window.fetch=function(input,init){"
    + "var u=typeof input==='string'?input:(input&&input.url)||'';"
    + "var p=f.apply(this,arguments);"
    + "try{p.then(function(r){try{var c=r.headers.get('content-type')||'';"
    + "if(ct(c)||isM(u))send('media',u);}catch(e){}});}catch(e){}"
    + "return p;};}"
    + "var X=XMLHttpRequest.prototype.open;"
    + "XMLHttpRequest.prototype.open=function(m,u){"
    + "try{var s=this;if(isM(u))send('media',u);"
    + "s.addEventListener('load',function(){try{"
    + "var c=s.getResponseHeader('content-type')||'';"
    + "if(ct(c))return send('media',u);"
    + "if((s.responseType==''||s.responseType==='text')&&typeof s.responseText==='string'"
    + "&&s.responseText.indexOf('#EXTM3U')===0)send('media',u);}catch(e){}});}catch(e){}"
    + "return X.apply(this,arguments);};"
    + "})();";

  /** سكربت إخفاء الإعلانات الثابتة — يُحقن مرة واحدة بعد اكتمال تحميل الصفحة */
  private static final String OBS_JS =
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
    + "run();}";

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
    if (action.startsWith("dl") || action.equals("downloads")) {
      cordova.getThreadPool().execute(() -> {
        try { downloadAction(action, a, cb); } catch (Exception e) { cb.error(String.valueOf(e.getMessage())); }
      });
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
      case "close":
        Tab c = tabs.remove(a.getInt(0));
        if (c != null) {
          ((ViewGroup) c.web.getParent()).removeView(c.web);
          c.web.destroy();
        }
        break;
      case "clear":
        CookieManager.getInstance().removeAllCookies(null);
        WebStorage.getInstance().deleteAllData();
        for (Tab x : tabs.values()) { x.web.clearCache(true); x.web.clearHistory(); }
        break;
    }
    float d = cordova.getActivity().getResources().getDisplayMetrics().density;
    Tab now = tabs.get(current);
    showProgress(visible && now != null ? now.web.getProgress() : 100);
    showVideoButton();
    for (Map.Entry<Integer, Tab> e : tabs.entrySet()) {
      WebView w = e.getValue().web;
      boolean on = visible && e.getKey() == current;
      FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) w.getLayoutParams();
      p.topMargin = (int) (top * d);
      p.bottomMargin = (int) (bottom * d);
      w.setLayoutParams(p);
      w.setVisibility(on ? View.VISIBLE : View.GONE);
      if (on) { w.onResume(); w.requestFocus(); } else w.onPause();
    }
  }

  private Tab create(int id) {
    Tab t = new Tab();
    WebView w = t.web = new WebView(cordova.getActivity());
    WebSettings s = w.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setUseWideViewPort(true);
    s.setLoadWithOverviewMode(true);
    s.setBuiltInZoomControls(true);
    s.setDisplayZoomControls(false);
    s.setAllowFileAccess(false);
    s.setAllowContentAccess(false);
    s.setGeolocationEnabled(false);
    s.setSupportMultipleWindows(true);
    s.setBlockNetworkImage(noImages);
    if (android.os.Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(true);
    s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    WebView.setWebContentsDebuggingEnabled(false);
    CookieManager.getInstance().setAcceptThirdPartyCookies(w, false);

    w.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        String path = r.getUrl().getPath(), from = r.getUrl().getHost();
        String full = r.getUrl().toString();
        // أى فيديو مباشر أو قائمة بث (m3u8) يظهر فوراً في زر التنزيل
        if (path != null && from != null && path.matches("(?i).*\\.(mp4|webm|m4v|mov|m3u8)")
            && !matches(block, from) && !matches(third, from)
            && !t.host.contains("youtube") && t.videos.size() < 20) {
          if (t.videos.put(k(full), full) == null) v.post(() -> showVideoButton());
        }
        if (!enabled || r.isForMainFrame() || off.contains(t.host)) return null;
        String h = r.getUrl().getHost();
        if (h == null || matches(allow, h)
            || !(matches(block, h) || (matches(third, h) && !site(h).equals(site(t.host))))) return null;
        v.post(() -> emit("blocked", id, "", ++t.blocked));
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
      }

      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        String s = r.getUrl().getScheme();
        if (!("http".equals(s) || "https".equals(s))) return true;
        String h = r.getUrl().getHost();
        if (!enabled || !r.isForMainFrame() || h == null || t.host.isEmpty()
            || off.contains(t.host) || site(h).equals(site(t.host))) return false;
        boolean bad = matches(block, h) || matches(third, h)
            || h.matches(".*(1xbet|melbet|linebet|mostbet).*");
        if (!bad && (r.hasGesture() || r.isRedirect())) return false;
        emit("blocked", id, "", ++t.blocked);
        return true;
      }

      @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap f) {
        String h = Uri.parse(url).getHost();
        t.host = h == null ? "" : h;
        t.blocked = 0;
        t.videos.clear();
        showVideoButton();
        emit("page", id, url, 0);
      }

      @Override public void onPageFinished(WebView v, String url) {
        v.evaluateJavascript(CAPTURE_JS, null);
        if (enabled && !off.contains(t.host)) v.evaluateJavascript(OBS_JS, null);
      }

      @Override public void onLoadResource(WebView v, String url) {}

      @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
        emit("page", id, url, t.blocked);
      }
    });

    w.setWebChromeClient(new WebChromeClient() {
      @Override public void onProgressChanged(WebView v, int p) {
        if (id == current) showProgress(p);
      }

      // جسر صغير من الصفحة للمحرك: الصفحة تنادي prompt('wv:{...}') ونحن نسجّل الرابط
      @Override public boolean onJsPrompt(WebView v, String url, String message, String def, JsPromptResult res) {
        if (message != null && message.startsWith("wv:")) {
          try {
            JSONObject o = new JSONObject(message.substring(3));
            String u = o.optString("u");
            if ("media".equals(o.optString("t")) && u.startsWith("http")
                && !u.matches("(?i).*\\.(mpd|ts|m4s)$")
                && t.videos.size() < 20 && t.videos.put(k(u), u) == null) {
              showVideoButton();
            }
          } catch (Exception ignored) {}
          res.confirm("");
          return true;
        }
        return false;
      }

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
        view.setBackgroundColor(0xFF000000);
        view.setKeepScreenOn(true);
        ((ViewGroup) cordova.getActivity().getWindow().getDecorView())
            .addView(view, new FrameLayout.LayoutParams(-1, -1));
        cordova.getActivity().setRequestedOrientation(
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        view.setFocusableInTouchMode(true);
        view.requestFocus();
        view.setOnKeyListener((v, key, e) -> {
          if (key != KeyEvent.KEYCODE_BACK) return false;
          if (e.getAction() == KeyEvent.ACTION_UP) hideFull();
          return true;
        });
      }

      @Override public void onHideCustomView() { hideFull(); }
    });

    w.setDownloadListener((url, agent, disposition, mime, len) ->
        download(url, agent, disposition, mime, w.getUrl()));

    w.setOnKeyListener((v, key, e) -> {
      if (key != KeyEvent.KEYCODE_BACK) return false;
      if (e.getAction() == KeyEvent.ACTION_UP) {
        if (full != null) hideFull();
        else if (w.canGoBack()) w.goBack();
        else emit("home", id, "", 0);
      }
      return true;
    });

    ((ViewGroup) webView.getView().getParent()).addView(w, new FrameLayout.LayoutParams(-1, -1));
    return t;
  }

  private static String k(String url) {
    Uri u = Uri.parse(url);
    return u.getHost() + (u.getPath() == null ? "" : u.getPath());
  }

  // مدير تنزيل خاص: إيقاف واستئناف باستخدام Range، ودعم بث HLS بتجميع المقاطع
  static class Job {
    long id;
    String url, name, agent, referer, mime, uri, tag;
    boolean hls;
    int hlsDone;
    long hlsBytes;
    volatile long done, size = -1;
    volatile int status = 1, reason, turn;
  }

  private final Map<Long, Job> jobs = new java.util.concurrent.ConcurrentHashMap<>();
  private boolean loaded;

  private android.content.SharedPreferences store() {
    return cordova.getActivity().getSharedPreferences("downloads", Context.MODE_PRIVATE);
  }

  private File part(Job x) {
    return new File(cordova.getActivity().getExternalFilesDir(null), x.id + ".part");
  }

  private synchronized void loadJobs() {
    if (loaded) return;
    loaded = true;
    try {
      JSONArray list = new JSONArray(store().getString("jobs", "[]"));
      for (int i = 0; i < list.length(); i++) {
        JSONObject o = list.getJSONObject(i);
        Job x = new Job();
        x.id = o.getLong("id");
        x.url = o.getString("url");
        x.name = o.getString("name");
        x.agent = o.optString("agent", null);
        x.referer = o.optString("referer", null);
        x.mime = o.optString("mime", null);
        x.uri = o.optString("uri", null);
        x.tag = o.optString("tag", null);
        x.size = o.optLong("size", -1);
        x.hls = o.optBoolean("hls", false);
        x.hlsDone = o.optInt("hlsDone", 0);
        x.hlsBytes = o.optLong("hlsBytes", 0);
        int s = o.getInt("status");
        x.status = s == 8 || s == 16 ? s : 4;
        x.reason = o.optInt("reason");
        x.done = s == 8 ? x.size : part(x).length();
        if (x.hls && s != 8) {
          x.status = 4;
          x.done = Math.max(0, part(x).length());
        }
        jobs.put(x.id, x);
      }
    } catch (JSONException ignored) {}
  }

  private JSONObject json(Job x) throws JSONException {
    return new JSONObject()
        .put("id", x.id).put("url", x.url).put("name", x.name).put("agent", x.agent)
        .put("referer", x.referer).put("mime", x.mime).put("uri", x.uri).put("tag", x.tag)
        .put("hls", x.hls).put("hlsDone", x.hlsDone).put("hlsBytes", x.hlsBytes)
        .put("size", x.size).put("done", x.done).put("status", x.status).put("reason", x.reason);
  }

  private synchronized void saveJobs() {
    JSONArray list = new JSONArray();
    try { for (Job x : jobs.values()) list.put(json(x)); } catch (JSONException ignored) {}
    store().edit().putString("jobs", list.toString()).apply();
  }

  private void downloadAction(String action, JSONArray a, CallbackContext cb) throws Exception {
    loadJobs();
    if (action.equals("downloads")) {
      JSONArray list = new JSONArray();
      for (Job x : jobs.values()) list.put(json(x));
      cb.success(list);
      return;
    }
    if (action.equals("dlstart")) {
      download(a.getString(0), null, null, null, null);
      cb.success();
      return;
    }
    Job x = jobs.get(a.getLong(0));
    if (x == null) { cb.error("missing"); return; }
    if (action.equals("dlopen")) {
      android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
      i.setDataAndType(Uri.parse(x.uri), x.mime);
      i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
      i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
      cordova.getActivity().startActivity(i);
    } else if (action.equals("dlpause") && x.status < 4) {
      x.turn++;
      x.status = 4;
    } else if (action.equals("dlresume") && x.status != 8) {
      start(x);
    } else if (action.equals("dlremove")) {
      x.turn++;
      jobs.remove(x.id);
      part(x).delete();
      if (x.uri != null) try {
        cordova.getActivity().getContentResolver().delete(Uri.parse(x.uri), null, null);
      } catch (Exception ignored) {}
    }
    saveJobs();
    cb.success();
  }

  private static boolean isHls(String url) {
    String p = Uri.parse(url).getPath();
    return (p != null && p.toLowerCase().endsWith(".m3u8"));
  }

  private void download(String url, String agent, String disposition, String mime, String referer) {
    if (!url.startsWith("http")) return;
    loadJobs();
    for (Job old : jobs.values()) {
      if (old.url.equals(url) && old.status != 8 && old.status != 16) {
        cordova.getActivity().runOnUiThread(() ->
            android.widget.Toast.makeText(cordova.getActivity(), "الرابط ده بيتنزل بالفعل",
                android.widget.Toast.LENGTH_SHORT).show());
        return;
      }
    }
    Job x = new Job();
    x.id = System.currentTimeMillis();
    x.url = url;
    x.referer = referer;
    x.agent = agent != null ? agent : System.getProperty("http.agent");
    x.hls = isHls(url);
    if (x.hls) {
      String p = Uri.parse(url).getPath();
      String nm = p == null ? "video" : p.substring(p.lastIndexOf('/') + 1);
      nm = nm.replaceAll("(?i)\\.m3u8$", "");
      if (nm.isEmpty()) nm = "video";
      x.name = nm + ".ts";
      x.mime = "video/mp2t";
    } else {
      String name = URLUtil.guessFileName(url, disposition, mime);
      String last = Uri.parse(url).getLastPathSegment();
      if (name.endsWith(".bin") && last != null
          && last.matches("(?i).+\\.(apk|xapk|apks|zip|rar|pdf|mp4|mkv|mp3|jpg|png)")) name = last;
      x.name = name;
      String type = MimeTypeMap.getSingleton()
          .getMimeTypeFromExtension(name.substring(name.lastIndexOf('.') + 1).toLowerCase());
      if (name.toLowerCase().endsWith(".apk")) type = "application/vnd.android.package-archive";
      x.mime = type != null ? type : mime != null ? mime : "application/octet-stream";
    }
    jobs.put(x.id, x);
    start(x);
    saveJobs();
  }

  private void start(Job x) {
    int turn = ++x.turn;
    x.status = 1;
    x.reason = 0;
    cordova.getThreadPool().execute(() -> fetch(x, turn));
  }

  private void fetch(Job x, int turn) {
    if (x.hls) { fetchHls(x, turn); return; }
    synchronized (x) {
      if (turn != x.turn) return;
      HttpURLConnection c = null;
      try {
        File file = part(x);
        long have = file.length();
        c = (HttpURLConnection) new URL(x.url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", x.agent);
        c.setRequestProperty("Accept-Encoding", "identity");
        if (x.referer != null) c.setRequestProperty("Referer", x.referer);
        String cookie = CookieManager.getInstance().getCookie(x.url);
        if (cookie != null) c.setRequestProperty("Cookie", cookie);
        if (have > 0) {
          c.setRequestProperty("Range", "bytes=" + have + "-");
          if (x.tag != null) c.setRequestProperty("If-Range", x.tag);
        }
        int code = c.getResponseCode();
        if (code == 200) have = 0;
        else if (code != 206) {
          if (code == 416) file.delete();
          x.reason = code;
          throw new IOException();
        }
        String tag = c.getHeaderField("ETag");
        x.tag = tag != null && !tag.startsWith("W/") ? tag : c.getHeaderField("Last-Modified");
        long length = c.getContentLengthLong();
        x.size = length >= 0 ? have + length : -1;
        x.done = have;
        if (turn != x.turn) return;
        x.status = 2;
        saveJobs();
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(file, have > 0)) {
          byte[] buf = new byte[65536];
          for (int n; turn == x.turn && (n = in.read(buf)) > 0; ) {
            out.write(buf, 0, n);
            x.done += n;
          }
        }
        if (turn != x.turn) return;
        if (x.size > 0 && x.done < x.size) throw new IOException();
        publish(x, file);
        x.size = x.done;
        x.status = 8;
        cordova.getActivity().runOnUiThread(() ->
            android.widget.Toast.makeText(cordova.getActivity(), "اكتمل تنزيل " + x.name,
                android.widget.Toast.LENGTH_SHORT).show());
      } catch (Exception e) {
        if (turn != x.turn) return;
        if (x.reason == 0) x.reason = String.valueOf(e.getMessage()).contains("ENOSPC") ? 1006 : 1004;
        x.status = 16;
      } finally {
        if (c != null) c.disconnect();
      }
      saveJobs();
    }
  }

  // ── تنزيل HLS: نجيب قائمة التشغيل، نختار أعلى جودة، نحمل المقاطع ونجمعها في ملف .ts ──
  static class Seg {
    String url, keyUri, ivHex;
    long start = -1, len = -1;
  }

  private String getText(String url, Job x) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    try {
      c.setConnectTimeout(15000);
      c.setReadTimeout(20000);
      c.setRequestProperty("User-Agent", x.agent);
      c.setRequestProperty("Accept", "*/*");
      if (x.referer != null) c.setRequestProperty("Referer", x.referer);
      String cookie = CookieManager.getInstance().getCookie(url);
      if (cookie != null) c.setRequestProperty("Cookie", cookie);
      int code = c.getResponseCode();
      if (code != 200) throw new IOException("HTTP " + code);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (InputStream in = c.getInputStream()) {
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) {
          out.write(buf, 0, n);
          if (out.size() > 4 * 1024 * 1024) break;
        }
      }
      return out.toString("UTF-8");
    } finally {
      c.disconnect();
    }
  }

  private byte[] fetchBytes(String url, Job x, long start, long len) throws IOException {
    IOException last = null;
    for (int attempt = 0; attempt < 3; attempt++) {
      try {
        return fetchBytesOnce(url, x, start, len);
      } catch (IOException e) {
        last = e;
        try {
          Thread.sleep(500L * (attempt + 1));
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
          throw e;
        }
      }
    }
    throw last != null ? last : new IOException("fetch failed");
  }

  private byte[] fetchBytesOnce(String url, Job x, long start, long len) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    try {
      c.setConnectTimeout(15000);
      c.setReadTimeout(30000);
      c.setRequestProperty("User-Agent", x.agent);
      c.setRequestProperty("Accept-Encoding", "identity");
      if (x.referer != null) c.setRequestProperty("Referer", x.referer);
      String cookie = CookieManager.getInstance().getCookie(url);
      if (cookie != null) c.setRequestProperty("Cookie", cookie);
      if (start >= 0 && len > 0)
        c.setRequestProperty("Range", "bytes=" + start + "-" + (start + len - 1));
      int code = c.getResponseCode();
      if (code != 200 && code != 206) throw new IOException("HTTP " + code);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (InputStream in = c.getInputStream()) {
        byte[] buf = new byte[65536];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
      }
      return out.toByteArray();
    } finally {
      c.disconnect();
    }
  }

  private static String attr(String line, String name) {
    java.util.regex.Matcher m = java.util.regex.Pattern
        .compile("(?i)" + name + "=(\"([^\"]*)\"|[^,]*)").matcher(line);
    if (!m.find()) return null;
    String v = m.group(2) != null ? m.group(2) : m.group(1);
    return v == null ? null : v.trim();
  }

  private static String resolve(String base, String rel) {
    try { return new URL(new URL(base), rel).toString(); }
    catch (Exception e) { return rel; }
  }

  private static byte[] hex(String s) {
    s = s.replace("0x", "").replace("0X", "");
    if (s.length() % 2 == 1) s = "0" + s;
    byte[] b = new byte[s.length() / 2];
    for (int i = 0; i < b.length; i++)
      b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
    return b;
  }

  private static byte[] ivOf(long n) {
    byte[] b = new byte[16];
    for (int i = 15; i >= 0; i--) {
      b[i] = (byte) (n & 0xff);
      n >>= 8;
    }
    return b;
  }

  private static byte[] decrypt(byte[] data, byte[] key, byte[] iv) throws Exception {
    Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
    c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
    return c.doFinal(data);
  }

  private void fetchHls(Job x, int turn) {
    File file = part(x);
    try {
      boolean resume = x.hlsDone > 0 && file.exists() && file.length() > 0;
      if (!resume) {
        file.delete();
        x.hlsDone = 0;
        x.hlsBytes = 0;
        x.done = 0;
      } else {
        x.done = file.length();
        x.hlsBytes = x.done;
      }
      x.status = 2;
      x.size = -1;

      String base = x.url;
      String text = getText(base, x);
      if (turn != x.turn) return;

      // قائمة رئيسية: نختار أعلى BANDWIDTH
      if (text.contains("#EXT-X-STREAM-INF")) {
        String[] lines = text.split("\\r?\\n");
        long best = -1;
        String pick = null;
        for (int i = 0; i < lines.length; i++) {
          String l = lines[i].trim();
          if (!l.startsWith("#EXT-X-STREAM-INF")) continue;
          long bw = 0;
          String b = attr(l, "BANDWIDTH");
          try { if (b != null) bw = Long.parseLong(b); } catch (Exception ignored) {}
          for (int j = i + 1; j < lines.length; j++) {
            String u = lines[j].trim();
            if (u.isEmpty() || u.startsWith("#")) continue;
            if (bw > best) { best = bw; pick = u; }
            break;
          }
        }
        if (pick == null) throw new IOException("no variant");
        base = resolve(x.url, pick);
        text = getText(base, x);
      }
      if (turn != x.turn) return;
      if (!text.contains("#EXTINF")) throw new IOException("not a media playlist");

      List<Seg> segs = new ArrayList<>();
      String keyUri = null, ivHex = null, mapUri = null;
      long seq = 0, pendStart = -1, pendLen = -1;
      for (String raw : text.split("\\r?\\n")) {
        String l = raw.trim();
        if (l.isEmpty()) continue;
        if (l.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
          try { seq = Long.parseLong(l.substring(l.indexOf(':') + 1).trim()); } catch (Exception ignored) {}
        } else if (l.startsWith("#EXT-X-KEY:")) {
          String m = attr(l, "METHOD");
          if (m == null || m.equalsIgnoreCase("NONE")) { keyUri = null; ivHex = null; }
          else if (m.equalsIgnoreCase("AES-128")) {
            keyUri = resolve(base, attr(l, "URI"));
            ivHex = attr(l, "IV");
          } else throw new IOException("unsupported encryption");
        } else if (l.startsWith("#EXT-X-MAP:")) {
          mapUri = resolve(base, attr(l, "URI"));
        } else if (l.startsWith("#EXT-X-BYTERANGE:")) {
          String r = l.substring(l.indexOf(':') + 1).trim();
          int at = r.indexOf('@');
          try {
            pendLen = Long.parseLong((at < 0 ? r : r.substring(0, at)).trim());
            pendStart = at < 0 ? -1 : Long.parseLong(r.substring(at + 1).trim());
          } catch (Exception ignored) {}
        } else if (!l.startsWith("#")) {
          Seg s = new Seg();
          s.url = resolve(base, l);
          s.start = pendStart;
          s.len = pendLen;
          s.keyUri = keyUri;
          s.ivHex = ivHex;
          if (pendStart < 0 && pendLen > 0 && !segs.isEmpty()) {
            Seg prev = segs.get(segs.size() - 1);
            s.start = prev.start + prev.len;
          }
          pendStart = -1;
          pendLen = -1;
          segs.add(s);
        }
      }
      if (segs.isEmpty()) throw new IOException("empty playlist");
      if (x.hlsDone > segs.size()) {
        x.hlsDone = 0;
        x.hlsBytes = 0;
        x.done = 0;
        file.delete();
        resume = false;
      }

      byte[] key = null;
      String keyLoaded = null;
      try (OutputStream out = new FileOutputStream(file, resume)) {
        if (!resume && mapUri != null) {
          byte[] init = fetchBytes(mapUri, x, -1, -1);
          out.write(init);
          x.done += init.length;
          x.hlsBytes += init.length;
        }
        for (int i = 0; i < segs.size(); i++) {
          if (i < x.hlsDone) continue;
          if (turn != x.turn) return;
          Seg sg = segs.get(i);
          byte[] data = fetchBytes(sg.url, x, sg.start, sg.len);
          if (sg.keyUri != null) {
            if (key == null || !sg.keyUri.equals(keyLoaded)) {
              key = fetchBytes(sg.keyUri, x, -1, -1);
              keyLoaded = sg.keyUri;
            }
            byte[] iv = sg.ivHex != null ? hex(sg.ivHex) : ivOf(seq + i);
            data = decrypt(data, key, iv);
          }
          out.write(data);
          x.done += data.length;
          x.hlsBytes += data.length;
          x.hlsDone = i + 1;
          if (x.hlsDone % 5 == 0) saveJobs();
        }
      }
      if (turn != x.turn) return;
      if (x.done <= 0) throw new IOException("empty");
      publish(x, file);
      x.size = x.done;
      x.status = 8;
      x.hlsDone = 0;
      x.hlsBytes = 0;
      cordova.getActivity().runOnUiThread(() ->
          android.widget.Toast.makeText(cordova.getActivity(), "اكتمل تنزيل " + x.name,
              android.widget.Toast.LENGTH_SHORT).show());
    } catch (Exception e) {
      if (turn != x.turn) return;
      x.reason = 1004;
      x.status = 16;
    }
    saveJobs();
  }

  private void publish(Job x, File file) throws IOException {
    if (android.os.Build.VERSION.SDK_INT < 29) {
      if (!file.renameTo(new File(file.getParentFile(), x.name))) throw new IOException();
      return;
    }
    android.content.ContentResolver r = cordova.getActivity().getContentResolver();
    android.content.ContentValues v = new android.content.ContentValues();
    v.put("_display_name", x.name);
    v.put("mime_type", x.mime);
    v.put("is_pending", 1);
    v.put("relative_path", "Download/WebVault");
    Uri uri = r.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
    if (uri == null) throw new IOException();
    try (InputStream in = new FileInputStream(file); OutputStream out = r.openOutputStream(uri)) {
      byte[] buf = new byte[65536];
      for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    } catch (IOException e) {
      r.delete(uri, null, null);
      throw e;
    }
    v.clear();
    v.put("is_pending", 0);
    r.update(uri, v, null, null);
    x.uri = uri.toString();
    file.delete();
  }

  private void showVideoButton() {
    Tab t = tabs.get(current);
    boolean on = visible && t != null && !t.videos.isEmpty();
    float d = cordova.getActivity().getResources().getDisplayMetrics().density;
    if (videoButton == null) {
      if (!on) return;
      videoButton = new android.widget.TextView(cordova.getActivity());
      videoButton.setGravity(android.view.Gravity.CENTER);
      videoButton.setTextColor(0xFFFFFFFF);
      videoButton.setTextSize(20);
      android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
      circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
      circle.setColor(0xFF0FB5A6);
      videoButton.setBackground(circle);
      videoButton.setElevation(8 * d);
      videoButton.setOnClickListener(x -> chooseVideo());
      FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
          (int) (58 * d), (int) (58 * d),
          android.view.Gravity.BOTTOM | android.view.Gravity.LEFT);
      p.leftMargin = (int) (16 * d);
      p.bottomMargin = (int) ((bottom + 16) * d);
      ((ViewGroup) webView.getView().getParent()).addView(videoButton, p);
    }
    videoButton.setVisibility(on ? View.VISIBLE : View.GONE);
    if (on) {
      videoButton.setText("\u2B07 " + t.videos.size());
      videoButton.bringToFront();
    }
  }

  private boolean choosing;

  // يفحص حجم كل فيديو في الخلفية، ويحذف المكرر، ثم يعرض القائمة
  private void chooseVideo() {
    Tab t = tabs.get(current);
    if (t == null || choosing) return;
    List<String> urls;
    synchronized (t.videos) { urls = new ArrayList<>(t.videos.values()); }
    String page = t.web.getUrl();
    String title = t.web.getTitle();
    String agent = t.web.getSettings().getUserAgentString();
    choosing = true;
    android.widget.Toast.makeText(cordova.getActivity(), "جاري فحص الفيديو…",
        android.widget.Toast.LENGTH_SHORT).show();
    cordova.getThreadPool().execute(() -> {
      List<java.util.concurrent.Callable<Long>> checks = new ArrayList<>();
      for (String url : urls) checks.add(() -> isHls(url) ? -1L : videoSize(url, agent, page));
      long[] sizes = new long[urls.size()];
      Arrays.fill(sizes, -1);
      try {
        List<java.util.concurrent.Future<Long>> results =
            cordova.getThreadPool().invokeAll(checks, 8, java.util.concurrent.TimeUnit.SECONDS);
        for (int i = 0; i < sizes.length; i++) {
          try { sizes[i] = results.get(i).get(); } catch (Exception ignored) {}
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }

      List<String> found = new ArrayList<>(), names = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      for (int i = 0; i < sizes.length; i++) {
        String url = urls.get(i);
        String file = String.valueOf(Uri.parse(url).getLastPathSegment());
        boolean hls = isHls(url);
        // نفس الاسم ونفس الحجم = نفس الفيديو من رابط مختلف
        if (sizes[i] > 0 && !seen.add(file + ":" + sizes[i])) continue;
        java.util.regex.Matcher q = java.util.regex.Pattern
            .compile("(?i)(?<![0-9])(2160|1440|1080|720|480|360|240|144)p").matcher(url);
        String quality = q.find() ? q.group(1) + "p" : (hls ? "HLS" : "جودة غير معروفة");
        String size = hls ? "بث متقطع — بيتجمع في ملف واحد"
            : (sizes[i] > 0 ? String.format(Locale.US, "%.1f MB", sizes[i] / 1048576.0) : "حجم غير معروف");
        found.add(url);
        names.add(quality + " — " + size + "\n" + file);
      }

      cordova.getActivity().runOnUiThread(() -> {
        choosing = false;
        if (cordova.getActivity().isFinishing() || tabs.get(current) != t || !visible) return;

        // واجهة اختيار الجودة بنفس هوية WebVault
        final float density = cordova.getActivity().getResources().getDisplayMetrics().density;
        final int pad = (int) (16 * density);
        android.widget.LinearLayout panel = new android.widget.LinearLayout(cordova.getActivity());
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        panel.setPadding(pad, pad, pad, pad);
        panel.setBackgroundColor(0xFF0B2028);

        android.widget.TextView heading = new android.widget.TextView(cordova.getActivity());
        heading.setText("تم العثور على فيديو  ▣\n"
            + (title == null || title.isEmpty() ? "الفيديو المكتشف" : title));
        heading.setTextColor(0xFFEAFBFF);
        heading.setTextSize(19);
        heading.setGravity(android.view.Gravity.CENTER);
        heading.setPadding(0, 0, 0, pad);
        panel.addView(heading);

        android.widget.TextView hint = new android.widget.TextView(cordova.getActivity());
        hint.setText("اختر الجودة المناسبة للتحميل");
        hint.setTextColor(0xFFB8D0D7);
        hint.setTextSize(13);
        hint.setPadding(0, 0, 0, (int) (8 * density));
        panel.addView(hint);

        android.widget.ScrollView scroll = new android.widget.ScrollView(cordova.getActivity());
        android.widget.LinearLayout choices = new android.widget.LinearLayout(cordova.getActivity());
        choices.setOrientation(android.widget.LinearLayout.VERTICAL);
        final int[] selected = {0};
        final java.util.ArrayList<android.widget.TextView> rows = new java.util.ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
          final int index = i;
          android.widget.TextView item = new android.widget.TextView(cordova.getActivity());
          item.setText(names.get(i) + "\nمتاح حسب المصدر");
          item.setTextColor(0xFFF4FCFF);
          item.setTextSize(16);
          item.setGravity(android.view.Gravity.CENTER_VERTICAL);
          item.setPadding(pad, (int) (12 * density), pad, (int) (12 * density));
          android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
          bg.setColor(i == 0 ? 0xFF123F49 : 0xFF09252D);
          bg.setCornerRadius(18 * density);
          bg.setStroke((int) (1 * density), i == 0 ? 0xFF19D6D0 : 0xFF164B55);
          item.setBackground(bg);
          android.widget.LinearLayout.LayoutParams itemLp =
              new android.widget.LinearLayout.LayoutParams(-1, -2);
          itemLp.bottomMargin = (int) (7 * density);
          choices.addView(item, itemLp);
          rows.add(item);
          item.setOnClickListener(v -> {
            selected[0] = index;
            for (int j = 0; j < rows.size(); j++) {
              android.graphics.drawable.GradientDrawable b = new android.graphics.drawable.GradientDrawable();
              b.setColor(j == index ? 0xFF123F49 : 0xFF09252D);
              b.setCornerRadius(18 * density);
              b.setStroke((int) (1 * density), j == index ? 0xFF19D6D0 : 0xFF164B55);
              rows.get(j).setBackground(b);
            }
          });
        }
        scroll.addView(choices);
        panel.addView(scroll, new android.widget.LinearLayout.LayoutParams(-1, (int) (300 * density)));

        android.widget.TextView downloadButton = new android.widget.TextView(cordova.getActivity());
        downloadButton.setText("⬇  تحميل الفيديو");
        downloadButton.setTextColor(0xFFFFFFFF);
        downloadButton.setTextSize(17);
        downloadButton.setGravity(android.view.Gravity.CENTER);
        downloadButton.setPadding(pad, (int) (12 * density), pad, (int) (12 * density));
        android.graphics.drawable.GradientDrawable green = new android.graphics.drawable.GradientDrawable();
        green.setColor(0xFF008C3A);
        green.setCornerRadius(30 * density);
        downloadButton.setBackground(green);
        android.widget.LinearLayout.LayoutParams buttonLp =
            new android.widget.LinearLayout.LayoutParams(-1, -2);
        buttonLp.topMargin = (int) (10 * density);
        panel.addView(downloadButton, buttonLp);

        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(cordova.getActivity())
            .setView(panel).setNegativeButton("إلغاء", null).create();
        downloadButton.setOnClickListener(v -> {
          int choice = selected[0];
          download(found.get(choice), agent, null, "video/mp4", page);
          android.widget.Toast.makeText(cordova.getActivity(), "بدأ التنزيل",
              android.widget.Toast.LENGTH_SHORT).show();
          dialog.dismiss();
        });
        dialog.show();
      });
    });
  }

  // يطلب أول بايت فقط، ويقرأ الحجم الكلي من رد الخادم
  private long videoSize(String url, String agent, String referer) {
    HttpURLConnection c = null;
    try {
      c = (HttpURLConnection) new URL(url).openConnection();
      c.setConnectTimeout(5000);
      c.setReadTimeout(5000);
      c.setRequestProperty("User-Agent", agent);
      c.setRequestProperty("Accept-Encoding", "identity");
      c.setRequestProperty("Range", "bytes=0-0");
      if (referer != null) c.setRequestProperty("Referer", referer);
      String cookie = CookieManager.getInstance().getCookie(url);
      if (cookie != null) c.setRequestProperty("Cookie", cookie);
      int code = c.getResponseCode();
      if (code == 200) return c.getContentLengthLong();
      String range = c.getHeaderField("Content-Range");
      if (code == 206 && range != null)
        return Long.parseLong(range.substring(range.lastIndexOf('/') + 1).trim());
    } catch (Exception ignored) {
    } finally {
      if (c != null) c.disconnect();
    }
    return -1;
  }

  private void showProgress(int p) {
    float d = cordova.getActivity().getResources().getDisplayMetrics().density;
    if (loading == null) {
      loading = new android.widget.ProgressBar(
          cordova.getActivity(), null, android.R.attr.progressBarStyleHorizontal);
      loading.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFE53935));
      loading.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF8A8F94));
      loading.setProgressBackgroundTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
      ((ViewGroup) webView.getView().getParent())
          .addView(loading, new FrameLayout.LayoutParams(-1, (int) (4 * d)));
    }
    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) loading.getLayoutParams();
    lp.topMargin = (int) (top * d);
    loading.setLayoutParams(lp);
    loading.setProgress(p);
    loading.setVisibility(visible && p < 100 ? View.VISIBLE : View.GONE);
    loading.bringToFront();
  }

  private void hideFull() {
    if (full == null) return;
    ((ViewGroup) full.getParent()).removeView(full);
    full = null;
    cordova.getActivity().setRequestedOrientation(
        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    fullDone.onCustomViewHidden();
  }

  private static boolean matches(Set<String> set, String h) {
    while (true) {
      if (set.contains(h)) return true;
      int i = h.indexOf('.');
      if (i < 0) return false;
      h = h.substring(i + 1);
    }
  }

  private static String site(String h) {
    String[] p = h.split("\\.");
    return p.length < 2 ? h : p[p.length - 2] + "." + p[p.length - 1];
  }

  private void emit(String type, int id, String url, int n) {
    if (events == null) return;
    try {
      PluginResult r = new PluginResult(
          PluginResult.Status.OK,
          new JSONObject().put("type", type).put("id", id).put("url", url).put("n", n));
      r.setKeepCallback(true);
      events.sendPluginResult(r);
    } catch (JSONException ignored) {}
  }

  /** يدعم صيغة hosts وقواعد النطاقات ||domain^ و @@||domain^ و $third-party */
  private static int parse(Reader in, Set<String> b, Set<String> t, Set<String> al) throws IOException {
    int n = 0;
    BufferedReader r = new BufferedReader(in);
    for (String l; (l = r.readLine()) != null; ) {
      l = l.trim();
      if (l.startsWith("0.0.0.0 ") || l.startsWith("127.0.0.1 ")) {
        String h = l.split("\\s+")[1];
        if (h.contains(".") && b.add(h)) n++;
      } else if (l.matches("(@@)?\\|\\|[a-z0-9.-]+\\^(\\$(third-party|3p))?")) {
        String h = l.substring(l.indexOf("||") + 2, l.indexOf('^'));
        Set<String> target = l.startsWith("@@") ? al : l.contains("$") ? t : b;
        if (target.add(h)) n++;
      }
    }
    return n;
  }

  private File dir() {
    File f = new File(cordova.getContext().getFilesDir(), "filters");
    f.mkdirs();
    return f;
  }

  private synchronized int loadRules() {
    Set<String> b = new HashSet<>(Arrays.asList(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "google-analytics.com", "adnxs.com"));
    Set<String> t = new HashSet<>(), al = new HashSet<>();
    int n = b.size();
    for (File f : dir().listFiles()) {
      if (f.getName().endsWith(".txt")) {
        try (Reader r = new FileReader(f)) { n += parse(r, b, t, al); }
        catch (IOException ignored) {}
      }
    }
    block = b;
    third = t;
    allow = al;
    emit("rules", 0, "", n);
    return n;
  }

  /** التحديث الآمن: لا تُستبدل النسخة القديمة إلا بعد تنزيل كامل وصالح */
  private synchronized void update(JSONArray urls, CallbackContext cb) {
    int failed = 0;
    String urlStr = urls.toString().replace("\\/", "/");
    for (File f : dir().listFiles()) {
      if (!urlStr.contains(decode(f.getName()))) f.delete();
    }
    for (int i = 0; i < urls.length(); i++) {
      File tmp = new File(dir(), "download.tmp");
      try {
        String url = urls.getString(i);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        if (c.getResponseCode() != 200) throw new IOException();
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
          byte[] buf = new byte[16384];
          for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        try (Reader r = new FileReader(tmp)) {
          if (parse(r, new HashSet<>(), new HashSet<>(), new HashSet<>()) == 0)
            throw new IOException();
        }
        if (!tmp.renameTo(new File(dir(), URLEncoder.encode(url, "UTF-8") + ".txt")))
          throw new IOException();
      } catch (Exception e) {
        failed++;
        tmp.delete();
      }
    }
    loadRules();
    cb.success(failed);
  }

  private static String decode(String name) {
    try { return URLDecoder.decode(name.replaceAll("\\.txt$", ""), "UTF-8"); }
    catch (Exception e) { return name; }
  }
}
