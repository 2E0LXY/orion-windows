package uk.community.orion.dm;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** JSON-file persistence for the download list; writes are atomic (temp file + rename). */
public final class Store {
 /** Seals/opens secret fields (cookies, passwords, tokens). */
 public interface Codec { String seal(String plain); String open(String stored); }
 static final Codec PLAIN = new Codec() { public String seal(String p) { return p; } public String open(String s) { return s; } };
 private static final String[] SECRET = {"cookie", "password", "token"};

 private final File file; private final Codec codec;
 public Store(File f) { this(f, PLAIN); }
 public Store(File f, Codec c) { file = f; codec = c; }

 public synchronized List<DownloadItem> load() {
  List<DownloadItem> out = new ArrayList<>();
  if (!file.exists()) return out;
  try (InputStream in = new FileInputStream(file)) {
   ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] t = new byte[8192]; int n;
   while ((n = in.read(t)) > 0) b.write(t, 0, n);
   JSONArray a = new JSONArray(b.toString("UTF-8"));
   for (int i = 0; i < a.length(); i++) { try { JSONObject o = a.getJSONObject(i); for (String k : SECRET) o.put(k, codec.open(o.optString(k))); out.add(DownloadItem.fromJson(o)); } catch (Exception ignored) { } }
  } catch (Exception e) {
   File bad = new File(file.getPath() + ".corrupt"); //noinspection ResultOfMethodCallIgnored
   file.renameTo(bad);
  }
  return out;
 }

 public synchronized void save(Collection<DownloadItem> items) {
  try {
   JSONArray a = new JSONArray();
   for (DownloadItem d : items) { if (d.ephemeral) continue; JSONObject o = d.toJson(); for (String k : SECRET) o.put(k, codec.seal(o.optString(k))); a.put(o); }
   File tmp = new File(file.getPath() + ".tmp");
   File dir = file.getParentFile(); if (dir != null) dir.mkdirs();
   try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); }
   if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file); }
  } catch (IOException | JSONException ignored) { }
 }
}
