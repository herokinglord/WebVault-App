package com.webvault;

import android.app.DownloadManager;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Environment;
import android.os.StrictMode;
import android.util.Base64;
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
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class Engine extends CordovaPlugin {
  static class Tab {
    WebView web;
    volatile String host = "";
    int blocked;
    boolean dashNotified;
    volatile String ytAudio = "";
    final Map<String, String> videos = Collections.synchronizedMap(new LinkedHashMap<>());
    final Map<String, String> videoLabels = Collections.synchronizedMap(new HashMap<>());
    final Map<String, String> videoAudio = Collections.synchronizedMap(new HashMap<>());
  }

  private final Map<Integer, Tab> tabs = new HashMap<>();
  private volatile Set<String> block = new HashSet<>(), third = new HashSet<>(), allow = new HashSet<>(), off = new HashSet<>();
  private volatile boolean enabled = true, obsEnabled = true;
  private CallbackContext events;
  private int current, top, bottom;
  private boolean visible, noImages;
  private View full;
  private android.widget.TextView videoButton;
  private android.widget.ProgressBar loading;
  private WebChromeClient.CustomViewCallback fullDone;
  private final AtomicLong nextId = new AtomicLong(System.currentTimeMillis());
  private static final Set<String> TLD2 = new HashSet<>(Arrays.asList("co.uk","org.uk","ac.uk","gov.uk","me.uk","net.uk","com.eg","com.sa","com.ae","com.kw","com.qa","com.bh","com.om","com.jo","com.lb","com.sy","com.iq","co.jp","ne.jp","or.jp","com.au","net.au","org.au","com.br","com.mx","com.ar","com.tr","com.cn","net.cn","org.cn","com.hk","com.tw","com.sg","com.my","com.pk","com.ng","co.za","co.in","net.in","org.in","co.id","co.kr","com.ph","com.vn","com.ua","com.pl","com.ru","com.es","com.fr","com.de","com.it","com.nl","com.be","com.ch","com.at","com.se","com.no","com.dk","com.fi","com.pt","com.gr","com.ro","com.bg","com.hu","com.cz","com.sk","com.hr","com.rs","com.ba","com.mk","com.al","com.cy","com.mt","com.is","com.ie"));

  private static final String CAPTURE_JS =
    "(function(){if(window.__wvCap)return;window.__wvCap=1;"
    + "var P=window.prompt;"
    + "function send(t,u,q,a){try{P.call(window,'__wv_media__:'+JSON.stringify({t:t,u:u?String(u):'',q:q||'',a:a?String(a):''}));}catch(e){}}"
    + "function isM(u){return typeof u==='string'&&/(\\.m3u8|\\.mp4|\\.webm|\\.m4v|\\.mov|videoplayback|\\/video\\/tos\\/|mime_type=video_mp4|playwm|play_addr)(\\?|#|$)/i.test(u);}"
    + "function normYt(u){return String(u||'').replace(/([?&])(range|rn|rbuf|ump|srfvp)=[^&]*/ig,'$1').replace(/\\?&+/g,'?').replace(/&&+/g,'&').replace(/[?&]$/,'');}"
    + "function isYtA(u){u=String(u||'').toLowerCase();return u.indexOf('googlevideo.com')>=0&&(u.indexOf('mime=audio')>=0||/[?&]itag=(140|139|251|250|249|171|172|233|234)(&|$)/.test(u));}"
    + "function itagOf(u){var m=String(u||'').match(/(?:[?&]|%26)itag=(\\d+)/i);return m?m[1]:'';}"
    + "function scanYouTube(){try{"
    + "var pr=window.ytInitialPlayerResponse;"
    + "if(!pr){var els=document.querySelectorAll('#movie_player,#shorts-player,ytd-player');for(var k=0;k<els.length;k++){try{if(els[k].getPlayerResponse){var r=els[k].getPlayerResponse();if(r&&r.streamingData){pr=r;break;}}}catch(e){}}}"
    + "var qmap={};"
    + "if(pr&&pr.streamingData){var sd=pr.streamingData;(sd.formats||[]).concat(sd.adaptiveFormats||[]).forEach(function(f){if(f&&f.itag){qmap[String(f.itag)]=f.qualityLabel||(f.height?f.height+'p':'')||'';}});}"
    + "var entries=[];try{if(window.performance&&performance.getEntriesByType)entries=performance.getEntriesByType('resource');}catch(e){}"
    + "var auds=[],vids=[],seen={};"
    + "entries.forEach(function(r){var u=r&&r.name;if(!u||u.indexOf('googlevideo.com')<0||u.indexOf('videoplayback')<0)return;var b=normYt(u);if(seen[b])return;seen[b]=1;if(isYtA(b))auds.push(b);else vids.push(b);});"
    + "var bestAud=auds.length?auds[0]:'';"
    + "vids.forEach(function(u){var it=itagOf(u);var lbl=qmap[it]||('YouTube '+(it||'فيديو'));var full=lbl+(bestAud?' (فيديو+صوت)':' (فيديو)');send('media',u,full,bestAud);});"
    + "if(bestAud&&!vids.length)send('media',bestAud,'YouTube صوت','');"
    + "}catch(e){}}"
    + "function scanTikTok(){try{"
    + "var BS=String.fromCharCode(92);"
    + "var txt=(document.documentElement.innerHTML||'').split(BS+'u002F').join('/').split(BS+'/').join('/');"
    + "var re=/https:\\/\\/[^\"'\\s<>\\\\]+(?:tiktokcdn\\.com|tiktokv\\.com|byteoversea\\.com|ibytedtos\\.com|musical\\.ly)[^\"'\\s<>\\\\]*/g;"
    + "var m,seen={};"
    + "while((m=re.exec(txt))){var u=m[0].replace(/&amp;/g,'&');"
    + "if(/(\\/video\\/tos\\/|video_mp4|playwm|play_addr|mime_type=video)/i.test(u)&&!seen[u]){seen[u]=1;send('media',u,'TikTok','');}}"
    + "document.querySelectorAll('video, video source').forEach(function(v){var u=v.currentSrc||v.src||v.getAttribute('src');if(u&&/^https?:/i.test(u)&&!seen[u]){seen[u]=1;send('media',u,'TikTok','');}});"
    + "}catch(e){}}"
    + "function scanDom(){try{"
    + "document.querySelectorAll('video, source').forEach(function(v){var u=v.currentSrc||v.src||v.getAttribute('src');if(u&&/^https?:/i.test(u)&&isM(u)){if(u.indexOf('googlevideo.com')>=0){if(/mime=audio|itag=(140|139|251|250|249)/i.test(u))return;u=normYt(u);}send('media',u,'','');});}"
    + "if(window.performance&&performance.getEntriesByType){performance.getEntriesByType('resource').forEach(function(r){var u=r.name;if(u&&isM(u)){if(u.indexOf('googlevideo.com')>=0)return;send('media',u,'','');}});}"
    + "}catch(e){}}"
    + "function scanAll(){var h=location.hostname||'';"
    + "if(/youtube\\.com|youtu\\.be|youtube-nocookie\\.com/i.test(h))scanYouTube();"
    + "if(/tiktok\\.com/i.test(h))scanTikTok();"
    + "scanDom();}"
    + "window.addEventListener('load',scanAll);setInterval(scanAll,3000);"
    + "var f=window.fetch;if(f){window.fetch=function(input,init){var u=typeof input==='string'?input:(input&&input.url)||'';var p=f.apply(this,arguments);try{p.then(function(r){try{var c=(r.headers.get('content-type')||'').toLowerCase();if(/mpegurl|video\\//.test(c)||isM(u)){if(u.indexOf('googlevideo.com')<0)send('media',u,'','');}}catch(e){}});}catch(e){}return p;};}"
    + "var X=XMLHttpRequest.prototype.open;XMLHttpRequest.prototype.open=function(m,u){try{var s=this;if(isM(u)&&String(u).indexOf('googlevideo.com')<0)send('media',u,'','');s.addEventListener('load',function(){try{var c=(s.getResponseHeader('content-type')||'').toLowerCase();if(/mpegurl|video\\//.test(c)&&String(u).indexOf('googlevideo.com')<0)return send('media',u,'','');if((s.responseType==''||s.responseType==='text')&&typeof s.responseText==='string'&&s.responseText.indexOf('#EXTM3U')===0&&String(u).indexOf('googlevideo.com')<0)send('media',u,'','');}catch(e){}});}catch(e){}return X.apply(this,arguments);};"
    + "scanAll();"
    + "})();";

  private static final String OBS_JS =
    "(function(){if(window.__wvObs)return;window.__wvObs=1;"
    + "var KEY=/(1xbet|melbet|linebet|mostbet|betwinner|vip200|adsterra|propellerads|popads|exoclick|mgid|taboola|outbrain|cazino|casino|مراهنات|كازينو|فاندة|بونص)/i;"
    + "function hideAds(){try{"
    + "var st=document.getElementById('__wv_ad_css');"
    + "if(!st){st=document.createElement('style');st.id='__wv_ad_css';"
    + "st.textContent='a[href*=\"1xbet\"],a[href*=\"melbet\"],a[href*=\"linebet\"],a[href*=\"mostbet\"],a[href*=\"betwinner\"],a[href*=\"vip200\"],img[src*=\"1xbet\"],img[src*=\"vip200\"],iframe[src*=\"1xbet\"],iframe[src*=\"vip200\"],[id*=\"advert\"],[class*=\"advert\"],[id*=\"adsbygoogle\"],[class*=\"adsbygoogle\"],ins.adsbygoogle{display:none!important;visibility:hidden!important;height:0!important;width:0!important;overflow:hidden!important}';"
    + "(document.head||document.documentElement).appendChild(st);}"
    + "document.querySelectorAll('a').forEach(function(a){"
    + "var t=(a.innerText||'')+' '+(a.getAttribute('href')||'');"
    + "var im=a.querySelectorAll('img,iframe');for(var i=0;i<im.length;i++)t+=' '+(im[i].src||'')+' '+(im[i].alt||'');"
    + "if(KEY.test(t)){a.style.setProperty('display','none','important');"
    + "var p=a.closest('div,section,aside,header,footer,li');"
    + "if(p&&p!==document.body){var r=p.getBoundingClientRect();if(r.width>window.innerWidth*0.4||r.height>80)p.style.setProperty('display','none','important');}}});"
    + "document.querySelectorAll('img,iframe,ins,div,section').forEach(function(el){"
    + "var s=(el.getAttribute('src')||'')+' '+(el.getAttribute('data-src')||'')+' '+(el.getAttribute('alt')||'')+' '+(typeof el.className==='string'?el.className:'');"
    + "if(KEY.test(s))el.style.setProperty('display','none','important');});"
    + "document.querySelectorAll('body *').forEach(function(el){"
    + "var cs=getComputedStyle(el);if(cs.position!=='fixed'&&cs.position!=='sticky')return;"
    + "var r=el.getBoundingClientRect();if(r.height<10||r.width<10)return;if(el.querySelector('video,input'))return;"
    + "if(el.matches('nav,header,footer')||el.querySelector('nav,header,footer'))return;"
    + "var txt=(el.innerText||'')+' ';"
    + "var hasAd=!!el.querySelector('a[href*=\"1xbet\"],a[href*=\"bet\"],img[src*=\"1xbet\"],iframe[src*=\"bet\"]');"
    + "if(KEY.test(txt)||hasAd)el.style.setProperty('display','none','important');});"
    + "}catch(e){}}"
    + "function run(){hideAds();}"
    + "try{var mo=new MutationObserver(function(){requestAnimationFrame(run);});mo.observe(document.documentElement,{childList:true,subtree:true,attributes:true});}catch(e){}"
    + "window.addEventListener('load',run);setInterval(run,3000);run();"
    + "})();";

  private void toast(String m) { cordova.getActivity().runOnUiThread(() -> android.widget.Toast.makeText(cordova.getActivity(), m, android.widget.Toast.LENGTH_SHORT).show()); }

  private static boolean isAdHost(String h) {
    if (h == null) return false;
    String lh = h.toLowerCase(Locale.US);
    return lh.matches(".*(1xbet|melbet|linebet|mostbet|betwinner|vip200|adsterra|propellerads|popads|popcash|onclickads|exoclick|juicyads|trafficjunky|mgid|taboola|outbrain|revcontent|bidvertiser|adcash|clickadu|hilltopads).*");
  }

  private static boolean isAdUrl(String u) {
    if (u == null) return false;
    String l = u.toLowerCase(Locale.US);
    return l.matches(".*(1xbet|melbet|linebet|mostbet|betwinner|vip200|adsterra|propellerads|popads|exoclick|mgid|taboola|outbrain).*");
  }

  private static String cleanMediaUrl(String u) {
    if (u == null) return null;
    String low = u.toLowerCase(Locale.US);
    if (low.contains("googlevideo.com")) {
      u = u.replaceAll("(?i)([?&])(range|rn|rbuf|ump|srfvp)=[^&]*", "$1");
      u = u.replaceAll("\\?&+", "?").replaceAll("&&+", "&").replaceAll("[?&]$", "");
    }
    if (low.contains("tiktok") || low.contains("byteoversea") || low.contains("ibytedtos") || low.contains("musical.ly") || low.contains("tiktokcdn") || low.contains("tiktokv")) {
      u = u.replace("playwm", "play");
      u = u.replace("watermark=1", "watermark=0");
    }
    return u;
  }

  private static boolean isYtAudioUrl(String url) {
    if (url == null) return false;
    String low = url.toLowerCase(Locale.US);
    return low.contains("googlevideo.com") && (low.contains("mime=audio") || low.matches(".*[?&]itag=(140|139|251|250|249|171|172|233|234)(&|$).*"));
  }

  private static boolean isYtVideoUrl(String url) {
    if (url == null) return false;
    String low = url.toLowerCase(Locale.US);
    return low.contains("googlevideo.com") && (low.contains("mime=video") || low.matches(".*[?&]itag=(18|22|37|38|43|44|45|46|133|134|135|136|137|138|160|212|264|298|299|303|308|315|313|302|300|301|309|310|311|312|314|316)(&|$).*"));
  }

  private static boolean isTikTokUrl(String url) {
    if (url == null) return false;
    String low = url.toLowerCase(Locale.US);
    return (low.contains("tiktok") || low.contains("byteoversea") || low.contains("musical.ly") || low.contains("ibytedtos") || low.contains("tiktokv") || low.contains("tiktokcdn"))
      && (low.contains("/video/tos/") || low.contains("mime_type=video") || low.contains("play_addr") || low.contains("playwm") || low.contains(".mp4"));
  }

  private static String itagLabel(String url) {
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(?:[?&]|%26)itag=(\\d+)").matcher(url == null ? "" : url);
    String it = m.find() ? m.group(1) : "";
    switch (it) {
      case "18": return "YouTube 360p";
      case "22": return "YouTube 720p";
      case "37": return "YouTube 1080p";
      case "38": return "YouTube 4K";
      case "134": return "YouTube 360p";
      case "135": return "YouTube 480p";
      case "136": return "YouTube 720p";
      case "137": return "YouTube 1080p";
      case "138": return "YouTube 4K";
      case "160": return "YouTube 144p";
      case "140": return "YouTube صوت 128k";
      case "139": return "YouTube صوت 48k";
      case "251": return "YouTube صوت 160k";
      case "250": return "YouTube صوت 70k";
      case "249": return "YouTube صوت 50k";
      default: return "";
    }
  }

  private static String labelFromUrl(String url, String pageHost) {
    String low = url == null ? "" : url.toLowerCase(Locale.US);
    if (low.contains("tiktok") || low.contains("byteoversea") || low.contains("musical.ly") || low.contains("ibytedtos") || low.contains("tiktokcdn") || low.contains("tiktokv")) return "TikTok";
    if (low.contains("googlevideo") || low.contains("youtube")) {
      if (isYtAudioUrl(url)) return "YouTube صوت";
      String il = itagLabel(url);
      if (!il.isEmpty()) return il;
      return "YouTube فيديو";
    }
    java.util.regex.Matcher q = java.util.regex.Pattern.compile("(?i)(?<![0-9])(2160|1440|1080|720|480|360|240|144)p").matcher(url);
    if (q.find()) return q.group(1) + "p";
    if (isHls(url)) return "HLS";
    return "فيديو";
  }

  @Override public boolean execute(String action, JSONArray a, CallbackContext cb) throws JSONException {
    if (action.equals("bytes")) { long n = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid()); cb.success(String.valueOf(n)); return true; }
    if (action.equals("listen")) { events = cb; cordova.getThreadPool().execute(this::loadRules); return true; }
    if (action.equals("update")) { JSONArray urls = a.getJSONArray(0); cordova.getThreadPool().execute(() -> update(urls, cb)); return true; }
    if (action.equals("obs")) { obsEnabled = a.getBoolean(0); cb.success(); return true; }
    if (action.equals("protect")) { enabled = a.getBoolean(0); Set<String> s = new HashSet<>(); JSONArray h = a.getJSONArray(1); for (int i = 0; i < h.length(); i++) s.add(h.getString(i)); off = s; cb.success(); return true; }

    if (action.equals("aipost")) {
      final String url, body, method;
      final JSONObject headersObj;
      try {
        JSONObject req = new JSONObject(a.getString(0));
        url = req.getString("url");
        body = req.optString("body", "");
        method = req.optString("method", "POST").toUpperCase(Locale.US);
        headersObj = req.optJSONObject("headers");
      } catch (JSONException e) { cb.error(e.getMessage()); return true; }
      cordova.getThreadPool().execute(() -> {
        HttpURLConnection c = null;
        try {
          c = (HttpURLConnection) new URL(url).openConnection();
          c.setRequestMethod(method);
          c.setConnectTimeout(30000);
          c.setReadTimeout(120000);
          c.setRequestProperty("Accept", "application/json");
          if (headersObj != null) {
            java.util.Iterator<String> it = headersObj.keys();
            while (it.hasNext()) { String k = it.next(); c.setRequestProperty(k, headersObj.optString(k)); }
          }
          if (!"GET".equals(method) && !body.isEmpty()) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] data = body.getBytes("UTF-8");
            c.setRequestProperty("Content-Length", String.valueOf(data.length));
            try (OutputStream out = c.getOutputStream()) { out.write(data); }
          }
          int code = c.getResponseCode();
          InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
          ByteArrayOutputStream resp = new ByteArrayOutputStream();
          if (in != null) {
            try (InputStream s = in) {
              byte[] buf = new byte[8192];
              for (int n; (n = s.read(buf)) > 0; ) resp.write(buf, 0, n);
            }
          }
          JSONObject result = new JSONObject();
          result.put("status", code);
          result.put("body", resp.toString("UTF-8"));
          cb.success(result);
        } catch (Exception e) {
          cb.error(String.valueOf(e.getMessage()));
        } finally {
          if (c != null) c.disconnect();
        }
      });
      return true;
    }

    if (action.startsWith("pw")) { cordova.getThreadPool().execute(() -> { try { vaultAction(action, a, cb); } catch (Exception e) { cb.error(String.valueOf(e.getMessage())); } }); return true; }
    if (action.equals("edgewait")) { edgeCb = cb; return true; }
    if (action.startsWith("flt")) { cordova.getThreadPool().execute(() -> { try { filterAction(action, a, cb); } catch (Exception e) { cb.error(String.valueOf(e.getMessage())); } }); return true; }
    if (action.startsWith("dl") || action.equals("downloads")) { cordova.getThreadPool().execute(() -> { try { downloadAction(action, a, cb); } catch (Exception e) { cb.error(String.valueOf(e.getMessage())); } }); return true; }
    cordova.getActivity().runOnUiThread(() -> { try { ui(action, a); cb.success(); } catch (Exception e) { cb.error(String.valueOf(e.getMessage())); } });
    return true;
  }

  private void ui(String action, JSONArray a) throws JSONException {
    Tab t = tabs.get(current);
    switch (action) {
      case "show": current = a.getInt(0); top = a.getInt(2); bottom = a.getInt(3); visible = true; t = tabs.get(current); if (t == null) { t = create(current); tabs.put(current, t); t.web.loadUrl(a.getString(1)); } break;
      case "load": if (t != null) t.web.loadUrl(a.getString(0)); break;
      case "back": if (t != null && t.web.canGoBack()) t.web.goBack(); else emit("home", current, "", 0); break;
      case "forward": if (t != null) t.web.goForward(); break;
      case "reload": if (t != null) t.web.reload(); break;
      case "hide": visible = false; break;
      case "images": noImages = a.getBoolean(0); for (Tab x : tabs.values()) x.web.getSettings().setBlockNetworkImage(noImages); break;
      case "close": Tab c = tabs.remove(a.getInt(0)); if (c != null) { ((ViewGroup) c.web.getParent()).removeView(c.web); c.web.destroy(); } break;
      case "clear":
        try { CookieManager cm = CookieManager.getInstance(); cm.removeAllCookies(null); cm.removeSessionCookies(null); cm.flush(); WebStorage.getInstance().deleteAllData(); WebViewDatabase db = WebViewDatabase.getInstance(cordova.getActivity()); db.clearFormData(); db.clearHttpAuthUsernamePassword(); db.clearUsernamePassword(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
        for (Tab x : tabs.values()) { x.web.clearCache(true); x.web.clearHistory(); x.web.clearFormData(); x.web.clearSslPreferences(); }
        break;
    }
    float d = cordova.getActivity().getResources().getDisplayMetrics().density; Tab now = tabs.get(current);
    showProgress(visible && now != null ? now.web.getProgress() : 100); showVideoButton();
    for (Map.Entry<Integer, Tab> e : tabs.entrySet()) {
      WebView w = e.getValue().web; boolean on = visible && e.getKey() == current;
      FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) w.getLayoutParams();
      p.topMargin = (int) (top * d); p.bottomMargin = (int) (bottom * d); w.setLayoutParams(p);
      w.setVisibility(on ? View.VISIBLE : View.GONE); if (on) { w.onResume(); w.requestFocus(); } else w.onPause();
    }
  }

  private volatile CallbackContext edgeCb;

  private Tab create(int id) {
    Tab t = new Tab(); WebView w = t.web = new WebView(cordova.getActivity()); WebSettings s = w.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
    s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false); s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setGeolocationEnabled(false);
    s.setSupportMultipleWindows(true); s.setBlockNetworkImage(noImages);
    if (android.os.Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(true);
    s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    WebView.setWebContentsDebuggingEnabled(false);
    CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
    w.addJavascriptInterface(new Bridge(), "WVaultBridge");

    // سحب لأسفل من أعلى الصفحة لتحديثها
    final float[] pull = {0, 0, 0}; // x, y, armed
    final float dp = cordova.getActivity().getResources().getDisplayMetrics().density;
    w.setOnTouchListener((v, e) -> {
      switch (e.getActionMasked()) {
        case android.view.MotionEvent.ACTION_DOWN:
          pull[0] = e.getX(); pull[1] = e.getY();
          pull[2] = w.getScrollY() == 0 && e.getY() < w.getHeight() * 0.3f ? 1 : 0;
          break;
        case android.view.MotionEvent.ACTION_POINTER_DOWN:
        case android.view.MotionEvent.ACTION_CANCEL:
          pull[2] = 0;
          break;
        case android.view.MotionEvent.ACTION_UP:
          float dx = Math.abs(e.getX() - pull[0]), dy = e.getY() - pull[1];
          if (pull[2] == 1 && w.getScrollY() == 0 && dy > 140 * dp && dy > dx * 2) { toast("جاري التحديث…"); w.reload(); }
          pull[2] = 0;
          // سحب من حافة اليمين للشمال يفتح الشريط الجانبي
          float back = pull[0] - e.getX();
          if (edgeCb != null && pull[0] > w.getWidth() - 36 * dp && back > 80 * dp && back > Math.abs(dy) * 2) { edgeCb.success(); edgeCb = null; }
          break;
      }
      return false;
    });

    w.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        String path = r.getUrl().getPath(), from = r.getUrl().getHost(), full = r.getUrl().toString();
        String lowFull = full == null ? "" : full.toLowerCase(Locale.US);
        String lowPath = path == null ? "" : path.toLowerCase(Locale.US);
        boolean mediaPath = lowPath.matches(".*\\.(mp4|webm|m4v|mov|m3u8)$") || lowFull.contains(".mp4?") || lowFull.contains(".m3u8?");
        boolean ytAudioReq = isYtAudioUrl(full);
        boolean ytVideoReq = isYtVideoUrl(full);
        boolean tiktokVideo = isTikTokUrl(full);

        if ((mediaPath || ytAudioReq || ytVideoReq || tiktokVideo) && from != null && !matches(block, from) && !matches(third, from) && !isAdUrl(full)) {
          String cleanU = cleanMediaUrl(full);
          if (cleanU != null && cleanU.startsWith("http") && t.videos.size() < 100) {
            String key = k(cleanU);
            if (ytAudioReq) {
              t.ytAudio = cleanU;
              boolean isNew = t.videos.put(key, cleanU) == null;
              if (!t.videoLabels.containsKey(key)) t.videoLabels.put(key, "YouTube صوت");
              if (isNew) v.post(() -> showVideoButton());
            } else {
              boolean isNew = t.videos.put(key, cleanU) == null;
              if (!t.videoLabels.containsKey(key)) {
                String lbl = labelFromUrl(cleanU, t.host);
                if (!t.ytAudio.isEmpty() && !lbl.contains("صوت") && !lbl.equals("YouTube صوت")) {
                  t.videoAudio.put(key, t.ytAudio);
                  lbl += " + صوت";
                }
                t.videoLabels.put(key, lbl);
              } else if (!t.ytAudio.isEmpty() && !t.videoAudio.containsKey(key)) {
                String lbl = t.videoLabels.get(key);
                if (lbl != null && !lbl.contains("صوت")) {
                  t.videoAudio.put(key, t.ytAudio);
                  t.videoLabels.put(key, lbl + " + صوت");
                }
              }
              if (isNew) v.post(() -> showVideoButton());
            }
          }
        }

        if (!enabled || r.isForMainFrame() || matches(off, t.host)) return null;
        String h = r.getUrl().getHost();
        if (h == null) return null;
        if (matches(allow, h)) return null;
        if (isAdHost(h) || isAdUrl(full) || (AdBlock.ready ? AdBlock.check(full, "https://" + t.host + "/", kind(r)) : matches(block, h) || (matches(third, h) && !site(h).equals(site(t.host))))) {
          v.post(() -> emit("blocked", id, "", ++t.blocked));
          return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
        }
        return null;
      }

      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        String sc = r.getUrl().getScheme(); if (!("http".equals(sc) || "https".equals(sc))) return true;
        String h = r.getUrl().getHost();
        String full = r.getUrl().toString();
        if (!enabled || !r.isForMainFrame() || h == null || t.host.isEmpty() || matches(off, t.host) || matches(allow, h) || site(h).equals(site(t.host))) return false;
        boolean bad = isAdHost(h) || isAdUrl(full) || listBlocksPage(full, h, t.host);
        if (bad) { emit("blocked", id, "", ++t.blocked); toast("اتحجب: " + h); return true; }
        return false;
      }

      @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap f) {
        String h = Uri.parse(url).getHost(); t.host = h == null ? "" : h; t.blocked = 0; t.dashNotified = false;
        t.videos.clear(); t.videoLabels.clear(); t.videoAudio.clear(); t.ytAudio = "";
        showVideoButton(); emit("page", id, url, 0);
      }
      @Override public void onPageFinished(WebView v, String url) { autofill(v, url); v.evaluateJavascript(CAPTURE_JS, null); if (enabled && obsEnabled && !matches(off, t.host)) v.evaluateJavascript(OBS_JS, null); }
      @Override public void onLoadResource(WebView v, String url) {}
      @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) { emit("page", id, url, t.blocked); v.post(() -> showVideoButton()); }
    });

    w.setWebChromeClient(new WebChromeClient() {
      @Override public void onProgressChanged(WebView v, int p) { if (id == current) showProgress(p); }
      @Override public boolean onJsPrompt(WebView v, String url, String message, String def, JsPromptResult res) {
        if (message != null && message.startsWith("__wv_pw__:")) { res.confirm(""); offerSave(url, message.substring(10)); return true; }
        String pre = "__wv_media__:";
        if (message != null && message.startsWith(pre)) {
          try {
            JSONObject o = new JSONObject(message.substring(pre.length()));
            String u = cleanMediaUrl(o.optString("u"));
            String q = o.optString("q", "");
            String audio = cleanMediaUrl(o.optString("a", ""));
            if ("media".equals(o.optString("t")) && u != null && u.startsWith("http")) {
              if (u.matches("(?i).*\\.mpd(\\?|#|$)")) {
                if (!t.dashNotified) { t.dashNotified = true; toast("بث DASH غير مدعوم حالياً"); }
              } else if (!u.matches("(?i).*\\.(ts|m4s)(\\?|#|$)") && !isAdUrl(u) && t.videos.size() < 100) {
                String key = k(u);
                boolean isNew = t.videos.put(key, u) == null;
                if (q != null && !q.isEmpty()) t.videoLabels.put(key, q);
                else if (!t.videoLabels.containsKey(key)) t.videoLabels.put(key, labelFromUrl(u, t.host));
                if (audio != null && !audio.isEmpty() && audio.startsWith("http")) {
                  t.ytAudio = audio;
                  t.videoAudio.put(key, audio);
                  String lbl = t.videoLabels.get(key);
                  if (lbl != null && !lbl.contains("صوت")) t.videoLabels.put(key, lbl + " + صوت");
                } else if (!t.ytAudio.isEmpty() && !isYtAudioUrl(u) && !t.videoAudio.containsKey(key)) {
                  String lbl = t.videoLabels.get(key);
                  if (lbl != null && !lbl.contains("صوت")) {
                    t.videoAudio.put(key, t.ytAudio);
                    t.videoLabels.put(key, lbl + " + صوت");
                  }
                }
                if (isNew) showVideoButton();
              }
            }
          } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
          res.confirm(""); return true;
        }
        return false;
      }
      // الرابط المطلوب في نافذة جديدة (window.open / target=_blank) يتفتح في نفس التبويب
      @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, android.os.Message msg) {
        if (!gesture) { toast("اتمنعت نافذة بتفتح من غير ضغطة"); return false; }
        // رابط عادي: افتحه مباشرة
        WebView.HitTestResult hit = v.getHitTestResult(); String link = hit.getExtra(), here = v.getUrl();
        if (hit.getType() == WebView.HitTestResult.SRC_ANCHOR_TYPE && link != null && link.startsWith("http")
            && (here == null || !link.split("#")[0].equals(here.split("#")[0]))) { openPopup(t, id, Uri.parse(link)); return false; }
        showPopup(t, msg);
        return true;
      }
      @Override public void onShowCustomView(View view, CustomViewCallback done) {
        if (full != null) { done.onCustomViewHidden(); return; }
        FrameLayout box = new VideoTouch(view); full = box;
        videoBar(box, "↻ تدوير", (Runnable) this::rotate, "🎚 الجودة", (Runnable) () -> { hideFull(); openPlayer(t); }); fullDone = done; view.setBackgroundColor(0xFF000000); view.setKeepScreenOn(true);
        ((ViewGroup) cordova.getActivity().getWindow().getDecorView()).addView(box, new FrameLayout.LayoutParams(-1, -1));
        cordova.getActivity().setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        view.setFocusableInTouchMode(true); view.requestFocus();
        view.setOnKeyListener((vv, key, e) -> { if (key != KeyEvent.KEYCODE_BACK) return false; if (e.getAction() == KeyEvent.ACTION_UP) hideFull(); return true; });
      }
      private void rotate() { Engine.this.rotate(); }
      @Override public void onHideCustomView() { hideFull(); }
    });

    w.setDownloadListener((url, agent, disposition, mime, len) -> download(url, agent, disposition, mime, w.getUrl(), w));
    w.setOnKeyListener((v, key, e) -> {
      if (key != KeyEvent.KEYCODE_BACK) return false;
      if (e.getAction() == KeyEvent.ACTION_UP) { if (full != null) hideFull(); else if (w.canGoBack()) w.goBack(); else emit("home", id, "", 0); }
      return true;
    });
    ((ViewGroup) webView.getView().getParent()).addView(w, new FrameLayout.LayoutParams(-1, -1));
    return t;
  }

  // سحب رأسي على الفيديو: الشمال للإضاءة واليمين للصوت (اللمسة العادية بتوصل للمشغل)
  private class VideoTouch extends FrameLayout {
    private final android.widget.TextView label;
    private final android.media.AudioManager audio;
    private float x0, y0, start;
    private boolean drag;
    private final Runnable hide;

    VideoTouch(View video) {
      super(cordova.getActivity());
      addView(video, new FrameLayout.LayoutParams(-1, -1));
      label = new android.widget.TextView(cordova.getActivity());
      label.setTextColor(0xFFFFFFFF); label.setTextSize(22); label.setBackgroundColor(0xAA000000); label.setPadding(40, 24, 40, 24);
      label.setVisibility(GONE); hide = () -> label.setVisibility(GONE);
      addView(label, new FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER));
      audio = (android.media.AudioManager) cordova.getActivity().getSystemService(Context.AUDIO_SERVICE);
    }

    private boolean left() { return x0 < getWidth() / 2f; }

    @Override public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
      if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { x0 = e.getX(); y0 = e.getY(); drag = false; return false; }
      if (e.getActionMasked() != android.view.MotionEvent.ACTION_MOVE) return false;
      float dy = Math.abs(e.getY() - y0), dp = getResources().getDisplayMetrics().density;
      if (y0 < 40 * dp || dy < 24 * dp || dy < Math.abs(e.getX() - x0) * 2) return false;
      drag = true; y0 = e.getY();
      if (left()) {
        float now = cordova.getActivity().getWindow().getAttributes().screenBrightness;
        start = now < 0 ? 0.5f : now;
      } else start = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) / (float) audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
      return true;
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
      if (!drag) return true;
      if (e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
        float v = Math.max(0f, Math.min(1f, start + (y0 - e.getY()) / (getHeight() * 0.8f)));
        if (left()) brightness(Math.max(0.01f, v));
        else audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(v * audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)), 0);
        label.setText((left() ? "☀ " : "🔊 ") + Math.round(v * 100) + "%");
        label.setVisibility(VISIBLE); removeCallbacks(hide); postDelayed(hide, 900);
      }
      return true;
    }
  }

  private void brightness(float value) {
    android.view.WindowManager.LayoutParams lp = cordova.getActivity().getWindow().getAttributes();
    lp.screenBrightness = value; cordova.getActivity().getWindow().setAttributes(lp);
  }

  private void rotate() {
    boolean wide = cordova.getActivity().getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    cordova.getActivity().setRequestedOrientation(wide ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
  }

  private void videoBar(FrameLayout box, Object... items) {
    android.widget.LinearLayout bar = new android.widget.LinearLayout(cordova.getActivity());
    for (int i = 0; i < items.length; i += 2) {
      android.widget.TextView b = new android.widget.TextView(cordova.getActivity());
      b.setText((String) items[i]); b.setTextColor(0xFFFFFFFF); b.setBackgroundColor(0x88000000); b.setPadding(30, 20, 30, 20);
      Runnable action = (Runnable) items[i + 1]; b.setOnClickListener(v -> action.run()); bar.addView(b);
    }
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP | android.view.Gravity.LEFT);
    lp.setMargins(20, 90, 0, 0); box.addView(bar, lp);
  }

  // مشغل داخلي (ExoPlayer) للرابط اللي التطبيق لقطه، وفيه اختيار الجودة
  private void openPlayer(Tab t) {
    String url = null;
    synchronized (t.videos) {
      for (String u : t.videos.values()) { if (url == null) url = u; if (u.contains(".m3u8")) { url = u; break; } }
    }
    if (url == null) { toast("لسه ما اتلقطش رابط للفيديو، شغّله الأول"); return; }
    Map<String, String> headers = new HashMap<>();
    if (t.web.getUrl() != null) headers.put("Referer", t.web.getUrl());
    String cookie = android.webkit.CookieManager.getInstance().getCookie(url);
    if (cookie != null) headers.put("Cookie", cookie);
    Context c = cordova.getActivity();
    androidx.media3.datasource.DefaultHttpDataSource.Factory http = new androidx.media3.datasource.DefaultHttpDataSource.Factory()
      .setUserAgent(t.web.getSettings().getUserAgentString()).setDefaultRequestProperties(headers).setAllowCrossProtocolRedirects(true);
    androidx.media3.exoplayer.ExoPlayer player = new androidx.media3.exoplayer.ExoPlayer.Builder(c)
      .setMediaSourceFactory(new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(c).setDataSourceFactory(http)).build();
    androidx.media3.ui.PlayerView view = new androidx.media3.ui.PlayerView(c);
    view.setPlayer(player); view.setKeepScreenOn(true);
    final android.app.Dialog d = new android.app.Dialog(c, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen);
    VideoTouch box = new VideoTouch(view);
    videoBar(box, "🎚 الجودة", (Runnable) () -> new androidx.media3.ui.TrackSelectionDialogBuilder(c, "الجودة", player, androidx.media3.common.C.TRACK_TYPE_VIDEO).build().show(),
      "↻ تدوير", (Runnable) this::rotate,
      "⛶ ملء", (Runnable) () -> view.setResizeMode(view.getResizeMode() == 0 ? androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM : 0));
    d.setContentView(box);
    d.setOnDismissListener(x -> { player.release(); brightness(-1f); cordova.getActivity().setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); t.web.onResume(); });
    player.addListener(new androidx.media3.common.Player.Listener() {
      @Override public void onPlayerError(androidx.media3.common.PlaybackException e) { toast("المشغل الداخلي ماقدرش يشغل الرابط: " + e.getErrorCodeName()); }
    });
    t.web.onPause(); d.show();
    player.setMediaItem(androidx.media3.common.MediaItem.fromUri(url)); player.prepare(); player.play();
  }

  // ===== خزنة كلمات المرور (AES-GCM بمفتاح في Android Keystore) =====
  private CallbackContext unlockCb;
  private long unlockedAt;

  private javax.crypto.SecretKey vaultKey() throws Exception {
    java.security.KeyStore ks = java.security.KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
    if (!ks.containsAlias("wv_vault")) {
      javax.crypto.KeyGenerator g = javax.crypto.KeyGenerator.getInstance("AES", "AndroidKeyStore");
      g.init(new android.security.keystore.KeyGenParameterSpec.Builder("wv_vault", 3).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
      g.generateKey();
    }
    return (javax.crypto.SecretKey) ks.getKey("wv_vault", null);
  }

  private android.content.SharedPreferences vaultPrefs() { return cordova.getContext().getSharedPreferences("vault", Context.MODE_PRIVATE); }

  private synchronized JSONArray vault() throws Exception {
    String data = vaultPrefs().getString("data", null);
    if (data == null) return new JSONArray();
    String[] p = data.split(":");
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.DECRYPT_MODE, vaultKey(), new javax.crypto.spec.GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
    return new JSONArray(new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), "UTF-8"));
  }

  private synchronized void saveVault(JSONArray list) throws Exception {
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, vaultKey());
    byte[] out = c.doFinal(list.toString().getBytes("UTF-8"));
    vaultPrefs().edit().putString("data", Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(out, Base64.NO_WRAP)).apply();
  }

  private static String bare(String url) { String h = url == null ? null : Uri.parse(url).getHost(); return h == null ? "" : h.replaceFirst("^www\\.", ""); }

  private synchronized void putLogin(String url, String user, String pass) throws Exception {
    JSONArray list = vault(); String h = bare(url);
    for (int i = 0; i < list.length(); i++) {
      JSONObject o = list.getJSONObject(i);
      if (o.getString("host").equals(h) && o.getString("user").equals(user)) { o.put("pass", pass); saveVault(list); return; }
    }
    list.put(new JSONObject().put("host", h).put("user", user).put("pass", pass)); saveVault(list);
  }

  private void vaultAction(String action, JSONArray a, CallbackContext cb) throws Exception {
    if (action.equals("pwmode")) {
      if (a.length() > 0) vaultPrefs().edit().putString("dl", a.getString(0)).apply();
      cb.success(vaultPrefs().getString("dl", "ask")); return;
    }
    if (action.equals("pwimport")) {
      JSONArray in = a.getJSONArray(0); int n = 0;
      for (int i = 0; i < in.length(); i++) {
        JSONObject o = in.getJSONObject(i);
        if (bare(o.optString("url")).isEmpty() || o.optString("pass").isEmpty()) continue;
        putLogin(o.getString("url"), o.optString("user"), o.getString("pass")); n++;
      }
      cb.success(n); return;
    }
    // العرض والحذف محتاجين قفل الشاشة
    android.app.KeyguardManager km = (android.app.KeyguardManager) cordova.getActivity().getSystemService(Context.KEYGUARD_SERVICE);
    if (km.isDeviceSecure() && android.os.SystemClock.elapsedRealtime() - unlockedAt > 120000) {
      unlockCb = cb;
      cordova.startActivityForResult(this, km.createConfirmDeviceCredentialIntent("كلمات المرور", "أكد هويتك"), 78); return;
    }
    if (action.equals("pwdel")) { JSONArray list = vault(); list.remove(a.getInt(0)); saveVault(list); }
    cb.success(vault());
  }

  @Override public void onActivityResult(int code, int result, android.content.Intent data) {
    if (code != 78 || unlockCb == null) return;
    try {
      if (result != android.app.Activity.RESULT_OK) unlockCb.error("لم يتم التأكيد");
      else { unlockedAt = android.os.SystemClock.elapsedRealtime(); unlockCb.success(vault()); }
    } catch (Exception e) { unlockCb.error(String.valueOf(e.getMessage())); }
    unlockCb = null;
  }

  // ملء بيانات الدخول المحفوظة، والتقاط الجديدة عند الإرسال (https فقط)
  private void autofill(WebView w, String url) {
    if (url == null || !url.startsWith("https:")) return;
    w.evaluateJavascript("(function(){if(window.__wvpw)return;window.__wvpw=1;function grab(){var p=document.querySelector('input[type=password]');if(!p||!p.value)return;var u='',all=document.querySelectorAll('input');for(var i=0;i<all.length;i++){if(all[i]===p)break;if(/text|email|tel/.test(all[i].type)&&all[i].value)u=all[i].value;}var k=u+'|'+p.value;if(k===window.__wvlast)return;window.__wvlast=k;prompt('__wv_pw__:'+JSON.stringify({u:u,p:p.value}));}document.addEventListener('submit',grab,true);document.addEventListener('click',function(e){if(e.target.closest&&e.target.closest('button,input[type=submit]'))grab();},true);})()", null);
    try {
      JSONArray list = vault();
      for (int i = list.length() - 1; i >= 0; i--) {
        JSONObject o = list.getJSONObject(i);
        if (!o.getString("host").equals(bare(url))) continue;
        w.evaluateJavascript("(function(u,v){function set(e,x){Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,x);e.dispatchEvent(new Event('input',{bubbles:true}));}function fill(){var p=document.querySelector('input[type=password]');if(!p||p.value)return;var all=document.querySelectorAll('input'),t=null;for(var i=0;i<all.length;i++){if(all[i]===p)break;if(/text|email|tel/.test(all[i].type))t=all[i];}if(t&&!t.value)set(t,u);set(p,v);}fill();setTimeout(fill,1500);})(" + JSONObject.quote(o.getString("user")) + "," + JSONObject.quote(o.getString("pass")) + ")", null);
        break;
      }
    } catch (Exception e) { android.util.Log.w("WebVault", e); }
  }

  private void offerSave(String url, String json) {
    try {
      JSONObject o = new JSONObject(json); String user = o.getString("u"), pass = o.getString("p"), h = bare(url);
      if (url == null || !url.startsWith("https:") || h.isEmpty()) return;
      JSONArray list = vault();
      for (int i = 0; i < list.length(); i++) { JSONObject x = list.getJSONObject(i); if (x.getString("host").equals(h) && x.getString("user").equals(user) && x.getString("pass").equals(pass)) return; }
      new android.app.AlertDialog.Builder(cordova.getActivity()).setTitle("حفظ كلمة المرور؟").setMessage(h + "\n" + user)
        .setPositiveButton("حفظ", (d, w) -> { try { putLogin(url, user, pass); toast("اتحفظت"); } catch (Exception e) { toast("تعذر الحفظ"); } })
        .setNegativeButton("لا", null).show();
    } catch (Exception e) { android.util.Log.w("WebVault", e); }
  }

  // ===== اختيار برنامج التحميل =====
  private void download(String url, String agent, String disposition, String mime, String referer, WebView source, String audioUrl) {
    String mode = vaultPrefs().getString("dl", "ask");
    Runnable inside = () -> downloadNow(url, agent, disposition, mime, referer, source, audioUrl);
    Runnable outside = () -> {
      android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
      i.setDataAndType(Uri.parse(url), mime == null || mime.isEmpty() ? "*/*" : mime);
      if (referer != null) i.putExtra(android.content.Intent.EXTRA_REFERRER, Uri.parse(referer));
      try { cordova.getActivity().startActivity(android.content.Intent.createChooser(i, "تحميل باستخدام")); }
      catch (Exception e) { toast("مفيش برنامج مناسب"); }
    };
    // الصوت المنفصل وروابط blob ما تنفعش لبرنامج خارجي
    if (!url.startsWith("http") || (audioUrl != null && !audioUrl.isEmpty()) || mode.equals("in")) { inside.run(); return; }
    cordova.getActivity().runOnUiThread(() -> {
      if (mode.equals("out")) outside.run();
      else new android.app.AlertDialog.Builder(cordova.getActivity()).setTitle("التحميل بواسطة")
        .setItems(new String[]{"WebVault", "برنامج خارجي"}, (d, which) -> (which == 0 ? inside : outside).run()).show();
    });
  }

  private boolean listBlocksPage(String url, String h, String source) {
    return AdBlock.ready ? AdBlock.check(url, "https://" + source + "/", "document") : matches(block, h) || matches(third, h);
  }

  // نوع الطلب زي ما محرك الفلترة بيفهمه
  private static String kind(WebResourceRequest r) {
    String path = String.valueOf(r.getUrl().getPath()).toLowerCase(Locale.US);
    String accept = String.valueOf(r.getRequestHeaders().get("Accept"));
    if (path.endsWith(".js")) return "script";
    if (path.endsWith(".css") || accept.startsWith("text/css")) return "stylesheet";
    if (path.matches(".*\\.(png|jpe?g|gif|webp|svg|ico)") || accept.startsWith("image/")) return "image";
    if (path.matches(".*\\.(mp4|webm|m3u8|ts|mp3|m4a)")) return "media";
    if (path.matches(".*\\.(woff2?|ttf|otf)")) return "font";
    if (accept.startsWith("text/html")) return "sub_frame";
    return "xmlhttprequest";
  }

  // نافذة حقيقية للصفحات اللي بتفتح بـ window.open (بتشغل السكريبت والتحويلات)
  private void showPopup(Tab t, android.os.Message msg) {
    final WebView w = new WebView(cordova.getActivity()); WebSettings s = w.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
    final android.app.Dialog d = new android.app.Dialog(cordova.getActivity(), android.R.style.Theme_DeviceDefault_NoActionBar);
    d.setContentView(w);
    d.setOnDismissListener(x -> new android.os.Handler(android.os.Looper.getMainLooper()).post(w::destroy));
    d.setOnKeyListener((x, key, e) -> {
      if (key != KeyEvent.KEYCODE_BACK) return false;
      if (e.getAction() == KeyEvent.ACTION_UP) { if (w.canGoBack()) w.goBack(); else d.dismiss(); }
      return true;
    });
    w.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        String sc = r.getUrl().getScheme(), h = r.getUrl().getHost();
        if (!("http".equals(sc) || "https".equals(sc))) return true;
        if (enabled && !matches(off, t.host) && (isAdHost(h) || isAdUrl(r.getUrl().toString()))) { toast("اتحجب: " + h); d.dismiss(); return true; }
        return false;
      }
    });
    w.setWebChromeClient(new WebChromeClient() { @Override public void onCloseWindow(WebView v) { d.dismiss(); } });
    w.setDownloadListener((url, agent, disposition, mime, len) -> { download(url, agent, disposition, mime, w.getUrl(), t.web); d.dismiss(); });
    ((WebView.WebViewTransport) msg.obj).setWebView(w); msg.sendToTarget();
    d.show();
  }

  private void openPopup(Tab t, int id, Uri uri) {
    String url = uri.toString(), h = uri.getHost(), sc = uri.getScheme();
    if (h == null || !("http".equals(sc) || "https".equals(sc))) return;
    Map<String, String> headers = new HashMap<>();
    if (t.web.getUrl() != null) headers.put("Referer", t.web.getUrl());
    if (!enabled || matches(off, t.host) || matches(allow, h) || site(h).equals(site(t.host))) { t.web.loadUrl(url, headers); return; }
    if (isAdHost(h) || isAdUrl(url) || listBlocksPage(url, h, t.host)) { emit("blocked", id, "", ++t.blocked); toast("اتحجب: " + h); return; }
    new android.app.AlertDialog.Builder(cordova.getActivity())
      .setTitle("الصفحة عايزة تفتح موقع تاني").setMessage(h)
      .setPositiveButton("فتح", (d, which) -> t.web.loadUrl(url, headers))
      .setNegativeButton("إلغاء", null).show();
  }

  private static String k(String url) { Uri u = Uri.parse(url); return u.getHost() + (u.getPath() == null ? "" : u.getPath()); }

  static class Job {
    long id; String url, audioUrl, name, agent, referer, mime, uri, tag;
    boolean hls, ytJs;
    int hlsDone, ytVDone, ytADone, ytQ = 720;
    long hlsBytes;
    volatile long done, size = -1;
    volatile int status = 1, reason, turn;
  }
  private final Map<Long, Job> jobs = new java.util.concurrent.ConcurrentHashMap<>();
  private boolean loaded;

  private android.content.SharedPreferences store() { return cordova.getActivity().getSharedPreferences("downloads", Context.MODE_PRIVATE); }
  private File part(Job x) { return new File(cordova.getActivity().getExternalFilesDir(null), x.id + ".part"); }
  private File ytVPart(Job x) { return new File(cordova.getActivity().getExternalFilesDir(null), x.id + ".vpart"); }
  private File ytAPart(Job x) { return new File(cordova.getActivity().getExternalFilesDir(null), x.id + ".apart"); }
  private File ytOut(Job x) { return new File(cordova.getActivity().getExternalFilesDir(null), x.id + ".out.mp4"); }

  private synchronized void loadJobs() {
    if (loaded) return; loaded = true;
    try {
      JSONArray list = new JSONArray(store().getString("jobs", "[]"));
      for (int i = 0; i < list.length(); i++) {
        JSONObject o = list.getJSONObject(i); Job x = new Job();
        x.id = o.getLong("id"); x.url = o.getString("url"); x.name = o.getString("name");
        x.audioUrl = o.optString("audioUrl", null);
        x.agent = o.optString("agent", null); x.referer = o.optString("referer", null); x.mime = o.optString("mime", null);
        x.uri = o.optString("uri", null); x.tag = o.optString("tag", null); x.size = o.optLong("size", -1);
        x.hls = o.optBoolean("hls", false); x.hlsDone = o.optInt("hlsDone", 0); x.hlsBytes = o.optLong("hlsBytes", 0);
        x.ytJs = o.optBoolean("ytJs", false); x.ytQ = o.optInt("ytQ", 720);
        int st = o.getInt("status"); x.status = st == 8 || st == 16 ? st : 4; x.reason = o.optInt("reason");
        x.done = st == 8 ? x.size : (x.ytJs ? ytVPart(x).length() + ytAPart(x).length() : part(x).length());
        if (x.hls && st != 8) { x.status = 4; x.done = Math.max(0, part(x).length()); }
        if (x.ytJs && st != 8) { x.status = 4; x.reason = 1004; }
        if ((x.url.startsWith("data:") || x.url.startsWith("blob:")) && st != 8) { x.status = 16; x.reason = 1004; }
        jobs.put(x.id, x);
      }
    } catch (JSONException ignored) {}
  }

  private JSONObject json(Job x) throws JSONException {
    return new JSONObject().put("id", x.id).put("url", x.url).put("audioUrl", x.audioUrl).put("name", x.name).put("agent", x.agent).put("referer", x.referer).put("mime", x.mime).put("uri", x.uri).put("tag", x.tag).put("hls", x.hls).put("hlsDone", x.hlsDone).put("hlsBytes", x.hlsBytes).put("ytJs", x.ytJs).put("ytQ", x.ytQ).put("size", x.size).put("done", x.done).put("status", x.status).put("reason", x.reason);
  }
  private synchronized void saveJobs() { JSONArray list = new JSONArray(); try { for (Job x : jobs.values()) list.put(json(x)); } catch (JSONException ignored) {} store().edit().putString("jobs", list.toString()).apply(); }

  private void downloadAction(String action, JSONArray a, CallbackContext cb) throws Exception {
    loadJobs();
    if (action.equals("downloads")) { JSONArray list = new JSONArray(); for (Job x : jobs.values()) list.put(json(x)); cb.success(list); return; }
    if (action.equals("dlstart")) { download(a.getString(0), null, null, null, null); cb.success(); return; }
    Job x = jobs.get(a.getLong(0)); if (x == null) { cb.error("missing"); return; }
    if (action.equals("dlopen")) {
      if (x.uri == null || x.uri.isEmpty()) { toast("افتح الملف من ملفاتي"); cb.success(); return; }
      cordova.getActivity().runOnUiThread(() -> {
        try {
          Uri uri = Uri.parse(x.uri);
          if (android.os.Build.VERSION.SDK_INT >= 24 && "file".equals(uri.getScheme())) { try { StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build()); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } }
          android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
          i.setDataAndType(uri, x.mime != null ? x.mime : "*/*");
          i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
          cordova.getActivity().startActivity(i);
        } catch (Exception e) { toast("تعذر فتح الملف، افتحه من ملفاتي"); }
      });
    } else if (action.equals("dlpause") && x.status < 4) { x.turn++; x.status = 4; stopYt(x); }
    else if (action.equals("dlresume") && x.status != 8) { start(x); }
    else if (action.equals("dlremove")) { x.turn++; stopYt(x); deleteYtDir(x); jobs.remove(x.id); part(x).delete(); ytVPart(x).delete(); ytAPart(x).delete(); ytOut(x).delete(); if (x.uri != null) try { cordova.getActivity().getContentResolver().delete(Uri.parse(x.uri), null, null); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } }
    saveJobs(); cb.success();
  }

  private static boolean isHls(String url) { String p = Uri.parse(url).getPath(); return p != null && p.toLowerCase(Locale.US).endsWith(".m3u8"); }
  private static String extFromMime(String mime) { if (mime == null) return ".bin"; String e = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime); return e != null ? "." + e : ".bin"; }

  private void download(String url, String agent, String disposition, String mime, String referer) { download(url, agent, disposition, mime, referer, null, null); }
  private void download(String url, String agent, String disposition, String mime, String referer, WebView source) { download(url, agent, disposition, mime, referer, source, null); }
  private void downloadNow(String url, String agent, String disposition, String mime, String referer, WebView source, String audioUrl) {
    if (url == null) return;
    url = cleanMediaUrl(url);
    if (audioUrl != null && !audioUrl.isEmpty()) audioUrl = cleanMediaUrl(audioUrl); else audioUrl = null;
    if (isAdUrl(url)) { toast("رابط إعلاني محظور"); return; }
    if (url.startsWith("data:")) { downloadData(url, mime); return; }
    if (url.startsWith("blob:")) { downloadBlob(source, url, mime); return; }
    if (!url.startsWith("http")) return;
    loadJobs();
    if (isDlpPage(url)) { startYt(url, isTtPage(url) ? 9999 : 720); return; }
    for (Job old : jobs.values()) if (old.url.equals(url) && old.status != 8 && old.status != 16) { toast("الرابط ده بيتنزل بالفعل"); return; }
    Job x = new Job(); x.id = nextId.incrementAndGet(); x.url = url; x.referer = referer; x.agent = agent != null ? agent : System.getProperty("http.agent"); x.hls = isHls(url);
    String hostLow = "";
    try { hostLow = Uri.parse(url).getHost(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
    hostLow = hostLow == null ? "" : hostLow.toLowerCase(Locale.US);
    boolean yt = hostLow.contains("googlevideo.com");
    boolean tt = hostLow.contains("tiktok") || hostLow.contains("byteoversea") || hostLow.contains("musical.ly") || hostLow.contains("ibytedtos") || hostLow.contains("tiktokcdn") || hostLow.contains("tiktokv");
    if (x.referer == null || x.referer.isEmpty()) {
      if (tt) x.referer = "https://www.tiktok.com/";
      else if (yt || hostLow.contains("youtube.com")) x.referer = "https://www.youtube.com/";
    }
    if (audioUrl != null && !audioUrl.isEmpty()) {
      x.audioUrl = audioUrl; x.name = (yt ? "youtube_" : "video_") + x.id + ".mp4"; x.mime = "video/mp4";
    } else if (yt) {
      boolean audioOnly = isYtAudioUrl(url);
      x.name = "youtube_" + x.id + (audioOnly ? ".m4a" : ".mp4"); x.mime = audioOnly ? "audio/mp4" : "video/mp4";
    } else if (tt) {
      x.name = "tiktok_" + x.id + ".mp4"; x.mime = "video/mp4";
    } else if (x.hls) {
      String p = Uri.parse(url).getPath(); String nm = p == null ? "video" : p.substring(p.lastIndexOf('/') + 1); nm = nm.replaceAll("(?i)\\.m3u8$", ""); if (nm.isEmpty()) nm = "video";
      x.name = nm + ".ts"; x.mime = "video/mp2t";
    } else {
      String name = URLUtil.guessFileName(url, disposition, mime); String last = Uri.parse(url).getLastPathSegment();
      if (name.endsWith(".bin") && last != null && last.matches("(?i).+\\.(apk|xapk|apks|zip|rar|pdf|mp4|mkv|mp3|jpg|png)")) name = last;
      x.name = name; String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(name.lastIndexOf('.') + 1).toLowerCase());
      if (name.toLowerCase(Locale.US).endsWith(".apk")) type = "application/vnd.android.package-archive";
      x.mime = type != null ? type : mime != null ? mime : "application/octet-stream";
    }
    x.name = x.name.replaceAll("[\\\\/:*?\"<>|]", "_");
    jobs.put(x.id, x); start(x); saveJobs();
  }

  // ===== YouTube عبر WebView fetch =====
  private void startYtJsJob(String url, String audioUrl, String page, WebView web) {
    if (url == null || !url.contains("googlevideo.com")) { download(url, null, null, null, page, web, audioUrl); return; }
    loadJobs();
    for (Job old : jobs.values()) if (old.url.equals(url) && old.status != 8 && old.status != 16) { toast("الرابط ده بيتنزل بالفعل"); return; }
    Job x = new Job();
    x.id = nextId.incrementAndGet();
    x.url = cleanMediaUrl(url);
    x.audioUrl = (audioUrl != null && !audioUrl.isEmpty()) ? cleanMediaUrl(audioUrl) : null;
    x.referer = page;
    x.ytJs = true;
    x.name = "youtube_" + x.id + ".mp4";
    x.mime = "video/mp4";
    x.status = 2; x.size = -1; x.done = 0;
    ytVPart(x).delete(); ytAPart(x).delete(); ytOut(x).delete();
    jobs.put(x.id, x); saveJobs();
    runYtJs(x, web);
  }

  private void runYtJs(Job x, WebView web) {
    if (web == null) { x.status = 16; x.reason = 1004; saveJobs(); return; }
    x.status = 2; x.reason = 0; x.ytVDone = 0; x.ytADone = (x.audioUrl == null || x.audioUrl.isEmpty()) ? 1 : 0;
    x.turn++;
    final long id = x.id;
    final String vurl = JSONObject.quote(x.url);
    final String aurl = (x.audioUrl != null && !x.audioUrl.isEmpty()) ? JSONObject.quote(x.audioUrl) : "null";
    final long vHave = ytVPart(x).exists() ? ytVPart(x).length() : 0;
    final long aHave = ytAPart(x).exists() ? ytAPart(x).length() : 0;
    final long jobTurn = x.turn;
    String js =
      "(function(){"
      + "window.__wvYt=window.__wvYt||{};"
      + "var turn=" + jobTurn + ";window.__wvYt[" + id + "]=turn;"
      + "function alive(){return window.__wvYt[" + id + "]===turn;}"
      + "var CH=262144;"
      + "function fetchPart(kind,url,start){"
      + "if(!url)return Promise.resolve();"
      + "if(!alive())return Promise.resolve();"
      + "var headers={'Range':'bytes='+start+'-'+(start+CH-1)};"
      + "return fetch(url,{credentials:'include',headers:headers}).then(function(r){"
      + "if(!r.ok&&r.status!==206)throw new Error('HTTP '+r.status);"
      + "var total=0;var cr=r.headers.get('content-range');"
      + "if(cr&&cr.indexOf('/')>=0)total=parseInt(cr.split('/')[1],10)||0;"
      + "else{var cl=r.headers.get('content-length');if(cl)total=parseInt(cl,10)||0;}"
      + "return r.arrayBuffer().then(function(buf){"
      + "if(!alive())return;"
      + "var bytes=new Uint8Array(buf);var s='';var step=8192;"
      + "for(var i=0;i<bytes.length;i+=step)s+=String.fromCharCode.apply(null,bytes.subarray(i,i+step));"
      + "var b64=btoa(s);"
      + "var isLast=(r.status===200)||(total>0&&start+bytes.length>=total);"
      + "window.WVaultBridge.ytChunk(" + id + ",kind,b64,isLast,total);"
      + "if(!isLast)return fetchPart(kind,url,start+bytes.length);"
      + "});"
      + "}).catch(function(e){window.WVaultBridge.ytError(" + id + ",kind,String(e&&e.message||e));});"
      + "}"
      + "fetchPart(0," + vurl + "," + vHave + ");"
      + "fetchPart(1," + aurl + "," + aHave + ");"
      + "})();";
    cordova.getActivity().runOnUiThread(() -> web.evaluateJavascript(js, null));
  }

  private class Bridge {
    private final Map<Long, FileOutputStream> streams = new java.util.concurrent.ConcurrentHashMap<>();
    @android.webkit.JavascriptInterface public void blobChunk(long id, String b64, boolean last) {
      Job x = jobs.get(id); if (x == null) return;
      try {
        File f = part(x); FileOutputStream out = streams.get(id); if (out == null) { out = new FileOutputStream(f, false); streams.put(id, out); }
        if (b64 != null && !b64.isEmpty()) { byte[] bytes = Base64.decode(b64, Base64.DEFAULT); out.write(bytes); synchronized (x) { x.done += bytes.length; } }
        if (last) {
          out.close(); streams.remove(id); long len = f.length();
          if (len == 0) { f.delete(); x.status = 16; x.reason = 1004; }
          else { x.done = len; x.size = len; publish(x, f); x.status = 8; toast("اكتمل تنزيل " + x.name); }
          saveJobs();
        }
      } catch (Exception e) { try { FileOutputStream o = streams.remove(id); if (o != null) o.close(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } x.status = 16; x.reason = 1004; saveJobs(); }
    }

    @android.webkit.JavascriptInterface public void ytChunk(long id, int kind, String b64, boolean last, long total) {
      Job x = jobs.get(id); if (x == null) return;
      if (x.turn != x.turn) {}
      try {
        File f = kind == 0 ? ytVPart(x) : ytAPart(x);
        byte[] bytes = (b64 != null && !b64.isEmpty()) ? Base64.decode(b64, Base64.DEFAULT) : new byte[0];
        try (FileOutputStream out = new FileOutputStream(f, true)) { if (bytes.length > 0) out.write(bytes); }
        synchronized (x) {
          x.done += bytes.length;
          if (total > 0 && (x.size < total)) x.size = total;
          if (kind == 0 && total > 0) {
            if (x.audioUrl != null && !x.audioUrl.isEmpty() && x.size > 0) x.size = Math.max(x.size, total);
          }
          if (last) {
            if (kind == 0) x.ytVDone = 1; else x.ytADone = 1;
          }
        }
        saveJobs();
        if (x.ytVDone == 1 && x.ytADone == 1) finishYtJob(x);
      } catch (Exception e) {
        x.status = 16; x.reason = 1004; saveJobs();
      }
    }

    @android.webkit.JavascriptInterface public void ytError(long id, int kind, String msg) {
      Job x = jobs.get(id); if (x == null) return;
      if (kind == 0) {
        boolean sabr = x.url.contains("sabr=1");
        toast("خطأ YouTube: " + msg + (sabr ? " (SABR)" : ""));
        x.status = 16;
        x.reason = (msg != null && msg.contains("403")) ? 403 : 1004;
        saveJobs();
      } else {
        x.ytADone = 1; // تجاهل الصوت ونكمل بالفيديو
        saveJobs();
        if (x.ytVDone == 1) finishYtJob(x);
      }
    }
  }

  private void finishYtJob(Job x) {
    if (x.status == 8 || x.status == 16) return;
    cordova.getThreadPool().execute(() -> {
      try {
        File vf = ytVPart(x), af = ytAPart(x), out = ytOut(x);
        if (!vf.exists() || vf.length() <= 0) throw new IOException("empty video");
        boolean merged = false;
        if (af.exists() && af.length() > 0) {
          merged = muxAV(vf, af, out);
        }
        File toPublish = (merged && out.exists() && out.length() > 0) ? out : vf;
        if (toPublish == vf) { x.name = x.name.replaceAll("(?i)\\.mp4$", "_v.mp4"); }
        publish(x, toPublish);
        x.size = toPublish.length(); x.done = toPublish.length();
        x.status = 8; x.ytJs = false;
        toast(merged ? "اكتمل تنزيل " + x.name : "تم تنزيل الفيديو بدون دمج الصوت");
      } catch (Exception e) {
        x.status = 16; x.reason = String.valueOf(e.getMessage()).contains("403") ? 403 : 1004;
      } finally {
        try { ytVPart(x).delete(); ytAPart(x).delete(); ytOut(x).delete(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
        saveJobs();
      }
    });
  }

  private void downloadData(String url, String mime) {
    try {
      int comma = url.indexOf(','); if (comma < 0) return;
      String meta = url.substring(5, comma), data = url.substring(comma + 1);
      String type = meta.split(";")[0]; if (type.isEmpty()) type = mime != null ? mime : "application/octet-stream";
      boolean b64 = meta.toLowerCase(Locale.US).contains(";base64");
      byte[] bytes = b64 ? Base64.decode(data, Base64.DEFAULT) : URLDecoder.decode(data, "UTF-8").getBytes("UTF-8");
      Job x = new Job(); x.id = nextId.incrementAndGet(); x.url = "data:"; x.name = "data_" + x.id + extFromMime(type); x.mime = type; x.status = 2; x.size = bytes.length;
      jobs.put(x.id, x); saveJobs();
      cordova.getThreadPool().execute(() -> {
        try { File f = part(x); try (FileOutputStream out = new FileOutputStream(f)) { out.write(bytes); } x.done = bytes.length; publish(x, f); x.size = x.done; x.status = 8; toast("اكتمل تنزيل " + x.name); }
        catch (Exception e) { x.status = 16; x.reason = 1004; }
        saveJobs();
      });
    } catch (Exception e) { toast("تعذر حفظ البيانات"); }
  }

  private void downloadBlob(WebView source, String url, String mime) {
    WebView w = source != null ? source : (tabs.get(current) != null ? tabs.get(current).web : null);
    if (w == null) return;
    Job x = new Job(); x.id = nextId.incrementAndGet(); x.url = "blob:"; x.name = "file_" + x.id + extFromMime(mime); x.mime = mime != null ? mime : "application/octet-stream"; x.status = 2; x.size = -1;
    jobs.put(x.id, x); saveJobs(); final long id = x.id;
    String js = "(function(){var u=" + JSONObject.quote(url) + ";fetch(u).then(function(r){return r.blob();}).then(function(b){var fr=new FileReader();fr.onload=function(){var s=fr.result;var i=s.indexOf(',')+1;var b64=s.slice(i);var CH=65532;for(var p=0;p<b64.length;p+=CH){var part=b64.slice(p,p+CH);var last=(p+CH>=b64.length);window.WVaultBridge.blobChunk(" + id + ",part,last);}};fr.readAsDataURL(b);}).catch(function(){window.WVaultBridge.blobChunk(" + id + ",'',true);});})();";
    cordova.getActivity().runOnUiThread(() -> w.evaluateJavascript(js, null));
  }

  // quality: video height, or 0 for audio only
  private void startYt(String url, int quality) {
    loadJobs();
    for (Job old : jobs.values()) if (old.url.equals(url) && old.ytQ == quality && old.status != 8 && old.status != 16) { toast("الرابط ده بيتنزل بالفعل"); return; }
    Job y = new Job(); y.id = nextId.incrementAndGet(); y.url = url; y.ytQ = quality;
    y.name = (isTtPage(url) ? "tiktok_" : "youtube_") + y.id + (quality == 0 ? ".m4a" : ".mp4"); y.mime = quality == 0 ? "audio/mp4" : "video/mp4";
    jobs.put(y.id, y); start(y); saveJobs(); toast("بدأ التنزيل");
  }

  private void chooseYtQuality(String url) {
    final String[] labels = {"فيديو 1080p", "فيديو 720p", "فيديو 480p", "فيديو 360p", "صوت فقط (M4A)"};
    final int[] values = {1080, 720, 480, 360, 0};
    new android.app.AlertDialog.Builder(cordova.getActivity()).setTitle("اختر الجودة")
      .setItems(labels, (d, i) -> startYt(url, values[i])).setNegativeButton("إلغاء", null).show();
  }

  private static boolean isTtSite(String url) {
    return url != null && url.matches("(?i)^https?://([a-z0-9-]+\\.)?tiktok\\.com(/.*)?$");
  }

  private static boolean isTtPage(String url) {
    return isTtSite(url) && url.matches("(?i).*(/@[^/]+/(video|photo)/\\d+|//v[mt]\\.tiktok\\.com/.+|tiktok\\.com/t/.+).*");
  }

  private static boolean isDlpPage(String url) { return isYtPage(url) || isTtPage(url); }

  private void chooseTt(String url) {
    new android.app.AlertDialog.Builder(cordova.getActivity()).setTitle("تيك توك")
      .setItems(new String[]{"فيديو", "صوت فقط (M4A)"}, (d, i) -> startYt(url, i == 0 ? 9999 : 0)).setNegativeButton("إلغاء", null).show();
  }

  private static boolean isYtPage(String url) {
    if (url == null) return false;
    return url.matches("(?i)^https?://((www|m|music)\\.)?youtube\\.com/(watch\\?|shorts/|live/).*") || url.matches("(?i)^https?://youtu\\.be/.+");
  }

  // ===== YouTube عبر yt-dlp =====
  private volatile boolean ytReady;
  private final Object ytLock = new Object();

  private void initYt() throws Exception { synchronized (ytLock) {
    if (ytReady) return;
    android.content.Context app = cordova.getActivity().getApplicationContext();
    com.yausername.youtubedl_android.YoutubeDL.getInstance().init(app);
    com.yausername.ffmpeg.FFmpeg.getInstance().init(app);
    try { com.yausername.youtubedl_android.YoutubeDL.getInstance().updateYoutubeDL(app, com.yausername.youtubedl_android.YoutubeDL.UpdateChannel._NIGHTLY); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
    ytReady = true;
  } }

  private File ytDir(Job x) { return new File(part(x).getParentFile(), "ytdlp_" + x.id); }

  private void deleteYtDir(Job x) {
    File[] files = ytDir(x).listFiles();
    if (files != null) for (File f : files) f.delete();
    ytDir(x).delete();
  }

  private void stopYt(Job x) {
    if (isDlpPage(x.url) && ytReady) com.yausername.youtubedl_android.YoutubeDL.getInstance().destroyProcessById("yt" + x.id);
  }

  private void fetchYt(Job x, int turn) {
    synchronized (x) {
      if (turn != x.turn) return;
      try {
        initYt();
        if (turn != x.turn) return;
        x.status = 2; x.size = -1; saveJobs();
        File dir = ytDir(x); dir.mkdirs();
        com.yausername.youtubedl_android.YoutubeDLRequest req = new com.yausername.youtubedl_android.YoutubeDLRequest(x.url);
        req.addOption("--no-playlist");
        if (x.ytQ == 0) {
          req.addOption("-f", "ba[ext=m4a]/ba/b");
          req.addOption("-x");
          req.addOption("--audio-format", "m4a");
        } else {
          String h = "[height<=" + x.ytQ + "]";
          req.addOption("-f", "bv*" + h + "[ext=mp4]+ba[ext=m4a]/b" + h + "[ext=mp4]/b" + h + "/b");
          req.addOption("-S", "res,vcodec:h264");
          req.addOption("--merge-output-format", "mp4");
        }
        req.addOption("-o", dir.getAbsolutePath() + "/%(title).60B.%(ext)s");
        com.yausername.youtubedl_android.YoutubeDL.getInstance().execute(req, "yt" + x.id, (progress, eta, line) -> {
          long total = 0; File[] files = dir.listFiles();
          if (files != null) for (File f : files) total += f.length();
          x.done = total;
          return kotlin.Unit.INSTANCE;
        });
        if (turn != x.turn) return;
        File result = null; File[] files = dir.listFiles();
        if (files != null) for (File f : files) if (f.getName().endsWith(x.ytQ == 0 ? ".m4a" : ".mp4") && (result == null || f.length() > result.length())) result = f;
        if (result == null) throw new IOException("no output file");
        x.name = result.getName(); long len = result.length(); publish(x, result);
        x.size = x.done = len; x.status = 8; deleteYtDir(x); toast("اكتمل تنزيل " + x.name);
      } catch (Exception e) {
        if (turn != x.turn) return;
        String msg = String.valueOf(e.getMessage());
        x.status = 16; x.reason = msg.contains("403") ? 403 : 1004;
        toast("خطأ التنزيل: " + msg.substring(Math.max(0, msg.length() - 200)));
      }
      saveJobs();
    }
  }

  private void start(Job x) {
    if (isDlpPage(x.url)) { int turn = ++x.turn; x.status = 1; x.reason = 0; cordova.getThreadPool().execute(() -> { hold(); try { fetchYt(x, turn); } finally { unhold(); } }); return; }
    if (x.ytJs) {
      Tab t = tabs.get(current);
      runYtJs(x, t != null ? t.web : null);
      return;
    }
    int turn = ++x.turn; x.status = 1; x.reason = 0; cordova.getThreadPool().execute(() -> fetchWithRetry(x, turn));
  }

  private static final int MAX_RETRY = 20;

  private void fetchWithRetry(Job x, int turn) {
    hold();
    try {
      int fails = 0;
      while (turn == x.turn) {
        long before = x.done;
        fetch(x, turn);
        if (turn != x.turn || x.status != 16 || x.reason != 1004) return;
        fails = x.done > before ? 1 : fails + 1;
        if (fails > MAX_RETRY) return;
        x.status = 1; x.reason = 0; saveJobs();
        try { Thread.sleep(Math.min(30000L, 3000L * fails)); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
      }
    } finally { unhold(); }
  }

  private int active;
  private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

  private synchronized void hold() {
    active++;
    try {
      Context app = cordova.getActivity().getApplicationContext();
      DownloadService.source = this::progress;
      android.content.Intent i = new android.content.Intent(app, DownloadService.class);
      if (android.os.Build.VERSION.SDK_INT >= 26) app.startForegroundService(i); else app.startService(i);
      if (android.os.Build.VERSION.SDK_INT >= 33 && !cordova.hasPermission("android.permission.POST_NOTIFICATIONS")) cordova.requestPermission(this, 77, "android.permission.POST_NOTIFICATIONS");
    } catch (Exception e) { android.util.Log.w("WebVault", e); }
  }

  private final Map<Long, Long> lastDone = new HashMap<>();
  private long lastAt;

  // {title, text, percent} for the download notification (percent -1 = unknown size)
  private String[] progress() {
    long now = android.os.SystemClock.elapsedRealtime(), speed = 0, done = 0, size = 0;
    int count = 0; boolean known = true; String name = null;
    for (Job x : jobs.values()) {
      if (x.status != 1 && x.status != 2) { lastDone.remove(x.id); continue; }
      long d = x.done, total = x.size; Long before = lastDone.put(x.id, d);
      if (before != null && now > lastAt) speed += Math.max(0, d - before) * 1000 / (now - lastAt);
      count++; done += d; if (total > 0) size += total; else known = false;
      if (name == null) name = x.name;
    }
    lastAt = now;
    if (count == 0) return null;
    int percent = known && size > 0 ? (int) Math.min(100, done * 100 / size) : -1;
    String text = (speed >= 1048576 ? mega(speed) : (speed / 1024) + " KB") + "/s  •  " + mega(done)
      + (percent >= 0 ? " / " + mega(size) + "  (" + percent + "%)" : "");
    return new String[]{count > 1 ? name + "  (+" + (count - 1) + ")" : name, text, String.valueOf(percent)};
  }

  private static String mega(long bytes) { return String.format(Locale.US, "%.1f MB", bytes / 1048576.0); }

  private synchronized void unhold() {
    if (--active > 0) return;
    final Context app = cordova.getActivity().getApplicationContext();
    // delayed so the service has time to call startForeground
    main.postDelayed(() -> { synchronized (Engine.this) { if (active == 0) app.stopService(new android.content.Intent(app, DownloadService.class)); } }, 3000);
  }

  private void fetch(Job x, int turn) {
    if (x.hls) { fetchHls(x, turn); return; }
    if (x.audioUrl != null && !x.audioUrl.isEmpty()) { fetchPair(x, turn); return; }
    synchronized (x) {
      if (turn != x.turn) return;
      HttpURLConnection c = null;
      File file = part(x);
      try {
        long have = file.length();
        String fetchUrl = cleanMediaUrl(x.url);
        boolean isYt = fetchUrl.toLowerCase(Locale.US).contains("googlevideo.com");
        c = (HttpURLConnection) new URL(fetchUrl).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", x.agent);
        c.setRequestProperty("Accept-Encoding", "identity");
        if (x.referer != null) c.setRequestProperty("Referer", x.referer);
        if (isYt) c.setRequestProperty("Origin", "https://www.youtube.com");
        String cookie = CookieManager.getInstance().getCookie(fetchUrl); if (cookie != null) c.setRequestProperty("Cookie", cookie);
        if (have > 0) {
          c.setRequestProperty("Range", "bytes=" + have + "-");
          if (x.tag != null) c.setRequestProperty("If-Range", x.tag);
        } else if (isYt) {
          c.setRequestProperty("Range", "bytes=0-");
        }
        int code = c.getResponseCode();
        if (code == 200) have = 0;
        else if (code != 206) { if (code == 416) file.delete(); x.reason = code; throw new IOException("HTTP " + code); }
        String tag = c.getHeaderField("ETag"); x.tag = tag != null && !tag.startsWith("W/") ? tag : c.getHeaderField("Last-Modified");
        long len = c.getContentLengthLong();
        x.size = len > 0 ? have + len : (len == 0 ? 0 : -1);
        x.done = have;
        if (turn != x.turn) return;
        x.status = 2; saveJobs();
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(file, have > 0)) {
          byte[] buf = new byte[65536];
          for (int n; turn == x.turn && (n = in.read(buf)) > 0; ) { out.write(buf, 0, n); x.done += n; }
        }
        if (turn != x.turn) return;
        if (x.done <= 0 || file.length() <= 0) throw new IOException("empty file");
        if (x.size > 0 && x.done < x.size) throw new IOException("incomplete");
        publish(x, file); x.size = x.done; x.status = 8; toast("اكتمل تنزيل " + x.name);
      } catch (Exception e) {
        if (turn != x.turn) return;
        String msg = String.valueOf(e.getMessage());
        if (x.reason == 0) x.reason = msg.contains("ENOSPC") ? 1006 : (msg.contains("403") ? 403 : 1004);
        x.status = 16;
        try { if (file.length() == 0) file.delete(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
      } finally { if (c != null) c.disconnect(); }
      saveJobs();
    }
  }

  private long downloadToFile(String url, File file, Job x, int turn) throws IOException {
    HttpURLConnection c = null;
    try {
      String cleanU = cleanMediaUrl(url);
      boolean isYt = cleanU.toLowerCase(Locale.US).contains("googlevideo.com");
      c = (HttpURLConnection) new URL(cleanU).openConnection();
      c.setInstanceFollowRedirects(true);
      c.setConnectTimeout(15000); c.setReadTimeout(30000);
      c.setRequestProperty("User-Agent", x.agent); c.setRequestProperty("Accept-Encoding", "identity");
      if (x.referer != null) c.setRequestProperty("Referer", x.referer);
      if (isYt) c.setRequestProperty("Origin", "https://www.youtube.com");
      String cookie = CookieManager.getInstance().getCookie(cleanU); if (cookie != null) c.setRequestProperty("Cookie", cookie);
      long have = file.exists() ? file.length() : 0;
      if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
      else if (isYt) c.setRequestProperty("Range", "bytes=0-");
      int code = c.getResponseCode();
      if (code == 416 && have > 0) {
        if (("bytes */" + have).equals(c.getHeaderField("Content-Range"))) return have;
        file.delete(); throw new IOException("bad range");
      }
      if (code != 200 && code != 206) throw new IOException("HTTP " + code);
      if (code == 200) have = 0;
      long len = c.getContentLengthLong(), want = len > 0 ? have + len : -1;
      try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(file, have > 0)) {
        byte[] buf = new byte[65536]; int n;
        while ((n = in.read(buf)) > 0) {
          if (turn != x.turn) throw new IOException("cancelled");
          out.write(buf, 0, n); have += n;
          synchronized (x) { x.done = have; }
        }
      }
      if (want > 0 && have < want) throw new IOException("incomplete");
      return have;
    } finally { if (c != null) c.disconnect(); }
  }

  private void fetchPair(Job x, int turn) {
    File vfile = part(x);
    File afile = new File(vfile.getParentFile(), x.id + ".apart");
    File out = new File(vfile.getParentFile(), x.id + ".mp4");
    File fallback = new File(vfile.getParentFile(), x.id + "_v.mp4");
    try {
      x.status = 2; x.size = -1; x.done = 0; saveJobs();
      out.delete(); fallback.delete();
      long vs = downloadToFile(x.url, vfile, x, turn);
      if (turn != x.turn) return;
      if (vs <= 0 || vfile.length() <= 0) throw new IOException("empty video");
      x.done = vs; saveJobs();
      long as = 0;
      try { as = downloadToFile(x.audioUrl, afile, x, turn); } catch (IOException e) { if (!String.valueOf(e.getMessage()).startsWith("HTTP 4")) throw e; }
      if (turn != x.turn) return;
      boolean ok = false;
      if (as > 0 && afile.length() > 0) ok = muxAV(vfile, afile, out);
      if (ok && out.exists() && out.length() > 0) {
        publish(x, out); x.size = x.done = out.length();
      } else {
        try (InputStream in = new FileInputStream(vfile); OutputStream o = new FileOutputStream(fallback)) {
          byte[] buf = new byte[65536]; for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
        }
        if (fallback.length() <= 0) throw new IOException("empty");
        publish(x, fallback); x.size = x.done = fallback.length();
        toast("تم تنزيل الفيديو بدون دمج الصوت");
      }
      x.status = 8;
      if (ok) toast("اكتمل تنزيل " + x.name);
      try { vfile.delete(); afile.delete(); out.delete(); fallback.delete(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
    } catch (Exception e) {
      if (turn != x.turn) return;
      x.reason = String.valueOf(e.getMessage()).contains("403") ? 403 : 1004;
      x.status = 16;
      try { out.delete(); fallback.delete(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
    }
    saveJobs();
  }

  private boolean muxAV(File vf, File af, File out) {
    MediaExtractor vEx = new MediaExtractor(), aEx = new MediaExtractor();
    MediaMuxer mx = null;
    try {
      vEx.setDataSource(vf.getAbsolutePath());
      aEx.setDataSource(af.getAbsolutePath());
      int vTrack = -1, aTrack = -1; MediaFormat vFmt = null, aFmt = null;
      for (int i = 0; i < vEx.getTrackCount(); i++) { MediaFormat f = vEx.getTrackFormat(i); String m = f.getString(MediaFormat.KEY_MIME); if (m != null && m.startsWith("video/")) { vTrack = i; vFmt = f; break; } }
      for (int i = 0; i < aEx.getTrackCount(); i++) { MediaFormat f = aEx.getTrackFormat(i); String m = f.getString(MediaFormat.KEY_MIME); if (m != null && m.startsWith("audio/")) { aTrack = i; aFmt = f; break; } }
      if (vTrack < 0 || aTrack < 0 || vFmt == null || aFmt == null) return false;
      vEx.selectTrack(vTrack); aEx.selectTrack(aTrack);
      mx = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      int vOut = mx.addTrack(vFmt), aOut = mx.addTrack(aFmt);
      mx.start();
      MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
      ByteBuffer buf = ByteBuffer.allocate(2 * 1024 * 1024);
      while (true) {
        buf.clear(); int sz = vEx.readSampleData(buf, 0); if (sz < 0) break;
        info.offset = 0; info.size = sz; info.presentationTimeUs = vEx.getSampleTime(); info.flags = vEx.getSampleFlags();
        mx.writeSampleData(vOut, buf, info); vEx.advance();
      }
      while (true) {
        buf.clear(); int sz = aEx.readSampleData(buf, 0); if (sz < 0) break;
        info.offset = 0; info.size = sz; info.presentationTimeUs = aEx.getSampleTime(); info.flags = aEx.getSampleFlags();
        mx.writeSampleData(aOut, buf, info); aEx.advance();
      }
      mx.stop(); mx.release(); mx = null; vEx.release(); aEx.release(); return true;
    } catch (Exception e) {
      try { if (mx != null) mx.release(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
      try { vEx.release(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
      try { aEx.release(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
      return false;
    }
  }

  static class Seg { String url, keyUri, ivHex; long start = -1, len = -1; }

  private String getText(String url, Job x) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    try {
      c.setConnectTimeout(15000); c.setReadTimeout(20000); c.setRequestProperty("User-Agent", x.agent); c.setRequestProperty("Accept", "*/*");
      if (x.referer != null) c.setRequestProperty("Referer", x.referer);
      String cookie = CookieManager.getInstance().getCookie(url); if (cookie != null) c.setRequestProperty("Cookie", cookie);
      int code = c.getResponseCode(); if (code != 200) throw new IOException("HTTP " + code);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (InputStream in = c.getInputStream()) { byte[] buf = new byte[16384]; for (int n; (n = in.read(buf)) > 0; ) { out.write(buf, 0, n); if (out.size() > 4 * 1024 * 1024) break; } }
      return out.toString("UTF-8");
    } finally { c.disconnect(); }
  }

  private byte[] fetchBytes(String url, Job x, long start, long len) throws IOException {
    IOException last = null;
    for (int attempt = 0; attempt < 3; attempt++) {
      try { return fetchBytesOnce(url, x, start, len); }
      catch (IOException e) { last = e; try { Thread.sleep(500L * (attempt + 1)); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw e; } }
    }
    throw last != null ? last : new IOException("fetch failed");
  }
  private byte[] fetchBytesOnce(String url, Job x, long start, long len) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    try {
      c.setConnectTimeout(15000); c.setReadTimeout(30000); c.setRequestProperty("User-Agent", x.agent); c.setRequestProperty("Accept-Encoding", "identity");
      if (x.referer != null) c.setRequestProperty("Referer", x.referer);
      String cookie = CookieManager.getInstance().getCookie(url); if (cookie != null) c.setRequestProperty("Cookie", cookie);
      if (start >= 0 && len > 0) c.setRequestProperty("Range", "bytes=" + start + "-" + (start + len - 1));
      int code = c.getResponseCode(); if (code != 200 && code != 206) throw new IOException("HTTP " + code);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (InputStream in = c.getInputStream()) { byte[] buf = new byte[65536]; for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n); }
      return out.toByteArray();
    } finally { c.disconnect(); }
  }

  private static String attr(String line, String name) { java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)" + name + "=(\"([^\"]*)\"|[^,]*)").matcher(line); if (!m.find()) return null; String v = m.group(2) != null ? m.group(2) : m.group(1); return v == null ? null : v.trim(); }
  private static String resolve(String base, String rel) { try { return new URL(new URL(base), rel).toString(); } catch (Exception e) { return rel; } }
  private static byte[] hex(String s) { s = s.replace("0x", "").replace("0X", ""); if (s.length() % 2 == 1) s = "0" + s; byte[] b = new byte[s.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16); return b; }
  private static byte[] ivOf(long n) { byte[] b = new byte[16]; for (int i = 15; i >= 0; i--) { b[i] = (byte) (n & 0xff); n >>= 8; } return b; }
  private static byte[] decrypt(byte[] data, byte[] key, byte[] iv) throws Exception { Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding"); c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv)); return c.doFinal(data); }

  private boolean remux(File ts, File mp4) {
    MediaExtractor ex = new MediaExtractor(); MediaMuxer mx = null;
    try {
      ex.setDataSource(ts.getAbsolutePath()); int n = ex.getTrackCount();
      mx = new MediaMuxer(mp4.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      Map<Integer, Integer> map = new HashMap<>();
      for (int i = 0; i < n; i++) {
        MediaFormat f = ex.getTrackFormat(i); String mime = f.getString(MediaFormat.KEY_MIME);
        if (mime == null || !(mime.startsWith("video/") || mime.startsWith("audio/"))) continue;
        ex.selectTrack(i); map.put(i, mx.addTrack(f));
      }
      if (map.isEmpty()) { mx.release(); mx = null; ex.release(); return false; }
      mx.start(); MediaCodec.BufferInfo info = new MediaCodec.BufferInfo(); ByteBuffer buf = ByteBuffer.allocate(1024 * 1024);
      while (true) {
        int idx = ex.getSampleTrackIndex(); if (idx < 0) break; Integer out = map.get(idx); if (out == null) { ex.advance(); continue; }
        buf.clear(); int size = ex.readSampleData(buf, 0); if (size < 0) break;
        info.offset = 0; info.size = size; info.presentationTimeUs = ex.getSampleTime(); info.flags = ex.getSampleFlags();
        mx.writeSampleData(out, buf, info); ex.advance();
      }
      mx.stop(); mx.release(); mx = null; ex.release(); return true;
    } catch (Exception e) { try { if (mx != null) mx.release(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } try { ex.release(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } return false; }
  }

  private void fetchHls(Job x, int turn) {
    File file = part(x);
    try {
      boolean resume = x.hlsDone > 0 && file.exists() && file.length() > 0;
      if (!resume) { file.delete(); x.hlsDone = 0; x.hlsBytes = 0; x.done = 0; } else { x.done = file.length(); x.hlsBytes = x.done; }
      x.status = 2; x.size = -1;
      String base = x.url; String text = getText(base, x); if (turn != x.turn) return;
      if (text.contains("#EXT-X-STREAM-INF")) {
        String[] lines = text.split("\\r?\\n"); long best = -1; String pick = null;
        for (int i = 0; i < lines.length; i++) {
          String l = lines[i].trim(); if (!l.startsWith("#EXT-X-STREAM-INF")) continue;
          long bw = 0; String b = attr(l, "BANDWIDTH"); try { if (b != null) bw = Long.parseLong(b); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
          for (int j = i + 1; j < lines.length; j++) { String u = lines[j].trim(); if (u.isEmpty() || u.startsWith("#")) continue; if (bw > best) { best = bw; pick = u; } break; }
        }
        if (pick == null) throw new IOException("no variant"); base = resolve(x.url, pick); text = getText(base, x);
      }
      if (turn != x.turn) return; if (!text.contains("#EXTINF")) throw new IOException("not a media playlist");
      if (!text.contains("#EXT-X-ENDLIST") && !text.toUpperCase(Locale.US).contains("#EXT-X-PLAYLIST-TYPE:VOD")) toast("بث مباشر: سيتم تنزيل الجزء الحالي");

      List<Seg> segs = new ArrayList<>(); String keyUri = null, ivHex = null, mapUri = null; long seq = 0, pendStart = -1, pendLen = -1;
      for (String raw : text.split("\\r?\\n")) {
        String l = raw.trim(); if (l.isEmpty()) continue;
        if (l.startsWith("#EXT-X-MEDIA-SEQUENCE:")) { try { seq = Long.parseLong(l.substring(l.indexOf(':') + 1).trim()); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } }
        else if (l.startsWith("#EXT-X-KEY:")) {
          String m = attr(l, "METHOD");
          if (m == null || m.equalsIgnoreCase("NONE")) { keyUri = null; ivHex = null; }
          else if (m.equalsIgnoreCase("AES-128")) { keyUri = resolve(base, attr(l, "URI")); ivHex = attr(l, "IV"); }
          else throw new IOException("unsupported encryption");
        } else if (l.startsWith("#EXT-X-MAP:")) { mapUri = resolve(base, attr(l, "URI")); }
        else if (l.startsWith("#EXT-X-BYTERANGE:")) {
          String r = l.substring(l.indexOf(':') + 1).trim(); int at = r.indexOf('@');
          try { pendLen = Long.parseLong((at < 0 ? r : r.substring(0, at)).trim()); pendStart = at < 0 ? -1 : Long.parseLong(r.substring(at + 1).trim()); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
        } else if (!l.startsWith("#")) {
          Seg s = new Seg(); s.url = resolve(base, l); s.start = pendStart; s.len = pendLen; s.keyUri = keyUri; s.ivHex = ivHex;
          if (pendStart < 0 && pendLen > 0 && !segs.isEmpty()) { Seg prev = segs.get(segs.size() - 1); s.start = prev.start + prev.len; }
          pendStart = -1; pendLen = -1; segs.add(s);
        }
      }
      if (segs.isEmpty()) throw new IOException("empty playlist");
      if (x.hlsDone > segs.size()) { x.hlsDone = 0; x.hlsBytes = 0; x.done = 0; file.delete(); resume = false; }
      byte[] key = null; String keyLoaded = null;
      try (OutputStream out = new FileOutputStream(file, resume)) {
        if (!resume && mapUri != null) { byte[] init = fetchBytes(mapUri, x, -1, -1); out.write(init); x.done += init.length; x.hlsBytes += init.length; }
        for (int i = 0; i < segs.size(); i++) {
          if (i < x.hlsDone) continue; if (turn != x.turn) return;
          Seg sg = segs.get(i); byte[] data = fetchBytes(sg.url, x, sg.start, sg.len);
          if (sg.keyUri != null) {
            if (key == null || !sg.keyUri.equals(keyLoaded)) { key = fetchBytes(sg.keyUri, x, -1, -1); keyLoaded = sg.keyUri; }
            byte[] iv = sg.ivHex != null ? hex(sg.ivHex) : ivOf(seq + i); data = decrypt(data, key, iv);
          }
          out.write(data); x.done += data.length; x.hlsBytes += data.length; x.hlsDone = i + 1; saveJobs();
        }
      }
      if (turn != x.turn) return; if (x.done <= 0 || file.length() <= 0) throw new IOException("empty");
      File outFile = file;
      if (x.name.toLowerCase(Locale.US).endsWith(".ts")) {
        File mp4 = new File(file.getParentFile(), x.id + ".mp4");
        if (remux(file, mp4)) { try { file.delete(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } outFile = mp4; x.name = x.name.replaceAll("(?i)\\.ts$", ".mp4"); x.mime = "video/mp4"; }
      }
      publish(x, outFile); x.size = x.done; x.status = 8; x.hlsDone = 0; x.hlsBytes = 0; toast("اكتمل تنزيل " + x.name);
    } catch (Exception e) { if (turn != x.turn) return; x.reason = 1004; x.status = 16; }
    saveJobs();
  }

  private void publish(Job x, File file) throws IOException {
    if (file == null || !file.exists() || file.length() <= 0) throw new IOException("empty file");
    if (android.os.Build.VERSION.SDK_INT < 29) {
      try {
        File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS); File dir = new File(pub, "WebVault"); if (!dir.exists()) dir.mkdirs();
        File dest = new File(dir, x.name); if (dest.exists()) dest.delete();
        try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(dest)) { byte[] buf = new byte[65536]; for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n); }
        if (dest.length() <= 0) { dest.delete(); throw new IOException("empty"); }
        x.uri = Uri.fromFile(dest).toString();
        try { android.media.MediaScannerConnection.scanFile(cordova.getActivity(), new String[]{dest.getAbsolutePath()}, new String[]{x.mime}, null); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
        file.delete(); return;
      } catch (Exception e) {
        File fb = new File(file.getParentFile(), x.name);
        if (!file.renameTo(fb)) { try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(fb)) { byte[] buf = new byte[65536]; for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n); } }
        if (fb.length() <= 0) { fb.delete(); throw new IOException("empty"); }
        x.uri = Uri.fromFile(fb).toString(); return;
      }
    }
    android.content.ContentResolver r = cordova.getActivity().getContentResolver(); android.content.ContentValues v = new android.content.ContentValues();
    v.put("_display_name", x.name); v.put("mime_type", x.mime); v.put("is_pending", 1); v.put("relative_path", "Download/WebVault");
    Uri uri = r.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v); if (uri == null) throw new IOException();
    try (InputStream in = new FileInputStream(file); OutputStream out = r.openOutputStream(uri)) { byte[] buf = new byte[65536]; for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n); }
    catch (IOException e) { r.delete(uri, null, null); throw e; }
    v.clear(); v.put("is_pending", 0); r.update(uri, v, null, null); x.uri = uri.toString(); file.delete();
  }

  private void showVideoButton() {
    Tab t = tabs.get(current); boolean yt = t != null && (isYtPage(t.web.getUrl()) || isTtSite(t.web.getUrl())); boolean on = visible && t != null && (yt || !t.videos.isEmpty());
    float d = cordova.getActivity().getResources().getDisplayMetrics().density;
    if (videoButton == null) {
      if (!on) return; videoButton = new android.widget.TextView(cordova.getActivity()); videoButton.setGravity(android.view.Gravity.CENTER);
      videoButton.setTextColor(0xFFFFFFFF); videoButton.setTextSize(20); android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
      circle.setShape(android.graphics.drawable.GradientDrawable.OVAL); circle.setColor(0xFF0FB5A6); videoButton.setBackground(circle); videoButton.setElevation(8 * d); videoButton.setOnClickListener(x -> chooseVideo());
      FrameLayout.LayoutParams p = new FrameLayout.LayoutParams((int) (58 * d), (int) (58 * d), android.view.Gravity.BOTTOM | android.view.Gravity.LEFT);
      p.leftMargin = (int) (16 * d); p.bottomMargin = (int) ((bottom + 16) * d); ((ViewGroup) webView.getView().getParent()).addView(videoButton, p);
    }
    videoButton.setVisibility(on ? View.VISIBLE : View.GONE); if (on) { videoButton.setText(yt ? "\u2B07" : "\u2B07 " + t.videos.size()); videoButton.bringToFront(); }
  }

  private boolean choosing;

  private void chooseVideo() {
    Tab t = tabs.get(current); if (t == null || choosing) return;
    if (isYtPage(t.web.getUrl())) { chooseYtQuality(t.web.getUrl()); return; }
    if (isTtPage(t.web.getUrl())) { chooseTt(t.web.getUrl()); return; }
    if (isTtSite(t.web.getUrl())) { toast("دوس مشاركة ← نسخ الرابط، وبعدين التنزيلات ← تنزيل من رابط"); return; }
    List<String> urls; synchronized (t.videos) { urls = new ArrayList<>(t.videos.values()); }
    String page = t.web.getUrl(), title = t.web.getTitle(), agent = t.web.getSettings().getUserAgentString(); choosing = true;
    toast("جاري فحص الفيديو…");
    cordova.getThreadPool().execute(() -> {
      List<java.util.concurrent.Callable<Long>> checks = new ArrayList<>();
      for (String url : urls) {
        if (url.contains("googlevideo.com")) { checks.add(() -> -2L); continue; }
        checks.add(() -> isHls(url) ? -1L : videoSize(url, agent, page));
      }
      long[] sizes = new long[urls.size()]; Arrays.fill(sizes, -1);
      try {
        List<java.util.concurrent.Future<Long>> results = cordova.getThreadPool().invokeAll(checks, 8, java.util.concurrent.TimeUnit.SECONDS);
        for (int i = 0; i < sizes.length; i++) try { sizes[i] = results.get(i).get(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
      } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
      List<String> found = new ArrayList<>(), names = new ArrayList<>(), audios = new ArrayList<>();
      Set<String> seenUrl = new HashSet<>();
      for (int i = 0; i < urls.size(); i++) {
        String url = cleanMediaUrl(urls.get(i));
        if (url == null || isAdUrl(url)) continue;
        if (!seenUrl.add(url)) continue;
        boolean hls = isHls(url);
        boolean yt = url.contains("googlevideo.com");
        if (!yt && sizes[i] > 0 && sizes[i] < 50000) continue;
        String key = k(url);
        String label = t.videoLabels.get(key);
        if (label == null || label.isEmpty()) label = labelFromUrl(url, t.host);
        String audio = t.videoAudio.get(key);
        if ((audio == null || audio.isEmpty()) && !t.ytAudio.isEmpty() && !isYtAudioUrl(url) && label != null && !label.contains("صوت")) {
          audio = t.ytAudio;
        }
        boolean isAudioOnly = label != null && label.contains("صوت") && !label.contains("فيديو");
        if (!isAudioOnly && audio != null && !audio.isEmpty() && !label.contains("+ صوت") && !label.contains("(فيديو+صوت)")) {
          label = label + " + صوت";
        }
        String file = yt ? "YouTube (WebView)" : String.valueOf(Uri.parse(url).getLastPathSegment());
        if (file == null || file.equals("null") || file.equals("videoplayback") || file.isEmpty()) file = (isAudioOnly ? "audio" : "video") + ".mp4";
        String size;
        if (yt) size = "جاهز للتحميل عبر WebView";
        else if (hls) size = "بث متقطع — بيتجمع في ملف واحد";
        else if (sizes[i] > 0) size = String.format(Locale.US, "%.1f MB", sizes[i] / 1048576.0);
        else size = "حجم غير معروف";
        found.add(url); audios.add(audio == null ? "" : audio);
        names.add(label + " — " + size + "\n" + file);
      }
      cordova.getActivity().runOnUiThread(() -> {
        choosing = false; if (cordova.getActivity().isFinishing() || tabs.get(current) != t || !visible) return;
        if (found.isEmpty()) { toast("لا توجد روابط فيديو قابلة للتحميل — شغّل الفيديو أولاً"); return; }
        final float density = cordova.getActivity().getResources().getDisplayMetrics().density; final int pad = (int) (16 * density);
        android.widget.LinearLayout panel = new android.widget.LinearLayout(cordova.getActivity()); panel.setOrientation(android.widget.LinearLayout.VERTICAL); panel.setPadding(pad, pad, pad, pad); panel.setBackgroundColor(0xFF0B2028);
        android.widget.TextView heading = new android.widget.TextView(cordova.getActivity()); heading.setText("تم العثور على فيديو  ▣\n" + (title == null || title.isEmpty() ? "الفيديو المكتشف" : title)); heading.setTextColor(0xFFEAFBFF); heading.setTextSize(19); heading.setGravity(android.view.Gravity.CENTER); heading.setPadding(0, 0, 0, pad); panel.addView(heading);
        android.widget.TextView hint = new android.widget.TextView(cordova.getActivity()); hint.setText("اختر الجودة المناسبة للتحميل"); hint.setTextColor(0xFFB8D0D7); hint.setTextSize(13); hint.setPadding(0, 0, 0, (int) (8 * density)); panel.addView(hint);
        android.widget.ScrollView scroll = new android.widget.ScrollView(cordova.getActivity()); android.widget.LinearLayout choices = new android.widget.LinearLayout(cordova.getActivity()); choices.setOrientation(android.widget.LinearLayout.VERTICAL);
        final int[] selected = {0}; final java.util.ArrayList<android.widget.TextView> rows = new java.util.ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
          final int index = i; android.widget.TextView item = new android.widget.TextView(cordova.getActivity()); item.setText(names.get(i) + "\nمتاح حسب المصدر"); item.setTextColor(0xFFF4FCFF); item.setTextSize(16); item.setPadding(pad, (int) (12 * density), pad, (int) (12 * density));
          android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(); bg.setColor(i == 0 ? 0xFF123F49 : 0xFF09252D); bg.setCornerRadius(18 * density); bg.setStroke((int) (1 * density), i == 0 ? 0xFF19D6D0 : 0xFF164B55); item.setBackground(bg);
          android.widget.LinearLayout.LayoutParams itemLp = new android.widget.LinearLayout.LayoutParams(-1, -2); itemLp.bottomMargin = (int) (7 * density); choices.addView(item, itemLp); rows.add(item);
          item.setOnClickListener(v -> { selected[0] = index; for (int j = 0; j < rows.size(); j++) { android.graphics.drawable.GradientDrawable b = new android.graphics.drawable.GradientDrawable(); b.setColor(j == index ? 0xFF123F49 : 0xFF09252D); b.setCornerRadius(18 * density); b.setStroke((int) (1 * density), j == index ? 0xFF19D6D0 : 0xFF164B55); rows.get(j).setBackground(b); } });
        }
        scroll.addView(choices); panel.addView(scroll, new android.widget.LinearLayout.LayoutParams(-1, (int) (300 * density)));
        android.widget.TextView downloadButton = new android.widget.TextView(cordova.getActivity()); downloadButton.setText("⬇  تحميل الفيديو"); downloadButton.setTextColor(0xFFFFFFFF); downloadButton.setTextSize(17); downloadButton.setGravity(android.view.Gravity.CENTER); downloadButton.setPadding(pad, (int) (12 * density), pad, (int) (12 * density));
        android.graphics.drawable.GradientDrawable green = new android.graphics.drawable.GradientDrawable(); green.setColor(0xFF008C3A); green.setCornerRadius(30 * density); downloadButton.setBackground(green);
        android.widget.LinearLayout.LayoutParams buttonLp = new android.widget.LinearLayout.LayoutParams(-1, -2); buttonLp.topMargin = (int) (10 * density); panel.addView(downloadButton, buttonLp);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(cordova.getActivity()).setView(panel).setNegativeButton("إلغاء", null).create();
        downloadButton.setOnClickListener(v -> {
          int choice = selected[0];
          String chosen = found.get(choice), chosenAudio = audios.get(choice);
          if (chosen.contains("googlevideo.com")) startYtJsJob(chosen, chosenAudio, page, t.web);
          else download(chosen, agent, null, "video/mp4", page, t.web, chosenAudio);
          toast("بدأ التنزيل"); dialog.dismiss();
        });
        dialog.show();
      });
    });
  }

  private long videoSize(String url, String agent, String referer) {
    HttpURLConnection c = null;
    try {
      String cleanU = cleanMediaUrl(url);
      boolean isYt = cleanU.toLowerCase(Locale.US).contains("googlevideo.com");
      c = (HttpURLConnection) new URL(cleanU).openConnection();
      c.setInstanceFollowRedirects(true);
      c.setConnectTimeout(5000); c.setReadTimeout(5000);
      c.setRequestProperty("User-Agent", agent); c.setRequestProperty("Accept-Encoding", "identity"); c.setRequestProperty("Range", "bytes=0-0");
      if (referer != null) c.setRequestProperty("Referer", referer);
      if (isYt) c.setRequestProperty("Origin", "https://www.youtube.com");
      String cookie = CookieManager.getInstance().getCookie(cleanU); if (cookie != null) c.setRequestProperty("Cookie", cookie);
      int code = c.getResponseCode();
      if (code == 206) {
        String range = c.getHeaderField("Content-Range");
        if (range != null && range.contains("/")) {
          String total = range.substring(range.lastIndexOf('/') + 1).trim();
          if (!total.equals("*")) return Long.parseLong(total);
        }
      }
      if (code == 200 || code == 206) {
        long cl = c.getContentLengthLong();
        if (cl > 0) return cl;
      }
    } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } finally { if (c != null) c.disconnect(); }
    return -1;
  }

  private void showProgress(int p) {
    float d = cordova.getActivity().getResources().getDisplayMetrics().density;
    if (loading == null) {
      loading = new android.widget.ProgressBar(cordova.getActivity(), null, android.R.attr.progressBarStyleHorizontal);
      loading.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFE53935)); loading.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF8A8F94)); loading.setProgressBackgroundTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
      ((ViewGroup) webView.getView().getParent()).addView(loading, new FrameLayout.LayoutParams(-1, (int) (4 * d)));
    }
    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) loading.getLayoutParams(); lp.topMargin = (int) (top * d); loading.setLayoutParams(lp);
    loading.setProgress(p); loading.setVisibility(visible && p < 100 ? View.VISIBLE : View.GONE); loading.bringToFront();
  }
  private void hideFull() {
    if (full != null) brightness(-1f); if (full == null) return; ((ViewGroup) full.getParent()).removeView(full); full = null; cordova.getActivity().setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); fullDone.onCustomViewHidden(); }

  private static boolean matches(Set<String> set, String h) { while (true) { if (set.contains(h)) return true; int i = h.indexOf('.'); if (i < 0) return false; h = h.substring(i + 1); } }
  private static String site(String h) { String[] p = h.split("\\."); if (p.length < 2) return h; if (p.length >= 3) { String last2 = p[p.length - 2] + "." + p[p.length - 1]; if (TLD2.contains(last2)) return p[p.length - 3] + "." + last2; } return p[p.length - 2] + "." + p[p.length - 1]; }

  private void emit(String type, int id, String url, int n) {
    if (events == null) return;
    try { PluginResult r = new PluginResult(PluginResult.Status.OK, new JSONObject().put("type", type).put("id", id).put("url", url).put("n", n)); r.setKeepCallback(true); events.sendPluginResult(r); } catch (JSONException ignored) {}
  }

  private static int parse(Reader in, Set<String> b, Set<String> t, Set<String> al) throws IOException {
    int n = 0; BufferedReader r = new BufferedReader(in);
    for (String l; (l = r.readLine()) != null; ) {
      l = l.trim(); if (l.isEmpty() || l.startsWith("!") || l.startsWith("[") || l.startsWith("#")) continue;
      boolean allow = false; if (l.startsWith("@@")) { allow = true; l = l.substring(2); }
      String[] parts = l.split("\\s+");
      if (parts.length >= 2 && (parts[0].equals("0.0.0.0") || parts[0].equals("127.0.0.1") || parts[0].equals("::1"))) {
        String h = parts[1].toLowerCase(Locale.US); if (allow ? al.add(h) : b.add(h)) n++; continue;
      }
      boolean thirdParty = false; int dollar = l.indexOf('$'); String opts = "";
      if (dollar >= 0) { opts = l.substring(dollar + 1).toLowerCase(Locale.US); l = l.substring(0, dollar); }
      if (opts.contains("third-party") || opts.contains("3p")) thirdParty = true;
      String h = null;
      if (l.startsWith("||")) {
        h = l.substring(2); int end = h.length(); int c = h.indexOf('^'); if (c >= 0 && c < end) end = c; int s = h.indexOf('/'); if (s >= 0 && s < end) end = s; h = h.substring(0, end);
      } else if (l.startsWith("|")) {
        String tmp = l.substring(1); int s = tmp.indexOf("://");
        if (s >= 0) { String rest = tmp.substring(s + 3); int e = rest.length(); int sl = rest.indexOf('/'); if (sl >= 0) e = sl; int c = rest.indexOf('^'); if (c >= 0 && c < e) e = c; h = rest.substring(0, e); }
      } else if (l.matches("^[a-zA-Z0-9*._-]+\\.[a-zA-Z]{2,}.*")) {
        h = l; int e = h.length(); int sl = h.indexOf('/'); if (sl >= 0) e = sl; int c = h.indexOf('^'); if (c >= 0 && c < e) e = c; h = h.substring(0, e);
      }
      if (h == null) continue; h = h.toLowerCase(Locale.US).trim(); if (h.startsWith("*.")) h = h.substring(2);
      if (!h.contains(".") || h.contains(" ")) continue;
      // قاعدة حجب ليها مسار أو شرط (script, image, popup, domain=...) ماتحجبش الدومين كله
      if (!allow) {
        String low = l.toLowerCase(Locale.US); int at = low.indexOf(h);
        String rest = at < 0 ? "" : low.substring(at + h.length());
        if (!rest.isEmpty() && !rest.equals("^") && !rest.equals("^|") && !rest.equals("/")) continue;
        boolean narrow = false;
        for (String o : opts.split(",")) if (!o.isEmpty() && !o.matches("third-party|3p|all|important|document|doc")) narrow = true;
        if (narrow) continue;
      }
      Set<String> target = allow ? al : thirdParty ? t : b; if (target.add(h)) n++;
    }
    return n;
  }

  private File dir() { File f = new File(cordova.getContext().getFilesDir(), "filters"); f.mkdirs(); return f; }
  private synchronized int loadRules() {
    Set<String> b = new HashSet<>(Arrays.asList(
      "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com", "adnxs.com",
      "1xbet.com", "1xbet.eg", "1xbet.com.eg", "melbet.com", "linebet.com", "mostbet.com", "betwinner.com",
      "vip200eg.com", "adsterra.com", "propellerads.com", "popads.net", "popcash.net", "onclickads.net",
      "exoclick.com", "juicyads.com", "trafficjunky.net", "mgid.com", "taboola.com", "outbrain.com",
      "revcontent.com", "bidvertiser.com", "adcash.com", "clickadu.com", "hilltopads.net", "a-ads.com",
      "googletagmanager.com", "googletagservices.com", "connect.facebook.net"
    ));
    Set<String> t = new HashSet<>(), al = new HashSet<>(); int n = b.size();
    Set<String> offLists = prefSet("off"); android.content.SharedPreferences.Editor ed = fprefs().edit();
    for (File f : dir().listFiles()) if (f.getName().endsWith(".txt") && !offLists.contains(f.getName())) try (Reader r = new FileReader(f)) { int c = parse(r, b, t, al); n += c; ed.putInt("n_" + f.getName(), c); } catch (IOException ignored) {}
    ed.apply();
    StringBuilder paths = new StringBuilder();
    for (File f : dir().listFiles()) if (f.getName().endsWith(".txt") && !offLists.contains(f.getName())) paths.append(f.getAbsolutePath()).append('\n');
    AdBlock.reload(paths.toString());
    block = b; third = t; allow = al; emit("rules", 0, "", n); return n;
  }

  private synchronized void update(JSONArray urls, CallbackContext cb) {
    int failed = 0;
    try {
      Set<String> all = new LinkedHashSet<>();
      for (int i = 0; i < urls.length(); i++) all.add(urls.getString(i));
      all.addAll(prefSet("custom")); all.removeAll(prefSet("removed"));
      urls = new JSONArray(all);
    } catch (JSONException ignored) {}
    String urlStr = urls.toString().replace("\\/", "/");
    for (File f : dir().listFiles()) if (!f.getName().equals(MANUAL) && !urlStr.contains(decode(f.getName()))) f.delete();
    for (int i = 0; i < urls.length(); i++) {
      File tmp = new File(dir(), "download.tmp");
      try {
        String url = urls.getString(i); HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(); c.setConnectTimeout(15000); c.setReadTimeout(30000);
        if (c.getResponseCode() != 200) throw new IOException();
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) { byte[] buf = new byte[16384]; for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n); }
        try (Reader r = new FileReader(tmp)) { if (parse(r, new HashSet<>(), new HashSet<>(), new HashSet<>()) == 0) throw new IOException(); }
        if (!tmp.renameTo(new File(dir(), URLEncoder.encode(url, "UTF-8") + ".txt"))) throw new IOException();
      } catch (Exception e) { failed++; tmp.delete(); }
    }
    loadRules(); cb.success(failed);
  }
  private static final String MANUAL = "manual.txt";
  private android.content.SharedPreferences fprefs() { return cordova.getContext().getSharedPreferences("filters", Context.MODE_PRIVATE); }
  private Set<String> prefSet(String key) { return new HashSet<>(fprefs().getStringSet(key, new HashSet<>())); }
  private void prefSet(String key, String value, boolean add) { Set<String> s = prefSet(key); if (add) s.add(value); else s.remove(value); fprefs().edit().putStringSet(key, s).apply(); }
  private File listFile(String url) throws IOException { return new File(dir(), url.equals("manual") ? MANUAL : URLEncoder.encode(url, "UTF-8") + ".txt"); }

  private static void copy(InputStream in, OutputStream out) throws IOException { byte[] buf = new byte[16384]; for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n); }

  private void filterAction(String action, JSONArray a, CallbackContext cb) throws Exception {
    if (action.equals("flticon")) { cb.success(icon(a.getString(0))); return; }
    synchronized (this) {
      if (action.equals("fltget")) {
        String url = a.getString(0); File tmp = new File(dir(), "one.tmp");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
          c.setConnectTimeout(15000); c.setReadTimeout(30000);
          if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
          try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(tmp)) { copy(in, o); }
          try (Reader r = new FileReader(tmp)) { if (parse(r, new HashSet<>(), new HashSet<>(), new HashSet<>()) == 0) throw new IOException("الرابط ده مش قائمة فلاتر"); }
          if (!tmp.renameTo(listFile(url))) throw new IOException("تعذر الحفظ");
          prefSet("custom", url, true); prefSet("removed", url, false);
        } finally { c.disconnect(); tmp.delete(); }
        loadRules();
      } else if (action.equals("fltset")) {
        prefSet("off", listFile(a.getString(0)).getName(), !a.getBoolean(1)); loadRules();
      } else if (action.equals("fltdel")) {
        String url = a.getString(0); File f = listFile(url); f.delete();
        prefSet("off", f.getName(), false); prefSet("custom", url, false); prefSet("removed", url, true); loadRules();
      } else if (action.equals("fltsavemanual")) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dir(), MANUAL)), "UTF-8")) { w.write(a.getString(0)); }
        loadRules();
      }
      JSONArray lists = new JSONArray(); Set<String> offLists = prefSet("off");
      for (File f : dir().listFiles()) if (f.getName().endsWith(".txt") && !f.getName().equals(MANUAL))
        lists.put(new JSONObject().put("url", decode(f.getName())).put("count", fprefs().getInt("n_" + f.getName(), 0)).put("size", f.length()).put("date", f.lastModified()).put("on", !offLists.contains(f.getName())));
      File m = new File(dir(), MANUAL); String manual = "";
      if (m.exists()) try (InputStream in = new FileInputStream(m)) { ByteArrayOutputStream o = new ByteArrayOutputStream(); copy(in, o); manual = o.toString("UTF-8"); }
      cb.success(new JSONObject().put("total", block.size() + third.size() + allow.size()).put("lists", lists).put("manual", manual));
    }
  }

  // site icon: fetched once, then always read from disk (works offline)
  private String icon(String origin) throws IOException {
    File folder = new File(cordova.getContext().getFilesDir(), "icons"); folder.mkdirs();
    File f = new File(folder, URLEncoder.encode(origin, "UTF-8"));
    for (String path : new String[]{"/apple-touch-icon.png", "/favicon.ico"}) {
      if (f.exists() && f.length() > 0) break;
      HttpURLConnection c = null;
      try {
        c = (HttpURLConnection) new URL(origin + path).openConnection(); c.setConnectTimeout(8000); c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", System.getProperty("http.agent"));
        if (c.getResponseCode() != 200) continue;
        android.graphics.Bitmap bmp;
        try (InputStream in = c.getInputStream()) { bmp = android.graphics.BitmapFactory.decodeStream(in); }
        if (bmp == null) continue;
        try (OutputStream o = new FileOutputStream(f)) { android.graphics.Bitmap.createScaledBitmap(bmp, 128, 128, true).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); }
      } catch (IOException e) { android.util.Log.w("WebVault", e); } finally { if (c != null) c.disconnect(); }
    }
    if (!f.exists() || f.length() == 0) throw new IOException("no icon");
    try (InputStream in = new FileInputStream(f)) { ByteArrayOutputStream o = new ByteArrayOutputStream(); copy(in, o); return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP); }
  }

  private static String decode(String name) { try { return URLDecoder.decode(name.replaceAll("\\.txt$", ""), "UTF-8"); } catch (Exception e) { return name; } }

  @Override public void onDestroy() {
    try { for (Tab t : tabs.values()) { try { ((ViewGroup) t.web.getParent()).removeView(t.web); t.web.destroy(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); } } tabs.clear(); for (Job x : jobs.values()) x.turn++; saveJobs(); } catch (Exception ignored) { android.util.Log.w("WebVault", ignored); }
    super.onDestroy();
  }
}
