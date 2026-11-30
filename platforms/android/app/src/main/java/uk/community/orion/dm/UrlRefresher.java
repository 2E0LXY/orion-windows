package uk.community.orion.dm;

import java.util.*;
import java.util.regex.*;

/** Re-discovers a fresh download link from the page it originally came from. */
public final class UrlRefresher {
 /** Returns a new URL for the same file, or null. Pure function of the page content for easy testing. */
 public static String pick(DownloadItem d, List<Grabber.Link> links) {
  Pattern rx = null;
  try { if (d.refreshRegex != null && !d.refreshRegex.isEmpty()) rx = Pattern.compile(d.refreshRegex, Pattern.CASE_INSENSITIVE); } catch (PatternSyntaxException ignored) { }
  String want = d.name.toLowerCase(Locale.ROOT);
  for (Grabber.Link l : links) if (rx != null && rx.matcher(l.url).find()) return l.url;
  for (Grabber.Link l : links) if (l.name().toLowerCase(Locale.ROOT).equals(want)) return l.url;
  return null;
 }

 public static String refresh(DownloadItem d) {
  if (d.refreshPage == null || d.refreshPage.isEmpty()) return null;
  try {
   Net.Ctx c = new Net.Ctx(d);
   String html = Net.readText(d.refreshPage, c, 4 << 20);
   return pick(d, Grabber.extract(html, d.refreshPage));
  } catch (Exception e) { return null; }
 }
}
