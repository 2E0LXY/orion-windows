package uk.community.orion.dm;

import java.io.*;
import java.util.*;

/**
 * Lightweight, offline file triage. This is NOT an antivirus: it reports the SHA-256 and flags files whose
 * content type disagrees with their name (for example an executable renamed to .jpg).
 */
public final class SafetyCheck {
 public static final class Result { public boolean warning; public String summary = "", sha256 = ""; }

 enum Magic { EXE, ELF, DEX, ZIP, PDF, PNG, JPEG, GIF, GZIP, SEVENZ, RAR, UNKNOWN }

 static Magic sniff(byte[] h, int n) {
  if (n >= 2 && h[0] == 'M' && h[1] == 'Z') return Magic.EXE;
  if (n >= 4 && h[0] == 0x7f && h[1] == 'E' && h[2] == 'L' && h[3] == 'F') return Magic.ELF;
  if (n >= 4 && h[0] == 'd' && h[1] == 'e' && h[2] == 'x' && h[3] == '\n') return Magic.DEX;
  if (n >= 4 && h[0] == 'P' && h[1] == 'K' && (h[2] == 3 || h[2] == 5)) return Magic.ZIP;
  if (n >= 4 && h[0] == '%' && h[1] == 'P' && h[2] == 'D' && h[3] == 'F') return Magic.PDF;
  if (n >= 4 && (h[0] & 0xff) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') return Magic.PNG;
  if (n >= 3 && (h[0] & 0xff) == 0xff && (h[1] & 0xff) == 0xd8 && (h[2] & 0xff) == 0xff) return Magic.JPEG;
  if (n >= 4 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') return Magic.GIF;
  if (n >= 2 && (h[0] & 0xff) == 0x1f && (h[1] & 0xff) == 0x8b) return Magic.GZIP;
  if (n >= 4 && h[0] == '7' && h[1] == 'z' && (h[2] & 0xff) == 0xbc && (h[3] & 0xff) == 0xaf) return Magic.SEVENZ;
  if (n >= 4 && h[0] == 'R' && h[1] == 'a' && h[2] == 'r' && h[3] == '!') return Magic.RAR;
  return Magic.UNKNOWN;
 }

 public static Result analyse(File f, String name) throws IOException {
  Result r = new Result();
  byte[] head = new byte[16]; int n;
  try (InputStream in = new FileInputStream(f)) { n = in.read(head); }
  Magic m = sniff(head, Math.max(0, n));
  String ext = Categoriser.ext(name), cat = Categoriser.categorise(name, null);
  r.sha256 = Checksum.of(f, "SHA-256");
  List<String> notes = new ArrayList<>();
  boolean exec = m == Magic.EXE || m == Magic.ELF || m == Magic.DEX;
  boolean declaredExec = ext.equals("exe") || ext.equals("msi") || ext.equals("apk") || ext.equals("dex") || ext.equals("so") || ext.equals("appimage") || ext.equals("bin");
  if (exec && !declaredExec) { r.warning = true; notes.add("Contains executable code but is named ." + (ext.isEmpty() ? "(none)" : ext)); }
  if (cat.equals("Images") && m != Magic.UNKNOWN && m != Magic.PNG && m != Magic.JPEG && m != Magic.GIF && !ext.equals("svg") && !ext.equals("webp") && !ext.equals("heic") && !ext.equals("avif") && !ext.equals("bmp") && !ext.equals("tiff")) { r.warning = true; notes.add("File content is not an image"); }
  if (ext.equals("pdf") && m != Magic.PDF) { r.warning = true; notes.add("Not a real PDF"); }
  if (ext.equals("apk") && m != Magic.ZIP) { r.warning = true; notes.add("Not a valid APK container"); }
  if (ext.equals("apk")) notes.add("APKs are verified by Android and Play Protect when you install them");
  r.summary = (r.warning ? "WARNING: " : "No mismatch found. ") + String.join("; ", notes) + (notes.isEmpty() ? "" : ". ") + "SHA-256 " + r.sha256.substring(0, 16) + "…";
  return r;
 }
}
