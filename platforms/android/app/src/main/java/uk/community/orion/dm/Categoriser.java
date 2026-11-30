package uk.community.orion.dm;

import java.util.*;

/** Maps MIME type / extension to a folder category. */
public final class Categoriser {
 private static final Map<String, String> EXT = new HashMap<>();
 static {
  put("Video", "mp4 mkv avi mov webm flv wmv m4v ts mpg mpeg 3gp m3u8 mpd");
  put("Audio", "mp3 flac wav aac m4a ogg opus wma aiff");
  put("Images", "jpg jpeg png gif webp bmp svg heic tiff avif");
  put("Documents", "pdf doc docx xls xlsx ppt pptx odt ods odp txt rtf csv epub md");
  put("Archives", "zip rar 7z tar gz tgz bz2 xz zst iso");
  put("Apps", "apk apks xapk aab exe msi deb rpm dmg appimage");
  put("Torrents", "torrent");
 }
 private static void put(String cat, String exts) { for (String e : exts.split(" ")) EXT.put(e, cat); }

 public static String ext(String name) {
  int q = name.indexOf('?'); if (q >= 0) name = name.substring(0, q);
  int i = name.lastIndexOf('.');
  return i < 0 || i == name.length() - 1 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
 }

 public static String categorise(String name, String mime) {
  String c = EXT.get(ext(name));
  if (c != null) return c;
  if (mime != null) {
   String m = mime.toLowerCase(Locale.ROOT);
   if (m.startsWith("video/") || m.contains("mpegurl") || m.contains("dash+xml")) return "Video";
   if (m.startsWith("audio/")) return "Audio";
   if (m.startsWith("image/")) return "Images";
   if (m.startsWith("text/") || m.contains("pdf") || m.contains("document") || m.contains("sheet")) return "Documents";
   if (m.contains("zip") || m.contains("tar") || m.contains("compressed") || m.contains("rar")) return "Archives";
   if (m.contains("android.package") || m.contains("executable")) return "Apps";
   if (m.contains("bittorrent")) return "Torrents";
  }
  return "Other";
 }

 /** File-system safe name; never empty, never a traversal component. */
 public static String safeName(String raw) {
  String n = raw == null ? "" : raw.replace('\\', '/');
  n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}:*?\"<>|]", "_").trim();
  while (n.startsWith(".")) n = n.substring(1);
  if (n.isEmpty()) n = "download";
  return n.length() > 150 ? n.substring(n.length() - 150) : n;
 }
}
