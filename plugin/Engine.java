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
  static class Tab { WebView web; volatile String host = ""; int blocked; final Map<String, String> videos = Collections.synchronizedMap(new LinkedHashMap<>()); }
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
      case "close": Tab c = tabs.remove(a.getInt(0)); if (c != null) { ((ViewGroup) c.web.getParent()).removeView(c.web); c.web.destroy(); } break;
      case "clear":
        CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData();
        for (Tab x : tabs.values()) { x.web.clearCache(true); x.web.clearHistory(); }
        break;
    }
    float d = cordova.getActivity().getResources().getDisplayMetrics().density;
    Tab now = tabs.get(current);
    showProgress(visible && now != null ? now.web.getProgress() : 100);
    showVideoButton();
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
    if (android.os.Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(true);
    s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    WebView.setWebContentsDebuggingEnabled(false);
    CookieManager.getInstance().setAcceptThirdPartyCookies(w, false);
    w.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        String path = r.getUrl().getPath(), from = r.getUrl().getHost();
        String full = r.getUrl().toString();
        // أى فيديو مباشر أو قائمة بث (m3u8) يظهر فوراً في زر التنزيل
        if (path != null && from != null && path.matches("(?i).*\\.(mp4|webm|m4v|mov|m3u8)") && !matches(block, from) && !matches(third, from)
            && !t.host.contains("youtube") && t.videos.size() < 20) {
          if (t.videos.put(k(full), full) == null) v.post(() -> showVideoButton());
        }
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
        String h = Uri.parse(url).getHost(); t.host = h == null ? "" : h; t.blocked = 0; t.videos.clear(); showVideoButton(); emit("page", id, url, 0);
      }
      @Override public void onPageFinished(WebView v, String url) {
        v.evaluateJavascript(CAPTURE_JS, null);
        if (enabled && !off.contains(t.host)) v.evaluateJavascript(OBS_JS, null);
      }
      @Override public void onLoadResource(WebView v, String url) {}
      @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) { emit("page", id, url, t.blocked); }
    });
    w.setWebChromeClient(new WebChromeClient() {
      @Override public void onProgressChanged(WebView v, int p) { if (id == current) showProgress(p); }
      // جسر صغير من الصفحة للمحرك: الصفحة تنادي prompt('wv:{...}') ونحن نسجّل الرابط
      @Override public boolean onJsPrompt(WebView v, String url, String message, String def, JsPromptResult res) {
        if (message != null && message.startsWith("wv:")) {
          try {
            JSONObject o = new JSONObject(message.substring(3));
            String u = o.optString("u");
            if ("media".equals(o.optString("t")) && u.startsWith("http") && !u.matches("(?i).*\\.(mpd|ts|m4s)$")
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

  private static String k(String url) {
    Uri u = Uri.parse(url);
    return u.getHost() + (u.getPath() == null ? "" : u.getPath());
  }

  // مدير تنزيل خاص: إيقاف واستئناف باستخدام Range، ودعم بث HLS بتجميع المقاطع
  static class Job {
    long id; String url, name, agent, referer, mime, uri, tag;
    boolean hls; int hlsDone; long hlsBytes;
    volatile long done, size = -1; volatile int status = 1, reason, turn;
  }
  private final Map<Long, Job> jobs = new java.util.concurrent.ConcurrentHashMap<>();
  private boolean loaded;

  private android.content.SharedPreferences store() { return cordova.getActivity().getSharedPreferences("downloads", Context.MODE_PRIVATE); }
  private File part(Job x) { return new File(cordova.getActivity().getExternalFilesDir(null), x.id + ".part"); }

  private synchronized void loadJobs() {
    if (loaded) return;
    loaded = true;
    try {
      JSONArray list = new JSONArray(store().getString("jobs", "[]"));
      for (int i = 0; i < list.length(); i++) {
        JSONObject o = list.getJSONObject(i); Job x = new Job();
        x.id = o.getLong("id"); x.url = o.getString("url"); x.name = o.getString("name");
        x.agent = o.optString("agent", null); x.referer = o.optString("referer", null); x.mime = o.optString("mime", null);
        x.uri = o.optString("uri", null); x.tag = o.optString("tag", null); x.size = o.optLong("size", -1);
        x.hls = o.optBoolean("hls", false);
        x.hlsDone = o.optInt("hlsDone", 0);
        x.hlsBytes = o.optLong("hlsBytes", 0);
        int s = o.getInt("status"); x.status = s == 8 || s == 16 ? s : 4; x.reason = o.optInt("reason");
        x.done = s == 8 ? x.size : part(x).length();
        if (x.hls && s != 8) { x.status = 4; x.done = Math.max(0, part(x).length()); }
        jobs.put(x.id, x);
      }
    } catch (JSONException ignored) {}
  }

  private JSONObject json(Job x) throws JSONException {
    return new JSONObject().put("id", x.id).put("url", x.url).put("name", x.name).put("agent", x.agent)
      .put("referer", x.referer).put("mime", x.mime).put("uri", x.uri).put("tag", x.tag).put("hls", x.hls)
      .put("hlsDone", x.hlsDone).put("hlsBytes", x.hlsBytes)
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
      cb.success(list); return;
    }
    if (action.equals("dlstart")) { download(a.getString(0), null, null, null, null); cb.success(); return; }
    Job x = jobs.get(a.getLong(0));
    if (x == null) { cb.error("missing"); return; }
    if (action.equals("dlopen")) {
      android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
      i.setDataAndType(Uri.parse(x.uri), x.mime);
      i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
      i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
      cordova.getActivity().startActivity(i);
    } else if (action.equals("dlpause") && x.status < 4) {
      x.turn++; x.status = 4;
    } else if (action.equals("dlresume") && x.status != 8) {
      start(x);
    } else if (action.equals("dlremove")) {
      x.turn++; jobs.remove(x.id); part(x).delete();
      if (x.uri != null) try { cordova.getActivity().getContentResolver().delete(Uri.parse(x.uri), null, null); } catch (Exception ignored) {}
    }
    saveJobs(); cb.success();
  }

  private static boolean isHls(String url) {
    String p = Uri.parse(url).getPath();
    return (p != null && p.toLowerCase().endsWith(".m3u8"));
  }

  private void download(String url, String agent, String disposition, String mime, String referer) {
    if (!url.startsWith("http")) return;
    loadJobs();
    for (Job old : jobs.values())
      if (old.url.equals(url) && old.status != 8 && old.status != 16) {
        cordova.getActivity().runOnUiThread(() ->
          android.widget.Toast.makeText(cordova.getActivity(), "الرابط ده بيتنزل بالفعل", android.widget.Toast.LENGTH_SHORT).show());
        return;
      }
    Job x = new Job();
    x.id = System.currentTimeMillis(); x.url = url; x.referer = referer;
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
      if (name.endsWith(".bin") && last != null && last.matches("(?i).+\\.(apk|xapk|apks|zip|rar|pdf|mp4|mkv|mp3|jpg|png)")) name = last;
      x.name = name;
      String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(name.lastIndexOf('.') + 1).toLowerCase());
      if (name.toLowerCase().endsWith(".apk")) type = "application/vnd.android.package-archive";
      x.mime = type != null ? type : mime != null ? mime : "application/octet-stream";
    }
    jobs.put(x.id, x);
    start(x); saveJobs();
  }

  private void start(Job x) {
    int turn = ++x.turn;
    x.status = 1; x.reason = 0;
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
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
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
        else if (code != 206) { if (code == 416) file.delete(); x.reason = code; throw new IOException(); }
        String tag = c.getHeaderField("ETag");
        x.tag
