package uk.community.orion.bookmarks;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;
import uk.community.orion.bookmarks.BookmarkTree.Node;
import uk.community.orion.bookmarks.BookmarkTree.Sort;

public class BookmarkTreeTest {
 static List<String> titles(List<Node> l){List<String> o=new ArrayList<>();for(Node n:l)o.add(n.title);return o;}
 static BookmarkTree sample(){
  BookmarkTree t=new BookmarkTree();
  t.addBookmark(BookmarkTree.ROOT,"Bravo","https://b.example/",30);
  t.addBookmark(BookmarkTree.ROOT,"alpha","https://a.example/",10);
  Node f=t.addFolder(BookmarkTree.ROOT,"News",20);
  t.addBookmark(f.id,"Weather","https://weather.example/",40);
  return t;
 }

 @Test public void rootExistsAndNewItemsAppend(){
  BookmarkTree t=new BookmarkTree();
  assertEquals("Mobile bookmarks",t.get(BookmarkTree.ROOT).title);
  Node a=t.addBookmark(BookmarkTree.ROOT,"A","https://a/",1),b=t.addBookmark(BookmarkTree.ROOT,"","https://host.example/p",2);
  assertEquals(Arrays.asList("A","host.example"),titles(t.children(BookmarkTree.ROOT)));
  assertNull(t.addBookmark("missing","x","https://x/",3));assertNull(t.addBookmark(a.id,"x","https://x/",3));assertNull(t.addBookmark(BookmarkTree.ROOT,"x"," ",3));
  assertNull(t.addFolder(b.id,"f",3));
 }
 @Test public void editTitleUrlAndFolderTitle(){
  BookmarkTree t=sample();Node b=t.children(BookmarkTree.ROOT).get(0);
  assertTrue(t.edit(b.id,"New","https://new/"));assertEquals("New",b.title);assertEquals("https://new/",b.url);
  assertFalse(t.edit(b.id,"x",""));assertFalse(t.edit(BookmarkTree.ROOT,"x","y"));assertFalse(t.edit("zzz","x","y"));
  Node f=t.children(BookmarkTree.ROOT).get(2);assertTrue(t.edit(f.id,"Renamed","ignored"));assertEquals("Renamed",f.title);assertNull(f.url);
 }
 @Test public void moveBetweenFoldersAndReorder(){
  BookmarkTree t=sample();List<Node> root=t.children(BookmarkTree.ROOT);Node bravo=root.get(0),alpha=root.get(1),news=root.get(2);
  assertTrue(t.move(bravo.id,news.id));
  assertEquals(Arrays.asList("alpha","News"),titles(t.children(BookmarkTree.ROOT)));
  assertEquals(Arrays.asList("Weather","Bravo"),titles(t.children(news.id)));
  assertTrue(t.move(alpha.id,news.id,0));assertEquals(Arrays.asList("alpha","Weather","Bravo"),titles(t.children(news.id)));
  assertTrue(t.moveBy(alpha.id,1));assertEquals(Arrays.asList("Weather","alpha","Bravo"),titles(t.children(news.id)));
  assertTrue(t.moveBy(alpha.id,-1));assertEquals(Arrays.asList("alpha","Weather","Bravo"),titles(t.children(news.id)));
  assertFalse(t.moveBy(t.children(news.id).get(0).id,-1));assertFalse(t.moveBy(t.children(news.id).get(2).id,1));
 }
 @Test public void moveUpDownUpdatesOrderIndexes(){
  BookmarkTree t=sample();List<Node> root=t.children(BookmarkTree.ROOT);
  assertTrue(t.moveBy(root.get(2).id,-1));
  List<Node> now=t.children(BookmarkTree.ROOT);for(int i=0;i<now.size();i++)assertEquals(i,now.get(i).order);
  assertEquals("News",now.get(1).title);
 }
 @Test public void cannotMoveFolderIntoItselfOrItsChild(){
  BookmarkTree t=new BookmarkTree();Node a=t.addFolder(BookmarkTree.ROOT,"A",1),b=t.addFolder(a.id,"B",2),c=t.addFolder(b.id,"C",3);
  assertFalse(t.move(a.id,a.id));assertFalse(t.move(a.id,b.id));assertFalse(t.move(a.id,c.id));assertFalse(t.canMove(a.id,c.id));
  assertEquals(BookmarkTree.ROOT,a.parent);
  assertTrue(t.move(c.id,BookmarkTree.ROOT));assertTrue(t.move(a.id,c.id));
  assertFalse(t.move(BookmarkTree.ROOT,a.id));
  Node bm=t.addBookmark(BookmarkTree.ROOT,"x","https://x/",4);assertFalse(t.move(a.id,bm.id));
  assertEquals(0,t.moveAll(Arrays.asList(c.id),a.id));
 }
 @Test public void deleteAndUndoRestoresPositionAndSubtree(){
  BookmarkTree t=sample();Node news=t.children(BookmarkTree.ROOT).get(2);
  t.addFolder(news.id,"Deep",50);
  List<String> before=titles(t.children(BookmarkTree.ROOT));int total=t.size();
  BookmarkTree.Removed r=t.delete(news.id);
  assertNotNull(r);assertNull(t.get(news.id));assertEquals(total-3,t.size());
  assertEquals(2,t.children(BookmarkTree.ROOT).size());
  assertEquals(3,t.restore(r));
  assertEquals(before,titles(t.children(BookmarkTree.ROOT)));assertEquals(total,t.size());
  assertEquals(1,t.bookmarksIn(news.id).size());
  assertEquals(0,t.restore(r));
  assertNull(t.delete(BookmarkTree.ROOT));assertNull(t.delete("nope"));
 }
 @Test public void undoMiddleItemGoesBackToMiddle(){
  BookmarkTree t=new BookmarkTree();Node a=t.addBookmark(BookmarkTree.ROOT,"a","https://a/",1),b=t.addBookmark(BookmarkTree.ROOT,"b","https://b/",2);t.addBookmark(BookmarkTree.ROOT,"c","https://c/",3);
  BookmarkTree.Removed r=t.delete(b.id);t.restore(r);
  assertEquals(Arrays.asList("a","b","c"),titles(t.children(BookmarkTree.ROOT)));assertNotNull(a);
 }
 @Test public void undoWhenFolderGoneFallsBackToRoot(){
  BookmarkTree t=new BookmarkTree();Node f=t.addFolder(BookmarkTree.ROOT,"F",1);Node b=t.addBookmark(f.id,"b","https://b/",2);
  BookmarkTree.Removed r=t.delete(b.id);t.delete(f.id);
  assertEquals(1,t.restore(r));assertEquals(BookmarkTree.ROOT,t.get(b.id).parent);
 }
 @Test public void deleteAllSkipsItemsInsideSelectedFolderAndRestoresAll(){
  BookmarkTree t=sample();List<Node> root=t.children(BookmarkTree.ROOT);Node news=root.get(2);Node weather=t.children(news.id).get(0);
  List<BookmarkTree.Removed> rs=t.deleteAll(Arrays.asList(weather.id,news.id,root.get(0).id));
  assertEquals(2,rs.size());assertEquals(1,t.size());
  assertEquals(3,t.restoreAll(rs));assertEquals(4,t.size());
  assertEquals(Arrays.asList("Bravo","alpha","News"),titles(t.children(BookmarkTree.ROOT)));
 }
 @Test public void sortModes(){
  BookmarkTree t=sample();assertEquals(Arrays.asList("Bravo","alpha","News"),titles(t.children(BookmarkTree.ROOT,Sort.MANUAL)));
  assertEquals(Arrays.asList("News","alpha","Bravo"),titles(t.children(BookmarkTree.ROOT,Sort.AZ)));
  assertEquals(Arrays.asList("News","Bravo","alpha"),titles(t.children(BookmarkTree.ROOT,Sort.ZA)));
  assertEquals(Arrays.asList("News","Bravo","alpha"),titles(t.children(BookmarkTree.ROOT,Sort.NEWEST)));
  assertEquals(Arrays.asList("News","alpha","Bravo"),titles(t.children(BookmarkTree.ROOT,Sort.OLDEST)));
 }
 @Test public void searchFindsInsideFoldersByTitleAndUrl(){
  BookmarkTree t=sample();
  assertEquals(Arrays.asList("Weather"),titles(t.search("weather",Sort.MANUAL)));
  assertEquals(Arrays.asList("alpha"),titles(t.search("A.EXAMPLE",Sort.MANUAL)));
  assertEquals(Arrays.asList("News"),titles(t.search(" new ",Sort.MANUAL)));
  assertEquals(3,t.search("example",Sort.AZ).size());
  assertTrue(t.search("",Sort.MANUAL).isEmpty());assertTrue(t.search("zzz",Sort.MANUAL).isEmpty());
 }
 @Test public void breadcrumbAndFolderChoices(){
  BookmarkTree t=new BookmarkTree();Node a=t.addFolder(BookmarkTree.ROOT,"A",1),b=t.addFolder(a.id,"B",2),c=t.addFolder(BookmarkTree.ROOT,"C",3);
  assertEquals(Arrays.asList("Mobile bookmarks","A","B"),titles(t.path(b.id)));assertTrue(t.path("zz").isEmpty());
  List<String> names=new ArrayList<>();for(BookmarkTree.FolderChoice f:t.folderChoices(null))names.add(f.depth+f.folder.title);
  assertEquals(Arrays.asList("0Mobile bookmarks","1A","2B","1C"),names);
  names.clear();for(BookmarkTree.FolderChoice f:t.folderChoices(Arrays.asList(a.id)))names.add(f.folder.title);
  assertEquals(Arrays.asList("Mobile bookmarks","C"),names);assertNotNull(c);
 }
 @Test public void openAllIsDepthFirstManualOrder(){
  BookmarkTree t=sample();Node news=t.children(BookmarkTree.ROOT).get(2);
  assertEquals(Arrays.asList("Weather"),titles(t.bookmarksIn(news.id)));
  assertEquals(Arrays.asList("Bravo","alpha","Weather"),titles(t.bookmarksIn(BookmarkTree.ROOT)));
  assertTrue(t.bookmarksIn("nope").isEmpty());
 }
 @Test public void importGoesIntoChosenFolderSkippingExisting(){
  BookmarkTree t=sample();Node news=t.children(BookmarkTree.ROOT).get(2);
  assertEquals(2,t.countNew(news.id,Arrays.asList("https://weather.example/","https://n1/","https://n2/")));
  assertEquals(2,t.importUrls(news.id,Arrays.asList("https://weather.example/","https://n1/","https://n2/"),99));
  assertEquals(3,t.children(news.id).size());
  assertEquals(0,t.importUrls(news.id,Arrays.asList("https://n1/"),99));
 }
 @Test public void fromNodesRepairsOrphansCyclesAndJunk(){
  List<Node> in=new ArrayList<>();
  in.add(new Node("a","b",true,"A",null,0,1));in.add(new Node("b","a",true,"B",null,0,2));
  in.add(new Node("c","a",false,"C","https://c/",0,3));in.add(new Node("o","gone",false,"O","https://o/",0,4));
  in.add(new Node("a","root",true,"dup",null,0,5));in.add(new Node("x","root",false,"X","",0,6));in.add(null);
  in.add(new Node("root","root",true,"hijack",null,0,7));in.add(new Node("f","c",true,"under-bookmark",null,0,8));
  BookmarkTree t=BookmarkTree.fromNodes(in);
  for(String id:new String[]{"a","b","c","o","f"}){assertTrue(t.contains(id));assertTrue(t.path(id).get(0).id.equals(BookmarkTree.ROOT));}
  assertFalse(t.contains("x"));assertEquals("Mobile bookmarks",t.get(BookmarkTree.ROOT).title);
  assertEquals(BookmarkTree.ROOT,t.get("o").parent);assertEquals(BookmarkTree.ROOT,t.get("f").parent);
  assertTrue(t.get("a").parent.equals(BookmarkTree.ROOT)||t.get("b").parent.equals(BookmarkTree.ROOT));
  assertEquals(5,t.size());
 }
 @Test public void folderNames(){
  assertEquals("2 Dec 2026",FolderNames.dated(1_796_212_800_000L,TimeZone.getTimeZone("UTC")));
  assertEquals("2 Dec 2026",FolderNames.unique("2 Dec 2026",Arrays.asList("Work")));
  assertEquals("2 Dec 2026 (2)",FolderNames.unique("2 Dec 2026",Arrays.asList("2 dec 2026")));
  assertEquals("X (3)",FolderNames.unique("X",Arrays.asList("X","X (2)")));
 }
}
