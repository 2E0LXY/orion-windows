package uk.community.orion.dm;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Multi-connection downloader with dynamic segment splitting, per-segment resume, mirror failover,
 * link refresh on expiry, bandwidth limiting and error back-off. Works on any {@link Source}.
 */
public final class SegmentedDownload {
 public interface Hooks {
  /** Called ~1/s and on completion so the caller can persist the item. */
  void progress(DownloadItem d);
  /** Try to obtain a fresh URL for an expired link; return the new URL or null. */
  String refresh(DownloadItem d);
 }

 static final int MAX_ATTEMPTS = 8;
 static final long MIN_SPLIT = 1L << 20;
 static final int BUF = 64 * 1024;

 static final class Seg {
  long pos, end; boolean owned;
  Seg(long p, long e) { pos = p; end = e; }
 }

 private final DownloadItem d;
 private final List<String> urls;           // urls.get(0) is the primary, the rest are mirrors
 private final Net.Ctx ctx;
 private final File work;
 private final Throttle global, own;
 private final Hooks hooks;
 private final List<Seg> segs = new ArrayList<>();
 private final Set<InputStream> open = Collections.synchronizedSet(new HashSet<>());
 private final AtomicBoolean stop = new AtomicBoolean();
 private final AtomicLong streamed = new AtomicLong();   // for unknown-size downloads
 private final Set<Integer> badSources = Collections.synchronizedSet(new HashSet<>());
 private volatile IOException failure;
 private volatile boolean changed;
 private FileChannel ch;
 private long lastRefresh; private String refreshed;
 static volatile long backoffBaseMs = 500;

 public SegmentedDownload(DownloadItem d, File work, Net.Ctx ctx, Throttle global, Throttle own, Hooks hooks) {
  this.d = d; this.work = work; this.ctx = ctx; this.global = global; this.own = own; this.hooks = hooks;
  urls = new ArrayList<>(); urls.add(d.url); for (String m : d.mirrors) if (!urls.contains(m)) urls.add(m);
 }

 public void stop() {
  stop.set(true);
  synchronized (open) { for (InputStream s : open) try { s.close(); } catch (IOException ignored) { } }
 }

 private void buildSegments() {
  segs.clear();
  boolean resumable = d.rangeable && d.total > 0;
  if (resumable && d.segPos.length > 0 && d.segPos.length == d.segEnd.length && work.exists() && work.length() == d.total) {
   for (int i = 0; i < d.segPos.length; i++) segs.add(new Seg(d.segPos[i], d.segEnd[i]));
   return;
  }
  d.done = 0; streamed.set(0);
  if (!resumable) { segs.add(new Seg(0, d.total > 0 ? d.total : Long.MAX_VALUE)); return; }
  int n = (int) Math.max(1, Math.min(Math.min(d.connections, 16), d.total / MIN_SPLIT));
  long chunk = d.total / n;
  for (int i = 0; i < n; i++) segs.add(new Seg(i * chunk, i == n - 1 ? d.total : (i + 1) * chunk));
 }

 private synchronized void snapshot() {
  d.segPos = new long[segs.size()]; d.segEnd = new long[segs.size()];
  long remaining = 0;
  for (int i = 0; i < segs.size(); i++) { Seg s = segs.get(i); d.segPos[i] = s.pos; d.segEnd[i] = s.end; remaining += Math.max(0, s.end - s.pos); }
  d.done = d.total > 0 && d.rangeable ? d.total - remaining : streamed.get();
 }

 private synchronized Seg claim() {
  for (Seg s : segs) if (!s.owned && s.pos < s.end) { s.owned = true; return s; }
  Seg best = null;
  for (Seg s : segs) if (s.owned && s.end != Long.MAX_VALUE && s.end - s.pos > MIN_SPLIT && (best == null || s.end - s.pos > best.end - best.pos)) best = s;
  if (best == null || !d.rangeable) return null;
  long mid = best.pos + (best.end - best.pos) / 2;
  Seg n = new Seg(mid, best.end); n.owned = true; best.end = mid; segs.add(n);
  return n;
 }

 private synchronized void release(Seg s) { s.owned = false; }
 private synchronized long pos(Seg s) { return s.pos; }
 private synchronized long end(Seg s) { return s.end; }
 private synchronized void advance(Seg s, int n) { s.pos += n; }

 private boolean complete() {
  synchronized (this) { for (Seg s : segs) if (s.pos < s.end) return false; }
  return true;
 }

 /** Runs until finished, paused/stopped, or failed. Returns true when every byte is on disk. */
 public boolean run() throws IOException {
  File dir = work.getParentFile(); if (dir != null) dir.mkdirs();
  buildSegments();
  if (d.total > 0 && dir != null && dir.getUsableSpace() < Math.max(0, d.total - d.done))
   throw new IOException("Not enough free storage");
  try (RandomAccessFile raf = new RandomAccessFile(work, "rw")) {
   ch = raf.getChannel();
   if (d.rangeable && d.total > 0 && raf.length() != d.total) raf.setLength(d.total);
   else if (!d.rangeable) raf.setLength(0);
   int workers = Math.max(1, Math.min(segs.size() <= 1 && !d.rangeable ? 1 : d.connections, 16));
   ExecutorService pool = Executors.newFixedThreadPool(workers, r -> { Thread t = new Thread(r, "orion-dl"); t.setDaemon(true); return t; });
   List<Future<?>> fs = new ArrayList<>();
   for (int i = 0; i < workers; i++) { final int idx = i; fs.add(pool.submit(() -> worker(idx))); }
   long lastBytes = d.done, lastT = System.nanoTime();
   try {
    while (true) {
     boolean alive = false; for (Future<?> f : fs) if (!f.isDone()) { alive = true; break; }
     snapshot();
     long now = System.nanoTime();
     if (now - lastT >= 1_000_000_000L) { d.bytesPerSecond = (d.done - lastBytes) / ((now - lastT) / 1e9); lastBytes = d.done; lastT = now; hooks.progress(d); }
     if (!alive) break;
     try { Thread.sleep(250); } catch (InterruptedException e) { stop(); Thread.currentThread().interrupt(); break; }
    }
   } finally { pool.shutdownNow(); }
   snapshot();
   if (!d.rangeable && streamed.get() > 0 && d.total <= 0) d.total = streamed.get();
   if (changed) { d.segPos = new long[0]; d.segEnd = new long[0]; d.done = 0; }
   if (failure != null && !stop.get()) throw failure;
   if (stop.get()) return false;
   try { ch.force(false); } catch (IOException ignored) { }
   return complete();
  } finally { ch = null; }
 }

 private void worker(int idx) {
  while (!stop.get() && failure == null) {
   Seg s = claim();
   if (s == null) return;
   try { runSegment(s, idx); }
   catch (IOException e) { if (!stop.get()) { if (failure == null) failure = e; } }
   finally { release(s); }
  }
 }

 private int pickSource(int start) {
  for (int k = 0; k < urls.size(); k++) { int i = (start + k) % urls.size(); if (!badSources.contains(i)) return i; }
  return -1;
 }

 private void runSegment(Seg s, int workerIdx) throws IOException {
  int src = pickSource(workerIdx), attempts = 0, sourceFailures = 0;
  byte[] buf = new byte[BUF];
  while (!stop.get() && failure == null) {
   long from = pos(s), to = end(s);
   if (from >= to) return;
   if (src < 0) throw new IOException("All sources failed");
   InputStream in = null;
   try {
    Source source = Source.forUrl(urls.get(src), ctx);
    in = source.open(from, to == Long.MAX_VALUE ? -1 : to - 1);
    open.add(in);
    while (!stop.get() && failure == null) {
     long e = end(s), p = pos(s);
     if (p >= e) break;
     int want = (int) Math.min(buf.length, e - p);
     int n = in.read(buf, 0, want);
     if (n < 0) break;
     if (n == 0) continue;
     if (!global.acquire(n) || !own.acquire(n)) return;
     if (Quota.exhausted()) { stop(); d.error = "Data quota reached"; return; }
     ByteBuffer bb = ByteBuffer.wrap(buf, 0, n);
     long w = p; while (bb.hasRemaining()) w += ch.write(bb, w);
     advance(s, n); Quota.add(n); streamed.addAndGet(n); attempts = 0;
    }
    if (stop.get() || failure != null) return;
    if (s.end == Long.MAX_VALUE) { synchronized (this) { s.end = s.pos; } return; }
    if (pos(s) < end(s)) throw new IOException("Connection closed early");
    return;
   } catch (HttpStatusException e) {
    if (stop.get()) return;
    if (e.looksExpired()) {
     String fresh = refreshOnce();
     if (fresh != null) { synchronized (urls) { urls.set(0, fresh); badSources.remove(0); } src = pickSource(0); attempts = 0; continue; }
     badSources.add(src); src = pickSource(src + 1);
     if (src < 0) throw new IOException("Link expired (HTTP " + e.code + ") and could not be refreshed");
     continue;
    }
    if (e.code == 416) throw new IOException("Server rejected the byte range (HTTP 416)");
    if (!e.retryable() && ++sourceFailures >= 2) { badSources.add(src); src = pickSource(src + 1); sourceFailures = 0; if (src < 0) throw e; continue; }
    attempts = backoff(attempts, e, src);
    if (attempts < 0) { badSources.add(src); src = pickSource(src + 1); attempts = 0; if (src < 0) throw e; }
   } catch (IOException e) {
    if (stop.get() || failure != null) return;
    if (isNoSpace(e)) throw new IOException("Not enough free storage");
    if ("Server ignored range or file changed".equals(e.getMessage())) { changed = true; throw new IOException("The file changed on the server; restart the download"); }
    if (!d.rangeable) { synchronized (this) { s.pos = 0; } try { ch.truncate(0); } catch (IOException ignored) { } streamed.set(0); }
    attempts = backoff(attempts, e, src);
    if (attempts < 0) { badSources.add(src); src = pickSource(src + 1); attempts = 0; if (src < 0) throw e; }
   } finally {
    if (in != null) { open.remove(in); try { in.close(); } catch (IOException ignored) { } }
   }
  }
 }

 static boolean isNoSpace(IOException e) {
  String m = e.getMessage(); return m != null && (m.contains("ENOSPC") || m.contains("No space left"));
 }

 /** Returns the next attempt count, or -1 once the retry budget for this source is spent. */
 private int backoff(int attempts, IOException cause, int src) {
  attempts++;
  if (attempts > MAX_ATTEMPTS) return -1;
  long ms = Math.min(30_000L, backoffBaseMs << Math.min(attempts, 6));
  try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); stop.set(true); }
  return attempts;
 }

 private String refreshOnce() {
  synchronized (urls) {
   long now = System.currentTimeMillis();
   if (now - lastRefresh < 10_000) return refreshed;
   lastRefresh = now;
   String fresh = hooks.refresh(d);
   if (fresh != null) d.url = fresh;
   refreshed = fresh;
   return fresh;
  }
 }
}
