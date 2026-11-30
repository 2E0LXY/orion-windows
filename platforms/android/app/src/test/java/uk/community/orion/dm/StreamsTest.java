package uk.community.orion.dm;

import static org.junit.Assert.*;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.junit.*;

public class StreamsTest {
 static final String MASTER = "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"en\",DEFAULT=YES,URI=\"audio/en.m3u8\"\n"
  + "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS=\"avc1.4d401e,mp4a.40.2\",AUDIO=\"aud\"\nlow/index.m3u8\n"
  + "#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080,AUDIO=\"aud\"\nhigh/index.m3u8\n";

 @Test public void hlsMasterVariantsSortedBestFirstWithAudio() {
  List<Streams.Variant> v = Streams.hlsVariants(MASTER, "https://h.example/v/master.m3u8");
  assertEquals(2, v.size());
  assertEquals(1080, v.get(0).height); assertEquals("https://h.example/v/high/index.m3u8", v.get(0).videoRef);
  assertEquals("https://h.example/v/audio/en.m3u8", v.get(0).audioRef);
  assertTrue(v.get(0).label.contains("1080p") && v.get(0).label.contains("+ audio"));
 }

 @Test public void hlsMediaPlaylistPlan() throws Exception {
  String m = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:5\n#EXTINF:4,\nseg5.ts\n#EXTINF:4,\nseg6.ts\n#EXT-X-ENDLIST\n";
  Streams.Plan p = Streams.hlsPlan(m, "https://h.example/v/index.m3u8", new Net.Ctx());
  assertEquals(2, p.pieces.size()); assertEquals("ts", p.ext); assertFalse(p.live);
  assertEquals("https://h.example/v/seg6.ts", p.pieces.get(1).url);
  assertTrue(Streams.hlsPlan(m.replace("#EXT-X-ENDLIST\n", ""), "https://h.example/i.m3u8", new Net.Ctx()).live);
 }

 @Test public void hlsFmp4AndByteRanges() throws Exception {
  String m = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXT-X-BYTERANGE:1000@0\n#EXTINF:4,\nmedia.mp4\n#EXT-X-BYTERANGE:500\n#EXTINF:4,\nmedia.mp4\n#EXT-X-ENDLIST\n";
  Streams.Plan p = Streams.hlsPlan(m, "https://h.example/i.m3u8", new Net.Ctx());
  assertEquals("mp4", p.ext); assertEquals(3, p.pieces.size());
  assertEquals(0, p.pieces.get(1).offset); assertEquals(1000, p.pieces.get(1).length);
  assertEquals(1000, p.pieces.get(2).offset); assertEquals(500, p.pieces.get(2).length);
 }

 @Test public void hlsRejectsDrm() {
  try { Streams.hlsPlan("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"k\"\n#EXTINF:1,\na.ts\n#EXT-X-ENDLIST", "https://h/i.m3u8", new Net.Ctx()); fail(); }
  catch (IOException e) { assertTrue(e.getMessage().contains("SAMPLE-AES")); }
 }

 @Test public void dashTemplateWithTimelineAndNumbers() throws Exception {
  String mpd = "<MPD type=\"static\" mediaPresentationDuration=\"PT20S\"><Period><BaseURL>p1/</BaseURL>"
   + "<AdaptationSet contentType=\"video\"><SegmentTemplate timescale=\"1000\" initialization=\"$RepresentationID$/init.mp4\" media=\"$RepresentationID$/seg-$Number%03d$.m4s\" startNumber=\"1\">"
   + "<SegmentTimeline><S t=\"0\" d=\"4000\" r=\"4\"/></SegmentTimeline></SegmentTemplate>"
   + "<Representation id=\"v1\" bandwidth=\"500000\" width=\"640\" height=\"360\"/><Representation id=\"v2\" bandwidth=\"2000000\" width=\"1280\" height=\"720\"/></AdaptationSet>"
   + "<AdaptationSet contentType=\"audio\"><SegmentTemplate timescale=\"48000\" duration=\"192000\" initialization=\"a-init.mp4\" media=\"a-$Number$.m4s\"/>"
   + "<Representation id=\"a1\" bandwidth=\"128000\"/></AdaptationSet></Period></MPD>";
  List<Streams.Variant> v = Streams.dashVariants(mpd);
  assertEquals(2, v.size()); assertEquals(720, v.get(0).height); assertEquals("a1", v.get(0).dashAudioRep);
  Streams.Plan p = Streams.dashPlan(mpd, "https://d.example/dash/manifest.mpd", "v2");
  assertEquals(6, p.pieces.size());
  assertEquals("https://d.example/dash/p1/v2/init.mp4", p.pieces.get(0).url);
  assertEquals("https://d.example/dash/p1/v2/seg-005.m4s", p.pieces.get(5).url);
  Streams.Plan a = Streams.dashPlan(mpd, "https://d.example/dash/manifest.mpd", "a1");
  assertEquals(6, a.pieces.size());   // init + ceil(20s / 4s)
  assertEquals("https://d.example/dash/p1/a-5.m4s", a.pieces.get(5).url);
 }

 @Test public void dashRejectsLiveAndDrm() {
  try { Streams.dashVariants("<MPD type=\"dynamic\"><Period/></MPD>"); fail(); } catch (IOException e) { assertTrue(e.getMessage().contains("Live")); }
  try { Streams.dashVariants("<MPD type=\"static\"><Period><AdaptationSet contentType=\"video\"><ContentProtection/><Representation id=\"x\"/></AdaptationSet></Period></MPD>"); fail(); } catch (IOException e) { assertTrue(e.getMessage().contains("DRM")); }
 }

 @Test public void dashSingleFileBaseUrl() throws Exception {
  String mpd = "<MPD type=\"static\"><Period><AdaptationSet mimeType=\"video/mp4\"><Representation id=\"r\" bandwidth=\"1\" height=\"480\" width=\"854\"><BaseURL>video.mp4</BaseURL><SegmentBase indexRange=\"0-99\"/></Representation></AdaptationSet></Period></MPD>";
  Streams.Plan p = Streams.dashPlan(mpd, "https://x.example/a/m.mpd", "r");
  assertEquals(1, p.pieces.size()); assertEquals("https://x.example/a/video.mp4", p.pieces.get(0).url);
 }

 @Test public void isoDurations() { assertEquals(3723.5, Streams.isoSeconds("PT1H2M3.5S"), 0.001); assertEquals(90, Streams.isoSeconds("PT1M30S"), 0.001); }

 @Test public void pieceDownloaderOrdersDecryptsAndResumes() throws Exception {
  byte[] key = new byte[16]; new Random(1).nextBytes(key);
  final int N = 12; final byte[][] plain = new byte[N][]; final byte[][] enc = new byte[N][];
  List<Streams.Piece> pieces = new ArrayList<>();
  HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
  for (int i = 0; i < N; i++) {
   plain[i] = new byte[50_000 + i * 17]; new Random(100 + i).nextBytes(plain[i]);
   byte[] iv = Streams.ivBytes(null, i);
   Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding"); c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
   enc[i] = c.doFinal(plain[i]); final int idx = i;
   s.createContext("/s" + i, ex -> { ex.sendResponseHeaders(200, enc[idx].length); ex.getResponseBody().write(enc[idx]); ex.close(); });
  }
  s.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(8)); s.start();
  try {
   String base = "http://127.0.0.1:" + s.getAddress().getPort();
   ByteArrayOutputStream expect = new ByteArrayOutputStream();
   for (int i = 0; i < N; i++) { Streams.Piece p = new Streams.Piece(base + "/s" + i); p.key = key; p.iv = Streams.ivBytes(null, i); pieces.add(p); expect.write(plain[i]); }
   File out = File.createTempFile("orion", ".ts"); out.deleteOnExit();
   // stop half-way, then resume from the recorded index/byte offset
   final int[] idx = {0}; final long[] bytes = {0};
   final PieceDownloader first = new PieceDownloader(pieces, new Net.Ctx(), new Throttle(0), new Throttle(0), 4);
   boolean done = first.run(out, 0, 0, (i, b) -> { idx[0] = i; bytes[0] = b; if (i == 5) first.stop(); });
   assertFalse(done); assertTrue(idx[0] >= 5 && idx[0] < N);
   PieceDownloader second = new PieceDownloader(pieces, new Net.Ctx(), new Throttle(0), new Throttle(0), 4);
   assertTrue(second.run(out, idx[0], bytes[0], null));
   assertArrayEquals(expect.toByteArray(), Files.readAllBytes(out.toPath()));
  } finally { s.stop(0); }
 }
}
