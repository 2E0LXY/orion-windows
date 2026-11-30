package uk.community.orion.dm;

import java.io.*;
import java.util.*;
import java.util.regex.*;

public final class HttpSource implements Source {
 private final String url; private final Net.Ctx ctx;
 public HttpSource(String url, Net.Ctx ctx) { this.url = url; this.ctx = ctx; }
 @Override public String url() { return url; }

 @Override public Info probe() throws IOException {
  Info i = new Info();
  Net.Response r;
  try { r = Net.open(url, ctx, 0, 0, 20000); }
  catch (HttpStatusException e) {
   if (e.code == 416) { i.total = 0; i.finalUrl = url; return i; }
   throw e;
  }
  try {
   HttpURLConnectionView v = new HttpURLConnectionView(r);
   i.finalUrl = r.finalUrl; i.mime = v.mime(); i.etag = v.h("ETag"); i.lastModified = v.h("Last-Modified");
   String cr = v.h("Content-Range");
   if (r.code == 206 && cr != null) {
    Matcher m = Pattern.compile("bytes\\s+\\d+-\\d+/(\\d+|\\*)").matcher(cr);
    if (m.find()) { i.rangeable = true; if (!m.group(1).equals("*")) i.total = Long.parseLong(m.group(1)); }
   } else {
    i.rangeable = false;
    try { i.total = Long.parseLong(v.h("Content-Length")); } catch (Exception ignored) { }
   }
   String n = Net.dispositionName(v.h("Content-Disposition"));
   i.name = n != null && !n.isEmpty() ? n : Net.nameFromUrl(r.finalUrl);
   i.mirrors = Net.linkMirrors(r.conn.getHeaderFields().get("Link"));
   String[] d = Net.digestHeader(v.h("Digest"));
   if (d == null) d = Net.digestHeader(v.h("Repr-Digest"));
   if (d != null) { i.hashAlgo = d[0]; i.hashValue = d[1]; }
  } finally { r.close(); }
  return i;
 }

 @Override public InputStream open(long start, long end) throws IOException {
  final Net.Response r = Net.open(url, ctx, start, end, 30000);
  if (start > 0 && r.code == 200) { r.close(); throw new IOException("Server ignored range or file changed"); }
  final InputStream in = r.stream();
  return new FilterInputStream(in) {
   @Override public void close() throws IOException { try { super.close(); } finally { r.close(); } }
  };
 }

 /** Tiny helper so header access reads cleanly. */
 private static final class HttpURLConnectionView {
  final Net.Response r; HttpURLConnectionView(Net.Response r) { this.r = r; }
  String h(String n) { return r.conn.getHeaderField(n) == null ? "" : r.conn.getHeaderField(n); }
  String mime() { String c = r.conn.getContentType(); return c == null ? "" : c.split(";")[0].trim(); }
 }
}
