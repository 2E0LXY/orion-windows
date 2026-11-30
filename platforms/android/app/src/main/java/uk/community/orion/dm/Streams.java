package uk.community.orion.dm;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import javax.xml.parsers.*;
import org.w3c.dom.*;

/** HLS (.m3u8) and static MPEG-DASH (.mpd) manifest parsing into downloadable piece lists. */
public final class Streams {
 /** One fetchable chunk of a stream. */
 public static final class Piece {
  public String url; public long offset = -1, length = -1; public byte[] key; public byte[] iv;
  Piece(String u) { url = u; }
 }

 /** A downloadable rendition (video, optionally with a separate audio rendition). */
 public static final class Variant {
  public String label = "", type = "HLS", videoRef = "", audioRef = "", codecs = "", dashRep = "", dashAudioRep = "";
  public int height, width; public long bandwidth;
  public boolean audioOnly;
 }

 public static final class Plan {
  public final List<Piece> pieces = new ArrayList<>(); public String ext = "ts"; public boolean live;
 }

 public static boolean isHls(String url, String mime) {
  String u = stripQuery(url).toLowerCase(Locale.ROOT);
  return u.endsWith(".m3u8") || u.endsWith(".m3u") || (mime != null && mime.toLowerCase(Locale.ROOT).contains("mpegurl"));
 }
 public static boolean isDash(String url, String mime) {
  return stripQuery(url).toLowerCase(Locale.ROOT).endsWith(".mpd") || (mime != null && mime.toLowerCase(Locale.ROOT).contains("dash+xml"));
 }
 static String stripQuery(String u) { int q = u.indexOf('?'); return q < 0 ? u : u.substring(0, q); }

 // ===================== HLS =====================

 static Map<String, String> attrs(String s) {
  Map<String, String> m = new LinkedHashMap<>();
  Matcher x = Pattern.compile("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").matcher(s);
  while (x.find()) { String v = x.group(2); if (v.startsWith("\"")) v = v.substring(1, v.length() - 1); m.put(x.group(1), v); }
  return m;
 }

 static String resolve(String base, String ref) {
  try { return new URL(new URL(base), ref).toString(); } catch (Exception e) { return ref; }
 }

 /** Lists renditions. A media playlist yields one variant; a master yields one per STREAM-INF. */
 public static List<Variant> hlsVariants(String text, String url) {
  List<Variant> out = new ArrayList<>();
  String[] lines = text.split("\\r?\\n");
  Map<String, String> audioByGroup = new HashMap<>();
  for (String l : lines) if (l.startsWith("#EXT-X-MEDIA:")) {
   Map<String, String> a = attrs(l.substring(13));
   if ("AUDIO".equals(a.get("TYPE")) && a.containsKey("URI")) {
    String g = a.getOrDefault("GROUP-ID", "");
    if (!audioByGroup.containsKey(g) || "YES".equals(a.get("DEFAULT"))) audioByGroup.put(g, resolve(url, a.get("URI")));
   }
  }
  boolean master = false;
  for (int i = 0; i < lines.length; i++) {
   if (!lines[i].startsWith("#EXT-X-STREAM-INF:")) continue;
   master = true;
   Map<String, String> a = attrs(lines[i].substring(18));
   String uri = null;
   for (int j = i + 1; j < lines.length; j++) { String t = lines[j].trim(); if (!t.isEmpty() && !t.startsWith("#")) { uri = t; break; } }
   if (uri == null) continue;
   Variant v = new Variant(); v.type = "HLS"; v.videoRef = resolve(url, uri);
   try { v.bandwidth = Long.parseLong(a.getOrDefault("BANDWIDTH", "0")); } catch (NumberFormatException ignored) { }
   String res = a.get("RESOLUTION");
   if (res != null && res.contains("x")) { try { v.width = Integer.parseInt(res.split("x")[0]); v.height = Integer.parseInt(res.split("x")[1]); } catch (NumberFormatException ignored) { } }
   v.codecs = a.getOrDefault("CODECS", "");
   if (a.containsKey("AUDIO") && audioByGroup.containsKey(a.get("AUDIO"))) v.audioRef = audioByGroup.get(a.get("AUDIO"));
   v.label = label(v);
   out.add(v);
  }
  if (!master) { Variant v = new Variant(); v.type = "HLS"; v.videoRef = url; v.label = "Single stream"; out.add(v); }
  Collections.sort(out, (x, y) -> Integer.compare(y.height, x.height) != 0 ? Integer.compare(y.height, x.height) : Long.compare(y.bandwidth, x.bandwidth));
  return out;
 }

 static String label(Variant v) {
  String s = v.height > 0 ? v.height + "p" : (v.audioOnly ? "Audio" : "Stream");
  if (v.bandwidth > 0) s += String.format(Locale.UK, " · %.1f Mbit/s", v.bandwidth / 1e6);
  if (!v.audioRef.isEmpty() || !v.dashAudioRep.isEmpty()) s += " + audio";
  return s;
 }

 public static Plan hlsPlan(String text, String url, Net.Ctx ctx) throws IOException {
  Plan p = new Plan();
  if (!text.contains("#EXTM3U")) throw new IOException("Not an HLS playlist");
  String[] lines = text.split("\\r?\\n");
  long seq = 0, byteOff = -1, byteLen = -1; byte[] key = null; String keyUri = null, ivHex = null; boolean ended = false, fmp4 = false;
  Map<String, byte[]> keys = new HashMap<>();
  Piece pendingInit = null;
  for (String raw : lines) {
   String l = raw.trim();
   if (l.startsWith("#EXT-X-MEDIA-SEQUENCE:")) { try { seq = Long.parseLong(l.substring(22).trim()); } catch (NumberFormatException ignored) { } }
   else if (l.startsWith("#EXT-X-ENDLIST")) ended = true;
   else if (l.startsWith("#EXT-X-KEY:")) {
    Map<String, String> a = attrs(l.substring(11)); String m = a.getOrDefault("METHOD", "NONE");
    if (m.equals("NONE")) { keyUri = null; key = null; }
    else if (m.equals("AES-128")) {
     keyUri = resolve(url, a.getOrDefault("URI", "")); ivHex = a.get("IV");
     if (!keys.containsKey(keyUri)) keys.put(keyUri, fetchKey(keyUri, ctx));
     key = keys.get(keyUri);
    } else throw new IOException("Unsupported HLS encryption: " + m + " (DRM-protected streams cannot be downloaded)");
   } else if (l.startsWith("#EXT-X-MAP:")) {
    Map<String, String> a = attrs(l.substring(11)); fmp4 = true;
    Piece init = new Piece(resolve(url, a.getOrDefault("URI", "")));
    if (a.containsKey("BYTERANGE")) { String[] br = a.get("BYTERANGE").split("@"); init.length = Long.parseLong(br[0]); init.offset = br.length > 1 ? Long.parseLong(br[1]) : 0; }
    p.pieces.add(init);
   } else if (l.startsWith("#EXT-X-BYTERANGE:")) {
    String[] br = l.substring(17).split("@"); byteLen = Long.parseLong(br[0].trim()); byteOff = br.length > 1 ? Long.parseLong(br[1].trim()) : -2;
   } else if (!l.isEmpty() && !l.startsWith("#")) {
    Piece pc = new Piece(resolve(url, l));
    if (byteLen >= 0) { pc.length = byteLen; pc.offset = byteOff >= 0 ? byteOff : (lastEnd(p, pc.url)); byteLen = -1; byteOff = -1; }
    if (key != null) { pc.key = key; pc.iv = ivBytes(ivHex, seq); }
    p.pieces.add(pc); seq++;
    String lu = stripQuery(l).toLowerCase(Locale.ROOT);
    if (lu.endsWith(".mp4") || lu.endsWith(".m4s") || lu.endsWith(".m4v") || lu.endsWith(".m4a") || lu.endsWith(".cmfv") || lu.endsWith(".cmfa")) fmp4 = true;
   }
  }
  p.ext = fmp4 ? "mp4" : "ts";
  p.live = !ended;
  if (p.pieces.isEmpty()) throw new IOException("Playlist has no segments");
  return p;
 }

 private static long lastEnd(Plan p, String url) {
  for (int i = p.pieces.size() - 1; i >= 0; i--) { Piece q = p.pieces.get(i); if (q.url.equals(url) && q.offset >= 0) return q.offset + q.length; }
  return 0;
 }

 static byte[] ivBytes(String hex, long seq) {
  byte[] iv = new byte[16];
  if (hex != null && hex.length() > 2) {
   String h = hex.substring(2); while (h.length() < 32) h = "0" + h;
   for (int i = 0; i < 16; i++) iv[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
  } else for (int i = 0; i < 8; i++) iv[15 - i] = (byte) (seq >>> (8 * i));
  return iv;
 }

 private static byte[] fetchKey(String uri, Net.Ctx ctx) throws IOException {
  Net.Response r = Net.open(uri, ctx, 0, -1, 20000);
  try (InputStream in = r.stream()) {
   ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] t = new byte[256]; int n;
   while ((n = in.read(t)) > 0 && b.size() < 64) b.write(t, 0, n);
   if (b.size() != 16) throw new IOException("Unexpected HLS key length " + b.size());
   return b.toByteArray();
  } finally { r.close(); }
 }

 // ===================== DASH =====================

 static double isoSeconds(String s) {
  if (s == null || s.isEmpty()) return 0;
  Matcher m = Pattern.compile("P(?:(\\d+)D)?T?(?:(\\d+(?:\\.\\d+)?)H)?(?:(\\d+(?:\\.\\d+)?)M)?(?:(\\d+(?:\\.\\d+)?)S)?").matcher(s);
  if (!m.matches()) return 0;
  double d = 0;
  if (m.group(1) != null) d += Double.parseDouble(m.group(1)) * 86400;
  if (m.group(2) != null) d += Double.parseDouble(m.group(2)) * 3600;
  if (m.group(3) != null) d += Double.parseDouble(m.group(3)) * 60;
  if (m.group(4) != null) d += Double.parseDouble(m.group(4));
  return d;
 }

 private static Document parseXml(String xml) throws IOException {
  if (xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) throw new IOException("Manifest with DTD/entities rejected");
  try { return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))); }
  catch (Exception e) { throw new IOException("Invalid manifest: " + e.getMessage()); }
 }

 private static List<Element> kids(Element e, String tag) {
  List<Element> r = new ArrayList<>();
  for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element && ((Element) n).getTagName().equals(tag)) r.add((Element) n);
  return r;
 }
 private static Element kid(Element e, String tag) { List<Element> k = kids(e, tag); return k.isEmpty() ? null : k.get(0); }

 private static String baseFor(String base, Element... chain) {
  String b = base;
  for (Element e : chain) { if (e == null) continue; Element bu = kid(e, "BaseURL"); if (bu != null && !bu.getTextContent().trim().isEmpty()) b = resolve(b, bu.getTextContent().trim()); }
  return b;
 }

 public static List<Variant> dashVariants(String xml) throws IOException {
  Document doc = parseXml(xml); Element mpd = doc.getDocumentElement();
  if ("dynamic".equals(mpd.getAttribute("type"))) throw new IOException("Live DASH streams are not supported");
  Element period = kid(mpd, "Period"); if (period == null) throw new IOException("MPD has no Period");
  List<Variant> videos = new ArrayList<>(), audios = new ArrayList<>();
  for (Element as : kids(period, "AdaptationSet")) {
   String ct = as.getAttribute("contentType"), asMime = as.getAttribute("mimeType");
   for (Element rep : kids(as, "Representation")) {
    String mime = rep.hasAttribute("mimeType") ? rep.getAttribute("mimeType") : asMime;
    boolean video = ct.equals("video") || mime.startsWith("video") || (ct.isEmpty() && mime.isEmpty() && rep.hasAttribute("height"));
    boolean audio = ct.equals("audio") || mime.startsWith("audio");
    if (!video && !audio) continue;
    if (kid(as, "ContentProtection") != null || kid(rep, "ContentProtection") != null) throw new IOException("DRM-protected stream (ContentProtection) cannot be downloaded");
    Variant v = new Variant(); v.type = "DASH"; v.dashRep = rep.getAttribute("id"); v.codecs = rep.hasAttribute("codecs") ? rep.getAttribute("codecs") : as.getAttribute("codecs");
    try { v.bandwidth = Long.parseLong(rep.getAttribute("bandwidth")); } catch (NumberFormatException ignored) { }
    try { v.height = Integer.parseInt(rep.getAttribute("height")); v.width = Integer.parseInt(rep.getAttribute("width")); } catch (NumberFormatException ignored) { }
    v.audioOnly = audio; v.videoRef = as.getAttribute("id");
    (video ? videos : audios).add(v);
   }
  }
  Collections.sort(videos, (x, y) -> Integer.compare(y.height, x.height) != 0 ? Integer.compare(y.height, x.height) : Long.compare(y.bandwidth, x.bandwidth));
  Collections.sort(audios, (x, y) -> Long.compare(y.bandwidth, x.bandwidth));
  List<Variant> out = new ArrayList<>();
  if (videos.isEmpty()) { for (Variant a : audios) { a.label = "Audio · " + a.bandwidth / 1000 + " kbit/s"; out.add(a); } return out; }
  for (Variant v : videos) { if (!audios.isEmpty()) v.dashAudioRep = audios.get(0).dashRep; v.label = label(v); out.add(v); }
  return out;
 }

 /** Builds the piece list (initialisation segment first) for one DASH representation id. */
 public static Plan dashPlan(String xml, String mpdUrl, String repId) throws IOException {
  Document doc = parseXml(xml); Element mpd = doc.getDocumentElement();
  Element period = kid(mpd, "Period"); if (period == null) throw new IOException("MPD has no Period");
  double total = isoSeconds(period.getAttribute("duration")); if (total <= 0) total = isoSeconds(mpd.getAttribute("mediaPresentationDuration"));
  String mpdBase = baseFor(mpdUrl, mpd, period);
  for (Element as : kids(period, "AdaptationSet")) for (Element rep : kids(as, "Representation")) {
   if (!rep.getAttribute("id").equals(repId)) continue;
   String base = baseFor(mpdBase, as, rep);
   String bw = rep.getAttribute("bandwidth");
   Plan p = new Plan(); p.ext = "mp4";
   Element st = kid(rep, "SegmentTemplate"); if (st == null) st = kid(as, "SegmentTemplate");
   Element sl = kid(rep, "SegmentList"); if (sl == null) sl = kid(as, "SegmentList");
   if (st != null) {
    long ts = parseLong(st.getAttribute("timescale"), 1), startNum = parseLong(st.getAttribute("startNumber"), 1);
    String init = st.getAttribute("initialization"), media = st.getAttribute("media");
    if (!init.isEmpty()) p.pieces.add(new Piece(resolve(base, fill(init, repId, bw, 0, 0))));
    Element tl = kid(st, "SegmentTimeline");
    if (tl != null) {
     long num = startNum, t = 0;
     for (Element s : kids(tl, "S")) {
      if (s.hasAttribute("t")) t = Long.parseLong(s.getAttribute("t"));
      long d = Long.parseLong(s.getAttribute("d")), r = parseLong(s.getAttribute("r"), 0);
      if (r < 0) r = total > 0 ? (long) Math.ceil((total * ts - t) / (double) d) - 1 : 0;
      for (long k = 0; k <= r; k++) { p.pieces.add(new Piece(resolve(base, fill(media, repId, bw, num, t)))); num++; t += d; }
     }
    } else {
     long d = parseLong(st.getAttribute("duration"), 0);
     if (d <= 0 || total <= 0) throw new IOException("DASH template without a usable duration");
     long count = (long) Math.ceil(total * ts / d);
     if (count > 200000) throw new IOException("DASH segment count unreasonable");
     for (long k = 0; k < count; k++) p.pieces.add(new Piece(resolve(base, fill(media, repId, bw, startNum + k, k * d))));
    }
    return p;
   }
   if (sl != null) {
    Element ie = kid(sl, "Initialization"); if (ie != null && ie.hasAttribute("sourceURL")) p.pieces.add(new Piece(resolve(base, ie.getAttribute("sourceURL"))));
    for (Element su : kids(sl, "SegmentURL")) { Piece pc = new Piece(resolve(base, su.getAttribute("media"))); p.pieces.add(pc); }
    if (p.pieces.isEmpty()) throw new IOException("Empty SegmentList");
    return p;
   }
   // SegmentBase / plain BaseURL: the whole representation is one file
   p.pieces.add(new Piece(base));
   return p;
  }
  throw new IOException("Representation not found: " + repId);
 }

 static long parseLong(String s, long def) { try { return s == null || s.isEmpty() ? def : Long.parseLong(s); } catch (NumberFormatException e) { return def; } }

 static String fill(String tpl, String id, String bw, long number, long time) {
  Matcher m = Pattern.compile("\\$(RepresentationID|Number|Bandwidth|Time)(?:%0(\\d+)d)?\\$").matcher(tpl);
  StringBuffer sb = new StringBuffer();
  while (m.find()) {
   String v;
   switch (m.group(1)) { case "RepresentationID": v = id; break; case "Bandwidth": v = bw; break; case "Number": v = String.valueOf(number); break; default: v = String.valueOf(time); }
   if (m.group(2) != null && !m.group(1).equals("RepresentationID")) { int w = Integer.parseInt(m.group(2)); while (v.length() < w) v = "0" + v; }
   m.appendReplacement(sb, Matcher.quoteReplacement(v));
  }
  m.appendTail(sb);
  return sb.toString().replace("$$", "$");
 }
}
