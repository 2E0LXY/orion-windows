package uk.community.orion.dm;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Queue, scheduler and dispatcher for every transfer type. One instance per process. */
public final class DownloadCore {
 public interface Listener { void changed(); }

 private static DownloadCore inst;
 public static synchronized DownloadCore get(Context c) { if (inst == null) inst = new DownloadCore(c.getApplicationContext()); return inst; }
 /** Set by the activity so a "quit when finished" post action can close the app. */
 public static volatile Runnable onQuit;

 private static final class Run {
  volatile SegmentedDownload seg; volatile PieceDownloader pieces; final AtomicBoolean stop = new AtomicBoolean();
  final Throttle own = new Throttle(0); volatile String stopReason = "";
  void stop(String why) { stopReason = why; stop.set(true); SegmentedDownload s = seg; if (s != null) s.stop(); PieceDownloader p = pieces; if (p != null) p.stop(); }
 }

 final Context app; public final DmSettings settings; final Store store;
 private final List<DownloadItem> items = new ArrayList<>();
 private final Map<String, Run> running = new ConcurrentHashMap<>();
 private final Throttle global = new Throttle(0);
 private final ExecutorService pool = Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "orion-run"); t.setDaemon(true); return t; });
 private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
 private Thread loop; private volatile boolean loopOn; private long lastSave, lastNotify; private int finishedSinceIdle;

 private DownloadCore(Context c) {
  app = c; settings = new DmSettings(c); store = new Store(new File(c.getFilesDir(), "downloads.json"), new Secrets());
  SftpSource.knownHosts = new File(c.getFilesDir(), "sftp_known_hosts");
  settings.apply(); global.setLimit(settings.globalLimit());
  items.addAll(store.load());
  for (DownloadItem d : items) if (d.state == DownloadItem.State.PAUSED && d.error.isEmpty() && !d.isFinished()) { /* keep: user-visible paused state */ }
 }

 // ---------- public API ----------
 public void addListener(Listener l) { listeners.add(l); }
 public void removeListener(Listener l) { listeners.remove(l); }
 public synchronized List<DownloadItem> snapshot() { return new ArrayList<>(items); }
 public synchronized DownloadItem find(String id) { for (DownloadItem d : items) if (d.id.equals(id)) return d; return null; }
 public boolean busy() { synchronized (this) { for (DownloadItem d : items) if (d.state == DownloadItem.State.RUNNING || d.state == DownloadItem.State.QUEUED || d.state == DownloadItem.State.VERIFYING || d.state == DownloadItem.State.SCHEDULED) return true; } return false; }

 public static DownloadItem.Kind classify(String url, String mime) {
  String u = url.trim(); String l = u.toLowerCase(Locale.ROOT);
  if (TorrentEngine.isMagnet(u)) return DownloadItem.Kind.TORRENT;
  if (l.startsWith("ftp://") || l.startsWith("ftps://")) return DownloadItem.Kind.FTP;
  if (l.startsWith("sftp://")) return DownloadItem.Kind.SFTP;
  if (l.startsWith("rtmp://") || l.startsWith("rtmps://") || l.startsWith("rtmpe://") || l.startsWith("rtsp://") || l.startsWith("rtsps://")) return DownloadItem.Kind.UNSUPPORTED;
  if (!Net.isHttp(u)) return DownloadItem.Kind.UNSUPPORTED;
  if (TorrentEngine.isTorrentUrl(u, mime)) return DownloadItem.Kind.TORRENT;
  if (Streams.isHls(u, mime)) return DownloadItem.Kind.HLS;
  if (Streams.isDash(u, mime)) return DownloadItem.Kind.DASH;
  return DownloadItem.Kind.HTTP;
 }

 public synchronized DownloadItem add(DownloadItem d) {
  if (d.kind == DownloadItem.Kind.HTTP) d.kind = classify(d.url, d.mime);
  if (d.connections <= 0) d.connections = settings.connections();
  if (d.postAction.isEmpty()) d.postAction = settings.defaultPost();
  if (d.name == null || d.name.isEmpty()) d.name = "download";
  d.name = Categoriser.safeName(d.name);
  if (d.kind == DownloadItem.Kind.TORRENT && TorrentEngine.isMagnet(d.url) && d.name.equals("download")) { String n = TorrentEngine.magnetName(d.url); if (!n.isEmpty()) d.name = n; }
  d.category = Categoriser.categorise(d.name, d.mime);
  if (d.kind == DownloadItem.Kind.TORRENT) d.category = "Torrents";
  if (d.kind == DownloadItem.Kind.UNSUPPORTED) { d.state = DownloadItem.State.ERROR; d.error = unsupportedReason(d.url); }
  else d.state = d.startAt > System.currentTimeMillis() ? DownloadItem.State.SCHEDULED : DownloadItem.State.QUEUED;
  items.add(d); saveNow(); notifyChanged(true);
  return d;
 }

 static String unsupportedReason(String url) {
  String l = url.toLowerCase(Locale.ROOT);
  if (l.startsWith("rtmp")) return "RTMP needs a native media library that is not bundled yet";
  if (l.startsWith("rtsp")) return "RTSP recording needs a native media library that is not bundled yet";
  return "Unsupported address type";
 }

 public void pause(String id) {
  DownloadItem d = find(id); if (d == null) return;
  Run r = running.get(id);
  if (r != null) r.stop("paused"); else if (!d.isFinished()) { d.state = DownloadItem.State.PAUSED; saveNow(); notifyChanged(true); }
 }
 public void resume(String id) {
  DownloadItem d = find(id); if (d == null || d.isActive()) return;
  if (d.state == DownloadItem.State.DONE) return;
  d.error = ""; d.state = DownloadItem.State.QUEUED; saveNow(); notifyChanged(true);
 }
 public void pauseAll() { for (DownloadItem d : snapshot()) if (!d.isFinished()) pause(d.id); }
 public void resumeAll() { for (DownloadItem d : snapshot()) if (d.state == DownloadItem.State.PAUSED || d.state == DownloadItem.State.ERROR) resume(d.id); }
 public void cancel(String id) {
  DownloadItem d = find(id); if (d == null) return;
  Run r = running.get(id); if (r != null) r.stop("cancelled");
  else { d.state = DownloadItem.State.CANCELLED; cleanup(d); saveNow(); notifyChanged(true); }
 }
 public void remove(String id) {
  DownloadItem d = find(id); if (d == null) return;
  Run r = running.get(id); if (r != null) { r.stop("removed"); }
  cleanup(d);
  synchronized (this) { items.remove(d); } saveNow(); notifyChanged(true);
 }
 /** Privacy: forget every finished or cancelled entry (and private-browsing ones) along with stored link data. */
 public void clearHistory() { synchronized (this) { Iterator<DownloadItem> it = items.iterator(); while (it.hasNext()) { DownloadItem d = it.next(); if (d.isFinished() || d.ephemeral) { if (!d.isActive()) it.remove(); } } } saveNow(); notifyChanged(true); }
 public void clearFinished() { synchronized (this) { Iterator<DownloadItem> it = items.iterator(); while (it.hasNext()) { DownloadItem d = it.next(); if (d.state == DownloadItem.State.DONE || d.state == DownloadItem.State.CANCELLED) it.remove(); } } saveNow(); notifyChanged(true); }
 public void setItemLimit(String id, long bps) { DownloadItem d = find(id); if (d == null) return; d.speedLimit = Math.max(0, bps); Run r = running.get(id); if (r != null) r.own.setLimit(d.speedLimit); saveNow(); }
 public void setGlobalLimit(long bps) { settings.edit().putLong("limit", Math.max(0, bps)).apply(); global.setLimit(bps); TorrentEngine.setLimits(bps); }
 public void setPriority(String id, int p) { DownloadItem d = find(id); if (d != null) { d.priority = p; saveNow(); } }
 /** Replaces a dead link (for example after the page issued a new signed URL) and requeues. */
 public void updateUrl(String id, String url) {
  DownloadItem d = find(id); if (d == null || d.isActive()) return;
  d.url = url.trim(); d.error = ""; d.probed = false; d.state = DownloadItem.State.QUEUED; saveNow(); notifyChanged(true);
 }

 public void start() {
  settings.apply();
  if (loopOn) return;
  loopOn = true;
  loop = new Thread(() -> { while (loopOn) { try { tick(); Thread.sleep(1000); } catch (InterruptedException e) { return; } catch (RuntimeException e) { /* keep the loop alive */ } } }, "orion-dm-loop");
  loop.setDaemon(true); loop.start();
 }
 public void stopLoop() { loopOn = false; }
 public void applySettings() { settings.apply(); global.setLimit(settings.globalLimit()); TorrentEngine.setLimits(settings.globalLimit()); }

 // ---------- scheduling ----------
 boolean networkOk() {
  ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
  if (cm == null) return true;
  Network n = cm.getActiveNetwork(); if (n == null) return false;
  NetworkCapabilities nc = cm.getNetworkCapabilities(n);
  if (nc == null || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false;
  return !settings.wifiOnly() || !cm.isActiveNetworkMetered();
 }

 boolean windowOpen() {
  if (!settings.scheduleEnabled()) return true;
  Calendar c = Calendar.getInstance();
  return DmSettings.inWindow(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE), settings.scheduleStart(), settings.scheduleEnd());
 }

 private void tick() {
  long now = System.currentTimeMillis();
  boolean window = windowOpen(), net = networkOk(), quotaOk = !Quota.exhausted();
  List<DownloadItem> queued = new ArrayList<>();
  synchronized (this) {
   for (DownloadItem d : items) {
    if (d.state == DownloadItem.State.SCHEDULED && d.startAt <= now) d.state = DownloadItem.State.QUEUED;
    if (d.state == DownloadItem.State.QUEUED) queued.add(d);
   }
  }
  // Leaving the schedule window or going offline/over quota pauses running work; it is requeued automatically.
  if (!window || !quotaOk || !net) for (Map.Entry<String, Run> e : running.entrySet()) e.getValue().stop(!window ? "window" : !quotaOk ? "quota" : "offline");
  if (window && quotaOk && net && !queued.isEmpty()) {
   Collections.sort(queued, (a, b) -> a.priority != b.priority ? Integer.compare(b.priority, a.priority) : Long.compare(a.created, b.created));
   for (DownloadItem d : queued) { if (running.size() >= settings.maxConcurrent()) break; launch(d); }
  }
  boolean any = busy();
  if (!any && finishedSinceIdle > 0) { finishedSinceIdle = 0; queueIdle(); }
  if (now - lastNotify > 1000) { lastNotify = now; notifyChanged(false); }
 }

 private void queueIdle() {
  if (DmPost.QUIT.equals(settings.defaultPost()) || DmPost.QUIT.equals(lastPost)) { Runnable q = onQuit; if (q != null) new Handler(Looper.getMainLooper()).post(q); }
 }
 private volatile String lastPost = "";

 private void launch(DownloadItem d) {
  if (running.containsKey(d.id)) return;
  final Run r = new Run(); r.own.setLimit(d.speedLimit); running.put(d.id, r);
  d.state = DownloadItem.State.RUNNING; d.error = ""; notifyChanged(true);
  pool.submit(() -> {
   try { execute(d, r); }
   catch (Throwable t) { fail(d, t); }
   finally { running.remove(d.id); saveNow(); notifyChanged(true); Notes.rescheduleAlarm(app, this); }
  });
 }

 private void fail(DownloadItem d, Throwable t) {
  Run r = running.get(d.id);
  if (r != null && r.stop.get()) { settleStopped(d, r); return; }
  d.state = DownloadItem.State.ERROR; d.error = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
  d.bytesPerSecond = 0; Notes.error(app, d);
 }

 private void settleStopped(DownloadItem d, Run r) {
  d.bytesPerSecond = 0;
  switch (r.stopReason) {
   case "cancelled": d.state = DownloadItem.State.CANCELLED; cleanup(d); break;
   case "removed": d.state = DownloadItem.State.CANCELLED; cleanup(d); break;
   case "window": d.state = DownloadItem.State.QUEUED; d.error = "Waiting for the schedule window"; break;
   case "quota": d.state = DownloadItem.State.QUEUED; d.error = "Data quota reached · resumes next period"; break;
   case "offline": d.state = DownloadItem.State.QUEUED; d.error = "Waiting for a usable connection"; break;
   default: d.state = DownloadItem.State.PAUSED;
  }
 }

 // ---------- execution ----------
 File workDir() { File base = app.getExternalFilesDir(null); if (base == null) base = app.getFilesDir(); File w = new File(base, "dm"); w.mkdirs(); return w; }
 File workFile(DownloadItem d, String suffix) { return new File(workDir(), d.id + suffix); }

 private void execute(DownloadItem d, Run r) throws Exception {
  if (d.kind == DownloadItem.Kind.HTTP || d.kind == DownloadItem.Kind.FTP || d.kind == DownloadItem.Kind.SFTP) runSegmented(d, r);
  else if (d.kind == DownloadItem.Kind.HLS || d.kind == DownloadItem.Kind.DASH) runStream(d, r);
  else if (d.kind == DownloadItem.Kind.TORRENT) runTorrent(d, r);
  else throw new IOException(unsupportedReason(d.url));
  if (r.stop.get() && !d.isFinished()) settleStopped(d, r);
 }

 private void tickItem(DownloadItem d) { long now = System.currentTimeMillis(); if (now - lastSave > 2000) { lastSave = now; store.save(snapshot()); } }

 private void probe(DownloadItem d, Net.Ctx ctx) throws IOException {
  Source src = Source.forUrl(d.url, ctx);
  Source.Info i = src.probe();
  if (Net.isHttp(d.url) && Metalink.looksLikeMetalink(i.finalUrl.isEmpty() ? d.url : i.finalUrl, i.mime)) {
   List<Metalink.FileEntry> es = Metalink.parse(Net.readText(d.url, ctx, 2 << 20));
   if (es.isEmpty()) throw new IOException("Metalink lists no downloadable files");
   Metalink.FileEntry e = es.get(0);
   if (e.urls.isEmpty() && !e.torrent.isEmpty()) { d.url = e.torrent; d.kind = DownloadItem.Kind.TORRENT; if (!e.name.isEmpty()) d.name = e.name; return; }
   Metalink.apply(e, d); ctx = new Net.Ctx(d); src = Source.forUrl(d.url, ctx); i = src.probe();
  }
  String fin = i.finalUrl.isEmpty() ? d.url : i.finalUrl;
  DownloadItem.Kind k = Net.isHttp(d.url) ? classify(fin, i.mime) : d.kind;
  if (k == DownloadItem.Kind.HLS || k == DownloadItem.Kind.DASH || k == DownloadItem.Kind.TORRENT) { d.kind = k; d.url = fin; if (!Net.nameFromUrl(fin).isEmpty() && d.name.equals("download")) d.name = Categoriser.safeName(Net.nameFromUrl(fin)); return; }
  d.total = i.total; d.rangeable = i.rangeable && i.total > 0; d.etag = i.etag; d.lastModified = i.lastModified; d.mime = i.mime;
  if (d.name.equals("download") || d.name.isEmpty()) d.name = Categoriser.safeName(i.name.isEmpty() ? Net.nameFromUrl(d.url) : i.name);
  d.category = Categoriser.categorise(d.name, i.mime);
  for (String m : i.mirrors) if (!m.equals(d.url) && !d.mirrors.contains(m)) d.mirrors.add(m);
  if (d.checksumValue.isEmpty() && !i.hashValue.isEmpty()) { d.checksumAlgo = i.hashAlgo; d.checksumValue = i.hashValue; }
  d.probed = true; d.segPos = new long[0]; d.segEnd = new long[0];
 }

 private void runSegmented(DownloadItem d, Run r) throws Exception {
  Net.Ctx ctx = new Net.Ctx(d);
  if (!d.probed) {
   long before = d.total; String beforeTag = d.etag;
   probe(d, ctx);
   if (d.kind != DownloadItem.Kind.HTTP && d.kind != DownloadItem.Kind.FTP && d.kind != DownloadItem.Kind.SFTP) { execute(d, r); return; }
   if (before > 0 && before != d.total) { d.segPos = new long[0]; d.segEnd = new long[0]; File w = workFile(d, ".part"); w.delete(); }
   saveNow();
   ctx = new Net.Ctx(d);
  }
  if (r.stop.get()) return;
  File work = workFile(d, ".part");
  if (d.total == 0) { work.createNewFile(); }
  else {
   SegmentedDownload sd = new SegmentedDownload(d, work, ctx, global, r.own, new SegmentedDownload.Hooks() {
    public void progress(DownloadItem x) { tickItem(x); }
    public String refresh(DownloadItem x) { return UrlRefresher.refresh(x); }
   });
   r.seg = sd;
   boolean done;
   try { done = sd.run(); } finally { r.seg = null; }
   if (!done) { if (!r.stop.get() && "Data quota reached".equals(d.error)) r.stop("quota"); else if (!r.stop.get()) r.stop("paused"); d.error = d.error.equals("Data quota reached") ? "" : d.error; return; }
  }
  finish(d, work, r);
 }

 private void runStream(DownloadItem d, Run r) throws Exception {
  Net.Ctx ctx = new Net.Ctx(d);
  Streams.Plan vp, ap = null;
  if (d.kind == DownloadItem.Kind.HLS) {
   String text = Net.readText(d.url, ctx, 8 << 20);
   if (text.contains("#EXT-X-STREAM-INF")) {
    List<Streams.Variant> vs = Streams.hlsVariants(text, d.url); if (vs.isEmpty()) throw new IOException("No playable variant in playlist"); Streams.Variant best = vs.get(0);
    d.url = best.videoRef; d.audioUrl = best.audioRef; d.variantLabel = best.label; text = Net.readText(d.url, ctx, 8 << 20);
   }
   vp = Streams.hlsPlan(text, d.url, ctx);
   if (!d.audioUrl.isEmpty()) ap = Streams.hlsPlan(Net.readText(d.audioUrl, ctx, 8 << 20), d.audioUrl, ctx);
  } else {
   String xml = Net.readText(d.url, ctx, 8 << 20);
   if (d.dashVideo.isEmpty()) { List<Streams.Variant> vs = Streams.dashVariants(xml); if (vs.isEmpty()) throw new IOException("No playable representation"); d.dashVideo = vs.get(0).dashRep; d.dashAudio = vs.get(0).dashAudioRep; d.variantLabel = vs.get(0).label; }
   vp = Streams.dashPlan(xml, d.url, d.dashVideo);
   if (!d.dashAudio.isEmpty()) ap = Streams.dashPlan(xml, d.url, d.dashAudio);
  }
  if (vp.live || (ap != null && ap.live)) throw new IOException("Live streams are not supported");
  if (d.segPos.length != 5) d.segPos = new long[5];
  File vf = workFile(d, ".v." + vp.ext), af = ap == null ? null : workFile(d, ".a." + ap.ext);
  final int totalPieces = vp.pieces.size() + (ap == null ? 0 : ap.pieces.size());
  d.total = 1000;
  final Streams.Plan vplan = vp, aplan = ap;
  if (d.segPos[4] == 0) {
   PieceDownloader pd = new PieceDownloader(vp.pieces, ctx, global, r.own, Math.max(2, d.connections)); r.pieces = pd;
   boolean ok = pd.run(vf, (int) d.segPos[0], d.segPos[1], (i, b) -> { d.segPos[0] = i; d.segPos[1] = b; d.done = 1000L * i / totalPieces; tickItem(d); });
   if (!ok) { if (!r.stop.get()) r.stop("paused"); return; }
   d.segPos[0] = vp.pieces.size(); d.segPos[4] = 1; saveNow();
  }
  if (ap != null && d.segPos[4] == 1) {
   PieceDownloader pd = new PieceDownloader(ap.pieces, ctx, global, r.own, Math.max(2, d.connections)); r.pieces = pd;
   boolean ok = pd.run(af, (int) d.segPos[2], d.segPos[3], (i, b) -> { d.segPos[2] = i; d.segPos[3] = b; d.done = 1000L * (vplan.pieces.size() + i) / totalPieces; tickItem(d); });
   if (!ok) { if (!r.stop.get()) r.stop("paused"); return; }
   d.segPos[4] = 2; saveNow();
  }
  r.pieces = null;
  File out; String ext;
  if (ap != null) { out = workFile(d, ".merged.mp4"); d.error = ""; d.state = DownloadItem.State.VERIFYING; notifyChanged(true); Muxer.merge(vf, af, out); vf.delete(); af.delete(); ext = "mp4"; }
  else { out = vf; ext = vp.ext; }
  d.name = Categoriser.safeName(stripExt(d.name) + "." + ext); d.category = "Video"; d.done = 1000;
  finish(d, out, r);
 }

 static String stripExt(String n) { int i = n.lastIndexOf('.'); return i > 0 && n.length() - i <= 6 ? n.substring(0, i) : n; }

 private void runTorrent(DownloadItem d, Run r) throws Exception {
  File saveDir = workFile(d, ".t"); File tf = null; Net.Ctx ctx = new Net.Ctx(d);
  if (!TorrentEngine.isMagnet(d.url)) {
   tf = d.torrentFile.isEmpty() ? workFile(d, ".torrent") : new File(d.torrentFile);
   if (!tf.isFile()) {
    Net.Response resp = Net.open(d.url, ctx, 0, -1, 20000);
    try (InputStream in = resp.stream(); OutputStream out = new FileOutputStream(tf)) { byte[] b = new byte[8192]; int n; long t = 0; while ((n = in.read(b)) > 0) { t += n; if (t > 8 << 20) throw new IOException("Torrent file too large"); out.write(b, 0, n); } } finally { resp.close(); }
   }
   d.torrentFile = tf.getAbsolutePath();
  }
  boolean ok = TorrentEngine.run(d, saveDir, tf, settings.globalLimit(), r.stop, () -> tickItem(d));
  if (!ok) return;
  d.state = DownloadItem.State.VERIFYING; notifyChanged(true);
  File[] kids = saveDir.listFiles();
  if (TorrentEngine.seedAfterFinish) { d.finalPath = saveDir.getAbsolutePath() + " (seeding)"; }
  else {
   if (kids != null && kids.length == 1 && kids[0].isFile()) d.finalPath = Publisher.publish(app, kids[0], Categoriser.categorise(kids[0].getName(), null), "", Categoriser.safeName(kids[0].getName()));
   else d.finalPath = Publisher.publishTree(app, saveDir, "Torrents", d.name);
   TorrentEngine.forget(d); deleteTree(saveDir);
   if (tf != null) tf.delete();
  }
  d.state = DownloadItem.State.DONE; d.bytesPerSecond = 0; d.done = d.total; finishedSinceIdle++; lastPost = d.postAction; Notes.done(app, d);
 }

 /** Verifies, post-processes, publishes. */
 private void finish(DownloadItem d, File work, Run r) throws Exception {
  d.state = DownloadItem.State.VERIFYING; d.bytesPerSecond = 0; notifyChanged(true);
  StringBuilder note = new StringBuilder();
  String algo = Checksum.javaName(d.checksumAlgo); if (algo == null) algo = Checksum.guessAlgo(d.checksumValue);
  if (!d.checksumValue.isEmpty() && !algo.isEmpty()) {
   String got = Checksum.of(work, algo);
   if (!Checksum.matches(d.checksumValue, got)) { work.delete(); d.segPos = new long[0]; d.segEnd = new long[0]; d.done = 0; d.probed = false; throw new IOException("Checksum mismatch: expected " + d.checksumValue.toLowerCase(Locale.ROOT) + ", got " + got); }
   note.append(algo).append(" verified");
  }
  String name = d.name;
  if ("SAFETY".equals(d.postAction)) { SafetyCheck.Result sc = SafetyCheck.analyse(work, name); if (note.length() > 0) note.append(" · "); note.append(sc.summary); }
  if ("EXTRACT".equals(d.postAction) && Archives.supported(name)) {
   final String folder = Categoriser.safeName(stripExt(stripExt(name)));
   try {
    int n = Archives.extract(work, 16L << 30, 20000, (rel, data) -> {
     File tmp = new File(workDir(), d.id + ".x"); try (OutputStream o = new FileOutputStream(tmp)) { byte[] b = new byte[1 << 16]; int k; while ((k = data.read(b)) > 0) o.write(b, 0, k); }
     int slash = rel.lastIndexOf('/'); String sub = folder + (slash > 0 ? "/" + rel.substring(0, slash) : ""); Publisher.publish(app, tmp, "Archives", sub, rel.substring(slash + 1));
    });
    if (note.length() > 0) note.append(" · "); note.append("Extracted ").append(n).append(" files");
   } catch (IOException e) { if (note.length() > 0) note.append(" · "); note.append("Extraction failed: ").append(e.getMessage()); }
  }
  d.verified = note.toString();
  d.finalPath = Publisher.publish(app, work, d.category, "", name);
  d.state = DownloadItem.State.DONE; d.done = d.total > 0 ? d.total : d.done; finishedSinceIdle++; lastPost = d.postAction;
  Notes.done(app, d);
 }

 private void cleanup(DownloadItem d) {
  File[] fs = workDir().listFiles();
  if (fs != null) for (File f : fs) if (f.getName().startsWith(d.id)) deleteTree(f);
  if (d.kind == DownloadItem.Kind.TORRENT) TorrentEngine.forget(d);
  d.segPos = new long[0]; d.segEnd = new long[0]; d.done = 0;
 }

 static void deleteTree(File f) { File[] k = f.listFiles(); if (k != null) for (File c : k) deleteTree(c); f.delete(); }

 // ---------- bookkeeping ----------
 void saveNow() { lastSave = System.currentTimeMillis(); store.save(snapshot()); }
 void notifyChanged(boolean force) { for (Listener l : listeners) l.changed(); }

 /** Earliest future time something is due (scheduled start or schedule window opening), or 0. */
 public long nextWake() {
  long now = System.currentTimeMillis(), best = 0;
  synchronized (this) { for (DownloadItem d : items) if (d.state == DownloadItem.State.SCHEDULED && d.startAt > now && (best == 0 || d.startAt < best)) best = d.startAt; }
  if (settings.scheduleEnabled() && !windowOpen() && hasWaiting()) {
   Calendar c = Calendar.getInstance(); int mins = settings.scheduleStart();
   c.set(Calendar.HOUR_OF_DAY, mins / 60); c.set(Calendar.MINUTE, mins % 60); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
   if (c.getTimeInMillis() <= now) c.add(Calendar.DAY_OF_YEAR, 1);
   if (best == 0 || c.getTimeInMillis() < best) best = c.getTimeInMillis();
  }
  return best;
 }
 private boolean hasWaiting() { synchronized (this) { for (DownloadItem d : items) if (d.state == DownloadItem.State.QUEUED) return true; } return false; }
}
