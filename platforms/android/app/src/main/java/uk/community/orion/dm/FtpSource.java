package uk.community.orion.dm;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;
import javax.net.ssl.*;

/** Minimal passive-mode FTP client with REST resume; ftps:// uses implicit-less explicit TLS (AUTH TLS). */
public final class FtpSource implements Source {
 private final String url, host, path, user, pass; private final int port; private final boolean tls;

 public FtpSource(String url, Net.Ctx ctx) throws IOException {
  this.url = url;
  URI u; try { u = new URI(url); } catch (URISyntaxException e) { throw new IOException("Bad FTP address"); }
  tls = "ftps".equalsIgnoreCase(u.getScheme());
  host = u.getHost(); port = u.getPort() > 0 ? u.getPort() : 21;
  String p = u.getRawPath() == null ? "/" : URLDecoder.decode(u.getRawPath(), "UTF-8");
  path = p.isEmpty() ? "/" : p;
  String ui = u.getRawUserInfo(); String us = "anonymous", pw = "orionx@localhost";
  if (ui != null) { String[] a = ui.split(":", 2); us = URLDecoder.decode(a[0], "UTF-8"); if (a.length > 1) pw = URLDecoder.decode(a[1], "UTF-8"); }
  if (ctx != null && !ctx.user.isEmpty()) { us = ctx.user; pw = ctx.password; }
  user = us; pass = pw;
  if (host == null) throw new IOException("Bad FTP address");
 }
 @Override public String url() { return url; }

 private final class Session implements Closeable {
  Socket ctl; BufferedReader in; OutputStream out; Socket data;
  Session() throws IOException {
   ctl = new Socket(NetConfig.proxy.type() == Proxy.Type.SOCKS ? NetConfig.proxy : Proxy.NO_PROXY);
   ctl.connect(new InetSocketAddress(host, port), 15000); ctl.setSoTimeout(30000);
   bind();
   expect(reply(), 2);
   if (tls) {
    send("AUTH TLS"); expect(reply(), 2);
    SSLSocket s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(ctl, host, port, true);
    s.startHandshake(); ctl = s; bind();
    send("PBSZ 0"); expect(reply(), 2); send("PROT P"); expect(reply(), 2);
   }
   send("USER " + user); String r = reply();
   if (r.startsWith("331")) { send("PASS " + pass); r = reply(); }
   expect(r, 2);
   send("TYPE I"); expect(reply(), 2);
  }
  void bind() throws IOException {
   in = new BufferedReader(new InputStreamReader(ctl.getInputStream(), StandardCharsets.UTF_8)); out = ctl.getOutputStream();
  }
  void send(String c) throws IOException { out.write((c + "\r\n").getBytes(StandardCharsets.UTF_8)); out.flush(); }
  String reply() throws IOException {
   String l = in.readLine(); if (l == null) throw new IOException("FTP connection closed");
   if (l.length() >= 4 && l.charAt(3) == '-') {
    String code = l.substring(0, 3);
    while (true) { String n = in.readLine(); if (n == null) throw new IOException("FTP connection closed"); if (n.startsWith(code + " ")) { l = n; break; } }
   }
   return l;
  }
  void expect(String r, int cls) throws IOException { if (r.length() < 3 || r.charAt(0) != (char) ('0' + cls)) throw new IOException("FTP: " + r); }
  Socket passive() throws IOException {
   send("EPSV"); String r = reply(); int p = -1;
   if (r.startsWith("229")) { Matcher m = Pattern.compile("\\|\\|\\|(\\d+)\\|").matcher(r); if (m.find()) p = Integer.parseInt(m.group(1)); }
   String addr = host;
   if (p < 0) {
    send("PASV"); r = reply(); expect(r, 2);
    Matcher m = Pattern.compile("(\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)").matcher(r);
    if (!m.find()) throw new IOException("FTP: bad PASV reply");
    p = Integer.parseInt(m.group(5)) * 256 + Integer.parseInt(m.group(6));
    addr = host; // ignore advertised address: avoids NAT/SSRF redirects to other hosts
   }
   Socket s = new Socket(NetConfig.proxy.type() == Proxy.Type.SOCKS ? NetConfig.proxy : Proxy.NO_PROXY);
   s.connect(new InetSocketAddress(addr, p), 15000); s.setSoTimeout(30000);
   if (tls) { SSLSocket t = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(s, host, p, true); t.startHandshake(); return t; }
   return s;
  }
  @Override public void close() { try { if (data != null) data.close(); } catch (IOException ignored) { } try { if (ctl != null) ctl.close(); } catch (IOException ignored) { } }
 }

 @Override public Info probe() throws IOException {
  Info i = new Info();
  try (Session s = new Session()) {
   s.send("SIZE " + path); String r = s.reply();
   if (r.startsWith("213")) i.total = Long.parseLong(r.substring(4).trim());
   s.send("REST 1"); String rr = s.reply(); i.rangeable = rr.startsWith("350");
   s.send("REST 0"); s.reply();
   s.send("QUIT");
  }
  i.finalUrl = url; i.name = Net.nameFromUrl(url);
  return i;
 }

 @Override public InputStream open(long start, long end) throws IOException {
  final Session s = new Session();
  try {
   Socket d = s.passive(); s.data = d;
   if (start > 0) { s.send("REST " + start); s.expect(s.reply(), 3); }
   s.send("RETR " + path); String r = s.reply();
   if (!r.startsWith("150") && !r.startsWith("125")) throw new IOException("FTP: " + r);
   final long limit = end >= 0 ? end - start + 1 : Long.MAX_VALUE;
   final InputStream raw = d.getInputStream();
   return new InputStream() {
    long left = limit;
    @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff; }
    @Override public int read(byte[] b, int o, int l) throws IOException {
     if (left <= 0) return -1;
     int n = raw.read(b, o, (int) Math.min(l, left)); if (n > 0) left -= n; return n;
    }
    @Override public void close() { s.close(); }
   };
  } catch (IOException e) { s.close(); throw e; }
 }
}
