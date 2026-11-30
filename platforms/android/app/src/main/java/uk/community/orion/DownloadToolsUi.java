package uk.community.orion;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import uk.community.orion.dm.*;

/** Download settings and the link grabber / site spider dialogs. */
final class DownloadToolsUi {
 private static final Handler MAIN = new Handler(Looper.getMainLooper());
 private static int dp(Context c, int v) { return DownloadsUi.dp(c, v); }

 private static Switch sw(Context a, String t, boolean on) { Switch s = new Switch(a); s.setText(t); s.setChecked(on); s.setTextColor(DownloadsUi.TEXT); s.setPadding(0, dp(a, 8), 0, dp(a, 8)); return s; }
 private static TextView head(Context a, String t) { TextView v = DownloadsUi.label(a, t, 15, DownloadsUi.ACCENT); v.setPadding(0, dp(a, 14), 0, dp(a, 2)); return v; }

 static void settings(Activity a) {
  final DownloadCore core = DownloadCore.get(a); final DmSettings s = core.settings;
  LinearLayout col = new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(a, 20), dp(a, 4), dp(a, 20), dp(a, 8));
  col.addView(head(a, "Speed and queue"));
  EditText limit = DownloadsUi.field(a, "Global limit KB/s (0 = unlimited)", String.valueOf(s.globalLimit() / 1024), true);
  EditText conc = DownloadsUi.field(a, "Simultaneous downloads", String.valueOf(s.maxConcurrent()), true);
  EditText conn = DownloadsUi.field(a, "Connections per download (1–16)", String.valueOf(s.connections()), true);
  Switch wifi = sw(a, "Wi-Fi / unmetered only", s.wifiOnly());
  col.addView(limit); col.addView(conc); col.addView(conn); col.addView(wifi);

  col.addView(head(a, "Data quota"));
  EditText quota = DownloadsUi.field(a, "Quota MB (0 = off)", String.valueOf(s.quotaBytes() / (1024 * 1024)), true);
  Switch monthly = sw(a, "Monthly instead of daily", s.quotaMonthly());
  col.addView(quota); col.addView(monthly);
  col.addView(DownloadsUi.label(a, "Used this period: " + DownloadsUi.bytes(Quota.used()), 13, DownloadsUi.SUB));
  col.addView(DownloadsUi.button(a, "Reset used counter", () -> { Quota.reset(); DownloadsUi.toast(a, "Quota counter reset"); }));

  col.addView(head(a, "Schedule"));
  Switch sched = sw(a, "Only download inside a time window", s.scheduleEnabled());
  final int[] win = {s.scheduleStart(), s.scheduleEnd()};
  Button from = DownloadsUi.button(a, "From " + hm(win[0]), () -> { }), to = DownloadsUi.button(a, "Until " + hm(win[1]), () -> { });
  from.setOnClickListener(v -> new TimePickerDialog(a, (tp, h, m) -> { win[0] = h * 60 + m; from.setText("From " + hm(win[0])); }, win[0] / 60, win[0] % 60, true).show());
  to.setOnClickListener(v -> new TimePickerDialog(a, (tp, h, m) -> { win[1] = h * 60 + m; to.setText("Until " + hm(win[1])); }, win[1] / 60, win[1] % 60, true).show());
  col.addView(sched); col.addView(from); col.addView(to);

  col.addView(head(a, "Proxy (HTTP, FTP, SFTP, streams)"));
  Spinner type = new Spinner(a); type.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, new String[]{"NONE", "HTTP", "SOCKS"}));
  type.setSelection(Math.max(0, Arrays.asList("NONE", "HTTP", "SOCKS").indexOf(s.proxyType())));
  EditText host = DownloadsUi.field(a, "Proxy host", s.proxyHost(), false), port = DownloadsUi.field(a, "Port", s.proxyPort() == 0 ? "" : String.valueOf(s.proxyPort()), true);
  EditText puser = DownloadsUi.field(a, "Proxy user (optional)", s.proxyUser(), false), ppass = DownloadsUi.field(a, "Proxy password (optional)", s.proxyPass(), false);
  ppass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
  col.addView(type); col.addView(host); col.addView(port); col.addView(puser); col.addView(ppass);
  col.addView(DownloadsUi.label(a, "Torrent peers connect directly. Basic/Digest sign-in is supported; NTLM and Kerberos are not.", 12, DownloadsUi.SUB));

  col.addView(head(a, "After downloading"));
  Spinner post = new Spinner(a); List<String> pl = new ArrayList<>(); for (String p : DmPost.ALL) pl.add(DmPost.label(p));
  post.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, pl)); post.setSelection(Math.max(0, Arrays.asList(DmPost.ALL).indexOf(s.defaultPost())));
  col.addView(post);
  col.addView(DownloadsUi.label(a, "Android cannot power the phone off, so the closest equivalent is closing Orion. The safety check compares file type with name and shows a SHA-256; it is not an antivirus.", 12, DownloadsUi.SUB));

  col.addView(head(a, "Browser and torrents"));
  Switch intercept = sw(a, "Take over magnet, .torrent, .m3u8, .mpd and FTP links", s.intercept());
  Switch seed = sw(a, "Keep seeding finished torrents", s.seed());
  col.addView(intercept); col.addView(seed);

  ScrollView sv = new ScrollView(a); sv.addView(col);
  new AlertDialog.Builder(a).setTitle("Download settings").setView(sv).setNegativeButton("Cancel", null).setPositiveButton("Save", (x, i) -> {
   s.edit().putLong("limit", Math.max(0, DownloadsUi.parse(limit.getText().toString(), 0)) * 1024L)
    .putInt("concurrent", Math.max(1, Math.min(8, DownloadsUi.parse(conc.getText().toString(), 3)))).putInt("connections", Math.max(1, Math.min(16, DownloadsUi.parse(conn.getText().toString(), 4))))
    .putBoolean("wifiOnly", wifi.isChecked()).putLong("quota", Math.max(0L, DownloadsUi.parse(quota.getText().toString(), 0)) * 1024L * 1024L).putBoolean("quotaMonthly", monthly.isChecked())
    .putBoolean("schedOn", sched.isChecked()).putInt("schedStart", win[0]).putInt("schedEnd", win[1])
    .putString("proxyType", (String) type.getSelectedItem()).putString("proxyHost", host.getText().toString().trim()).putInt("proxyPort", DownloadsUi.parse(port.getText().toString(), 0))
    .putString("proxyUser", puser.getText().toString()).putString("proxyPass", ppass.getText().toString())
    .putString("post", DmPost.ALL[post.getSelectedItemPosition()]).putBoolean("intercept", intercept.isChecked()).putBoolean("seed", seed.isChecked()).apply();
   core.applySettings(); DownloadsUi.toast(a, "Download settings saved");
  }).show();
 }
 private static String hm(int m) { return String.format(Locale.UK, "%02d:%02d", m / 60, m % 60); }

 // ------------------------------------------------------------ grabber
 static void grab(Activity a, String pageUrl, String cookie, String ua, boolean incognito) {
  if (pageUrl == null || !Net.isHttp(pageUrl)) { DownloadsUi.toast(a, "Open a web page first"); return; }
  LinearLayout col = new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0);
  EditText exts = DownloadsUi.field(a, "Extensions, e.g. zip, pdf, mp4 (blank = all)", "", false);
  EditText inc = DownloadsUi.field(a, "Include regex (optional)", "", false), exc = DownloadsUi.field(a, "Exclude regex (optional)", "", false);
  Spinner depth = new Spinner(a); depth.setAdapter(new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, new String[]{"This page only", "Follow links 1 level", "Follow links 2 levels", "Follow links 3 levels"}));
  Switch same = sw(a, "Stay on this site", true); Switch robots = sw(a, "Respect robots.txt", true);
  for (View v : new View[]{exts, inc, exc, depth, same, robots}) col.addView(v);
  new AlertDialog.Builder(a).setTitle("Grab links").setMessage(Uri(pageUrl)).setView(col).setNegativeButton("Cancel", null).setPositiveButton("Scan", (x, i) -> {
   final Grabber.Filter f;
   try { f = Grabber.Filter.of(exts.getText().toString(), inc.getText().toString(), exc.getText().toString()); } catch (IllegalArgumentException e) { DownloadsUi.toast(a, e.getMessage()); return; }
   f.sameHostOnly = same.isChecked(); try { f.host = new java.net.URL(pageUrl).getHost(); } catch (Exception ignored) { }
   scan(a, pageUrl, cookie, ua, incognito, f, depth.getSelectedItemPosition(), robots.isChecked());
  }).show();
 }
 private static String Uri(String u) { return android.net.Uri.parse(u).getHost() + "\nFinds downloadable links (files, streams, magnets) on the page." ; }

 private static void scan(Activity a, String pageUrl, String cookie, String ua, boolean incognito, Grabber.Filter f, int depth, boolean robots) {
  final Spider spider = new Spider(); spider.maxDepth = depth; spider.sameHostOnly = f.sameHostOnly; spider.respectRobots = robots;
  final ProgressDialog pd = new ProgressDialog(a); pd.setMessage("Scanning…"); pd.setCancelable(false);
  pd.setButton(ProgressDialog.BUTTON_NEGATIVE, "Stop", (d, w) -> spider.cancel.set(true)); pd.show();
  new Thread(() -> {
   try {
    Net.Ctx ctx = new Net.Ctx(); ctx.cookie = cookie == null ? "" : cookie; ctx.userAgent = ua == null ? "" : ua; ctx.referer = pageUrl;
    final List<Grabber.Link> found;
    if (depth == 0) found = Grabber.filter(Grabber.extract(Net.readText(pageUrl, ctx, 4 << 20), pageUrl), f);
    else found = spider.crawl(pageUrl, f, ctx, (pages, n, cur) -> MAIN.post(() -> pd.setMessage(pages + " pages · " + n + " links\n" + cur)));
    MAIN.post(() -> { pd.dismiss(); results(a, found, pageUrl, cookie, ua, incognito); });
   } catch (Exception e) { MAIN.post(() -> { pd.dismiss(); DownloadsUi.toast(a, "Scan failed: " + e.getMessage()); }); }
  }, "orion-grab").start();
 }

 private static void results(Activity a, List<Grabber.Link> links, String pageUrl, String cookie, String ua, boolean incognito) {
  if (links.isEmpty()) { DownloadsUi.toast(a, "No matching links found"); return; }
  final List<Grabber.Link> shown = links.size() > 500 ? new ArrayList<>(links.subList(0, 500)) : links;
  final String[] names = new String[shown.size()]; final boolean[] on = new boolean[shown.size()];
  for (int i = 0; i < names.length; i++) { Grabber.Link l = shown.get(i); names[i] = l.name() + (l.text.isEmpty() || l.text.equals(l.name()) ? "" : "  ·  " + l.text); on[i] = true; }
  AlertDialog dlg = new AlertDialog.Builder(a).setTitle(shown.size() + " links" + (links.size() > 500 ? " (first 500)" : ""))
   .setMultiChoiceItems(names, on, (d, i, c) -> on[i] = c)
   .setNegativeButton("Cancel", null)
   .setNeutralButton("Toggle all", null)
   .setPositiveButton("Download selected", (d, w) -> {
    DownloadCore core = DownloadCore.get(a); int n = 0;
    for (int i = 0; i < on.length; i++) if (on[i]) {
     DownloadItem it = DownloadsUi.draft(shown.get(i).url, null, null, pageUrl, cookie, ua, incognito);
     if (it.kind == DownloadItem.Kind.HLS || it.kind == DownloadItem.Kind.DASH) { /* best quality chosen automatically in a batch */ }
     if (it.kind == DownloadItem.Kind.UNSUPPORTED) continue;
     core.add(it); n++;
    }
    DownloadService.ensureRunning(a); core.start(); DownloadsUi.ensureNotificationPermission(a);
    DownloadsUi.toast(a, n + " downloads queued");
   }).create();
  dlg.show();
  dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> { boolean all = true; for (boolean b : on) if (!b) all = false; ListView lv = dlg.getListView(); for (int i = 0; i < on.length; i++) { on[i] = !all; lv.setItemChecked(i, !all); } });
 }
}
