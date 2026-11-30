package uk.community.orion.dm;

import android.content.*;
import android.os.Build;

/** Fired by the alarm set for scheduled downloads and by boot completion; restarts the queue service. */
public final class ScheduleReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context c, Intent i) {
  DownloadCore core = DownloadCore.get(c);
  if (!core.busy()) { Notes.rescheduleAlarm(c, core); return; }
  Intent s = new Intent(c, DownloadService.class);
  try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s); } catch (RuntimeException ignored) { }
 }
}
