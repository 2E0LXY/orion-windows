package uk.community.orion;

import java.net.URI;
import java.util.*;

/** Pure URL/CSS logic for the Shields settings (JVM-testable, no Android types). */
final class Shields {
 private static final Set<String> TRACKING_EXACT=new HashSet<>(Arrays.asList(
  "fbclid","gclid","gclsrc","dclid","gbraid","wbraid","msclkid","yclid","igshid","mc_eid","mc_cid","_hsenc","_hsmi","vero_id","oly_enc_id","oly_anon_id","twclid","ttclid","li_fat_id","s_cid","ref_src","ref_url","spm","mkt_tok","ck_subscriber_id"));

 /** Removes well-known click/tracking parameters. Returns the input unchanged when nothing matches or on any parse problem. */
 static String stripTracking(String url){
  try{
   URI u=new URI(url);String q=u.getRawQuery();
   if(q==null||q.isEmpty()||!("http".equalsIgnoreCase(u.getScheme())||"https".equalsIgnoreCase(u.getScheme())))return url;
   StringBuilder keep=new StringBuilder();boolean removed=false;
   for(String part:q.split("&")){
    String name=part;int eq=part.indexOf('=');if(eq>=0)name=part.substring(0,eq);
    String n=name.toLowerCase(Locale.ROOT);
    if(n.startsWith("utm_")||TRACKING_EXACT.contains(n)){removed=true;continue;}
    if(keep.length()>0)keep.append('&');keep.append(part);
   }
   if(!removed)return url;
   String base=url;int qi=base.indexOf('?');base=base.substring(0,qi);
   String frag=u.getRawFragment();
   return base+(keep.length()>0?"?"+keep:"")+(frag!=null?"#"+frag:"");
  }catch(Exception e){return url;}
 }

 /** Rewrites obvious AMP URLs to the canonical page. Conservative: only well-known patterns. */
 static String deAmp(String url){
  try{
   URI u=new URI(url);String h=u.getHost();if(h==null)return url;
   String host=h.toLowerCase(Locale.ROOT);String path=u.getRawPath()==null?"":u.getRawPath();
   // https://www.google.com/amp/s/example.com/page  ->  https://example.com/page
   if((host.equals("www.google.com")||host.equals("google.com"))&&path.startsWith("/amp/s/")){
    String rest=path.substring(7);return "https://"+rest+(u.getRawQuery()!=null?"?"+u.getRawQuery():"");
   }
   // https://amp.example.com/x -> https://www.example.com/x is not safe to guess; only strip trailing /amp and ?amp=1
   String q=u.getRawQuery();String newPath=path;boolean changed=false;
   if(newPath.endsWith("/amp/")){newPath=newPath.substring(0,newPath.length()-4);changed=true;}
   else if(newPath.endsWith("/amp")){newPath=newPath.substring(0,newPath.length()-4);if(newPath.isEmpty())newPath="/";changed=true;}
   if(q!=null){
    StringBuilder keep=new StringBuilder();
    for(String p:q.split("&")){String n=p.toLowerCase(Locale.ROOT);if(n.equals("amp")||n.equals("amp=1")||n.equals("amp=true")||n.equals("outputtype=amp")){changed=true;continue;}if(keep.length()>0)keep.append('&');keep.append(p);}
    q=keep.length()>0?keep.toString():null;
   }
   if(!changed)return url;
   return u.getScheme()+"://"+u.getRawAuthority()+newPath+(q!=null?"?"+q:"")+(u.getRawFragment()!=null?"#"+u.getRawFragment():"");
  }catch(Exception e){return url;}
 }

 static String upgradeHttps(String url){
  if(url!=null&&url.regionMatches(true,0,"http://",0,7))return "https://"+url.substring(7);
  return url;
 }

 static boolean isYouTube(String host){
  if(host==null)return false;String h=host.toLowerCase(Locale.ROOT);
  return h.equals("youtube.com")||h.endsWith(".youtube.com");
 }

 /** CSS for the enabled YouTube options (selectors are best-effort; YouTube changes its markup). */
 static String youtubeCss(boolean shorts,boolean playables,boolean recommended,boolean distracting,boolean thumbnails){
  StringBuilder c=new StringBuilder();
  if(shorts)c.append("ytd-reel-shelf-renderer,ytm-reel-shelf-renderer,ytd-rich-shelf-renderer[is-shorts],ytm-shorts-lockup-view-model,ytm-shorts-lockup-view-model-v2,a[href^='/shorts'],ytd-guide-entry-renderer:has(a[href^='/shorts']),ytm-pivot-bar-item-renderer:has(a[href^='/shorts']){display:none!important}");
  if(playables)c.append("ytd-rich-section-renderer:has(ytd-rich-shelf-renderer[is-playables]),ytm-rich-section-renderer:has([aria-label*='Playables']){display:none!important}");
  if(recommended)c.append(".ytp-ce-element,.ytp-endscreen-content,.ytp-suggested-action,.ytp-videowall-still,ytd-watch-next-secondary-results-renderer,ytm-item-section-renderer[section-identifier='related-items']{display:none!important}");
  if(distracting)c.append("ytd-masthead #buttons ytd-button-renderer,ytd-comments,ytm-comments-entry-point-header-renderer,#comments,ytd-menu-renderer.ytd-watch-metadata,ytd-video-owner-renderer #sponsor-button{display:none!important}");
  if(thumbnails)c.append("ytd-thumbnail img,ytd-thumbnail yt-image,yt-thumbnail-view-model img,ytm-media-item .media-item-thumbnail-container img{visibility:hidden!important}");
  return c.toString();
 }

 /** JS that installs (or replaces) one style element holding the css. */
 static String injectCssScript(String css){
  String esc=css.replace("\\","\\\\").replace("'","\\'");
  return "(function(){var s=document.getElementById('orion-shields-css');if(!s){s=document.createElement('style');s.id='orion-shields-css';(document.head||document.documentElement).appendChild(s);}s.textContent='"+esc+"';})();";
 }
}
