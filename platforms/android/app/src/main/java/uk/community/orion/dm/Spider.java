package uk.community.orion.dm;

import java.net.URL;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Breadth-first site crawler that collects downloadable links matching a filter. */
public final class Spider {
 public interface Progress { void update(int pagesVisited, int found, String current); }

 public int maxDepth = 2, maxPages = 150, delayMs = 200;
 public boolean sameHostOnly = true, respectRobots = true;
 public final AtomicBoolean cancel = new AtomicBoolean();

 private static final Set<String> PAGE_EXT = new HashSet<>(Arrays.asList("", "html", "htm", "php", "asp", "aspx", "jsp", "shtml", "xhtml"));

 /** Same host as start, depth-limited. Returns files accepted by filter (pages are followed, not returned). */
 public List<Grabber.Link> crawl(String start, Grabber.Filter filter, Net.Ctx ctx, Progress progress) throws java.io.IOException {
  String host = new URL(start).getHost();
  Set<String> seen = new HashSet<>(); LinkedHashMap<String, Grabber.Link> found = new LinkedHashMap<>();
  Deque<String[]> queue = new ArrayDeque<>(); queue.add(new String[]{start, "0"}); seen.add(start);
  List<String> disallow = respectRobots ? robots(start, ctx) : new ArrayList<>();
  int pages = 0;
  while (!queue.isEmpty() && pages < maxPages && !cancel.get()) {
   String[] cur = queue.poll(); int depth = Integer.parseInt(cur[1]);
   String html;
   try { html = Net.readText(cur[0], ctx, 2 << 20); } catch (java.io.IOException e) { continue; }
   pages++;
   for (Grabber.Link l : Grabber.extract(html, cur[0])) {
    if (filter.accepts(l)) found.putIfAbsent(l.url, l);
    boolean page = PAGE_EXT.contains(l.ext) && Net.isHttp(l.url) && !l.url.startsWith("magnet:");
    if (page && depth < maxDepth && !seen.contains(l.url)) {
     try {
      URL u = new URL(l.url);
      if (sameHostOnly && !u.getHost().equalsIgnoreCase(host)) continue;
      if (blocked(disallow, u.getPath())) continue;
      seen.add(l.url); queue.add(new String[]{l.url, String.valueOf(depth + 1)});
     } catch (java.net.MalformedURLException ignored) { }
    }
   }
   if (progress != null) progress.update(pages, found.size(), cur[0]);
   try { Thread.sleep(delayMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
  }
  return new ArrayList<>(found.values());
 }

 static boolean blocked(List<String> disallow, String path) {
  for (String d : disallow) if (!d.isEmpty() && path.startsWith(d)) return true;
  return false;
 }

 /** Disallow rules from the "User-agent: *" group. */
 static List<String> robots(String start, Net.Ctx ctx) {
  List<String> out = new ArrayList<>();
  try {
   URL u = new URL(start);
   String txt = Net.readText(new URL(u, "/robots.txt").toString(), ctx, 256 * 1024);
   boolean star = false;
   for (String line : txt.split("\\r?\\n")) {
    line = line.replaceAll("#.*", "").trim();
    int c = line.indexOf(':'); if (c < 0) continue;
    String k = line.substring(0, c).trim().toLowerCase(Locale.ROOT), v = line.substring(c + 1).trim();
    if (k.equals("user-agent")) star = v.equals("*");
    else if (k.equals("disallow") && star) out.add(v);
   }
  } catch (Exception ignored) { }
  return out;
 }
}
