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
 * Cookies (opt-in): WebView cookies for hosts you have open, bookmarked or visited. Never synced: Incognito, GeckoView cookies, saved passwords, AI API keys.
 */
final class OrionSync {
 interface Ui {
  void captureTabs(java.util.function.Consumer<JSONObject> done); // UI thread; done may run later
  void syncFinished(String status, boolean settingsChanged, boolean listsChanged);
  void offerHandoff(JSONObject session);
  String aiTranscript();
  void remoteConversation(JSONObject conv);
 }
 static final int AUTH_REQUEST = 7730;
 static final String SCOPE = "https://www.googleapis.com/auth/drive.appdata";
 static final String[] CATS = {"tabs", "settings", "bookmarks", "history", "readinglist", "cookies", "ai", "downloads", "bookmarktree"};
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
 boolean cat(String c) { return prefs.getBoolean("sync_cat_" + c, false); }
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

 DriveStore store() {
  return new GoogleDriveStore(new GoogleDriveStore.Token() {
   public String get() throws IOException { return token(); }
   public void invalidate(String bad) {
    token = null;
    if (bad != null) try { com.google.android.gms.tasks.Tasks.await(com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(activity.getApplicationContext())
     .clearToken(com.google.android.gms.auth.api.identity.ClearTokenRequest.builder().setToken(bad).build()), 15, TimeUnit.SECONDS); } catch (Exception ignored) {}
   }
  });
 }
 /** Bumped on sign-out/forget; a worker that started under an older generation must not write or apply anything. */
 private final java.util.concurrent.atomic.AtomicInteger generation = new java.util.concurrent.atomic.AtomicInteger();
 static final class Cancelled extends IOException { Cancelled() { super("Sync was turned off"); } }
 private static void alive(int gen, java.util.concurrent.atomic.AtomicInteger g) throws Cancelled { if (g.get() != gen) throw new Cancelled(); }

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
  generation.incrementAndGet();
  OrionAssistant.clearKey(prefs, "sync_data");
  prefs.edit().putBoolean("sync_on", false).putBoolean("sync_signed_in", false).apply();
  token = null;
  for (String c : CATS) new File(activity.getFilesDir(), "sync-state-" + c + ".json").delete();
  status = "Off";
 }

 /** Remove this device's synced files from Drive, then sign out locally. */
 /** Deletes the synced files this device wrote. Not revocation: any device that still has the passphrase can sync again. */
 void forgetThisDevice(Runnable done) {
  new Thread(() -> {
   generation.incrementAndGet();
   String err = null;
   try { String suffix = "-" + deviceId() + ".json"; DriveStore s = store(); for (DriveStore.FileInfo f : s.list()) if (f.name.startsWith("orion-") && f.name.endsWith(suffix)) s.delete(f.id); }
   catch (Exception e) { err = "Could not delete everything from Drive: " + explain(e) + ". Sync is now off on this device."; }
   final String msg = err;
   main.post(() -> { signOut(); if (msg != null) android.widget.Toast.makeText(activity, msg, android.widget.Toast.LENGTH_LONG).show(); done.run(); });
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
  final int gen = generation.get();
  new Thread(() -> {
   boolean settingsChanged = false, listsChanged = false; String result;
   try {
    byte[] key = android.util.Base64.decode(OrionAssistant.loadKey(prefs, "sync_data"), android.util.Base64.NO_WRAP);
    SyncEngine engine = new SyncEngine(store(), deviceId());
    if (cat("settings")) settingsChanged = syncMap(gen, engine, key, "settings", settingsLocal(), this::applySettings, true, Integer.MAX_VALUE);
    if (cat("bookmarks")) {
     // Two streams: "bookmarktree" carries folders, titles and order; the legacy flat "bookmarks" list stays for older clients.
     BookmarkStore bs = new BookmarkStore(activity.getFilesDir(), prefs);
     listsChanged |= syncMap(gen, engine, key, BookmarkTreeSync.CATEGORY, BookmarkTreeSync.treeLocal(bs.load()), m -> bs.replace(BookmarkTreeSync.fromMerged(m)), true, Integer.MAX_VALUE);
     listsChanged |= syncMap(gen, engine, key, "bookmarks", BookmarkTreeSync.flatLocal(bs.load()), m -> bs.edit(t -> BookmarkTreeSync.reconcileFlat(t, m.values(), System.currentTimeMillis())), true, Integer.MAX_VALUE);
    }
    if (cat("readinglist")) listsChanged |= syncMap(gen, engine, key, "readinglist", setLocal("reading_list"), m -> applySet("reading_list", m), true, Integer.MAX_VALUE);
    if (cat("history")) listsChanged |= syncMap(gen, engine, key, "history", historyLocal(), this::applyHistory, false, 300);
    if (cat("cookies")) syncMap(gen, engine, key, "cookies", cookiesLocal(), this::applyCookies, false, 200);
    if (cat("downloads")) listsChanged |= syncMap(gen, engine, key, "downloads", downloadsLocal(), this::applyDownloads, false, 100);
    if (cat("ai")) syncAi(gen, engine, key);
    if (cat("tabs")) syncTabs(gen, engine, key, session);
    lastSync = System.currentTimeMillis();
    result = "Synced " + android.text.format.DateFormat.getTimeFormat(activity).format(new Date(lastSync));
   } catch (Cancelled c) { result = "Off"; }
   catch (Exception e) { result = "Sync failed: " + explain(e); }
   final String st = result; final boolean s = settingsChanged, l = listsChanged;
   status = st; running = false;
   main.post(() -> { if (generation.get() == gen) ui.syncFinished(st, s, l); });
  }, "orion-sync").start();
 }

 interface Apply { void apply(Map<String, String> local); }
 private boolean syncMap(int gen, SyncEngine engine, byte[] key, String category, Map<String, String> local, Apply apply, boolean tombstones, int maxOwn) throws Exception {
  File f = new File(activity.getFilesDir(), "sync-state-" + category + ".json");
  Map<String, SyncEngine.Rec> own = new HashMap<>(); Map<String, String> known = new HashMap<>();
  if (f.isFile()) try {
   JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
   JSONObject ow = o.getJSONObject("own"); for (Iterator<String> it = ow.keys(); it.hasNext(); ) { String id = it.next(); JSONObject r = ow.getJSONObject(id); own.put(id, new SyncEngine.Rec(id, r.getLong("l"), r.optBoolean("d"), deviceId(), r.optString("p"))); }
   JSONObject kn = o.getJSONObject("known"); for (Iterator<String> it = kn.keys(); it.hasNext(); ) { String id = it.next(); known.put(id, kn.getString(id)); }
  } catch (Exception ignored) { own.clear(); known.clear(); }
  if (own.isEmpty()) {
   // Local state missing (first run, reinstall, cleared data): recover what this device already published,
   // so the next push does not erase it and its clocks keep counting up.
   for (SyncEngine.Rec r : engine.own(category).values()) {
    if (r.deleted) { own.put(r.id, r); continue; }
    try { own.put(r.id, new SyncEngine.Rec(r.id, r.lamport, false, r.device, new String(SyncCrypto.open(key, category + "|" + r.id, r.payload), StandardCharsets.UTF_8))); } catch (Exception bad) {}
   }
  }
  Map<String, SyncEngine.Rec> merged = new HashMap<>();
  for (SyncEngine.Rec r : engine.pull(category).values()) {
   if (r.device.equals(deviceId())) continue; // our own copy is authoritative locally
   if (r.deleted) { merged.put(r.id, r); continue; }
   try { merged.put(r.id, new SyncEngine.Rec(r.id, r.lamport, false, r.device, new String(SyncCrypto.open(key, category + "|" + r.id, r.payload), StandardCharsets.UTF_8))); }
   catch (Exception bad) { /* wrong key or tampered: ignore */ }
  }
  if (!f.isFile() || known.isEmpty()) {
   // First sync of this category on this device (or lost state): what is already in Drive wins over local
   // defaults; only items that exist solely on this device are uploaded.
   for (Map.Entry<String, String> e : local.entrySet()) if (merged.containsKey(e.getKey()) || own.containsKey(e.getKey())) known.put(e.getKey(), e.getValue());
  }
  SyncData.Result res = SyncData.merge(deviceId(), own, local, known, merged, tombstones, maxOwn);
  alive(gen, generation);
  if (res.ownChanged || !f.isFile()) {
   List<SyncEngine.Rec> sealed = new ArrayList<>();
   for (SyncEngine.Rec r : res.own.values()) sealed.add(r.deleted ? r : new SyncEngine.Rec(r.id, r.lamport, false, r.device, SyncCrypto.seal(key, category + "|" + r.id, r.payload.getBytes(StandardCharsets.UTF_8))));
   engine.push(category, sealed);
  }
  JSONObject out = new JSONObject(), ow = new JSONObject(), kn = new JSONObject();
  for (SyncEngine.Rec r : res.own.values()) { JSONObject o = new JSONObject(); o.put("l", r.lamport); if (r.deleted) o.put("d", true); else o.put("p", r.payload); ow.put(r.id, o); }
  for (Map.Entry<String, String> e : res.known.entrySet()) kn.put(e.getKey(), e.getValue());
  out.put("own", ow); out.put("known", kn);
  alive(gen, generation);
  File tmp = new File(f.getPath() + ".tmp");
  java.nio.file.Files.write(tmp.toPath(), out.toString().getBytes(StandardCharsets.UTF_8));
  java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
  boolean changed = !res.local.equals(local);
  if (changed) { alive(gen, generation); apply.apply(res.local); }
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

 private void syncTabs(int gen, SyncEngine engine, byte[] key, JSONObject session) throws Exception {
  alive(gen, generation);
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
   byte[] raw = s.read(f.id);
   try {
    JSONObject root = new JSONObject(new String(raw, StandardCharsets.UTF_8));
    String dev = root.getString("device"); if (!f.name.equals("orion-tabs-" + dev + ".json")) continue;
    JSONObject r = root.getJSONObject("records").optJSONObject("session"); if (r == null || r.optBoolean("d")) continue;
    JSONObject sess = new JSONObject(new String(SyncCrypto.open(key, "tabs|session", r.getString("p")), StandardCharsets.UTF_8));
    if (!dev.equals(sess.optString("device"))) continue;
    others.put(sess);
    if (newest == null || sess.optLong("time") > newest.optLong("time")) newest = sess;
   } catch (Exception ignored) {}
  }
  alive(gen, generation);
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
 // ---- Cookies (WebView only). Android exposes cookies per URL as "a=b; c=d" without attributes,
 // so we record name/value per host and restore them host-only, Secure, Path=/, 30-day expiry.
 Set<String> cookieHosts() {
  Set<String> hosts = new LinkedHashSet<>();
  try { JSONArray a = new JSONArray(prefs.getString("recent_history", "[]")); for (int i = 0; i < a.length(); i++) addHost(hosts, a.optString(i)); } catch (Exception ignored) {}
  for (String u : prefs.getStringSet("bookmarks", Collections.emptySet())) addHost(hosts, u);
  for (String u : openTabUrls) addHost(hosts, u);
  return hosts;
 }
 volatile List<String> openTabUrls = new ArrayList<>();
 static void addHost(Set<String> hosts, String url) {
  try { android.net.Uri u = android.net.Uri.parse(url); if ("https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && hosts.size() < 200) hosts.add(u.getHost().toLowerCase(Locale.ROOT)); } catch (Exception ignored) {}
 }
 Map<String, String> cookiesLocal() {
  Map<String, String> m = new HashMap<>();
  android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
  for (String h : cookieHosts()) {
   String c = cm.getCookie("https://" + h + "/");
   if (c == null || c.isEmpty()) continue;
   TreeMap<String, String> sorted = new TreeMap<>();
   for (String part : c.split(";\\s*")) { int eq = part.indexOf('='); if (eq <= 0) continue; sorted.put(part.substring(0, eq).trim(), part.substring(eq + 1)); }
   if (sorted.isEmpty()) continue;
   try {
    JSONObject o = new JSONObject(); o.put("host", h); JSONArray arr = new JSONArray(); int size = 0;
    for (Map.Entry<String, String> e : sorted.entrySet()) { size += e.getKey().length() + e.getValue().length(); if (size > 16000) break; arr.put(new JSONObject().put("n", e.getKey()).put("v", e.getValue())); }
    o.put("c", arr); m.put(hash(h), o.toString());
   } catch (Exception ignored) {}
  }
  return m;
 }
 static boolean looksLikeSession(String n) { String l = n.toLowerCase(Locale.ROOT); return l.startsWith("__host-") || l.startsWith("__secure-") || l.matches(".*(sess|sid|auth|token|login|jwt|remember|sso|identity|account|user).*"); }
 void applyCookies(Map<String, String> m) {
  android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
  Map<String, String> mine = cookiesLocal();
  for (Map.Entry<String, String> x : m.entrySet()) {
   if (x.getValue().equals(mine.get(x.getKey()))) continue;
   try {
    JSONObject o = new JSONObject(x.getValue()); String h = o.getString("host");
    if (!h.matches("[a-z0-9.-]{1,253}")) continue;
    JSONArray arr = o.getJSONArray("c");
    for (int i = 0; i < arr.length(); i++) {
     JSONObject c = arr.getJSONObject(i); String n = c.optString("n"), v = c.optString("v");
     if (!n.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,256}") || v.length() > 4096 || v.contains(";") || v.contains("\n") || v.contains("\r")) continue;
     // Unknown lifetime -> session cookie (gone when WebView clears session cookies), never extended to a persistent one.
     long exp = c.optLong("e", 0); String age = exp > System.currentTimeMillis() ? "; Max-Age=" + Math.max(60, (exp - System.currentTimeMillis()) / 1000) : "";
     // Unknown HttpOnly -> assume HttpOnly for anything that looks like a session/auth token, so page scripts cannot read it.
     boolean httpOnly = c.has("h") ? c.optBoolean("h") : looksLikeSession(n);
     cm.setCookie("https://" + h + "/", n + "=" + v + "; Path=/; Secure; SameSite=Lax" + age + (httpOnly ? "; HttpOnly" : ""));
    }
   } catch (Exception ignored) {}
  }
  cm.flush();
 }

 // ---- AI conversation: one record per device with the transcript; offered on the other device. ----
 volatile String aiFromUi = null;
 private void syncAi(int gen, SyncEngine engine, byte[] key) throws Exception {
  String text = aiFromUi;
  if (text != null && !text.trim().isEmpty() && !text.equals(prefs.getString("sync_ai_last", ""))) {
   JSONObject o = new JSONObject(); o.put("device", deviceId()); o.put("name", deviceName()); o.put("time", System.currentTimeMillis());
   o.put("text", text.length() > 20000 ? text.substring(text.length() - 20000) : text);
   long lam = prefs.getLong("sync_ai_l", 0) + 1;
   alive(gen, generation);
   engine.push("ai", Collections.singletonList(new SyncEngine.Rec("conversation", lam, false, deviceId(), SyncCrypto.seal(key, "ai|conversation", o.toString().getBytes(StandardCharsets.UTF_8)))));
   prefs.edit().putLong("sync_ai_l", lam).putString("sync_ai_last", text).putLong("sync_ai_local", System.currentTimeMillis()).apply();
  }
  JSONObject newest = null; DriveStore s = store();
  for (DriveStore.FileInfo f : s.list()) {
   if (!f.name.startsWith("orion-ai-") || f.name.equals("orion-ai-" + deviceId() + ".json")) continue;
   byte[] raw = s.read(f.id);
   try {
    JSONObject root = new JSONObject(new String(raw, StandardCharsets.UTF_8)); String dev = root.getString("device");
    if (!f.name.equals("orion-ai-" + dev + ".json")) continue;
    JSONObject r = root.getJSONObject("records").optJSONObject("conversation"); if (r == null || r.optBoolean("d")) continue;
    JSONObject c = new JSONObject(new String(SyncCrypto.open(key, "ai|conversation", r.getString("p")), StandardCharsets.UTF_8));
    if (!dev.equals(c.optString("device"))) continue;
    if (newest == null || c.optLong("time") > newest.optLong("time")) newest = c;
   } catch (Exception ignored) {}
  }
  alive(gen, generation);
  if (newest != null && newest.optLong("time") > prefs.getLong("sync_ai_local", 0) && newest.optLong("time") > prefs.getLong("sync_ai_seen", 0)) {
   final JSONObject c = newest; main.post(() -> { if (generation.get() == gen) ui.remoteConversation(c); });
  }
 }

 // ---- Downloads: history of completed downloads with links that are safe to re-fetch. ----
 static boolean eligibleDownloadUrl(String url) {
  try {
   android.net.Uri u = android.net.Uri.parse(url);
   if (!"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null) return false;
   String q = u.getEncodedQuery() == null ? "" : u.getEncodedQuery().toLowerCase(Locale.ROOT);
   String all = (u.getEncodedPath() + "?" + q).toLowerCase(Locale.ROOT);
   return !all.matches(".*(x-amz-|signature|sig=|token|expires=|key=|auth|session|sas=|se=|sp=|credential|policy=|hmac|jwt).*");
  } catch (Exception e) { return false; }
 }
 Map<String, String> downloadsLocal() {
  Map<String, String> m = new HashMap<>();
  try { JSONArray a = new JSONArray(prefs.getString("download_history", "[]"));
   for (int i = 0; i < a.length(); i++) { JSONObject d = a.getJSONObject(i); if (d.optBoolean("remote")) continue; String url = d.optString("url"); if (!eligibleDownloadUrl(url)) continue;
    JSONObject o = new JSONObject().put("url", url).put("name", d.optString("name")).put("time", d.optLong("time")).put("size", d.optLong("size"));
    m.put(hash(url), o.toString()); }
  } catch (Exception ignored) {}
  return m;
 }
 void applyDownloads(Map<String, String> m) {
  JSONArray out = new JSONArray(); Set<String> seen = new HashSet<>();
  try { JSONArray a = new JSONArray(prefs.getString("download_history", "[]")); for (int i = 0; i < a.length(); i++) { JSONObject d = a.getJSONObject(i); out.put(d); seen.add(hash(d.optString("url"))); } } catch (Exception ignored) {}
  for (Map.Entry<String, String> e : m.entrySet()) {
   if (seen.contains(e.getKey())) continue;
   try { JSONObject d = new JSONObject(e.getValue()); if (!eligibleDownloadUrl(d.optString("url"))) continue; d.put("remote", true); out.put(d); } catch (Exception ignored) {}
  }
  while (out.length() > 100) out.remove(0);
  prefs.edit().putString("download_history", out.toString()).apply();
 }

}
