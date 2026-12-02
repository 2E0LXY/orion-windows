package uk.community.orion.sync;

import java.util.*;
import uk.community.orion.bookmarks.BookmarkTree;
import uk.community.orion.bookmarks.Hashing;

/**
 * Maps the bookmark tree to sync records.
 * Two streams are kept so clients that only know the flat list keep working:
 *  - "bookmarks"    (legacy): id = id24(url), payload = url, bookmarks only, folders flattened away.
 *  - "bookmarktree" (new)   : id = node id, payload = {@link BookmarkRecord}; folders, titles, order. Deleted nodes become tombstones through SyncData as usual.
 */
public final class BookmarkTreeSync {
 private BookmarkTreeSync(){}
 public static final String CATEGORY="bookmarktree";

 public static Map<String,String> treeLocal(BookmarkTree t){
  Map<String,String> m=new HashMap<>();for(BookmarkTree.Node n:t.snapshot())m.put(n.id,BookmarkRecord.encode(n));return m;
 }
 /** Rebuilds the tree from merged live records. Order ties and orphans are repaired by BookmarkTree.fromNodes. */
 public static BookmarkTree fromMerged(Map<String,String> merged){
  List<BookmarkTree.Node> list=new ArrayList<>();
  for(Map.Entry<String,String> e:new TreeMap<>(merged).entrySet()){BookmarkTree.Node n=BookmarkRecord.decode(e.getKey(),e.getValue());if(n!=null)list.add(n);}
  return BookmarkTree.fromNodes(list);
 }
 public static Map<String,String> flatLocal(BookmarkTree t){
  Map<String,String> m=new HashMap<>();for(String u:t.urls())m.put(Hashing.id24(u),u);return m;
 }
 private static boolean isWeb(String u){return u!=null&&(u.regionMatches(true,0,"http://",0,7)||u.regionMatches(true,0,"https://",0,8));}
 /**
  * Applies the merged legacy flat list: URLs an old client added join the root; bookmarks whose URL is gone
  * from the merged list (an old client deleted it, and its tombstone won) are removed. Returns the number of changes.
  * Call after the tree stream was applied; this device always offers every tree URL, so absence means deletion.
  */
 public static int reconcileFlat(BookmarkTree t,Collection<String> mergedUrls,long now){
  Set<String> want=new HashSet<>(mergedUrls);int changes=0;
  List<String> drop=new ArrayList<>();
  for(BookmarkTree.Node n:t.snapshot())if(!n.folder&&!want.contains(n.url))drop.add(n.id);
  for(String id:drop)if(t.delete(id)!=null)changes++;
  Set<String> have=t.urls();
  for(String u:new TreeSet<>(want))if(isWeb(u)&&!have.contains(u)&&t.addBookmark(BookmarkTree.ROOT,null,u,now)!=null)changes++;
  return changes;
 }
}
