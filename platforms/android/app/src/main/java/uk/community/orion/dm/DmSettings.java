package uk.community.orion.dm;

import android.content.*;

/** Persistent download-manager preferences. */
public final class DmSettings {
 private final SharedPreferences p;
 public DmSettings(Context c) { p = c.getApplicationContext().getSharedPreferences("orion_dm", Context.MODE_PRIVATE); }

 public long globalLimit() { return p.getLong("limit", 0); }
 public int maxConcurrent() { return Math.max(1, p.getInt("concurrent", 3)); }
 public int connections() { return Math.max(1, Math.min(16, p.getInt("connections", 4))); }
 public boolean wifiOnly() { return p.getBoolean("wifiOnly", false); }
 public String proxyType() { return p.getString("proxyType", "NONE"); }
 public String proxyHost() { return p.getString("proxyHost", ""); }
 public int proxyPort() { return p.getInt("proxyPort", 0); }
 public String proxyUser() { return p.getString("proxyUser", ""); }
 public String proxyPass() { return p.getString("proxyPass", ""); }
 public String defaultPost() { return p.getString("post", "NONE"); }
 public boolean scheduleEnabled() { return p.getBoolean("schedOn", false); }
 public int scheduleStart() { return p.getInt("schedStart", 60); }    // minutes after midnight
 public int scheduleEnd() { return p.getInt("schedEnd", 420); }
 public boolean intercept() { return p.getBoolean("intercept", true); }
 public boolean seed() { return p.getBoolean("seed", false); }
 public long quotaBytes() { return p.getLong("quota", 0); }
 public boolean quotaMonthly() { return p.getBoolean("quotaMonthly", false); }

 public SharedPreferences.Editor edit() { return p.edit(); }

 /** Pushes the stored values into the process-wide singletons. */
 public void apply() {
  NetConfig.configure(proxyType(), proxyHost(), proxyPort(), proxyUser(), proxyPass());
  Quota.configure(quotaBytes(), quotaMonthly(), p.getLong("quotaUsed", 0), p.getLong("quotaStart", 0));
  Quota.persist = () -> p.edit().putLong("quotaUsed", Quota.used()).putLong("quotaStart", Quota.periodStartMillis()).apply();
  TorrentEngine.seedAfterFinish = seed();
 }

 /** True when {@code minuteOfDay} lies in [start, end), wrapping past midnight. */
 public static boolean inWindow(int minuteOfDay, int start, int end) {
  if (start == end) return true;
  return start < end ? minuteOfDay >= start && minuteOfDay < end : minuteOfDay >= start || minuteOfDay < end;
 }
}
