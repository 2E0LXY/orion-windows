package uk.community.orion.dm;

import java.net.*;
import java.util.*;
import java.util.regex.*;

/** Extracts downloadable links from HTML/text and filters them by extension and regex. */
public final class Grabber {
 public static final class Link {
  public final String url, text, ext;
  Link(String u, String t) { url = u; text = t; ext = Categoriser.ext(Net.nameFromUrl(u)); }
  public String name() { String n = Net.nameFromUrl(url); return n.isEmpty() ? url : n; }
 }

 public static final class Filter {
  public Set<String> extensions = new HashSet<>();   // empty = any
  public Pattern include, exclude;
  public boolean sameHostOnly; public String host = "";
  public boolean schemesWeDownload = true;

  public static Filter of(String exts, String includeRegex, String excludeRegex) {
   Filter f = new Filter();
   if (exts != null) for (String e : exts.split("[,;\\s]+")) { e = e.trim().toLowerCase(Locale.ROOT).replaceFirst("^\\.", ""); if (!e.isEmpty()) f.extensions.add(e); }
   try { if (includeRegex != null && !includeRegex.isEmpty()) f.include = Pattern.compile(includeRegex, Pattern.CASE_INSENSITIVE); } catch (PatternSyntaxException e) { throw new IllegalArgumentException("Invalid include pattern: " + e.getDescription()); }
   try { if (excludeRegex != null && !excludeRegex.isEmpty()) f.exclude = Pattern.compile(excludeRegex, Pattern.CASE_INSENSITIVE); } catch (PatternSyntaxException e) { throw new IllegalArgumentException("Invalid exclude pattern: " + e.getDescription()); }
   return f;
  }

  public boolean accepts(Link l) {
   if (!extensions.isEmpty() && !extensions.contains(l.ext)) return false;
   if (include != null && !include.matcher(l.url).find()) return false;
   if (exclude != null && exclude.matcher(l.url).find()) return false;
   if (sameHostOnly && !host.isEmpty()) { try { if (!new URL(l.url).getHost().equalsIgnoreCase(host)) return false; } catch (MalformedURLException e) { return false; } }
   return true;
  }
 }

 private static final Pattern ATTR = Pattern.compile("(?:href|src|data-src|data-href|data-url|poster)\\s*=\\s*(?:\"([^\"]+)\"|'([^']+)'|([^\\s>]+))", Pattern.CASE_INSENSITIVE);
 private static final Pattern ANCHOR = Pattern.compile("<a\\b[^>]*?href\\s*=\\s*(?:\"([^\"]+)\"|'([^']+)')[^>]*>(.*?)</a>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
 private static final Pattern BASE = Pattern.compile("<base\\b[^>]*?href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
 private static final Pattern ABS = Pattern.compile("(?:https?|ftp|sftp)://[^\\s\"'<>\\\\)]+", Pattern.CASE_INSENSITIVE);
 private static final Pattern MAGNET = Pattern.compile("magnet:\\?[^\\s\"'<>]+", Pattern.CASE_INSENSITIVE);

 /** Every distinct link in the page, resolved against the page (or &lt;base&gt;) URL. */
 public static List<Link> extract(String html, String pageUrl) {
  LinkedHashMap<String, Link> out = new LinkedHashMap<>();
  URL base; try { base = new URL(pageUrl); } catch (MalformedURLException e) { return new ArrayList<>(); }
  Matcher bm = BASE.matcher(html); if (bm.find()) { try { base = new URL(base, bm.group(1)); } catch (MalformedURLException ignored) { } }
  Matcher am = ANCHOR.matcher(html);
  while (am.find()) add(out, base, firstNonNull(am.group(1), am.group(2)), strip(am.group(3)));
  Matcher m = ATTR.matcher(html);
  while (m.find()) add(out, base, firstNonNull(m.group(1), m.group(2), m.group(3)), "");
  Matcher abs = ABS.matcher(html);
  while (abs.find()) add(out, base, abs.group().replaceAll("[.,;]+$", ""), "");
  Matcher mg = MAGNET.matcher(html);
  while (mg.find()) { String u = mg.group().replace("&amp;", "&"); out.putIfAbsent(u, new Link(u, "magnet")); }
  return new ArrayList<>(out.values());
 }

 public static List<Link> filter(List<Link> in, Filter f) {
  List<Link> r = new ArrayList<>();
  for (Link l : in) if (f.accepts(l)) r.add(l);
  return r;
 }

 private static void add(Map<String, Link> out, URL base, String raw, String text) {
  if (raw == null) return;
  raw = raw.trim().replace("&amp;", "&");
  if (raw.isEmpty() || raw.startsWith("#") || raw.regionMatches(true, 0, "javascript:", 0, 11) || raw.regionMatches(true, 0, "mailto:", 0, 7) || raw.regionMatches(true, 0, "data:", 0, 5)) return;
  if (raw.regionMatches(true, 0, "magnet:", 0, 7)) { out.putIfAbsent(raw, new Link(raw, text)); return; }
  try {
   URL u = new URL(base, raw);
   String s = u.getProtocol().toLowerCase(Locale.ROOT);
   if (!s.equals("http") && !s.equals("https") && !s.equals("ftp") && !s.equals("sftp")) return;
   String str = new URI(u.getProtocol(), u.getUserInfo(), u.getHost(), u.getPort(), u.getPath(), u.getQuery(), null).toString();
   Link existing = out.get(str);
   if (existing == null || (existing.text.isEmpty() && !text.isEmpty())) out.put(str, new Link(str, text));
  } catch (MalformedURLException | URISyntaxException ignored) { }
 }

 private static String firstNonNull(String... v) { for (String s : v) if (s != null) return s; return null; }
 private static String strip(String s) { return s == null ? "" : s.replaceAll("<[^>]*>", "").replaceAll("\\s+", " ").trim(); }
}
