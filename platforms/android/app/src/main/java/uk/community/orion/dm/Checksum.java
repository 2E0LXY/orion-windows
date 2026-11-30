package uk.community.orion.dm;

import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;

public final class Checksum {
 /** Accepts MD5, SHA-1, SHA-256 in any common spelling; returns null if unsupported. */
 public static String javaName(String algo) {
  if (algo == null) return null;
  String a = algo.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
  switch (a) { case "md5": return "MD5"; case "sha1": return "SHA-1"; case "sha256": return "SHA-256"; default: return null; }
 }

 /** Guess algorithm from hex length when the user pastes a bare digest. */
 public static String guessAlgo(String hex) {
  if (hex == null) return "";
  switch (hex.trim().length()) { case 32: return "MD5"; case 40: return "SHA-1"; case 64: return "SHA-256"; default: return ""; }
 }

 public static String hex(byte[] b) {
  StringBuilder s = new StringBuilder(b.length * 2);
  for (byte x : b) s.append(String.format("%02x", x & 0xff));
  return s.toString();
 }

 public static String of(File f, String algo) throws IOException {
  String n = javaName(algo);
  if (n == null) throw new IOException("Unsupported checksum " + algo);
  try (InputStream in = new BufferedInputStream(new FileInputStream(f), 1 << 16)) {
   MessageDigest md = MessageDigest.getInstance(n);
   byte[] buf = new byte[1 << 16]; int r;
   while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
   return hex(md.digest());
  } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
 }

 public static boolean matches(String expected, String actual) {
  return expected != null && actual != null && expected.trim().replace(" ", "").equalsIgnoreCase(actual);
 }
}
