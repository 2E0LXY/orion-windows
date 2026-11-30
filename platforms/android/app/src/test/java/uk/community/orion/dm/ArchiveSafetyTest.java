package uk.community.orion.dm;

import static org.junit.Assert.*;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.junit.Test;

public class ArchiveSafetyTest {
 static File tmp(String suffix) throws IOException { File f = File.createTempFile("orion", suffix); f.deleteOnExit(); return f; }

 static Map<String, String> read(File a, long max) throws IOException {
  Map<String, String> m = new LinkedHashMap<>();
  Archives.extract(a, max, 100, (p, in) -> { ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] t = new byte[100]; int n; while ((n = in.read(t)) > 0) b.write(t, 0, n); m.put(p, b.toString("UTF-8")); });
  return m;
 }

 @Test public void zipExtractsAndBlocksTraversal() throws Exception {
  File z = tmp(".zip");
  try (ZipOutputStream o = new ZipOutputStream(new FileOutputStream(z))) {
   for (String[] e : new String[][]{{"a.txt", "hello"}, {"dir/b.txt", "world"}, {"../evil.txt", "x"}, {"/abs.txt", "x"}, {"C:\\win.txt", "x"}}) { o.putNextEntry(new ZipEntry(e[0])); o.write(e[1].getBytes()); o.closeEntry(); }
  }
  Map<String, String> m = read(z, 1 << 20);
  assertEquals(2, m.size()); assertEquals("hello", m.get("a.txt")); assertEquals("world", m.get("dir/b.txt"));
 }

 static void tarEntry(OutputStream o, String name, String body) throws IOException {
  byte[] h = new byte[512]; byte[] nb = name.getBytes();
  System.arraycopy(nb, 0, h, 0, nb.length);
  byte[] sz = String.format("%011o", body.length()).getBytes(); System.arraycopy(sz, 0, h, 124, sz.length);
  h[156] = '0';
  o.write(h); o.write(body.getBytes()); o.write(new byte[(512 - body.length() % 512) % 512]);
 }

 @Test public void tarGzExtracts() throws Exception {
  File t = tmp(".tar.gz");
  try (GZIPOutputStream g = new GZIPOutputStream(new FileOutputStream(t))) {
   tarEntry(g, "one.txt", "first"); tarEntry(g, "sub/two.txt", "second-longer-than-a-little"); tarEntry(g, "../bad.txt", "no"); g.write(new byte[1024]);
  }
  Map<String, String> m = read(t, 1 << 20);
  assertEquals(2, m.size()); assertEquals("first", m.get("one.txt")); assertEquals("second-longer-than-a-little", m.get("sub/two.txt"));
 }

 @Test public void expansionLimitStopsBombs() throws Exception {
  File z = tmp(".zip");
  try (ZipOutputStream o = new ZipOutputStream(new FileOutputStream(z))) { o.putNextEntry(new ZipEntry("big")); o.write(new byte[200_000]); o.closeEntry(); }
  try { read(z, 50_000); fail(); } catch (IOException e) { assertTrue(e.getMessage().contains("safety limit")); }
  assertTrue(Archives.supported("X.TGZ")); assertFalse(Archives.supported("x.rar"));
 }

 @Test public void safetyFlagsDisguisedExecutable() throws Exception {
  File f = tmp(".jpg"); Files.write(f.toPath(), new byte[]{'M', 'Z', 0, 0, 0});
  SafetyCheck.Result r = SafetyCheck.analyse(f, "holiday.jpg");
  assertTrue(r.warning); assertTrue(r.summary.startsWith("WARNING"));
  File ok = tmp(".png"); Files.write(ok.toPath(), new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2});
  assertFalse(SafetyCheck.analyse(ok, "a.png").warning);
  File pdf = tmp(".pdf"); Files.write(pdf.toPath(), "not a pdf".getBytes());
  assertTrue(SafetyCheck.analyse(pdf, "a.pdf").warning);
 }

 @Test public void settingsWindowWrapsMidnight() {
  assertTrue(DmSettings.inWindow(30, 1380, 360)); assertTrue(DmSettings.inWindow(1400, 1380, 360));
  assertFalse(DmSettings.inWindow(600, 1380, 360)); assertTrue(DmSettings.inWindow(100, 60, 420)); assertFalse(DmSettings.inWindow(500, 60, 420));
 }

 @Test public void torrentMagnetHelpers() throws Exception {
  assertEquals("c12fe1c06bba254a9dc9f519b335aa7c1367a88a", TorrentEngine.magnetHash("magnet:?xt=urn:btih:C12FE1C06BBA254A9DC9F519B335AA7C1367A88A&dn=Some+File"));
  assertEquals("c12fe1c06bba254a9dc9f519b335aa7c1367a88a", TorrentEngine.magnetHash("magnet:?xt=urn:btih:YEX6DQDLXISUVHOJ6UM3GNNKPQJWPKEK"));
  assertEquals("Some File", TorrentEngine.magnetName("magnet:?xt=urn:btih:abc&dn=Some+File"));
  assertTrue(TorrentEngine.isTorrentUrl("https://x/y.torrent?z", null));
 }
}
