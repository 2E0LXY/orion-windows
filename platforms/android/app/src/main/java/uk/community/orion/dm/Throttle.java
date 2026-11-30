package uk.community.orion.dm;

/** Token-bucket limiter. A limit of 0 means unlimited. */
public final class Throttle {
 private volatile long bytesPerSecond;
 private double tokens;
 private long last = System.nanoTime();

 public Throttle(long bytesPerSecond) { this.bytesPerSecond = Math.max(0, bytesPerSecond); }
 public void setLimit(long bps) { bytesPerSecond = Math.max(0, bps); }
 public long limit() { return bytesPerSecond; }

 /** Blocks until n bytes may be consumed. Returns false if interrupted. */
 public boolean acquire(int n) {
  long limit = bytesPerSecond;
  if (limit <= 0) return true;
  long waitMs = 0;
  synchronized (this) {
   long now = System.nanoTime();
   tokens = Math.min(limit, tokens + (now - last) / 1e9 * limit);
   last = now;
   tokens -= n;
   if (tokens < 0) waitMs = (long) Math.ceil(-tokens / limit * 1000.0);
  }
  if (waitMs > 0) {
   try { Thread.sleep(Math.min(waitMs, 2000)); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
  }
  return true;
 }
}
