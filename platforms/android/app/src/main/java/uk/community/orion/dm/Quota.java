package uk.community.orion.dm;

import java.util.concurrent.atomic.AtomicLong;

/** Rolling data-use quota (daily or monthly). Limit 0 disables it. */
public final class Quota {
 private static volatile long limit; private static volatile long periodStart; private static volatile long periodEnd; private static volatile boolean monthly;
 private static final AtomicLong used = new AtomicLong();
 public static volatile Runnable persist = () -> { };

 public static synchronized void configure(long limitBytes, boolean perMonth, long usedBytes, long start) {
  limit = Math.max(0, limitBytes); monthly = perMonth; used.set(Math.max(0, usedBytes)); periodStart = start; periodEnd = 0;
 }
 public static long used() { roll(); return used.get(); }
 public static long periodStartMillis() { return periodStart; }
 public static long limit() { return limit; }
 public static boolean exhausted() { roll(); return limit > 0 && used.get() >= limit; }
 public static void add(long n) { roll(); used.addAndGet(n); }
 public static void reset() { used.set(0); periodStart = System.currentTimeMillis(); periodEnd = 0; persist.run(); }

 private static void roll() {
  long now = System.currentTimeMillis();
  if (periodStart != 0 && now >= periodStart && now < periodEnd) return;
  java.util.Calendar a = java.util.Calendar.getInstance(), b = java.util.Calendar.getInstance();
  a.setTimeInMillis(periodStart); b.setTimeInMillis(now);
  boolean newPeriod = monthly ? a.get(java.util.Calendar.MONTH) != b.get(java.util.Calendar.MONTH) || a.get(java.util.Calendar.YEAR) != b.get(java.util.Calendar.YEAR)
    : a.get(java.util.Calendar.DAY_OF_YEAR) != b.get(java.util.Calendar.DAY_OF_YEAR) || a.get(java.util.Calendar.YEAR) != b.get(java.util.Calendar.YEAR);
  if (periodStart == 0 || newPeriod) { used.set(0); periodStart = now; }
  java.util.Calendar e = java.util.Calendar.getInstance(); e.setTimeInMillis(periodStart);
  e.set(java.util.Calendar.HOUR_OF_DAY, 0); e.set(java.util.Calendar.MINUTE, 0); e.set(java.util.Calendar.SECOND, 0); e.set(java.util.Calendar.MILLISECOND, 0);
  if (monthly) { e.set(java.util.Calendar.DAY_OF_MONTH, 1); e.add(java.util.Calendar.MONTH, 1); } else e.add(java.util.Calendar.DAY_OF_YEAR, 1);
  periodEnd = e.getTimeInMillis();
 }
}
