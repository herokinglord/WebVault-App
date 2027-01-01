package com.webvault;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Keeps the process, CPU and Wi-Fi awake while downloads are running. */
public class DownloadService extends Service {
  private PowerManager.WakeLock wake;
  private WifiManager.WifiLock wifi;

  interface Source { String[] get(); }
  static volatile Source source;

  private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
  private final Runnable tick = new Runnable() {
    @Override public void run() {
      try {
        String[] p = source == null ? null : source.get();
        if (p != null) getSystemService(NotificationManager.class).notify(41, build(p[0], p[1], Integer.parseInt(p[2])));
      } catch (Exception e) { android.util.Log.w("WebVault", e); }
      handler.postDelayed(this, 1000);
    }
  };

  private Notification build(String title, String text, int percent) {
    Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "downloads") : new Notification.Builder(this);
    b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(title).setContentText(text)
      .setOngoing(true).setOnlyAlertOnce(true).setProgress(100, Math.max(0, percent), percent < 0);
    Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
    if (open != null) b.setContentIntent(android.app.PendingIntent.getActivity(this, 0, open, android.app.PendingIntent.FLAG_IMMUTABLE));
    return b.build();
  }

  @Override public void onCreate() {
    super.onCreate();
    if (Build.VERSION.SDK_INT >= 26) {
      getSystemService(NotificationManager.class).createNotificationChannel(
        new NotificationChannel("downloads", "التنزيلات", NotificationManager.IMPORTANCE_LOW));
    }
    Notification n = build("جاري التنزيل…", "", -1);
    if (Build.VERSION.SDK_INT >= 29) startForeground(41, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    else startForeground(41, n);
    try {
      wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "webvault:download");
      wake.acquire(6 * 60 * 60 * 1000L);
      wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "webvault:download");
      wifi.acquire();
    } catch (Exception e) { android.util.Log.w("WebVault", e); }
    handler.post(tick);
  }

  @Override public int onStartCommand(Intent i, int flags, int id) { return START_NOT_STICKY; }
  @Override public IBinder onBind(Intent i) { return null; }
  public void onTimeout(int startId, int type) { stopSelf(); }

  @Override public void onDestroy() {
    handler.removeCallbacks(tick);
    if (wake != null && wake.isHeld()) wake.release();
    if (wifi != null && wifi.isHeld()) wifi.release();
    super.onDestroy();
  }
}
