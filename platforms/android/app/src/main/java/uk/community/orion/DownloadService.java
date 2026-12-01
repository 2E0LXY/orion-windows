package uk.community.orion;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.*;

/** Keeps the process, CPU and Wi-Fi awake while Orion's own downloads run, with a progress notification. */
public final class DownloadService extends Service {
 static final String CHANNEL = "orion_downloads";
 static final int ID = 7101;
 private static int active;
 private PowerManager.WakeLock wake;
 private WifiManager.WifiLock wifi;
 private final Handler h = new Handler(Looper.getMainLooper());
 private final Runnable tick = new Runnable() { public void run() { post(); h.postDelayed(this, 1000); } };

 static synchronized void begin(Context c) {
  active++;
  try {
   Context app = c.getApplicationContext();
   Intent i = new Intent(app, DownloadService.class);
   if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i); else app.startService(i);
  } catch (Exception ignored) { /* started from background or not allowed: download still runs */ }
 }
 static synchronized void end(Context c) {
  active = Math.max(0, active - 1);
  if (active == 0) try { c.getApplicationContext().stopService(new Intent(c.getApplicationContext(), DownloadService.class)); } catch (Exception ignored) {}
 }
 static void channel(Context c) {
  if (Build.VERSION.SDK_INT < 26) return;
  NotificationManager nm = c.getSystemService(NotificationManager.class);
  if (nm.getNotificationChannel(CHANNEL) == null) {
   NotificationChannel ch = new NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW);
   ch.setDescription("Progress of OrionX downloads and updates");
   nm.createNotificationChannel(ch);
  }
 }
 private Notification build() {
  ParallelDownload.State s = ParallelDownload.snapshot();
  String title = "OrionX download", text = "Downloading…";
  int max = 0, done = 0;
  if (s != null && !s.finished) {
   title = s.name;
   if (s.total > 0) { max = 1000; done = (int) (s.done.get() * 1000 / s.total); text = (done / 10) + "% · " + s.status; }
   else text = s.status;
  } else if (UpdateChecker.busy.get()) { title = "OrionX update"; text = "Downloading update…"; }
  Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
  Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
  PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(title).setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pi);
  if (max > 0) b.setProgress(max, done, false); else b.setProgress(0, 0, true);
  return b.build();
 }
 private void post() {
  try { getSystemService(NotificationManager.class).notify(ID, build()); } catch (Exception ignored) {}
 }
 @Override public void onCreate() {
  super.onCreate();
  channel(this);
  if (Build.VERSION.SDK_INT >= 29) startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC); else startForeground(ID, build());
  PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
  wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "orionx:download");
  wake.setReferenceCounted(false); wake.acquire(6L * 60 * 60 * 1000);
  WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
  if (wm != null) {
   wifi = wm.createWifiLock(Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_HIGH_PERF : WifiManager.WIFI_MODE_FULL, "orionx:download");
   wifi.setReferenceCounted(false); wifi.acquire();
  }
  h.post(tick);
 }
 @Override public int onStartCommand(Intent i, int f, int id) { return START_NOT_STICKY; }
 @Override public void onTimeout(int startId, int type) { stopSelf(); }
 @Override public void onDestroy() {
  h.removeCallbacks(tick);
  if (wake != null && wake.isHeld()) wake.release();
  if (wifi != null && wifi.isHeld()) wifi.release();
  if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
  super.onDestroy();
 }
 @Override public IBinder onBind(Intent i) { return null; }
}
