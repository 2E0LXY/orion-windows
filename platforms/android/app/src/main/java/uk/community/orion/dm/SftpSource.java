package uk.community.orion.dm;

import com.jcraft.jsch.*;
import java.io.*;
import java.net.*;

/** SFTP over SSH (JSch). Host keys are pinned on first use (TOFU) in a known_hosts file under the app's private storage. */
public final class SftpSource implements Source {
 public static volatile File knownHosts;
 private final String url, host, path, user, pass; private final int port;

 public SftpSource(String url, Net.Ctx ctx) throws IOException {
  this.url = url;
  URI u; try { u = new URI(url); } catch (URISyntaxException e) { throw new IOException("Bad SFTP address"); }
  host = u.getHost(); port = u.getPort() > 0 ? u.getPort() : 22;
  path = URLDecoder.decode(u.getRawPath() == null ? "/" : u.getRawPath(), "UTF-8");
  String us = "", pw = "";
  if (u.getRawUserInfo() != null) { String[] a = u.getRawUserInfo().split(":", 2); us = URLDecoder.decode(a[0], "UTF-8"); if (a.length > 1) pw = URLDecoder.decode(a[1], "UTF-8"); }
  if (ctx != null && !ctx.user.isEmpty()) { us = ctx.user; pw = ctx.password; }
  user = us; pass = pw;
  if (host == null || user.isEmpty()) throw new IOException("SFTP needs a user name: sftp://user:password@host/path");
 }
 @Override public String url() { return url; }

 private Session connect() throws IOException {
  try {
   JSch j = new JSch();
   File kh = knownHosts;
   if (kh != null) { if (!kh.exists()) kh.createNewFile(); j.setKnownHosts(kh.getAbsolutePath()); }
   Session s = j.getSession(user, host, port);
   s.setPassword(pass);
   s.setConfig("StrictHostKeyChecking", "ask");   // ask => UserInfo decides; we accept new hosts, JSch rejects CHANGED keys
   s.setUserInfo(new UserInfo() {
    public String getPassphrase() { return null; } public String getPassword() { return pass; }
    public boolean promptPassword(String m) { return true; } public boolean promptPassphrase(String m) { return false; }
    public boolean promptYesNo(String m) { return m != null && m.contains("authenticity"); } // first contact only; changed keys use a different prompt
    public void showMessage(String m) { }
   });
   if (NetConfig.proxy.type() == java.net.Proxy.Type.SOCKS) {
    InetSocketAddress a = (InetSocketAddress) NetConfig.proxy.address();
    s.setProxy(new ProxySOCKS5(a.getHostString(), a.getPort()));
   }
   s.connect(15000);
   return s;
  } catch (JSchException e) { throw new IOException("SFTP: " + e.getMessage(), e); }
 }

 @Override public Info probe() throws IOException {
  Session s = connect();
  try {
   ChannelSftp c = (ChannelSftp) s.openChannel("sftp"); c.connect(15000);
   Info i = new Info(); i.total = c.stat(path).getSize(); i.rangeable = true; i.finalUrl = url; i.name = Net.nameFromUrl(url);
   c.disconnect(); return i;
  } catch (JSchException | SftpException e) { throw new IOException("SFTP: " + e.getMessage(), e); }
  finally { s.disconnect(); }
 }

 @Override public InputStream open(long start, long end) throws IOException {
  final Session s = connect();
  try {
   final ChannelSftp c = (ChannelSftp) s.openChannel("sftp"); c.connect(15000);
   final InputStream raw = c.get(path, null, start);
   final long limit = end >= 0 ? end - start + 1 : Long.MAX_VALUE;
   return new InputStream() {
    long left = limit;
    @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff; }
    @Override public int read(byte[] b, int o, int l) throws IOException {
     if (left <= 0) return -1;
     int n = raw.read(b, o, (int) Math.min(l, left)); if (n > 0) left -= n; return n;
    }
    @Override public void close() { try { raw.close(); } catch (IOException ignored) { } c.disconnect(); s.disconnect(); }
   };
  } catch (JSchException | SftpException e) { s.disconnect(); throw new IOException("SFTP: " + e.getMessage(), e); }
 }
}
