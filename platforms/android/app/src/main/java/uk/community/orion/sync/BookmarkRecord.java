package uk.community.orion.sync;

import java.util.*;
import org.json.*;
import uk.community.orion.bookmarks.BookmarkTree;

/**
 * Payload of a record in the "bookmarktree" sync category (see SYNC-FORMAT.md).
 * {"k":"b"|"f","u":url,"t":title,"p":parentId,"o":orderIndex,"a":addedMs} plus any unknown keys, which are kept and written back.
 * A bare URL (the legacy "bookmarks" payload) decodes as a bookmark in the root.
 */
public final class BookmarkRecord {
 private BookmarkRecord(){}
 private static final Set<String> KNOWN=new HashSet<>(Arrays.asList("k","u","t","p","o","a"));

 public static String encode(BookmarkTree.Node n){
  try{
   JSONObject o=new JSONObject();
   if(n.extra!=null){try{JSONObject x=new JSONObject(n.extra);for(Iterator<String> it=x.keys();it.hasNext();){String k=it.next();if(!KNOWN.contains(k))o.put(k,x.get(k));}}catch(JSONException ignored){}}
   o.put("k",n.folder?"f":"b");if(!n.folder)o.put("u",n.url);o.put("t",n.title);
   if(n.parent!=null&&!BookmarkTree.ROOT.equals(n.parent))o.put("p",n.parent);
   o.put("o",n.order);o.put("a",n.added);
   return o.toString();
  }catch(JSONException e){throw new IllegalStateException(e);}
 }

 /** Returns null for payloads that are neither the JSON form nor a plausible URL. */
 public static BookmarkTree.Node decode(String id,String payload){
  if(id==null||payload==null)return null;
  String p=payload.trim();
  if(!p.startsWith("{")){
   if(p.isEmpty()||p.indexOf(' ')>=0||!p.contains("://"))return null;
   return new BookmarkTree.Node(id,BookmarkTree.ROOT,false,"",p,Integer.MAX_VALUE,0);
  }
  try{
   JSONObject o=new JSONObject(p);boolean folder="f".equals(o.optString("k","b"));
   String url=o.opt("u") instanceof String?o.optString("u"):null;
   if(!folder&&(url==null||url.trim().isEmpty()))return null;
   BookmarkTree.Node n=new BookmarkTree.Node(id,o.opt("p") instanceof String&&!o.optString("p").isEmpty()?o.optString("p"):BookmarkTree.ROOT,folder,o.opt("t") instanceof String?o.optString("t"):"",folder?null:url,o.optInt("o",Integer.MAX_VALUE),o.optLong("a",0));
   JSONObject x=null;
   for(Iterator<String> it=o.keys();it.hasNext();){String k=it.next();if(KNOWN.contains(k))continue;if(x==null)x=new JSONObject();x.put(k,o.get(k));}
   n.extra=x==null?null:x.toString();
   return n;
  }catch(JSONException e){return null;}
 }
}
