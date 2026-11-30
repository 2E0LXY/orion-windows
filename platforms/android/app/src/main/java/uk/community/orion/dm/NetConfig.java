package uk.community.orion.dm;

import java.net.*;

/** Process-wide proxy and credential configuration for download traffic. */
public final class NetConfig {
 public static volatile Proxy proxy = Proxy.NO_PROXY;
 public static volatile String proxyUser = "", proxyPass = "";
 public static volatile boolean installed;

 /** type: NONE, HTTP, SOCKS. */
 public static synchronized void configure(String type, String host, int port, String user, String pass) {
  if (type == null || type.equals("NONE") || host == null || host.isEmpty() || port <= 0) {
   proxy = Proxy.NO_PROXY;
  } else {
   proxy = new Proxy(type.equals("SOCKS") ? Proxy.Type.SOCKS : Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port));
  }
  proxyUser = user == null ? "" : user; proxyPass = pass == null ? "" : pass;
  if (!installed) {
   installed = true;
   Authenticator.setDefault(new Authenticator() {
    @Override protected PasswordAuthentication getPasswordAuthentication() {
     if (getRequestorType() == RequestorType.PROXY && !proxyUser.isEmpty())
      return new PasswordAuthentication(proxyUser, proxyPass.toCharArray());
     return null;
    }
   });
  }
 }
}
