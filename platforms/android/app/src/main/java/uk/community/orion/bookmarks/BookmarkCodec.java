package uk.community.orion.bookmarks;

import java.util.*;
import org.json.*;

/** Reads and writes the bookmark file and migrates the old flat URL list. Never throws on bad input. */
public final class BookmarkCodec {
 private BookmarkCodec(){}
 public static final int VERSION=2;
 private static final Set<String> KNOWN=new HashSet<>(Arrays.asList("id","p","f","t","u","o","a"));

 public static final class Parsed {
  public final BookmarkTree tree;public final boolean corrupt;public final int skipped;
  Parsed(BookmarkTree t,boolean c,int s){tree=t;corrupt=c;skipped=s;}
 }

 public static String toJson(BookmarkTree tree){
  try{
   JSONArray arr=new JSONArray();
   for(BookmarkTree.Node n:tree.snapshot()){
    JSONObject o=n.extra==null?new JSONObject():safeObject(n.extra);
    o.put("id",n.id);if(!BookmarkTree.ROOT.equals(n.parent))o.put("p",n.parent);
    if(n.folder)o.put("f",true);o.put("t",n.title);if(!n.folder)o.put("u",n.url);o.put("o",n.order);o.put("a",n.added);
    arr.put(o);
   }
   return new JSONObject().put("version",VERSION).put("nodes",arr).toString();
  }catch(JSONException e){throw new IllegalStateException(e);}
 }
 private static JSONObject safeObject(String raw){try{return new JSONObject(raw);}catch(Exception e){return new JSONObject();}}

 /** Parses what {@link #toJson} wrote. Unknown fields on a node are kept in {@code extra}. corrupt=true means nothing usable. */
 public static Parsed fromJson(String text){
  try{
   if(text==null)return new Parsed(new BookmarkTree(),true,0);
   JSONObject root=new JSONObject(text);JSONArray arr=root.getJSONArray("nodes");
   List<BookmarkTree.Node> list=new ArrayList<>();int skipped=0;
   for(int i=0;i<arr.length();i++){
    JSONObject o=arr.optJSONObject(i);
    if(o==null||!(o.opt("id") instanceof String)){skipped++;continue;}
    boolean folder=o.optBoolean("f",false);String url=o.opt("u") instanceof String?o.optString("u"):null;
    if(!folder&&(url==null||url.trim().isEmpty())){skipped++;continue;}
    String parent=o.opt("p") instanceof String?o.optString("p"):BookmarkTree.ROOT;
    BookmarkTree.Node n=new BookmarkTree.Node(o.optString("id"),parent,folder,o.opt("t") instanceof String?o.optString("t"):"",url,o.optInt("o",i),o.optLong("a",0));
    n.extra=extraOf(o);list.add(n);
   }
   return new Parsed(BookmarkTree.fromNodes(list),false,skipped);
  }catch(Exception e){return new Parsed(new BookmarkTree(),true,0);}
 }
 /** JSON text of the keys this version does not know, or null. */
 static String extraOf(JSONObject o){
  JSONObject x=null;
  for(Iterator<String> it=o.keys();it.hasNext();){String k=it.next();if(KNOWN.contains(k))continue;try{if(x==null)x=new JSONObject();x.put(k,o.get(k));}catch(JSONException ignored){}}
  return x==null?null:x.toString();
 }

 /** The pre-folders flat list becomes bookmarks in the root, alphabetical (the order the old screen showed). Nothing is dropped. */
 public static BookmarkTree fromFlat(Collection<String> urls,long now){
  BookmarkTree t=new BookmarkTree();if(urls==null)return t;
  TreeSet<String> sorted=new TreeSet<>();for(String u:urls)if(u!=null&&!u.trim().isEmpty())sorted.add(u.trim());
  List<BookmarkTree.Node> list=new ArrayList<>();int i=0;
  for(String u:sorted)list.add(new BookmarkTree.Node(Hashing.id24(u),BookmarkTree.ROOT,false,BookmarkTree.hostOf(u),u,i++,now));
  return BookmarkTree.fromNodes(list);
 }
 public static String flatToJson(Collection<String> urls){
  JSONArray a=new JSONArray();if(urls!=null)for(String u:urls)if(u!=null)a.put(u);return a.toString();
 }
 /** Flat JSON: ["url", ...] or [{"url":..,"title":..}, ...]. Bad entries are skipped; unparsable text is corrupt. */
 public static Parsed fromFlatJson(String text,long now){
  try{
   JSONArray arr=new JSONArray(text);List<BookmarkTree.Node> list=new ArrayList<>();Set<String> seen=new HashSet<>();int skipped=0,i=0;
   for(int k=0;k<arr.length();k++){
    Object e=arr.opt(k);String u=null,title=null;
    if(e instanceof String)u=(String)e;else if(e instanceof JSONObject){JSONObject o=(JSONObject)e;if(o.opt("url") instanceof String)u=o.optString("url");if(o.opt("title") instanceof String)title=o.optString("title");}
    if(u==null||u.trim().isEmpty()){skipped++;continue;}
    u=u.trim();if(!seen.add(u))continue;
    list.add(new BookmarkTree.Node(Hashing.id24(u),BookmarkTree.ROOT,false,title==null?BookmarkTree.hostOf(u):title,u,i++,now));
   }
   return new Parsed(BookmarkTree.fromNodes(list),false,skipped);
  }catch(Exception e){return new Parsed(new BookmarkTree(),true,0);}
 }
}
