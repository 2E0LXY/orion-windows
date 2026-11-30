package uk.community.orion.dm;

import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.Locale;

/** Moves finished files from private work storage into the public Downloads collection. */
public final class Publisher {
 public static String mimeFor(String name) {
  String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Categoriser.ext(name));
  return m == null ? "application/octet-stream" : m;
 }

 /** Publishes one file as Download/Orion/{category}/{subdir}/{name}. Returns a human-readable location. */
 public static String publish(Context c, File src, String category, String subdir, String name) throws IOException {
  String rel = "Orion/" + category + (subdir == null || subdir.isEmpty() ? "" : "/" + subdir);
  if (Build.VERSION.SDK_INT < 29) {
   File dir = new File(c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), rel); dir.mkdirs();
   File dst = unique(dir, name);
   if (!src.renameTo(dst)) { copy(new FileInputStream(src), new FileOutputStream(dst)); src.delete(); }
   return dst.getAbsolutePath();
  }
  ContentResolver r = c.getContentResolver();
  ContentValues v = new ContentValues();
  v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
  v.put(MediaStore.MediaColumns.MIME_TYPE, mimeFor(name));
  v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + rel);
  v.put(MediaStore.MediaColumns.IS_PENDING, 1);
  Uri uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
  if (uri == null) throw new IOException("Could not create the file in Downloads");
  try (InputStream in = new FileInputStream(src); OutputStream out = r.openOutputStream(uri)) {
   if (out == null) throw new IOException("Could not open Downloads for writing");
   copy(in, out);
  } catch (IOException e) { r.delete(uri, null, null); throw e; }
  ContentValues done = new ContentValues(); done.put(MediaStore.MediaColumns.IS_PENDING, 0); r.update(uri, done, null, null);
  src.delete();
  return Environment.DIRECTORY_DOWNLOADS + "/" + rel + "/" + name;
 }

 /** Publishes a whole directory tree (multi-file torrents). */
 public static String publishTree(Context c, File root, String category, String topName) throws IOException {
  walk(c, root, root, category, Categoriser.safeName(topName));
  return Environment.DIRECTORY_DOWNLOADS + "/Orion/" + category + "/" + Categoriser.safeName(topName);
 }

 private static void walk(Context c, File root, File cur, String category, String top) throws IOException {
  File[] kids = cur.listFiles(); if (kids == null) return;
  for (File f : kids) {
   if (f.isDirectory()) { walk(c, root, f, category, top); continue; }
   String relDir = root.toURI().relativize(f.getParentFile().toURI()).getPath();
   if (relDir.endsWith("/")) relDir = relDir.substring(0, relDir.length() - 1);
   StringBuilder safe = new StringBuilder(top);
   for (String part : relDir.split("/")) if (!part.isEmpty()) safe.append('/').append(Categoriser.safeName(part));
   publish(c, f, category, safe.toString(), Categoriser.safeName(f.getName()));
  }
 }

 static File unique(File dir, String name) {
  File f = new File(dir, name); if (!f.exists()) return f;
  int dot = name.lastIndexOf('.'); String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
  for (int i = 1; i < 1000; i++) { f = new File(dir, base + " (" + i + ")" + ext); if (!f.exists()) return f; }
  return new File(dir, base + "-" + System.nanoTime() + ext);
 }

 static void copy(InputStream in, OutputStream out) throws IOException {
  try (InputStream i = in; OutputStream o = out) { byte[] b = new byte[1 << 16]; int n; while ((n = i.read(b)) > 0) o.write(b, 0, n); }
 }
}
