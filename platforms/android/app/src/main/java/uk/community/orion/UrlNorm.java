package uk.community.orion;

import java.net.URI;
import java.util.Locale;

/** URL identity for duplicate-tab detection. Pure Java. */
final class UrlNorm {
 private UrlNorm(){}
 /**
  * scheme://host[:port]/path?query with: scheme and host lower-cased, default port, fragment and user info removed,
  * trailing slashes trimmed, tracking parameters removed (same list as the Shields setting). Null for non-web or unparsable input.
  */
 static String normalise(String url){
  if(url==null)return null;
  String s=url.trim();if(s.isEmpty())return null;
  try{
   URI u=new URI(Shields.stripTracking(s));
   String scheme=u.getScheme()==null?null:u.getScheme().toLowerCase(Locale.ROOT);
   if(!"http".equals(scheme)&&!"https".equals(scheme))return null;
   String host=u.getHost();if(host==null)return null;host=host.toLowerCase(Locale.ROOT);
   int port=u.getPort();if((port==80&&"http".equals(scheme))||(port==443&&"https".equals(scheme)))port=-1;
   String path=u.getRawPath()==null?"":u.getRawPath();
   int end=path.length();while(end>0&&path.charAt(end-1)=='/')end--;path=path.substring(0,end);
   String q=u.getRawQuery();
   return scheme+"://"+host+(port>=0?":"+port:"")+path+(q!=null&&!q.isEmpty()?"?"+q:"");
  }catch(Exception e){return null;}
 }
 static boolean same(String a,String b){String x=normalise(a);return x!=null&&x.equals(normalise(b));}
}
