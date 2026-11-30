package uk.community.orion.dm;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;

/** Foreground service that keeps the queue alive while transfers run. */
public final class DownloadService extends Service {
 private DownloadCore core; private DownloadCore.Listener listener; private long lastPost;
 private final Handler main = new Handler(Looper.getMainLooper());

 @Override public IBinder onBind(Intent i) { return null; }

 @Override public int onStartCommand(Intent i, int flags, int id) {
  core = DownloadCore.get(this);
  Notification n = Notes.summary(this, 0, 0, 0);
  if (Build.VERSION.SDK_INT >= 29) startForeground(Notes.FOREGROUND_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC); else startForeground(Notes.FOREGROUND_ID, n);
  if (listener == null) {
   listener = () -> main.post(this::refresh);
   core.addListener(listener);
  }
  core.start();
  main.post(this::refresh);
  return START_STICKY;
 }

 private void refresh() {
  if (core == null) return;
  int active = 0, queued = 0; double bps = 0;
  for (DownloadItem d : core.snapshot()) {
   if (d.state == DownloadItem.State.RUNNING || d.state == DownloadItem.State.VERIFYING) { active++; bps += d.bytesPerSecond; }
   else if (d.state == DownloadItem.State.QUEUED || d.state == DownloadItem.State.SCHEDULED) queued++;
  }
  if (active == 0 && queued == 0) { stopForeground(true); Notes.rescheduleAlarm(this, core); stopSelf(); return; }
  long now = SystemClock.elapsedRealtime();
  if (now - lastPost < 1500) return; lastPost = now;
  ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(Notes.FOREGROUND_ID, Notes.summary(this, active, queued, bps));
 }

 /** Android 15 caps dataSync foreground services at six hours; pause cleanly and requeue. */
 @Override public void onTimeout(int startId, int fgsType) {
  if (core != null) { for (DownloadItem d : core.snapshot()) if (d.isActive()) core.pause(d.id); }
  stopSelf();
 }

 @Override public void onDestroy() { if (core != null && listener != null) core.removeListener(listener); super.onDestroy(); }

 public static void ensureRunning(Context c) {
  Intent s = new Intent(c, DownloadService.class);
  try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s); } catch (RuntimeException ignored) { }
 }
}
