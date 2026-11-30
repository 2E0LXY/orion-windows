package uk.community.orion.dm;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Safe extraction of zip, tar and tar.gz archives (no zip-slip, bounded output). */
public final class Archives {
 public interface Sink { void accept(String relativePath, InputStream data) throws IOException; }

 public static boolean supported(String name) {
  String n = name.toLowerCase(Locale.ROOT);
  return n.endsWith(".zip") || n.endsWith(".tar") || n.endsWith(".tar.gz") || n.endsWith(".tgz");
 }

 /** Normalises an entry name; returns null if it would escape the target or is a directory. */
 static String clean(String name) {
  String n = name.replace('\\', '/');
  if (n.isEmpty() || n.endsWith("/") || n.startsWith("/") || n.matches("^[A-Za-z]:.*")) return null;
  Deque<String> parts = new ArrayDeque<>();
  for (String p : n.split("/")) { if (p.isEmpty() || p.equals(".")) continue; if (p.equals("..")) return null; parts.add(Categoriser.safeName(p)); }
  return parts.isEmpty() ? null : String.join("/", parts);
 }

 public static int extract(File archive, long maxTotalBytes, int maxEntries, Sink sink) throws IOException {
  String n = archive.getName().toLowerCase(Locale.ROOT); int count = 0; long[] total = {0};
  if (n.endsWith(".zip")) {
   try (ZipFile z = new ZipFile(archive)) {
    for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements();) {
     ZipEntry ze = e.nextElement(); String rel = clean(ze.getName()); if (rel == null) continue;
     if (++count > maxEntries) throw new IOException("Archive has too many entries");
     try (InputStream in = limited(z.getInputStream(ze), total, maxTotalBytes)) { sink.accept(rel, in); }
    }
   }
   return count;
  }
  InputStream raw = new BufferedInputStream(new FileInputStream(archive));
  try (InputStream in = (n.endsWith(".gz") || n.endsWith(".tgz")) ? new GZIPInputStream(raw) : raw) {
   byte[] hdr = new byte[512];
   while (readFully(in, hdr)) {
    boolean zero = true; for (byte b : hdr) if (b != 0) { zero = false; break; }
    if (zero) break;
    String name = str(hdr, 0, 100); String prefix = str(hdr, 345, 155); if (!prefix.isEmpty() && new String(hdr, 257, 5).equals("ustar")) name = prefix + "/" + name;
    long size = octal(hdr, 124, 12); char type = (char) hdr[156];
    long padded = (size + 511) / 512 * 512;
    String rel = (type == '0' || type == 0) ? clean(name) : null;
    if (rel != null) {
     if (++count > maxEntries) throw new IOException("Archive has too many entries");
     InputStream data = limited(new BoundedStream(in, size), total, maxTotalBytes);
     sink.accept(rel, data);
     long left = size; byte[] skip = new byte[8192];
     // drain whatever the sink did not consume
     while (((BoundedStream) ((LimitedStream) data).in).left > 0) { int r = ((LimitedStream) data).in.read(skip); if (r < 0) break; }
     skipFully(in, padded - size);
    } else skipFully(in, padded);
   }
  }
  return count;
 }

 private static InputStream limited(InputStream in, long[] total, long max) { return new LimitedStream(in, total, max); }

 private static final class LimitedStream extends InputStream {
  final InputStream in; final long[] total; final long max;
  LimitedStream(InputStream i, long[] t, long m) { in = i; total = t; max = m; }
  @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff; }
  @Override public int read(byte[] b, int o, int l) throws IOException {
   int n = in.read(b, o, l); if (n > 0) { total[0] += n; if (total[0] > max) throw new IOException("Archive expands beyond the safety limit"); } return n;
  }
  @Override public void close() throws IOException { if (!(in instanceof BoundedStream)) in.close(); }
 }

 private static final class BoundedStream extends InputStream {
  final InputStream in; long left;
  BoundedStream(InputStream i, long n) { in = i; left = n; }
  @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff; }
  @Override public int read(byte[] b, int o, int l) throws IOException {
   if (left <= 0) return -1; int n = in.read(b, o, (int) Math.min(l, left)); if (n > 0) left -= n; return n;
  }
 }

 private static boolean readFully(InputStream in, byte[] b) throws IOException { int o = 0; while (o < b.length) { int n = in.read(b, o, b.length - o); if (n < 0) return false; o += n; } return true; }
 private static void skipFully(InputStream in, long n) throws IOException { byte[] t = new byte[8192]; while (n > 0) { int r = in.read(t, 0, (int) Math.min(t.length, n)); if (r < 0) throw new EOFException(); n -= r; } }
 private static String str(byte[] b, int o, int l) { int e = o; while (e < o + l && b[e] != 0) e++; return new String(b, o, e - o, java.nio.charset.StandardCharsets.UTF_8); }
 private static long octal(byte[] b, int o, int l) { long v = 0; for (int i = o; i < o + l; i++) { if (b[i] == 0 || b[i] == ' ') { if (v > 0) break; else continue; } v = v * 8 + (b[i] - '0'); } return v; }
}
