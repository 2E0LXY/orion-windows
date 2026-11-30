package uk.community.orion.dm;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** HTTP(S) plumbing: redirects, cookies, Basic/Bearer/Digest auth, ranges, proxy. */
public final class Net {
 public static final String DEFAULT_UA = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 OrionX/1.0 Mobile";
 static final int MAX_REDIRECTS = 8;

 /** Identity + request context shared by every connection of one download. */
 public static final class Ctx {
  public String user = "", password = "", token = "", cookie = "", referer = "", userAgent = "", etag = "", lastModified = "";
  public Ctx() { }
  public Ctx(DownloadItem d) {
   user = d.user; password = d.password; token = d.authToken; cookie = d.cookie; referer = d.referer;
   userAgent = d.userAgent; etag = d.etag; lastModified = d.lastModified;
  }
 }

 public static final class Response {
  public HttpURLConnection conn; public String finalUrl; public int code;
  public InputStream stream() throws IOException { return code >= 400 ? conn.getErrorStream() : conn.getInputStream(); }
  public void close() { if (conn != null) conn.disconnect(); }
 }

 public static boolean isHttp(String u) {
  String s = u.toLowerCase(Locale.ROOT);
  return s.startsWith("http://") || s.startsWith("https://");
 }

 /** Opens url with an optional inclusive byte range (end &lt; 0 means open ended). Caller closes. */
 public static Response open(String url, Ctx c, long start, long end, int readTimeoutMs) throws IOException {
  String cur = url;
  String origHost = hostOf(url);
  boolean digestTried = false;
  String digestHeader = null;
  for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
   HttpURLConnection h = (HttpURLConnection) new URL(cur).openConnection(NetConfig.proxy);
   h.setInstanceFollowRedirects(false);
   h.setConnectTimeout(15000); h.setReadTimeout(readTimeoutMs);
   h.setRequestProperty("Accept-Encoding", "identity");
   h.setRequestProperty("User-Agent", c.userAgent.isEmpty() ? DEFAULT_UA : c.userAgent);
   boolean sameHost = hostOf(cur).equalsIgnoreCase(origHost);
   if (!c.cookie.isEmpty() && sameHost) h.setRequestProperty("Cookie", c.cookie);
   if (!c.referer.isEmpty()) h.setRequestProperty("Referer", c.referer);
   if (sameHost) {
    if (digestHeader != null) h.setRequestProperty("Authorization", digestHeader);
    else if (!c.token.isEmpty()) h.setRequestProperty("Authorization", "Bearer " + c.token);
    else if (!c.user.isEmpty()) h.setRequestProperty("Authorization", "Basic " + android64((c.user + ":" + c.password).getBytes(StandardCharsets.UTF_8)));
   }
   if (start > 0 || end >= 0) h.setRequestProperty("Range", "bytes=" + start + "-" + (end >= 0 ? end : ""));
   if (start > 0) {
    String validator = !c.etag.isEmpty() ? c.etag : c.lastModified;
    if (!validator.isEmpty() && !validator.startsWith("W/")) h.setRequestProperty("If-Range", validator);
   }
   int code = h.getResponseCode();
   if (code >= 300 && code < 400 && code != 304) {
    String loc = h.getHeaderField("Location"); h.disconnect();
    if (loc == null) throw new HttpStatusException(code, cur);
    cur = new URL(new URL(cur), loc).toString();
    if (!isHttp(cur)) throw new IOException("Redirect to unsupported scheme");
    continue;
   }
   if (code == 401 && !digestTried && !c.user.isEmpty()) {
    String ch = h.getHeaderField("WWW-Authenticate");
    if (ch != null && ch.regionMatches(true, 0, "Digest", 0, 6)) {
     digestTried = true; h.disconnect();
     digestHeader = digest(ch, c.user, c.password, "GET", new URL(cur).getFile());
     hop--; continue;
    }
   }
   Response r = new Response(); r.conn = h; r.finalUrl = cur; r.code = code;
   if (code >= 400) { r.close(); throw new HttpStatusException(code, cur); }
   return r;
  }
  throw new IOException("Too many redirects");
 }

 static String hostOf(String u) { try { return new URL(u).getHost(); } catch (MalformedURLException e) { return ""; } }

 /** java.util.Base64 is API 26+ which matches minSdk; kept separate for pure-JVM tests. */
 static String android64(byte[] b) { return Base64.getEncoder().encodeToString(b); }

 // ---- Digest (RFC 7616, MD5 / qop=auth) ----
 static String digest(String challenge, String user, String pass, String method, String uri) throws IOException {
  Map<String, String> p = new HashMap<>();
  Matcher m = Pattern.compile("(\\w+)=(?:\"([^\"]*)\"|([^,\\s]*))").matcher(challenge.substring(6));
  while (m.find()) p.put(m.group(1).toLowerCase(Locale.ROOT), m.group(2) != null ? m.group(2) : m.group(3));
  String realm = p.getOrDefault("realm", ""), nonce = p.getOrDefault("nonce", ""), opaque = p.get("opaque");
  String qop = p.get("qop");
  boolean auth = qop != null && Arrays.asList(qop.split("\\s*,\\s*")).contains("auth");
  String cnonce = Long.toHexString(new Random().nextLong());
  String nc = "00000001";
  try {
   String ha1 = md5(user + ":" + realm + ":" + pass), ha2 = md5(method + ":" + uri);
   String resp = auth ? md5(ha1 + ":" + nonce + ":" + nc + ":" + cnonce + ":auth:" + ha2) : md5(ha1 + ":" + nonce + ":" + ha2);
   StringBuilder s = new StringBuilder("Digest username=\"" + user + "\", realm=\"" + realm + "\", nonce=\"" + nonce + "\", uri=\"" + uri + "\", response=\"" + resp + "\"");
   if (auth) s.append(", qop=auth, nc=").append(nc).append(", cnonce=\"").append(cnonce).append('"');
   if (opaque != null) s.append(", opaque=\"").append(opaque).append('"');
   return s.toString();
  } catch (Exception e) { throw new IOException(e); }
 }

 static String md5(String s) throws Exception {
  return Checksum.hex(MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8)));
 }

 // ---- Header helpers ----
 /** Extracts filename from Content-Disposition (RFC 6266, including filename*=UTF-8''). */
 public static String dispositionName(String cd) {
  if (cd == null) return null;
  Matcher star = Pattern.compile("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", Pattern.CASE_INSENSITIVE).matcher(cd);
  if (star.find()) { try { return URLDecoder.decode(star.group(1).trim(), "UTF-8"); } catch (Exception ignored) { } }
  Matcher plain = Pattern.compile("filename\\s*=\\s*(?:\"([^\"]*)\"|([^;]+))", Pattern.CASE_INSENSITIVE).matcher(cd);
  if (plain.find()) return (plain.group(1) != null ? plain.group(1) : plain.group(2)).trim();
  return null;
 }

 public static String nameFromUrl(String url) {
  try {
   String path = new URL(url).getPath();
   String n = path.substring(path.lastIndexOf('/') + 1);
   return URLDecoder.decode(n, "UTF-8");
  } catch (Exception e) { return ""; }
 }

 /** Parses RFC 6249 Link: &lt;url&gt;; rel=duplicate headers into mirrors. */
 public static List<String> linkMirrors(List<String> linkHeaders) {
  List<String> out = new ArrayList<>();
  if (linkHeaders == null) return out;
  Pattern p = Pattern.compile("<([^>]+)>\\s*;[^,]*rel=\"?duplicate\"?", Pattern.CASE_INSENSITIVE);
  for (String h : linkHeaders) { if (h == null) continue; Matcher m = p.matcher(h); while (m.find()) out.add(m.group(1)); }
  return out;
 }

 /** RFC 3230 Digest: sha-256=base64,... returns {algo, hex} or null. */
 public static String[] digestHeader(String v) {
  if (v == null) return null;
  for (String part : v.split(",")) {
   int i = part.indexOf('='); if (i < 0) continue;
   String algo = part.substring(0, i).trim(), val = part.substring(i + 1).trim();
   String j = Checksum.javaName(algo); if (j == null) continue;
   try { return new String[]{j, Checksum.hex(Base64.getDecoder().decode(val))}; } catch (IllegalArgumentException ignored) { }
  }
  return null;
 }

 public static String readText(String url, Ctx c, int maxBytes) throws IOException {
  Response r = open(url, c, 0, -1, 20000);
  try (InputStream in = r.stream()) {
   ByteArrayOutputStream bo = new ByteArrayOutputStream();
   byte[] b = new byte[8192]; int n;
   while ((n = in.read(b)) > 0 && bo.size() < maxBytes) bo.write(b, 0, n);
   String ct = r.conn.getContentType(); String cs = "UTF-8";
   if (ct != null) { Matcher m = Pattern.compile("charset=([\\w-]+)", Pattern.CASE_INSENSITIVE).matcher(ct); if (m.find()) cs = m.group(1); }
   try { return bo.toString(cs); } catch (UnsupportedEncodingException e) { return bo.toString("UTF-8"); }
  } finally { r.close(); }
 }
}
