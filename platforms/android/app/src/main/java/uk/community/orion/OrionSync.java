package uk.community.orion;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import uk.community.orion.sync.*;

/**
 * Orion Connect on Android: end-to-end encrypted sync through the user's own Google Drive app folder.
 * Categories: tabs (hand-off: open pages, scroll position, typed form text), settings, bookmarks, history, reading list.
 * Never synced: Incognito, cookies, saved passwords, AI API keys.
 */
final class OrionSync {
 interface Ui {
  void captureTabs(java.util.function.Consumer<JSONObject> done); // UI thread; done may run later
  void syncFinished(String status, boolean settingsChanged, boolean listsChanged);
  void offerHandoff(JSONObject session);
 }
 static final int AUTH_REQUEST = 7730;
 static final String SCOPE = "https://www.googleapis.com/auth/drive.appdata";
 static final String[] CATS = {"tabs", "settings", "bookmarks", "history", "readinglist"};
 static final Set<String> SETTING_KEYS = new HashSet<>(Arrays.asList(
  "adblock","addr_top","amp_redirect","autofill_offer","bg_play","boot_logo","clear_on_exit","darkpages","desktop","https_upgrade",
  "images","javascript","lock_private","private_screenshots","safe_browsing","strip_tracking","tab_swipe","update_check","widevine",
  "youtube_ads","yt_distracting","yt_playables","yt_recommended","yt_shorts","yt_thumbnails","zero_cache","block_3p","easylist","easyprivacy",
  "shortcut","site_camera","site_location","site_microphone","startup_mode","theme","zoom","engine","custom_homepage","ai_provider","ai_custom"));
 static final String[] SETTING_PREFIXES = {"ai_mode_","ai_model_","menu_item_"};

 final Activity activity; final SharedPreferences prefs; final Ui ui;
 private final Handler main = new Handler(Looper.getMainLooper());
 private volatile String token; private volatile long tokenAt;
 private volatile boolean running;
 volatile long lastSync;
 volatile JSONArray otherSessions = new JSONArray();
 volatile String status = "Off";

 OrionSync(Activity a, SharedPreferences p, Ui ui) { activity = a; prefs = p; this.ui = ui; }

 boolean enabled() { return prefs.getBoolean("sync_on", false) && OrionAssistant.loadKey(prefs, "sync_data") != null; }
 boolean cat(String c) { return prefs.getBoolean("sync_cat_" + c, true); }
 String deviceId() {
  String id = prefs.getString("sync_dev", null);
  if (id == null || !id.matches("[A-Za-z0-9_-]{4,64}")) { id = "a" + UUID.randomUUID().toString().replace("-", "").substring(0, 15); prefs.edit().putString("sync_dev", id).apply(); }
  return id;
 }
 String deviceName() { String n = prefs.getString("sync_name", ""); return n.isEmpty() ? (Build.MANUFACTURER + " " + Build.MODEL).trim() : n; }

 // ---------- Google authorization (Identity AuthorizationClient; no client secret in the app) ----------
 com.google.android.gms.auth.api.identity.AuthorizationRequest request() {
  return com.google.android.gms.auth.api.identity.AuthorizationRequest.builder()
   .setRequestedScopes(Collections.singletonList(new com.google.android.gms.common.api.Scope(SCOPE))).build();
 }
 /** Interactive: shows Google's consent screen if needed. */
 void signIn(Runnable ok, java.util.function.Consumer<String> fail) {
  try {
   com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(activity).authorize(request())
    .addOnSuccessListener(r -> {
     if (r.getPendingIntent() != null) {
      pendingOk = ok; pendingFail = fail;
      try { activity.startIntentSenderForResult(r.getPendingIntent().getIntentSender(), AUTH_REQUEST, null, 0, 0, 0); }
      catch (Exception e) { fail.accept("Could not open Google sign-in: " + e.getMessage()); }
     } else { token = r.getAccessToken(); tokenAt = System.currentTimeMillis(); prefs.edit().putBoolean("sync_signed_in", true).apply(); ok.run(); }
    })
    .addOnFailureListener(e -> fail.accept(explain(e)));
  } catch (Throwable e) { fail.accept(explain(e)); }
 }
 Runnable pendingOk; java.util.function.Consumer<String> pendingFail;
 void onActivityResult(int result, Intent data) {
  Runnable ok = pendingOk; java.util.function.Consumer<String> fail = pendingFail; pendingOk = null; pendingFail = null;
  try {
   com.google.android.gms.auth.api.identity.AuthorizationResult r =
    com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data);
   token = r.getAccessToken(); tokenAt = System.currentTimeMillis();
   if (token == null) throw new IOException("No access token");
   prefs.edit().putBoolean("sync_signed_in", true).apply();
   if (ok != null) ok.run();
  } catch (Exception e) { if (fail != null) fail.accept(result == Activity.RESULT_CANCELED ? "Sign-in cancelled" : explain(e)); }
 }
 static String explain(Throwable e) {
  String m = String.valueOf(e.getMessage());
  if (m.contains("10:") || m.contains("DEVELOPER_ERROR")) return "Google rejected this app (OAuth client not set up for uk.community.orion with this signing key)";
  if (m.contains("7:") || m.contains("NETWORK")) return "No network";
  return m.length() > 160 ? m.substring(0, 160) : m;
 }
 /** Background: silent token refresh. Throws AuthExpired when the user must sign in again. */
 String token() throws IOException {
  if (token != null && System.currentTimeMillis() - tokenAt < 45 * 60 * 1000L) return token;
  try {
   com.google.android.gms.auth.api.identity.AuthorizationResult r = com.google.android.gms.tasks.Tasks.await(
    com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(activity.getApplicationContext()).authorize(request()), 30, TimeUnit.SECONDS);
   if (r.getPendingIntent() != null || r.getAccessToken() == null) { prefs.edit().putBoolean("sync_signed_in", false).apply(); throw new IOException("Google sign-in needed"); }
   token = r.getAccessToken(); tokenAt = System.currentTimeMillis(); return token;
  } catch (IOException e) { throw e; } catch (Exception e) { throw new IOException(explain(e)); }
 }

 DriveStore store() { return new GoogleDriveStore(this::token); }

 /** First-time setup on this device: unlock or create the account key with the passphrase. Background thread. */
 void unlock(char[] passphrase, Runnable ok, java.util.function.Consumer<String> fail) {
  new Thread(() -> {
   try {
    byte[] key = KeyBootstrap.ensureKey(store(), passphrase);
    OrionAssistant.saveKey(prefs, "sync_data", android.util.Base64.encodeToString(key, android.util.Base64.NO_WRAP));
    prefs.edit().putBoolean("sync_on", true).apply();
    main.post(ok);
   } catch (Exception e) { String m = e instanceof KeyBootstrap.WrongPassphrase ? "Wrong passphrase for this Google account's OrionX data" : explain(e); main.post(() -> fail.accept(m)); }
   finally { Arrays.fill(passphrase, '\0'); }
  }, "orion-sync-unlock").start();
 }

 void signOut() {
  OrionAssistant.clearKey(prefs, "sync_data");
  prefs.edit().putBoolean("sync_on", false).putBoolean("sync_signed_in", false).apply();
  token = null;
  for (String c : CATS) new File(activity.getFilesDir(), "sync-state-" + c + ".json").delete();
  status = "Off";
 }

 /** Remove this device's synced files from Drive, then sign out locally. */
 void forgetThisDevice(Runnable done) {
  new Thread(() -> {
   try { String suffix = "-" + deviceId() + ".json"; DriveStore s = store(); for (DriveStore.FileInfo f : s.list()) if (f.name.startsWith("orion-") && f.name.endsWith(suffix)) s.delete(f.id); } catch (Exception ignored) {}
   main.post(() -> { signOut(); done.run(); });
  }, "orion-sync-forget").start();
 }

 // ---------- Sync pass ----------
 void syncNow(boolean pushTabs) {
  if (!enabled() || running) return;
  running = true; status = "Syncing…";
  if (pushTabs && cat("tabs")) ui.captureTabs(session -> background(session));
  else background(null);
 }
 private void background(JSONObject session) {
  new Thread(() -> {
   boolean settingsChanged = false, listsChanged = false; String result;
   try {
    byte[] key = android.util.Base64.decode(OrionAssistant.loadKey(prefs, "sync_data"), android.util.Base64.NO_WRAP);
    SyncEngine engine = new SyncEngine(store(), deviceId());
    if (cat("settings")) settingsChanged = syncMap(engine, key, "settings", settingsLocal(), this::applySettings);
    if (cat("bookmarks")) listsChanged |= syncMap(engine, key, "bookmarks", setLocal("bookmarks"), m -> applySet("bookmarks", m));
    if (cat("readinglist")) listsChanged |= syncMap(engine, key, "readinglist", setLocal("reading_list"), m -> applySet("reading_list", m));
    if (cat("history")) listsChanged |= syncMap(engine, key, "history", historyLocal(), this::applyHistory);
    if (cat("tabs")) syncTabs(engine, key, session);
    lastSync = System.currentTimeMillis();
    result = "Synced " + android.text.format.DateFormat.getTimeFormat(activity).format(new Date(lastSync));
   } catch (Exception e) { result = "Sync failed: " + explain(e); }
   final String st = result; final boolean s = settingsChanged, l = listsChanged;
   status = st; running = false;
   main.post(() -> ui.syncFinished(st, s, l));
  }, "orion-sync").start();
 }

 interface Apply { void apply(Map<String, String> local); }
 private boolean syncMap(SyncEngine engine, byte[] key, String category, Map<String, String> local, Apply apply) throws Exception {
  File f = new File(activity.getFilesDir(), "sync-state-" + category + ".json");
  Map<String, SyncEngine.Rec> own = new HashMap<>(); Map<String, String> known = new HashMap<>();
  if (f.isFile()) try {
   JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
   JSONObject ow = o.getJSONObject("own"); for (Iterator<String> it = ow.keys(); it.hasNext(); ) { String id = it.next(); JSONObject r = ow.getJSONObject(id); own.put(id, new SyncEngine.Rec(id, r.getLong("l"), r.optBoolean("d"), deviceId(), r.optString("p"))); }
   JSONObject kn = o.getJSONObject("known"); for (Iterator<String> it = kn.keys(); it.hasNext(); ) { String id = it.next(); known.put(id, kn.getString(id)); }
  } catch (Exception ignored) { own.clear(); known.clear(); }
  Map<String, SyncEngine.Rec> merged = new HashMap<>();
  for (SyncEngine.Rec r : engine.pull(category).values()) {
   if (r.device.equals(deviceId())) continue; // our own copy is authoritative locally
   if (r.deleted) { merged.put(r.id, r); continue; }
   try { merged.put(r.id, new SyncEngine.Rec(r.id, r.lamport, false, r.device, new String(SyncCrypto.open(key, category + "|" + r.id, r.payload), StandardCharsets.UTF_8))); }
   catch (Exception bad) { /* wrong key or tampered: ignore */ }
  }
  if (!f.isFile()) {
   // First sync of this category on this device: whatever is already in Drive wins over local defaults;
   // only items that exist solely on this device are uploaded.
   for (Map.Entry<String, String> e : local.entrySet()) if (merged.containsKey(e.getKey())) known.put(e.getKey(), e.getValue());
  }
  SyncData.Result res = SyncData.merge(deviceId(), own, local, known, merged);
  if (res.ownChanged || !f.isFile()) {
   List<SyncEngine.Rec> sealed = new ArrayList<>();
   for (SyncEngine.Rec r : res.own.values()) sealed.add(r.deleted ? r : new SyncEngine.Rec(r.id, r.lamport, false, r.device, SyncCrypto.seal(key, category + "|" + r.id, r.payload.getBytes(StandardCharsets.UTF_8))));
   engine.push(category, sealed);
  }
  JSONObject out = new JSONObject(), ow = new JSONObject(), kn = new JSONObject();
  for (SyncEngine.Rec r : res.own.values()) { JSONObject o = new JSONObject(); o.put("l", r.lamport); if (r.deleted) o.put("d", true); else o.put("p", r.payload); ow.put(r.id, o); }
  for (Map.Entry<String, String> e : res.known.entrySet()) kn.put(e.getKey(), e.getValue());
  out.put("own", ow); out.put("known", kn);
  java.nio.file.Files.write(f.toPath(), out.toString().getBytes(StandardCharsets.UTF_8));
  boolean changed = !res.local.equals(local);
  if (changed) apply.apply(res.local);
  return changed;
 }

 static String hash(String s) {
  try { byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)); StringBuilder b = new StringBuilder(); for (int i = 0; i < 12; i++) b.append(String.format(Locale.ROOT, "%02x", d[i])); return b.toString(); }
  catch (Exception e) { return Integer.toHexString(s.hashCode()); }
 }
 Map<String, String> setLocal(String pref) { Map<String, String> m = new HashMap<>(); for (String u : prefs.getStringSet(pref, Collections.emptySet())) m.put(hash(u), u); return m; }
 void applySet(String pref, Map<String, String> m) { prefs.edit().putStringSet(pref, new HashSet<>(m.values())).apply(); }
 Map<String, String> historyLocal() {
  Map<String, String> m = new HashMap<>();
  try { JSONArray a = new JSONArray(prefs.getString("recent_history", "[]")); for (int i = 0; i < a.length(); i++) { String u = a.optString(i, ""); if (!u.isEmpty()) m.put(hash(u), u); } } catch (Exception ignored) {}
  return m;
 }
 void applyHistory(Map<String, String> m) {
  JSONArray out = new JSONArray(); Set<String> seen = new HashSet<>();
  try { JSONArray a = new JSONArray(prefs.getString("recent_history", "[]")); for (int i = 0; i < a.length() && out.length() < 150; i++) { String u = a.optString(i, ""); if (m.containsKey(hash(u)) && seen.add(u)) out.put(u); } } catch (Exception ignored) {}
  for (String u : m.values()) if (out.length() < 150 && seen.add(u)) out.put(u);
  prefs.edit().putString("recent_history", out.toString()).apply();
 }
 static boolean syncedSetting(String k) { if (SETTING_KEYS.contains(k)) return true; for (String p : SETTING_PREFIXES) if (k.startsWith(p)) return true; return false; }
 Map<String, String> settingsLocal() {
  Map<String, String> m = new HashMap<>();
  for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
   if (!syncedSetting(e.getKey())) continue; Object v = e.getValue();
   if (v instanceof Boolean) m.put(e.getKey(), "b:" + v); else if (v instanceof Integer) m.put(e.getKey(), "i:" + v); else if (v instanceof String) m.put(e.getKey(), "s:" + v);
  }
  return m;
 }
 void applySettings(Map<String, String> m) {
  SharedPreferences.Editor e = prefs.edit();
  for (Map.Entry<String, String> x : m.entrySet()) {
   String k = x.getKey(), v = x.getValue(); if (!syncedSetting(k) || v.length() < 2) continue;
   try { if (v.startsWith("b:")) e.putBoolean(k, Boolean.parseBoolean(v.substring(2))); else if (v.startsWith("i:")) e.putInt(k, Integer.parseInt(v.substring(2))); else if (v.startsWith("s:")) e.putString(k, v.substring(2)); } catch (Exception ignored) {}
  }
  for (String k : settingsLocal().keySet()) if (!m.containsKey(k)) e.remove(k);
  e.apply();
 }

 private void syncTabs(SyncEngine engine, byte[] key, JSONObject session) throws Exception {
  if (session != null) {
   session.put("device", deviceId()); session.put("name", deviceName()); session.put("time", System.currentTimeMillis());
   long lam = prefs.getLong("sync_tabs_l", 0) + 1; prefs.edit().putLong("sync_tabs_l", lam).apply();
   engine.push("tabs", Collections.singletonList(new SyncEngine.Rec("session", lam, false, deviceId(), SyncCrypto.seal(key, "tabs|session", session.toString().getBytes(StandardCharsets.UTF_8)))));
  }
  JSONArray others = new JSONArray(); JSONObject newest = null;
  // pull() merges by record id; read each device's session separately by listing files.
  DriveStore s = store();
  for (DriveStore.FileInfo f : s.list()) {
   if (!f.name.startsWith("orion-tabs-") || f.name.equals("orion-tabs-" + deviceId() + ".json")) continue;
   try {
    JSONObject root = new JSONObject(new String(s.read(f.id), StandardCharsets.UTF_8));
    String dev = root.getString("device"); if (!f.name.equals("orion-tabs-" + dev + ".json")) continue;
    JSONObject r = root.getJSONObject("records").optJSONObject("session"); if (r == null || r.optBoolean("d")) continue;
    JSONObject sess = new JSONObject(new String(SyncCrypto.open(key, "tabs|session", r.getString("p")), StandardCharsets.UTF_8));
    if (!dev.equals(sess.optString("device"))) continue;
    others.put(sess);
    if (newest == null || sess.optLong("time") > newest.optLong("time")) newest = sess;
   } catch (Exception ignored) {}
  }
  otherSessions = others;
  if (newest != null) {
   String dev = newest.optString("device"); long t = newest.optLong("time");
   long seen = prefs.getLong("sync_seen_" + dev, 0), mine = prefs.getLong("sync_local_active", 0);
   if (t > seen && t > mine && System.currentTimeMillis() - t < 24L * 3600 * 1000 && newest.optJSONArray("tabs") != null && newest.optJSONArray("tabs").length() > 0) {
    prefs.edit().putLong("sync_seen_" + dev, t).apply();
    final JSONObject offer = newest;
    main.post(() -> ui.offerHandoff(offer));
   }
  }
 }
}
