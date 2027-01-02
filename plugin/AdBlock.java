package com.webvault;

/** Brave adblock-rust through JNI. Falls back to the old Java rules if the library is missing. */
final class AdBlock {
  static volatile boolean ready;
  private static boolean available;

  static {
    try { System.loadLibrary("wvadblock"); available = true; }
    catch (Throwable e) { android.util.Log.w("WebVault", e); }
  }

  static void reload(String paths) {
    if (!available) return;
    try { ready = load(paths); }
    catch (Throwable e) { ready = false; android.util.Log.w("WebVault", e); }
  }

  private static native boolean load(String paths);
  static native boolean check(String url, String source, String type);
}
