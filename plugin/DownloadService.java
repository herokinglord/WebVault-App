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

  @Override public void onCreate() {
    super.onCreate();
    Notification.Builder b;
    if (Build.VERSION.SDK_INT >= 26) {
      getSystemService(NotificationManager.class).createNotificationChannel(
        new NotificationChannel("downloads", "التنزيلات", NotificationManager.IMPORTANCE_LOW));
      b = new Notification.Builder(this, "downloads");
    } else b = new Notification.Builder(this);
    Notification n = b.setSmallIcon(android.R.drawable.stat_sys_download)
      .setContentTitle("جاري التنزيل…").setOngoing(true).build();
    if (Build.VERSION.SDK_INT >= 29) startForeground(41, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    else startForeground(41, n);
    try {
      wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "webvault:download");
      wake.acquire(6 * 60 * 60 * 1000L);
      wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "webvault:download");
      wifi.acquire();
    } catch (Exception e) { android.util.Log.w("WebVault", e); }
  }

  @Override public int onStartCommand(Intent i, int flags, int id) { return START_NOT_STICKY; }
  @Override public IBinder onBind(Intent i) { return null; }
  public void onTimeout(int startId, int type) { stopSelf(); }

  @Override public void onDestroy() {
    if (wake != null && wake.isHeld()) wake.release();
    if (wifi != null && wifi.isHeld()) wifi.release();
    super.onDestroy();
  }
}
