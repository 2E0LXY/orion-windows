package uk.community.orion.dm;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.xml.parsers.*;
import org.w3c.dom.*;

/** Parses Metalink v3 (.metalink) and v4 (.meta4) into mirror lists and checksums. */
public final class Metalink {
 public static final class FileEntry {
  public String name = "", hashAlgo = "", hashValue = "", torrent = "";
  public long size = -1;
  public List<String> urls = new ArrayList<>();
 }

 public static boolean looksLikeMetalink(String url, String mime) {
  String u = url.toLowerCase(Locale.ROOT); int q = u.indexOf('?'); if (q >= 0) u = u.substring(0, q);
  return u.endsWith(".metalink") || u.endsWith(".meta4") || (mime != null && mime.toLowerCase(Locale.ROOT).contains("metalink"));
 }

 public static List<FileEntry> parse(String xml) throws IOException {
  String head = xml.length() > 4096 ? xml.substring(0, 4096) : xml;
  if (head.contains("<!DOCTYPE") || head.contains("<!ENTITY") || xml.contains("<!ENTITY")) throw new IOException("Metalink with DTD/entities rejected");
  try {
   DocumentBuilderFactory f = DocumentBuilderFactory.newInstance(); f.setNamespaceAware(false);
   Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
   NodeList files = doc.getElementsByTagName("file");
   List<FileEntry> out = new ArrayList<>();
   for (int i = 0; i < files.getLength(); i++) {
    Element fe = (Element) files.item(i); FileEntry e = new FileEntry();
    e.name = Categoriser.safeName(fe.getAttribute("name"));
    String size = text(fe, "size"); if (!size.isEmpty()) try { e.size = Long.parseLong(size.trim()); } catch (NumberFormatException ignored) { }
    NodeList hs = fe.getElementsByTagName("hash");
    String bestRank = "";
    for (int h = 0; h < hs.getLength(); h++) {
     Element he = (Element) hs.item(h); String algo = Checksum.javaName(he.getAttribute("type"));
     if (algo == null) continue;
     // prefer the strongest supported hash
     if (e.hashAlgo.isEmpty() || rank(algo) > rank(e.hashAlgo)) { e.hashAlgo = algo; e.hashValue = he.getTextContent().trim(); }
    }
    List<Object[]> ranked = new ArrayList<>();
    NodeList us = fe.getElementsByTagName("url");
    for (int u = 0; u < us.getLength(); u++) {
     Element ue = (Element) us.item(u); String val = ue.getTextContent().trim();
     String lv = val.toLowerCase(Locale.ROOT);
     if (!(lv.startsWith("http://") || lv.startsWith("https://") || lv.startsWith("ftp://") || lv.startsWith("sftp://"))) continue;
     int prio = 50;   // v4: priority 1 (best) .. 999; v3: preference 100 (best) .. 0
     if (ue.hasAttribute("priority")) try { prio = Integer.parseInt(ue.getAttribute("priority")); } catch (NumberFormatException ignored) { }
     else if (ue.hasAttribute("preference")) try { prio = 101 - Integer.parseInt(ue.getAttribute("preference")); } catch (NumberFormatException ignored) { }
     ranked.add(new Object[]{prio, val});
    }
    Collections.sort(ranked, (a, b) -> Integer.compare((Integer) a[0], (Integer) b[0]));
    for (Object[] r : ranked) if (!e.urls.contains(r[1])) e.urls.add((String) r[1]);
    NodeList ms = fe.getElementsByTagName("metaurl");
    for (int m = 0; m < ms.getLength(); m++) { Element me = (Element) ms.item(m); if ("torrent".equalsIgnoreCase(me.getAttribute("mediatype"))) e.torrent = me.getTextContent().trim(); }
    if (!e.urls.isEmpty() || !e.torrent.isEmpty()) out.add(e);
   }
   return out;
  } catch (IOException e) { throw e; }
  catch (Exception e) { throw new IOException("Invalid metalink: " + e.getMessage()); }
 }

 private static int rank(String a) { return a.equals("SHA-256") ? 3 : a.equals("SHA-1") ? 2 : 1; }
 private static String text(Element e, String tag) { NodeList n = e.getElementsByTagName(tag); return n.getLength() == 0 ? "" : n.item(0).getTextContent(); }

 /** Applies the first entry's mirrors/hash to the item. */
 public static void apply(FileEntry e, DownloadItem d) {
  if (e.urls.isEmpty()) return;
  d.url = e.urls.get(0); d.mirrors = new ArrayList<>(e.urls.subList(1, e.urls.size()));
  if (!e.name.isEmpty()) d.name = e.name;
  if (!e.hashValue.isEmpty()) { d.checksumAlgo = e.hashAlgo; d.checksumValue = e.hashValue; }
 }
}
