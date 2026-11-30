package uk.community.orion.dm;

import com.frostwire.jlibtorrent.*;
import java.io.*;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;

/** BitTorrent and magnet-link downloads via jlibtorrent (libtorrent). Peers connect directly, not through the HTTP/SOCKS proxy. */
public final class TorrentEngine {
 private static SessionManager sm;
 public static volatile int uploadLimitBytes = 0;
 public static volatile boolean seedAfterFinish = false;

 public static boolean isMagnet(String u) { return u != null && u.regionMatches(true, 0, "magnet:", 0, 7); }
 public static boolean isTorrentUrl(String u, String mime) {
  String s = Streams.stripQuery(u).toLowerCase(Locale.ROOT);
  return s.endsWith(".torrent") || (mime != null && mime.toLowerCase(Locale.ROOT).contains("bittorrent"));
 }

 /** 40-hex or 32-char base32 info-hash from a magnet link, as 40-hex. */
 public static String magnetHash(String magnet) throws IOException {
  Matcher m = Pattern.compile("xt=urn:btih:([A-Za-z0-9]{32,40})").matcher(magnet);
  if (!m.find()) throw new IOException("Magnet link has no info-hash");
  String h = m.group(1);
  if (h.length() == 40) return h.toLowerCase(Locale.ROOT);
  if (h.length() != 32) throw new IOException("Unsupported info-hash length");
  String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"; long buf = 0; int bits = 0; StringBuilder out = new StringBuilder();
  for (char c : h.toUpperCase(Locale.ROOT).toCharArray()) {
   int v = alpha.indexOf(c); if (v < 0) throw new IOException("Bad base32 info-hash");
   buf = (buf << 5) | v; bits += 5;
   if (bits >= 8) { bits -= 8; out.append(String.format("%02x", (buf >> bits) & 0xff)); }
  }
  return out.toString();
 }

 public static String magnetName(String magnet) {
  Matcher m = Pattern.compile("[?&]dn=([^&]+)").matcher(magnet);
  if (m.find()) { try { return Categoriser.safeName(java.net.URLDecoder.decode(m.group(1), "UTF-8")); } catch (Exception ignored) { } }
  return "";
 }

 private static synchronized SessionManager session() {
  if (sm == null) {
   SessionManager s = new SessionManager();
   SettingsPack sp = new SettingsPack();
   sp.enableDht(true);
   sp.activeDownloads(4);
   sp.connectionsLimit(200);
   s.start(new SessionParams(sp));
   sm = s;
  }
  return sm;
 }

 public static synchronized void setLimits(long downBytesPerSec) {
  if (sm != null) { sm.downloadRateLimit((int) Math.min(Integer.MAX_VALUE, Math.max(0, downBytesPerSec))); sm.uploadRateLimit(uploadLimitBytes); }
 }

 public static synchronized void shutdown() { if (sm != null) { try { sm.stop(); } catch (Exception ignored) { } sm = null; } }

 /**
  * Blocks while the torrent downloads. Returns true when complete, false when stopped. Progress is written into {@code d}.
  * {@code torrentFile} is the .torrent on disk for non-magnet items.
  */
 public static boolean run(DownloadItem d, File saveDir, File torrentFile, long downLimit, AtomicBoolean stop, Runnable tick) throws IOException {
  saveDir.mkdirs();
  SessionManager s = session();
  setLimits(downLimit);
  Sha1Hash hash; boolean magnet = isMagnet(d.url);
  try {
   if (magnet) {
    hash = new Sha1Hash(magnetHash(d.url));
    if (s.find(hash) == null) s.download(d.url, saveDir);
   } else {
    if (torrentFile == null || !torrentFile.isFile()) throw new IOException("Torrent file missing");
    TorrentInfo ti = new TorrentInfo(torrentFile); hash = ti.infoHash();
    if (s.find(hash) == null) s.download(ti, saveDir);
   }
  } catch (RuntimeException e) { throw new IOException("Torrent could not start: " + e.getMessage(), e); }
  long begin = System.currentTimeMillis(); boolean resumed = false, haveMeta = false;
  TorrentHandle h = null;
  while (!stop.get()) {
   h = s.find(hash);
   if (h != null && h.isValid()) {
    if (!resumed) { h.resume(); resumed = true; }
    if (d.speedLimit > 0) h.setDownloadLimit((int) Math.min(Integer.MAX_VALUE, d.speedLimit));
    TorrentStatus st = h.status();
    ErrorCode ec = st.errorCode();
    if (ec != null && ec.value() != 0) throw new IOException("Torrent error: " + ec.message());
    if (h.torrentFile() != null) {
     if (!haveMeta) { haveMeta = true; String n = h.name(); if (n != null && !n.isEmpty()) d.name = Categoriser.safeName(n); }
     d.total = st.totalWanted(); d.done = st.totalWantedDone();
    }
    d.bytesPerSecond = st.downloadPayloadRate();
    tick.run();
    if (haveMeta && (st.isFinished() || st.isSeeding())) { if (!seedAfterFinish) h.pause(); return true; }
   }
   if (magnet && !haveMeta && System.currentTimeMillis() - begin > 5 * 60_000L) throw new IOException("Could not fetch torrent metadata (no peers found)");
   try { Thread.sleep(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); stop.set(true); }
  }
  if (h != null && h.isValid()) h.pause();
  return false;
 }

 /** Removes the torrent from the session (files are left to the caller). */
 public static void forget(DownloadItem d) {
  try {
   SessionManager s; synchronized (TorrentEngine.class) { s = sm; }
   if (s == null) return;
   String hex = isMagnet(d.url) ? magnetHash(d.url) : (d.torrentFile.isEmpty() ? null : new TorrentInfo(new File(d.torrentFile)).infoHash().toHex());
   if (hex == null) return;
   TorrentHandle h = s.find(new Sha1Hash(hex)); if (h != null && h.isValid()) s.remove(h);
  } catch (Exception ignored) { }
 }
}
