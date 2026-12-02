package uk.community.orion;

import java.net.URI;
import java.util.*;
import org.json.*;

/** Saved page zoom per site (percent). Pure Java; MainActivity stores the JSON in preferences. */
final class SiteZoom {
 private SiteZoom(){}
 static final int MIN=50,MAX=300,STEP=10,DEFAULT=100,MAX_SITES=500;

 /** Lower-case host without a leading "www.", or null for anything that is not a web address. */
 static String hostKey(String url){
  if(url==null)return null;
  try{
   URI u=new URI(url.trim());String s=u.getScheme();
   if(s==null||!(s.equalsIgnoreCase("http")||s.equalsIgnoreCase("https")))return null;
   String h=u.getHost();if(h==null||h.isEmpty())return null;
   h=h.toLowerCase(Locale.ROOT);return h.startsWith("www.")&&h.length()>4?h.substring(4):h;
  }catch(Exception e){return null;}
 }
 static int clamp(int pct){return Math.max(MIN,Math.min(MAX,pct));}
 /** Snaps to the slider step (10 %). */
 static int snap(int pct){return clamp(Math.round(pct/(float)STEP)*STEP);}

 /** Never throws: bad JSON gives an empty map, bad entries are skipped, values are clamped, at most MAX_SITES kept. */
 static Map<String,Integer> parse(String json){
  Map<String,Integer> out=new TreeMap<>();
  if(json==null||json.isEmpty())return out;
  try{
   JSONObject o=new JSONObject(json);
   for(Iterator<String> it=o.keys();it.hasNext()&&out.size()<MAX_SITES;){
    String k=it.next();Object v=o.opt(k);
    if(k==null||k.isEmpty()||!(v instanceof Number))continue;
    out.put(k.toLowerCase(Locale.ROOT),clamp(((Number)v).intValue()));
   }
  }catch(Exception e){out.clear();}
  return out;
 }
 static String toJson(Map<String,Integer> zooms){
  JSONObject o=new JSONObject();
  try{for(Map.Entry<String,Integer> e:zooms.entrySet())o.put(e.getKey(),e.getValue());}catch(JSONException ignored){}
  return o.toString();
 }
 /** The saved zoom for this address, or globalPercent when the site has none. */
 static int effective(Map<String,Integer> zooms,String url,int globalPercent){
  String h=hostKey(url);Integer v=h==null?null:zooms.get(h);return v==null?globalPercent:v;
 }
 /** Returns a copy with the site set. Ignored (copy unchanged) for non-web addresses or when the list is full. */
 static Map<String,Integer> with(Map<String,Integer> zooms,String url,int pct){
  Map<String,Integer> out=new TreeMap<>(zooms);String h=hostKey(url);
  if(h==null||(!out.containsKey(h)&&out.size()>=MAX_SITES))return out;
  out.put(h,clamp(pct));return out;
 }
 static Map<String,Integer> without(Map<String,Integer> zooms,String host){
  Map<String,Integer> out=new TreeMap<>(zooms);out.remove(host==null?"":host.toLowerCase(Locale.ROOT));return out;
 }
}
