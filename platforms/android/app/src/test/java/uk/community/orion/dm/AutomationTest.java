package uk.community.orion.dm;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class AutomationTest {
 static final String HTML = "<html><head><base href=\"https://cdn.example.com/files/\"></head><body>"
   + "<a href=\"a.zip\">Archive A</a><a href='/root/b.PDF?x=1&amp;y=2'>Doc <b>B</b></a>"
   + "<a href=\"#top\">top</a><a href=\"javascript:void(0)\">js</a><a href=\"mailto:x@y.z\">m</a>"
   + "<a href=\"magnet:?xt=urn:btih:ABC&dn=t\">mag</a>"
   + "<video src=\"movie.mp4\"></video><script>var s='https://stream.example.com/live/master.m3u8';</script>"
   + "<a href=\"a.zip\">dup</a><a href=\"https://other.com/c.iso\">iso</a></body></html>";

 @Test public void extractsResolvesAndDeduplicates() {
  List<Grabber.Link> l = Grabber.extract(HTML, "https://site.example/page.html");
  Set<String> urls = new HashSet<>(); for (Grabber.Link x : l) urls.add(x.url);
  assertTrue(urls.contains("https://cdn.example.com/files/a.zip"));
  assertTrue(urls.contains("https://cdn.example.com/root/b.PDF?x=1&y=2"));
  assertTrue(urls.contains("https://cdn.example.com/files/movie.mp4"));
  assertTrue(urls.contains("https://stream.example.com/live/master.m3u8"));
  assertTrue(urls.contains("https://other.com/c.iso"));
  assertTrue(urls.contains("magnet:?xt=urn:btih:ABC&dn=t"));
  assertFalse(urls.toString().contains("javascript"));
  assertFalse(urls.toString().contains("mailto"));
  int zips = 0; for (Grabber.Link x : l) if (x.url.endsWith("a.zip")) zips++;
  assertEquals(1, zips);
 }

 @Test public void filtersByExtensionRegexAndHost() {
  List<Grabber.Link> l = Grabber.extract(HTML, "https://site.example/page.html");
  assertEquals(2, Grabber.filter(l, Grabber.Filter.of("zip, .iso", null, null)).size());
  assertEquals(1, Grabber.filter(l, Grabber.Filter.of("", "movie", null)).size());
  assertEquals(0, Grabber.filter(l, Grabber.Filter.of("zip", null, "a\\.zip")).size());
  Grabber.Filter f = Grabber.Filter.of("zip,iso", null, null); f.sameHostOnly = true; f.host = "other.com";
  assertEquals(1, Grabber.filter(l, f).size());
  try { Grabber.Filter.of("", "([", null); fail(); } catch (IllegalArgumentException ok) { }
 }

 @Test public void refreshPicksSameFileByNameOrRegex() {
  DownloadItem d = new DownloadItem(); d.name = "a.zip";
  List<Grabber.Link> l = Grabber.extract("<a href=\"/dl/new123/a.zip\">x</a><a href=\"/dl/b.zip\">y</a>", "https://s.example/");
  assertEquals("https://s.example/dl/new123/a.zip", UrlRefresher.pick(d, l));
  d.name = "zzz.bin"; d.refreshRegex = "b\\.zip$";
  assertEquals("https://s.example/dl/b.zip", UrlRefresher.pick(d, l));
  d.refreshRegex = ""; assertNull(UrlRefresher.pick(d, l));
 }

 @Test public void metalinkV4() throws Exception {
  String x = "<?xml version=\"1.0\"?><metalink xmlns=\"urn:ietf:params:xml:ns:metalink\"><file name=\"disk.iso\"><size>1234</size>"
   + "<hash type=\"md5\">aaaa</hash><hash type=\"sha-256\">bbbb</hash>"
   + "<url priority=\"2\">https://m2.example/disk.iso</url><url priority=\"1\">https://m1.example/disk.iso</url>"
   + "<url priority=\"3\">gopher://nope/disk.iso</url></file></metalink>";
  List<Metalink.FileEntry> f = Metalink.parse(x);
  assertEquals(1, f.size()); Metalink.FileEntry e = f.get(0);
  assertEquals("SHA-256", e.hashAlgo); assertEquals("bbbb", e.hashValue); assertEquals(1234, e.size);
  assertEquals(Arrays.asList("https://m1.example/disk.iso", "https://m2.example/disk.iso"), e.urls);
  DownloadItem d = new DownloadItem(); Metalink.apply(e, d);
  assertEquals("https://m1.example/disk.iso", d.url); assertEquals(1, d.mirrors.size()); assertEquals("SHA-256", d.checksumAlgo);
 }

 @Test public void metalinkV3AndSafety() throws Exception {
  String x = "<metalink version=\"3.0\"><files><file name=\"../evil.bin\"><verification><hash type=\"sha1\">cccc</hash></verification>"
   + "<resources><url type=\"http\" preference=\"50\">http://a/e.bin</url><url type=\"ftp\" preference=\"90\">ftp://b/e.bin</url></resources></file></files></metalink>";
  Metalink.FileEntry e = Metalink.parse(x).get(0);
  assertEquals("evil.bin", e.name); assertEquals("ftp://b/e.bin", e.urls.get(0));
  try { Metalink.parse("<!DOCTYPE x [<!ENTITY y SYSTEM \"file:///etc/passwd\">]><metalink/>"); fail(); } catch (java.io.IOException ok) { }
  assertTrue(Metalink.looksLikeMetalink("https://x/y.meta4?z=1", null));
 }

 @Test public void robotsRules() {
  assertTrue(Spider.blocked(Arrays.asList("/private/", ""), "/private/x.html"));
  assertFalse(Spider.blocked(Arrays.asList("/private/", ""), "/public/x.html"));
 }

 @Test public void netHeaderParsing() {
  assertEquals("a b.zip", Net.dispositionName("attachment; filename*=UTF-8''a%20b.zip"));
  assertEquals("x.bin", Net.dispositionName("attachment; filename=\"x.bin\""));
  assertEquals(Arrays.asList("https://m/f"), Net.linkMirrors(Arrays.asList("<https://m/f>; rel=duplicate; pri=1")));
  String[] d = Net.digestHeader("sha-256=ungWv48Bz+pBQUDeXa4iI7ADYaOWF3qctBD/YfIAFa0=");
  assertEquals("SHA-256", d[0]); assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", d[1]);
 }
}
