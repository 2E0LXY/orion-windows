package uk.community.orion.dm;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Build;

/** Notifications and alarms for the download manager. */
public final class Notes {
 public static final String CHANNEL = "orion_downloads", CHANNEL_DONE = "orion_downloads_done";
 public static final int FOREGROUND_ID = 7301;

 public static void ensureChannels(Context c) {
  if (Build.VERSION.SDK_INT < 26) return;
  NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
  nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Download progress", NotificationManager.IMPORTANCE_LOW));
  nm.createNotificationChannel(new NotificationChannel(CHANNEL_DONE, "Download results", NotificationManager.IMPORTANCE_DEFAULT));
 }

 static Notification.Builder builder(Context c, String channel) {
  return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel) : new Notification.Builder(c);
 }

 static PendingIntent open(Context c) {
  Intent i = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
  if (i == null) i = new Intent();
  return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
 }

 public static void done(Context c, DownloadItem d) {
  try {
   ensureChannels(c);
   Notification n = builder(c, CHANNEL_DONE).setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Download complete").setContentText(d.name + (d.verified.isEmpty() ? "" : " · " + d.verified)).setContentIntent(open(c)).setAutoCancel(true).build();
   ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(d.id.hashCode(), n);
  } catch (RuntimeException ignored) { }
 }

 public static void error(Context c, DownloadItem d) {
  try {
   ensureChannels(c);
   Notification n = builder(c, CHANNEL_DONE).setSmallIcon(android.R.drawable.stat_notify_error).setContentTitle("Download failed").setContentText(d.name + " · " + d.error).setContentIntent(open(c)).setAutoCancel(true).build();
   ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(d.id.hashCode(), n);
  } catch (RuntimeException ignored) { }
 }

 public static Notification summary(Context c, int active, int queued, double bps) {
  ensureChannels(c);
  String text = active + " active" + (queued > 0 ? " · " + queued + " queued" : "") + (bps > 0 ? String.format(java.util.Locale.UK, " · %.2f MB/s", bps / 1048576.0) : "");
  return builder(c, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Orion downloads").setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(c)).build();
 }

 /** Wakes the app at the next scheduled start. Uses an exact alarm when permitted so the foreground service may start. */
 public static void rescheduleAlarm(Context c, DownloadCore core) {
  try {
   AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
   PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, ScheduleReceiver.class).setAction("uk.community.orion.dm.WAKE"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
   long when = core.nextWake();
   if (when <= 0) { am.cancel(pi); return; }
   if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
   else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
  } catch (RuntimeException ignored) { }
 }
}
