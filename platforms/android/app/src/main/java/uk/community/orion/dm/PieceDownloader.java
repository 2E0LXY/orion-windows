package uk.community.orion.dm;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/**
 * Downloads an ordered list of stream pieces in parallel and appends them to one file in order.
 * Resume state is (next piece index, bytes written) so a restart truncates and carries on.
 */
public final class PieceDownloader {
 private final List<Streams.Piece> pieces; private final Net.Ctx ctx; private final Throttle global, own;
 private final AtomicBoolean stop = new AtomicBoolean();
 private final int workers;
 private final Set<InputStream> open = Collections.synchronizedSet(new HashSet<>());

 public PieceDownloader(List<Streams.Piece> pieces, Net.Ctx ctx, Throttle global, Throttle own, int workers) {
  this.pieces = pieces; this.ctx = ctx; this.global = global; this.own = own; this.workers = Math.max(1, Math.min(workers, 8));
 }

 public void stop() { stop.set(true); synchronized (open) { for (InputStream s : open) try { s.close(); } catch (IOException ignored) { } } }

 public interface Progress { void update(int nextIndex, long bytesWritten); }

 /** Returns true when all pieces are written; false if stopped. startIndex/startBytes come from a previous run (0,0 for fresh). */
 public boolean run(File out, int startIndex, long startBytes, Progress progress) throws IOException {
  final int n = pieces.size();
  final ConcurrentHashMap<Integer, byte[]> ready = new ConcurrentHashMap<>();
  final AtomicInteger nextToFetch = new AtomicInteger(startIndex);
  final AtomicReference<IOException> failure = new AtomicReference<>();
  final int window = workers * 3;
  final Object lock = new Object();
  final AtomicInteger written = new AtomicInteger(startIndex);
  ExecutorService pool = Executors.newFixedThreadPool(workers, r -> { Thread t = new Thread(r, "orion-piece"); t.setDaemon(true); return t; });
  try (RandomAccessFile raf = new RandomAccessFile(out, "rw")) {
   raf.setLength(startBytes); raf.seek(startBytes);
   for (int w = 0; w < workers; w++) pool.submit(() -> {
    while (!stop.get() && failure.get() == null) {
     int i = nextToFetch.getAndIncrement(); if (i >= n) return;
     synchronized (lock) { while (i - written.get() >= window && !stop.get() && failure.get() == null) { try { lock.wait(200); } catch (InterruptedException e) { return; } } }
     if (stop.get()) return;
     try { byte[] b = fetch(pieces.get(i)); ready.put(i, b); synchronized (lock) { lock.notifyAll(); } }
     catch (IOException e) { if (!stop.get()) failure.compareAndSet(null, e); synchronized (lock) { lock.notifyAll(); } return; }
    }
   });
   long bytes = startBytes;
   for (int i = startIndex; i < n; i++) {
    byte[] b;
    while ((b = ready.remove(i)) == null) {
     if (stop.get()) return false;
     if (failure.get() != null) throw failure.get();
     synchronized (lock) { try { lock.wait(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); stop(); return false; } }
    }
    raf.write(b); bytes += b.length; written.set(i + 1);
    synchronized (lock) { lock.notifyAll(); }
    if (progress != null) progress.update(i + 1, bytes);
   }
   return true;
  } finally { pool.shutdownNow(); }
 }

 private byte[] fetch(Streams.Piece p) throws IOException {
  IOException last = null;
  for (int attempt = 0; attempt < 5 && !stop.get(); attempt++) {
   try {
    Net.Response r = Net.open(p.url, ctx, Math.max(0, p.offset), p.length > 0 ? p.offset + p.length - 1 : -1, 30000);
    InputStream in = null;
    try {
     in = r.stream(); open.add(in);
     ByteArrayOutputStream bo = new ByteArrayOutputStream(p.length > 0 ? (int) Math.min(p.length, 1 << 26) : 1 << 18);
     byte[] buf = new byte[32 * 1024]; int k;
     while ((k = in.read(buf)) > 0) {
      if (!global.acquire(k) || !own.acquire(k)) throw new IOException("Interrupted");
      Quota.add(k); bo.write(buf, 0, k);
      if (bo.size() > (1 << 27)) throw new IOException("Segment unreasonably large");
     }
     byte[] data = bo.toByteArray();
     if (p.key != null) data = decrypt(data, p.key, p.iv);
     return data;
    } finally { if (in != null) { open.remove(in); try { in.close(); } catch (IOException ignored) { } } r.close(); }
   } catch (HttpStatusException e) { last = e; if (!e.retryable() && e.code != 408) break; sleep(attempt); }
   catch (IOException e) { last = e; if (stop.get()) break; sleep(attempt); }
  }
  throw last != null ? last : new IOException("Stopped");
 }

 private void sleep(int attempt) { try { Thread.sleep(Math.min(8000L, SegmentedDownload.backoffBaseMs << Math.min(attempt, 4))); } catch (InterruptedException e) { Thread.currentThread().interrupt(); stop.set(true); } }

 static byte[] decrypt(byte[] data, byte[] key, byte[] iv) throws IOException {
  try {
   Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
   c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
   return c.doFinal(data);
  } catch (Exception e) { throw new IOException("Segment decryption failed: " + e.getMessage()); }
 }
}
