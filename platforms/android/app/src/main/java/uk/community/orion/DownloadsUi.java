package uk.community.orion;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.net.URLDecoder;
import java.util.*;
import uk.community.orion.dm.*;

/** Native UI for the download manager: add dialog, options, stream picker, panel rows. */
final class DownloadsUi {
 static final int PANEL = 0xff17263d, CARD = 0xff24344a, TEXT = 0xffe8eef8, SUB = 0xff9fb0c8, ACCENT = 0xff60a5fa;
 private static final Handler MAIN = new Handler(Looper.getMainLooper());
 private static final LinkedHashSet<String> SNIFFED = new LinkedHashSet<>();

 static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
 static GradientDrawable round(int colour, int radius, Context c) { GradientDrawable g = new GradientDrawable(); g.setColor(colour); g.setCornerRadius(dp(c, radius)); return g; }
 static TextView label(Context c, String t, int sp, int colour) { TextView v = new TextView(c); v.setText(t); v.setTextSize(sp); v.setTextColor(colour); v.setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4)); return v; }
 static Button button(Context c, String t, Runnable r) {
  Button b = new Button(c); b.setText(t); b.setAllCaps(false); b.setTextColor(TEXT); b.setMinHeight(dp(c, 44)); b.setMinWidth(0);
  b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3360a5fa), round(0xff2f4566, 12, c), null));
  b.setOnClickListener(v -> r.run()); return b;
 }
 static EditText field(Context c, String hint, String value, boolean numeric) {
  EditText e = new EditText(c); e.setHint(hint); e.setText(value); e.setTextColor(TEXT); e.setHintTextColor(SUB); e.setSingleLine(true);
  if (numeric) e.setInputType(InputType.TYPE_CLASS_NUMBER); return e;
 }
 static void toast(Context c, String m) { Toast.makeText(c, m, Toast.LENGTH_LONG).show(); }

 // ------------------------------------------------------------ media sniffing
 static boolean looksLikeMedia(String url) {
  String u = url.toLowerCase(Locale.ROOT); int q = u.indexOf('?'); if (q >= 0) u = u.substring(0, q);
  return u.endsWith(".m3u8") || u.endsWith(".mpd") || u.endsWith(".mp4") || u.endsWith(".webm") || u.endsWith(".mkv") || u.endsWith(".mp3") || u.endsWith(".m4a") || u.endsWith(".torrent");
 }
 static void sniff(String url) {
  if (url == null || !looksLikeMedia(url)) return;
  synchronized (SNIFFED) { SNIFFED.remove(url); SNIFFED.add(url); while (SNIFFED.size() > 40) SNIFFED.remove(SNIFFED.iterator().next()); }
 }
 static int sniffedCount() { synchronized (SNIFFED) { return SNIFFED.size(); } }
 static void clearSniffed() { synchronized (SNIFFED) { SNIFFED.clear(); } }

 static void showSniffed(Activity a, String referer, String cookie, String ua, boolean incognito) {
  final List<String> urls; synchronized (SNIFFED) { urls = new ArrayList<>(SNIFFED); }
  Collections.reverse(urls);
  if (urls.isEmpty()) { toast(a, "No media streams detected on this page yet. Start playback first."); return; }
  String[] names = new String[urls.size()];
  for (int i = 0; i < names.length; i++) { String n = Net.nameFromUrl(urls.get(i)); names[i] = (n.isEmpty() ? urls.get(i) : n) + "\n" + Uri.parse(urls.get(i)).getHost(); }
  new AlertDialog.Builder(a).setTitle("Detected media").setItems(names, (d, i) -> addDownload(a, urls.get(i), null, null, referer, cookie, ua, incognito))
   .setNegativeButton("Close", null).setNeutralButton("Clear list", (d, i) -> clearSniffed()).show();
 }

 // ------------------------------------------------------------ intercepting links
 /** Returns true if the URL was a magnet/ftp/sftp/stream/torrent link that the manager took over. */
 static boolean interceptUrl(Activity a, String url, String referer, String cookie, String ua, boolean incognito) {
  if (url == null) return false;
  String l = url.toLowerCase(Locale.ROOT);
  boolean special = l.startsWith("magnet:") || l.startsWith("ftp://") || l.startsWith("ftps://") || l.startsWith("sftp://") || l.startsWith("rtmp") || l.startsWith("rtsp");
  boolean file = (l.startsWith("http://") || l.startsWith("https://")) && new DmSettings(a).intercept() && (Streams.isHls(url, null) || Streams.isDash(url, null) || TorrentEngine.isTorrentUrl(url, null) || Metalink.looksLikeMetalink(url, null));
  if (!special && !file) return false;
  addDownload(a, url, null, null, referer, cookie, ua, incognito);
  return true;
 }

 // ------------------------------------------------------------ add flow
 static String guessName(String url, String disposition, String mime) {
  String n = Net.dispositionName(disposition);
  if (n == null || n.isEmpty()) n = TorrentEngine.isMagnet(url) ? TorrentEngine.magnetName(url) : Net.nameFromUrl(url);
  return Categoriser.safeName(n == null || n.isEmpty() ? "download" : n);
 }

 static void ensureNotificationPermission(Activity a) {
  if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
   a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7302);
 }

 static DownloadItem draft(String url, String disposition, String mime, String referer, String cookie, String ua, boolean incognito) {
  DownloadItem d = new DownloadItem(); d.url = url.trim(); d.mime = mime == null ? "" : mime; d.referer = referer == null ? "" : referer;
  d.cookie = cookie == null ? "" : cookie; d.userAgent = ua == null ? "" : ua; d.ephemeral = incognito;
  try { Uri u = Uri.parse(d.url); String ui = u.getUserInfo(); String s = u.getScheme() == null ? "" : u.getScheme();
   if (ui != null && (s.equalsIgnoreCase("http") || s.equalsIgnoreCase("https"))) {
    String[] p = ui.split(":", 2); d.user = Uri.decode(p[0]); d.password = p.length > 1 ? Uri.decode(p[1]) : "";
    d.url = u.buildUpon().encodedAuthority(u.getEncodedAuthority().substring(u.getEncodedAuthority().indexOf('@') + 1)).build().toString();
   } } catch (RuntimeException ignored) { }
  if (d.referer.startsWith("http")) d.refreshPage = d.referer;
  d.name = guessName(url, disposition, mime); d.kind = DownloadCore.classify(d.url, d.mime);
  return d;
 }

 static void addDownload(Activity a, String url, String disposition, String mime, String referer, String cookie, String ua, boolean incognito) {
  if (url == null || url.trim().isEmpty()) return;
  final DownloadItem d = draft(url, disposition, mime, referer, cookie, ua, incognito);
  if (d.kind == DownloadItem.Kind.UNSUPPORTED) { toast(a, "Unsupported address: " + (d.url.toLowerCase(Locale.ROOT).startsWith("rtmp") ? "RTMP" : d.url.toLowerCase(Locale.ROOT).startsWith("rtsp") ? "RTSP" : "scheme") + " streams need a native media library that is not bundled yet."); return; }
  ensureNotificationPermission(a);
  if (d.kind == DownloadItem.Kind.HLS || d.kind == DownloadItem.Kind.DASH) pickVariant(a, d, () -> confirm(a, d));
  else confirm(a, d);
 }

 static String kindLabel(DownloadItem d) {
  switch (d.kind) { case TORRENT: return "BitTorrent"; case HLS: return "HLS stream"; case DASH: return "DASH stream"; case FTP: return "FTP"; case SFTP: return "SFTP"; default: return Uri.parse(d.url).getScheme() == null ? "" : Uri.parse(d.url).getScheme().toUpperCase(Locale.ROOT); }
 }

 static void confirm(Activity a, DownloadItem d) {
  String host = TorrentEngine.isMagnet(d.url) ? "magnet link" : String.valueOf(Uri.parse(d.url).getHost());
  new AlertDialog.Builder(a).setTitle("Download?").setMessage(d.name + "\n" + kindLabel(d) + " · " + host + (d.variantLabel.isEmpty() ? "" : "\nQuality: " + d.variantLabel)
    + (d.kind == DownloadItem.Kind.TORRENT ? "\n\nTorrent peers connect directly (not through your proxy). Only download content you have the right to." : ""))
   .setPositiveButton("Download", (x, i) -> start(a, d))
   .setNeutralButton("Options", (x, i) -> options(a, d))
   .setNegativeButton("Cancel", null).show();
 }

 static void start(Activity a, DownloadItem d) {
  DownloadCore.get(a).add(d); DownloadService.ensureRunning(a); DownloadCore.get(a).start();
  toast(a, "Added to downloads · swipe up from the bottom toolbar to see progress");
 }

 // ------------------------------------------------------------ stream quality picker
 static void pickVariant(Activity a, DownloadItem d, Runnable proceed) {
  Toast.makeText(a, "Reading stream info…", Toast.LENGTH_SHORT).show();
  new Thread(() -> {
   try {
    Net.Ctx ctx = new Net.Ctx(d); String text = Net.readText(d.url, ctx, 8 << 20);
    final List<Streams.Variant> vs = d.kind == DownloadItem.Kind.HLS ? Streams.hlsVariants(text, d.url) : Streams.dashVariants(text);
    final List<String> labels = new ArrayList<>(); final List<Streams.Variant> pick = new ArrayList<>();
    labels.add("Best available (auto)"); pick.add(null);
    for (Streams.Variant v : vs) { labels.add(v.label); pick.add(v); }
    boolean audioOnlyOffered = false;
    if (d.kind == DownloadItem.Kind.HLS) for (Streams.Variant v : vs) if (!v.audioRef.isEmpty() && !audioOnlyOffered) { labels.add("Audio only"); Streams.Variant ao = new Streams.Variant(); ao.audioOnly = true; ao.videoRef = v.audioRef; ao.label = "Audio only"; pick.add(ao); audioOnlyOffered = true; }
    MAIN.post(() -> {
     if (vs.size() <= 1 && labels.size() <= 2) { applyVariant(d, vs.isEmpty() ? null : vs.get(0)); proceed.run(); return; }
     new AlertDialog.Builder(a).setTitle("Choose quality").setItems(labels.toArray(new String[0]), (x, i) -> { applyVariant(d, pick.get(i)); proceed.run(); }).setNegativeButton("Cancel", null).show();
    });
   } catch (Exception e) { MAIN.post(() -> toast(a, "Could not read the stream: " + e.getMessage())); }
  }, "orion-variants").start();
 }

 static void applyVariant(DownloadItem d, Streams.Variant v) {
  if (v == null) return;                      // auto: the engine picks the best at start
  d.variantLabel = v.label;
  if (d.kind == DownloadItem.Kind.HLS) { d.url = v.videoRef; d.audioUrl = v.audioOnly ? "" : v.audioRef; }
  else { d.dashVideo = v.dashRep; d.dashAudio = v.dashAudioRep; }
  d.category = "Video";
 }

 // ------------------------------------------------------------ options dialog
 static void options(Activity a, DownloadItem d) {
  LinearLayout col = new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0);
  EditText name = field(a, "File name", d.name, false), conn = field(a, "Connections (1–16)", String.valueOf(new DmSettings(a).connections()), true);
  EditText limit = field(a, "Speed limit KB/s (0 = unlimited)", "0", true), hash = field(a, "Checksum (MD5 / SHA-1 / SHA-256)", d.checksumValue, false);
  EditText mirrors = field(a, "Mirror URLs, comma separated", "", false), refresh = field(a, "Page that re-issues this link (optional)", d.refreshPage, false);
  Spinner post = new Spinner(a); List<String> pl = new ArrayList<>(); for (String p : DmPost.ALL) pl.add(DmPost.label(p));
  post.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, pl));
  int sel = Arrays.asList(DmPost.ALL).indexOf(new DmSettings(a).defaultPost()); post.setSelection(Math.max(0, sel));
  final long[] startAt = {0}; Button when = button(a, "Start: now", () -> { });
  when.setOnClickListener(v -> { Calendar c = Calendar.getInstance();
   new TimePickerDialog(a, (tp, h, m) -> { Calendar t = Calendar.getInstance(); t.set(Calendar.HOUR_OF_DAY, h); t.set(Calendar.MINUTE, m); t.set(Calendar.SECOND, 0);
    if (t.getTimeInMillis() <= System.currentTimeMillis()) t.add(Calendar.DAY_OF_YEAR, 1); startAt[0] = t.getTimeInMillis(); when.setText(String.format(Locale.UK, "Start: %02d:%02d", h, m)); },
    c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show(); });
  if (d.kind == DownloadItem.Kind.TORRENT) { conn.setEnabled(false); mirrors.setEnabled(false); hash.setEnabled(false); }
  for (View v : new View[]{name, conn, limit, hash, mirrors, refresh, post, when}) col.addView(v);
  ScrollView sv = new ScrollView(a); sv.addView(col);
  new AlertDialog.Builder(a).setTitle("Download options").setView(sv)
   .setPositiveButton("Download", (x, i) -> {
    d.name = Categoriser.safeName(name.getText().toString());
    d.connections = Math.max(1, Math.min(16, parse(conn.getText().toString(), 4)));
    d.speedLimit = parse(limit.getText().toString(), 0) * 1024L;
    String hv = hash.getText().toString().trim().replace(" ", ""); d.checksumValue = hv; d.checksumAlgo = Checksum.guessAlgo(hv);
    if (!hv.isEmpty() && d.checksumAlgo.isEmpty()) { toast(a, "Checksum length is not MD5, SHA-1 or SHA-256 — ignored"); d.checksumValue = ""; }
    for (String m : mirrors.getText().toString().split("[,\\s]+")) if (m.startsWith("http") || m.startsWith("ftp") || m.startsWith("sftp")) d.mirrors.add(m);
    d.refreshPage = refresh.getText().toString().trim(); d.postAction = DmPost.ALL[post.getSelectedItemPosition()]; d.startAt = startAt[0];
    start(a, d);
   }).setNegativeButton("Cancel", null).show();
 }
 static int parse(String s, int def) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; } }

 // ------------------------------------------------------------ panel rows
 static String bytes(long n) {
  if (n < 0) return "?"; if (n < 1024) return n + " B"; double v = n / 1024.0; String[] u = {"KB", "MB", "GB", "TB"}; int i = 0;
  while (v >= 1024 && i < 3) { v /= 1024; i++; } return String.format(Locale.UK, v >= 100 ? "%.0f %s" : "%.1f %s", v, u[i]);
 }
 static String stateLabel(DownloadItem d) {
  switch (d.state) { case QUEUED: return d.error.isEmpty() ? "Queued" : "Queued · " + d.error; case SCHEDULED: return "Scheduled " + new java.text.SimpleDateFormat("EEE HH:mm", Locale.UK).format(new Date(d.startAt));
   case RUNNING: return "Downloading"; case PAUSED: return "Paused"; case VERIFYING: return "Finishing…"; case DONE: return "Complete"; case CANCELLED: return "Cancelled"; default: return "Failed · " + d.error; }
 }
 static boolean streamKind(DownloadItem d) { return d.kind == DownloadItem.Kind.HLS || d.kind == DownloadItem.Kind.DASH; }
 static int percent(DownloadItem d) { return d.total > 0 ? (int) Math.min(100, 100.0 * d.done / d.total) : -1; }

 static String detail(DownloadItem d) {
  StringBuilder s = new StringBuilder(stateLabel(d));
  int p = percent(d);
  if (d.state == DownloadItem.State.RUNNING || d.state == DownloadItem.State.PAUSED || d.state == DownloadItem.State.QUEUED) {
   if (p >= 0) s.append(" · ").append(p).append('%');
   if (!streamKind(d) && d.total > 0) s.append(" · ").append(bytes(d.done)).append(" / ").append(bytes(d.total));
   if (d.state == DownloadItem.State.RUNNING && d.bytesPerSecond > 0) {
    s.append(String.format(Locale.UK, " · %.2f MB/s", d.bytesPerSecond / 1048576.0));
    if (!streamKind(d) && d.total > d.done) { long eta = (long) ((d.total - d.done) / d.bytesPerSecond); s.append(" · ").append(eta >= 3600 ? eta / 3600 + "h " + eta % 3600 / 60 + "m" : eta >= 60 ? eta / 60 + "m " + eta % 60 + "s" : eta + "s").append(" left"); }
   }
   if (d.state == DownloadItem.State.RUNNING && d.kind != DownloadItem.Kind.TORRENT && !streamKind(d) && d.segPos.length > 1) s.append(" · ").append(d.segPos.length).append(" segments");
  }
  if (d.state == DownloadItem.State.DONE && !d.verified.isEmpty()) s.append("\n").append(d.verified);
  if (d.state == DownloadItem.State.DONE && !d.finalPath.isEmpty()) s.append("\n").append(d.finalPath);
  if (d.speedLimit > 0) s.append("\nLimit ").append(bytes(d.speedLimit)).append("/s");
  return s.toString();
 }

 /** Adds the managed downloads to the panel list. Returns true if anything was shown. */
 static boolean fillRows(Activity a, LinearLayout list) {
  DownloadCore core = DownloadCore.get(a);
  List<DownloadItem> items = core.snapshot();
  if (items.isEmpty()) return false;
  Collections.sort(items, (x, y) -> Integer.compare(rank(x), rank(y)) != 0 ? Integer.compare(rank(x), rank(y)) : Long.compare(y.created, x.created));
  double total = 0; int active = 0; for (DownloadItem d : items) if (d.state == DownloadItem.State.RUNNING) { total += d.bytesPerSecond; active++; }
  LinearLayout bar = new LinearLayout(a); bar.setOrientation(LinearLayout.HORIZONTAL);
  bar.addView(label(a, active + " active · " + String.format(Locale.UK, "%.2f MB/s", total / 1048576.0) + (Quota.limit() > 0 ? " · quota " + bytes(Quota.used()) + "/" + bytes(Quota.limit()) : ""), 13, SUB), new LinearLayout.LayoutParams(0, -2, 1));
  list.addView(bar);
  LinearLayout bulk = new LinearLayout(a); bulk.setOrientation(LinearLayout.HORIZONTAL);
  for (Object[] b : new Object[][]{{"Pause all", (Runnable) core::pauseAll}, {"Resume all", (Runnable) core::resumeAll}, {"Clear finished", (Runnable) core::clearFinished}}) {
   Button x = button(a, (String) b[0], (Runnable) b[1]); x.setTextSize(12); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(a, 40), 1); lp.rightMargin = dp(a, 4); bulk.addView(x, lp);
  }
  list.addView(bulk);
  for (DownloadItem d : items.subList(0, Math.min(60, items.size()))) list.addView(row(a, core, d), rowParams(a));
  return true;
 }
 static LinearLayout.LayoutParams rowParams(Context a) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(a, 10); return lp; }
 static int rank(DownloadItem d) { switch (d.state) { case RUNNING: case VERIFYING: return 0; case QUEUED: case SCHEDULED: return 1; case PAUSED: case ERROR: return 2; default: return 3; } }

 static View row(Activity a, DownloadCore core, DownloadItem d) {
  LinearLayout card = new LinearLayout(a); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 12)); card.setBackground(round(CARD, 14, a));
  card.addView(label(a, d.name, 17, TEXT)); card.addView(label(a, detail(d), 13, d.state == DownloadItem.State.ERROR ? 0xffffb4b4 : SUB));
  int p = percent(d);
  if (p >= 0 && d.state != DownloadItem.State.DONE) { ProgressBar pb = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal); pb.setMax(100); pb.setProgress(p); pb.setProgressTintList(ColorStateList.valueOf(ACCENT)); card.addView(pb, new LinearLayout.LayoutParams(-1, dp(a, 9))); }
  LinearLayout actions = new LinearLayout(a); actions.setOrientation(LinearLayout.HORIZONTAL);
  List<Object[]> acts = new ArrayList<>();
  if (d.state == DownloadItem.State.RUNNING || d.state == DownloadItem.State.QUEUED || d.state == DownloadItem.State.SCHEDULED) acts.add(new Object[]{"Pause", (Runnable) () -> core.pause(d.id)});
  if (d.state == DownloadItem.State.PAUSED || d.state == DownloadItem.State.ERROR || d.state == DownloadItem.State.CANCELLED) acts.add(new Object[]{d.state == DownloadItem.State.ERROR ? "Retry" : "Resume", (Runnable) () -> core.resume(d.id)});
  if (!d.isFinished() || d.state == DownloadItem.State.ERROR) acts.add(new Object[]{"Cancel", (Runnable) () -> core.cancel(d.id)});
  if (d.state == DownloadItem.State.DONE) acts.add(new Object[]{"Open folder", (Runnable) () -> { try { a.startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); } catch (Exception e) { toast(a, "No Downloads app available"); } }});
  if (d.state == DownloadItem.State.ERROR || d.state == DownloadItem.State.PAUSED) if (Net.isHttp(d.url)) acts.add(new Object[]{"New link", (Runnable) () -> newLink(a, core, d)});
  acts.add(new Object[]{"More", (Runnable) () -> more(a, core, d)});
  for (Object[] o : acts) { Button b = button(a, (String) o[0], (Runnable) o[1]); b.setTextSize(12); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(a, 42), 1); lp.rightMargin = dp(a, 4); actions.addView(b, lp); }
  card.addView(actions);
  return card;
 }

 static void newLink(Activity a, DownloadCore core, DownloadItem d) {
  EditText e = field(a, "Fresh download URL", "", false); e.setSingleLine(false);
  new AlertDialog.Builder(a).setTitle("Replace expired link").setMessage("Paste a new link for the same file. Finished segments are kept if the file size matches.").setView(e)
   .setPositiveButton("Resume", (x, i) -> { String u = e.getText().toString().trim(); if (Net.isHttp(u) || u.startsWith("ftp") || u.startsWith("sftp")) core.updateUrl(d.id, u); else toast(a, "Not a valid link"); })
   .setNegativeButton("Cancel", null).show();
 }

 static void more(Activity a, DownloadCore core, DownloadItem d) {
  String[] items = {"Details", "Set speed limit", "Raise priority", "Copy link", "Remove from list"};
  new AlertDialog.Builder(a).setTitle(d.name).setItems(items, (x, i) -> {
   if (i == 0) details(a, d);
   else if (i == 1) { EditText e = field(a, "KB/s (0 = unlimited)", String.valueOf(d.speedLimit / 1024), true);
    new AlertDialog.Builder(a).setTitle("Speed limit").setView(e).setPositiveButton("Set", (y, j) -> core.setItemLimit(d.id, parse(e.getText().toString(), 0) * 1024L)).setNegativeButton("Cancel", null).show(); }
   else if (i == 2) { core.setPriority(d.id, d.priority + 1); toast(a, "Priority raised"); }
   else if (i == 3) { ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE); cm.setPrimaryClip(ClipData.newPlainText("link", d.url)); toast(a, "Link copied"); }
   else core.remove(d.id);
  }).show();
 }

 static void details(Activity a, DownloadItem d) {
  StringBuilder s = new StringBuilder();
  s.append("Type: ").append(kindLabel(d)).append("\nCategory: ").append(d.category).append("\nLink: ").append(d.url);
  if (!d.mirrors.isEmpty()) s.append("\nMirrors: ").append(d.mirrors.size());
  if (!d.checksumValue.isEmpty()) s.append("\nChecksum: ").append(d.checksumAlgo).append(' ').append(d.checksumValue);
  if (d.total > 0 && !streamKind(d)) s.append("\nSize: ").append(bytes(d.total));
  s.append("\nResumable: ").append(d.rangeable ? "yes" : "no / not checked"); s.append("\nAfter finishing: ").append(DmPost.label(d.postAction));
  if (!d.refreshPage.isEmpty()) s.append("\nRefresh page: ").append(d.refreshPage);
  if (!d.finalPath.isEmpty()) s.append("\nSaved to: ").append(d.finalPath);
  if (!d.verified.isEmpty()) s.append("\n").append(d.verified);
  new AlertDialog.Builder(a).setTitle(d.name).setMessage(s).setPositiveButton("Close", null).show();
 }
}
