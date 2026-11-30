package uk.community.orion.dm;

import java.io.*;
import java.util.*;

/** A remote byte source that can be read from an arbitrary offset (HTTP, FTP, SFTP). */
public interface Source {
 final class Info {
  public long total = -1;
  public boolean rangeable;
  public String name = "", mime = "", etag = "", lastModified = "", finalUrl = "", hashAlgo = "", hashValue = "";
  public List<String> mirrors = new ArrayList<>();
 }

 Info probe() throws IOException;

 /** Opens bytes [start, endInclusive]; endInclusive &lt; 0 reads to EOF. Closing the stream releases the connection. */
 InputStream open(long start, long endInclusive) throws IOException;

 String url();

 static Source forUrl(String url, Net.Ctx ctx) throws IOException {
  String u = url.toLowerCase(Locale.ROOT);
  if (u.startsWith("http://") || u.startsWith("https://")) return new HttpSource(url, ctx);
  if (u.startsWith("ftp://") || u.startsWith("ftps://")) return new FtpSource(url, ctx);
  if (u.startsWith("sftp://")) return new SftpSource(url, ctx);
  throw new IOException("Unsupported scheme");
 }
}
