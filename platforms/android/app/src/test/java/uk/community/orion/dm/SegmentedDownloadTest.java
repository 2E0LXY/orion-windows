package uk.community.orion.dm;

import static org.junit.Assert.*;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.*;

public class SegmentedDownloadTest {
 HttpServer server; byte[] data; int port;
 final AtomicInteger hits = new AtomicInteger();
 volatile boolean honourRange = true; volatile int dropAfter = 0; volatile int failFirst = 0; volatile boolean primaryDead = false;
 volatile boolean expireAfterFirst = false;
 final AtomicInteger expiredCount = new AtomicInteger();

 @Before public void up() throws Exception {
  SegmentedDownload.backoffBaseMs = 2;
  data = new byte[6 * 1024 * 1024 + 123]; new Random(7).nextBytes(data);
  server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); port = server.getAddress().getPort();
  server.createContext("/f", ex -> serve(ex, false));
  server.createContext("/fresh", ex -> serve(ex, true));
  server.createContext("/mirror", ex -> serve(ex, true));
  server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(16)); server.start();
 }
 @After public void down() { server.stop(0); }

 void serve(HttpExchange ex, boolean good) throws IOException {
  int n = hits.incrementAndGet();
  try {
   if (!good && primaryDead) { ex.sendResponseHeaders(500, -1); return; }
   if (!good && expireAfterFirst && n > 1) { expiredCount.incrementAndGet(); ex.sendResponseHeaders(403, -1); return; }
   if (!good && n <= failFirst) { ex.sendResponseHeaders(503, -1); return; }
   long start = 0, end = data.length - 1; boolean partial = false;
   String r = ex.getRequestHeaders().getFirst("Range");
   if (r != null && honourRange) {
    String[] p = r.substring(6).split("-", -1); start = Long.parseLong(p[0]); if (!p[1].isEmpty()) end = Math.min(Long.parseLong(p[1]), data.length - 1); partial = true;
   }
   long len = end - start + 1;
   ex.getResponseHeaders().add("ETag", "\"v1\""); ex.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"x.bin\"");
   if (partial) { ex.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + end + "/" + data.length); ex.sendResponseHeaders(206, len); }
   else ex.sendResponseHeaders(200, len);
   OutputStream o = ex.getResponseBody(); long sent = 0;
   int chunk = 32 * 1024;
   while (sent < len) {
    int c = (int) Math.min(chunk, len - sent);
    if (dropAfter > 0 && sent >= dropAfter && (n % 2 == 1)) { ex.close(); return; }
    o.write(data, (int) (start + sent), c); sent += c;
   }
   o.close();
  } catch (IOException ignored) { } finally { ex.close(); }
 }

 String url(String p) { return "http://127.0.0.1:" + port + p; }
 static String md5(byte[] b) throws Exception { return Checksum.hex(MessageDigest.getInstance("MD5").digest(b)); }

 DownloadItem item(String path) throws Exception {
  DownloadItem d = new DownloadItem(); d.url = url(path);
  Source.Info i = new HttpSource(d.url, new Net.Ctx()).probe();
  d.total = i.total; d.rangeable = i.rangeable; d.etag = i.etag; d.name = i.name;
  return d;
 }

 SegmentedDownload.Hooks hooks(String refreshTo) {
  return new SegmentedDownload.Hooks() {
   public void progress(DownloadItem d) { }
   public String refresh(DownloadItem d) { return refreshTo == null ? null : url(refreshTo); }
  };
 }

 File tmp() throws Exception { File f = File.createTempFile("orion", ".part"); f.delete(); f.deleteOnExit(); return f; }

 @Test public void probeReadsLengthRangeAndName() throws Exception {
  DownloadItem d = item("/f");
  assertEquals(data.length, d.total); assertTrue(d.rangeable); assertEquals("x.bin", d.name);
 }

 @Test public void segmentedDownloadIsByteExact() throws Exception {
  DownloadItem d = item("/f"); d.connections = 4; File w = tmp();
  assertTrue(new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(0), new Throttle(0), hooks(null)).run());
  assertEquals(md5(data), md5(Files.readAllBytes(w.toPath())));
  assertEquals(data.length, d.done);
 }

 @Test public void recoversFromDroppedConnections() throws Exception {
  dropAfter = 300_000; DownloadItem d = item("/f"); d.connections = 4; File w = tmp();
  assertTrue(new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(0), new Throttle(0), hooks(null)).run());
  assertEquals(md5(data), md5(Files.readAllBytes(w.toPath())));
 }

 @Test public void retriesTransientServerErrors() throws Exception {
  DownloadItem d = item("/f"); failFirst = hits.get() + 3; d.connections = 2; File w = tmp();
  assertTrue(new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(0), new Throttle(0), hooks(null)).run());
  assertEquals(md5(data), md5(Files.readAllBytes(w.toPath())));
 }

 @Test public void refreshesExpiredLink() throws Exception {
  DownloadItem d = item("/f"); d.connections = 3; File w = tmp(); expireAfterFirst = true; hits.set(0); hits.incrementAndGet();
  assertTrue(new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(0), new Throttle(0), hooks("/fresh")).run());
  assertEquals(md5(data), md5(Files.readAllBytes(w.toPath())));
  assertTrue(expiredCount.get() > 0);
  assertEquals(url("/fresh"), d.url);
 }

 @Test public void failsOverToMirror() throws Exception {
  DownloadItem d = item("/f"); d.mirrors.add(url("/mirror")); d.connections = 4; File w = tmp(); primaryDead = true;
  assertTrue(new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(0), new Throttle(0), hooks(null)).run());
  assertEquals(md5(data), md5(Files.readAllBytes(w.toPath())));
 }

 @Test public void failsCleanlyWhenEverySourceIsDead() throws Exception {
  DownloadItem d = item("/f"); d.connections = 2; File w = tmp(); primaryDead = true;
  try { new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(0), new Throttle(0), hooks(null)).run(); fail(); }
  catch (IOException expected) { assertNotNull(expected.getMessage()); }
 }

 @Test public void pauseThenResumeFromPersistedSegments() throws Exception {
  DownloadItem d = item("/f"); d.connections = 4; File w = tmp();
  final SegmentedDownload first = new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(3_000_000), new Throttle(0), hooks(null));
  new Thread(() -> { try { Thread.sleep(700); } catch (InterruptedException ignored) { } first.stop(); }).start();
  assertFalse(first.run());
  assertTrue("some progress persisted", d.done > 0 && d.done < d.total);
  DownloadItem restored = DownloadItem.fromJson(d.toJson());
  assertEquals(DownloadItem.State.QUEUED, restored.state);
  assertTrue(new SegmentedDownload(restored, w, new Net.Ctx(restored), new Throttle(0), new Throttle(0), hooks(null)).run());
  assertEquals(md5(data), md5(Files.readAllBytes(w.toPath())));
 }

 @Test public void fallsBackToSingleStreamWhenRangesIgnored() throws Exception {
  honourRange = false; DownloadItem d = item("/f"); assertFalse(d.rangeable); d.connections = 4; File w = tmp();
  assertTrue(new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(0), new Throttle(0), hooks(null)).run());
  assertEquals(md5(data), md5(Files.readAllBytes(w.toPath())));
 }

 @Test public void throttleLimitsThroughput() throws Exception {
  DownloadItem d = item("/f"); d.connections = 2; File w = tmp();
  long t = System.nanoTime();
  assertTrue(new SegmentedDownload(d, w, new Net.Ctx(d), new Throttle(4 * 1024 * 1024), new Throttle(0), hooks(null)).run());
  double s = (System.nanoTime() - t) / 1e9;
  assertTrue("took " + s, s >= 1.0);   // 6 MB at 4 MB/s cannot finish in under ~1.5 s (one second of burst allowance)
 }

 @Test public void checksumHelpers() throws Exception {
  File f = tmp(); Files.write(f.toPath(), "abc".getBytes());
  assertEquals("900150983cd24fb0d6963f7d28e17f72", Checksum.of(f, "MD5"));
  assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", Checksum.of(f, "sha1"));
  assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Checksum.of(f, "SHA-256"));
  assertEquals("MD5", Checksum.guessAlgo("900150983cd24fb0d6963f7d28e17f72"));
 }

 @Test public void categoriserAndNames() {
  assertEquals("Video", Categoriser.categorise("a.MKV", null));
  assertEquals("Archives", Categoriser.categorise("noext", "application/zip"));
  assertEquals("Apps", Categoriser.categorise("x.apk", null));
  assertEquals("passwd", Categoriser.safeName("../../etc/passwd"));
  assertEquals("download", Categoriser.safeName("..."));
 }
}
