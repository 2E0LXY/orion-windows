package uk.community.orion.dm;

import java.util.*;
import org.json.*;

/** One queued or finished transfer. Fully JSON serialisable so it survives process death. */
public final class DownloadItem {
 public enum State { QUEUED, SCHEDULED, RUNNING, PAUSED, VERIFYING, DONE, ERROR, CANCELLED }
 public enum Kind { HTTP, FTP, SFTP, TORRENT, HLS, DASH, UNSUPPORTED }

 public String id = UUID.randomUUID().toString();
 public String url = "", name = "download", category = "Other", mime = "", referer = "", cookie = "", userAgent = "";
 public String user = "", password = "", authToken = "";
 public String refreshPage = "", refreshRegex = "";
 public String checksumAlgo = "", checksumValue = "";
 public String postAction = "";          // NONE, EXTRACT, SCAN, OPEN, QUIT_APP
 public String variantLabel = "";        // chosen stream quality, informational
 public String audioUrl = "";            // separate audio rendition (HLS/DASH)
 public String error = "", etag = "", lastModified = "", workPath = "", finalPath = "", verified = "";
 public List<String> mirrors = new ArrayList<>();
 public Kind kind = Kind.HTTP;
 public State state = State.QUEUED;
 public long total = -1, done = 0, created = System.currentTimeMillis(), startAt = 0, speedLimit = 0;
 public int connections = 4, priority = 0;
 public boolean rangeable = true, probed = false;
 public String dashVideo = "", dashAudio = "", torrentFile = "";
 public long[] segPos = new long[0], segEnd = new long[0];
 public volatile double bytesPerSecond = 0;
 public boolean ephemeral;                // private-browsing origin: never written to disk

 public boolean isActive() { return state == State.RUNNING || state == State.VERIFYING; }
 public boolean isFinished() { return state == State.DONE || state == State.ERROR || state == State.CANCELLED; }

 public JSONObject toJson() {
  try {
   JSONObject o = new JSONObject();
   o.put("id", id).put("url", url).put("name", name).put("category", category).put("mime", mime).put("referer", referer);
   o.put("cookie", cookie).put("ua", userAgent).put("user", user).put("password", password).put("token", authToken);
   o.put("refreshPage", refreshPage).put("refreshRegex", refreshRegex);
   o.put("ckAlgo", checksumAlgo).put("ckValue", checksumValue).put("post", postAction).put("variant", variantLabel);
   o.put("audio", audioUrl).put("error", error).put("etag", etag).put("lm", lastModified).put("work", workPath).put("final", finalPath);
   o.put("verified", verified).put("mirrors", new JSONArray(mirrors)).put("kind", kind.name()).put("state", state.name());
   o.put("total", total).put("done", done).put("created", created).put("startAt", startAt).put("limit", speedLimit);
   o.put("conn", connections).put("prio", priority).put("range", rangeable).put("probed", probed);
   o.put("dashV", dashVideo).put("dashA", dashAudio).put("tfile", torrentFile);
   JSONArray p = new JSONArray(), e = new JSONArray();
   for (long v : segPos) p.put(v);
   for (long v : segEnd) e.put(v);
   o.put("segPos", p).put("segEnd", e);
   return o;
  } catch (JSONException x) { throw new IllegalStateException(x); }
 }

 public static DownloadItem fromJson(JSONObject o) {
  DownloadItem d = new DownloadItem();
  d.id = o.optString("id", d.id); d.url = o.optString("url"); d.name = o.optString("name", "download");
  d.category = o.optString("category", "Other"); d.mime = o.optString("mime"); d.referer = o.optString("referer");
  d.cookie = o.optString("cookie"); d.userAgent = o.optString("ua"); d.user = o.optString("user");
  d.password = o.optString("password"); d.authToken = o.optString("token");
  d.refreshPage = o.optString("refreshPage"); d.refreshRegex = o.optString("refreshRegex");
  d.checksumAlgo = o.optString("ckAlgo"); d.checksumValue = o.optString("ckValue");
  d.postAction = o.optString("post"); d.variantLabel = o.optString("variant"); d.audioUrl = o.optString("audio");
  d.error = o.optString("error"); d.etag = o.optString("etag"); d.lastModified = o.optString("lm");
  d.workPath = o.optString("work"); d.finalPath = o.optString("final"); d.verified = o.optString("verified");
  JSONArray m = o.optJSONArray("mirrors");
  if (m != null) for (int i = 0; i < m.length(); i++) d.mirrors.add(m.optString(i));
  try { d.kind = Kind.valueOf(o.optString("kind", "HTTP")); } catch (Exception ignored) { }
  try { d.state = State.valueOf(o.optString("state", "QUEUED")); } catch (Exception ignored) { }
  d.total = o.optLong("total", -1); d.done = o.optLong("done"); d.created = o.optLong("created");
  d.startAt = o.optLong("startAt"); d.speedLimit = o.optLong("limit"); d.connections = o.optInt("conn", 4);
  d.priority = o.optInt("prio"); d.rangeable = o.optBoolean("range", true); d.probed = o.optBoolean("probed");
  d.dashVideo = o.optString("dashV"); d.dashAudio = o.optString("dashA"); d.torrentFile = o.optString("tfile");
  JSONArray p = o.optJSONArray("segPos"), e = o.optJSONArray("segEnd");
  if (p != null && e != null && p.length() == e.length()) {
   d.segPos = new long[p.length()]; d.segEnd = new long[e.length()];
   for (int i = 0; i < p.length(); i++) { d.segPos[i] = p.optLong(i); d.segEnd[i] = e.optLong(i); }
  }
  // A process that died mid-transfer left it RUNNING; treat it as resumable.
  if (d.state == State.RUNNING || d.state == State.VERIFYING) d.state = State.PAUSED;
  return d;
 }
}
