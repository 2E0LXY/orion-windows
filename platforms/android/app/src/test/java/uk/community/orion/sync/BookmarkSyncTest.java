package uk.community.orion.sync;

import static org.junit.Assert.*;
import java.util.*;
import org.json.JSONObject;
import org.junit.Test;
import uk.community.orion.bookmarks.*;
import uk.community.orion.bookmarks.BookmarkTree.Node;

public class BookmarkSyncTest {
 static SyncEngine.Rec rec(String id,long l,boolean del,String dev,String p){return new SyncEngine.Rec(id,l,del,dev,p);}

 @Test public void newRecordRoundTrip()throws Exception{
  Node f=new Node("f1","root",true,"Work",null,2,111);
  String p=BookmarkRecord.encode(f);JSONObject o=new JSONObject(p);
  assertEquals("f",o.getString("k"));assertFalse(o.has("u"));assertFalse(o.has("p"));assertEquals(2,o.getInt("o"));
  Node back=BookmarkRecord.decode("f1",p);assertTrue(back.folder);assertEquals("Work",back.title);assertEquals("root",back.parent);assertEquals(111L,back.added);
  Node b=new Node("b1","f1",false,"Docs","https://d/",0,5);
  Node b2=BookmarkRecord.decode("b1",BookmarkRecord.encode(b));
  assertEquals("f1",b2.parent);assertEquals("https://d/",b2.url);assertEquals("Docs",b2.title);assertFalse(b2.folder);
 }
 @Test public void unknownFieldsSurviveRoundTrip(){
  String p="{\"k\":\"b\",\"u\":\"https://a/\",\"t\":\"A\",\"o\":1,\"a\":2,\"fav\":\"x.png\",\"nested\":{\"q\":[1,2,3]}}";
  Node n=BookmarkRecord.decode("id",p);assertNotNull(n.extra);
  String out=BookmarkRecord.encode(n);
  assertTrue(out.contains("\"fav\":\"x.png\""));assertTrue(out.contains("\"nested\":{\"q\":[1,2,3]}"));
  Node again=BookmarkRecord.decode("id",out);assertEquals(n.extra.length(),again.extra.length());
  assertEquals("https://a/",again.url);
 }
 @Test public void oldSchemaBareUrlReadsAsRootBookmark(){
  Node n=BookmarkRecord.decode("id","https://old.example/page");
  assertEquals("https://old.example/page",n.url);assertEquals("root",n.parent);assertFalse(n.folder);
  assertNull(BookmarkRecord.decode("id","not a url"));assertNull(BookmarkRecord.decode("id",""));assertNull(BookmarkRecord.decode("id","{broken"));
  assertNull(BookmarkRecord.decode("id","{\"k\":\"b\"}"));assertNull(BookmarkRecord.decode(null,"https://a/"));
 }
 @Test public void treeSurvivesSyncRoundTripAndOldClientsStillSeeAFlatList(){
  BookmarkTree t=new BookmarkTree();Node f=t.addFolder("root","Work",1);Node d=t.addBookmark(f.id,"Docs","https://docs/",2);t.addBookmark("root","Top","https://top/",3);
  BookmarkTree back=BookmarkTreeSync.fromMerged(BookmarkTreeSync.treeLocal(t));
  assertEquals(t.size(),back.size());assertEquals(f.id,back.get(d.id).parent);assertEquals(BookmarkTreeSync.treeLocal(t),BookmarkTreeSync.treeLocal(back));
  Map<String,String> flat=BookmarkTreeSync.flatLocal(t);
  assertEquals(new HashSet<>(Arrays.asList("https://docs/","https://top/")),new HashSet<>(flat.values()));
  for(Map.Entry<String,String> e:flat.entrySet())assertEquals(Hashing.id24(e.getValue()),e.getKey());
  assertFalse(flat.containsValue("Work"));
 }
 @Test public void folderDeletionBecomesTombstonesForFolderAndChildren(){
  BookmarkTree t=new BookmarkTree();Node f=t.addFolder("root","F",1);Node b=t.addBookmark(f.id,"B","https://b/",2);
  Map<String,String> known=BookmarkTreeSync.treeLocal(t);
  t.delete(f.id);
  SyncData.Result r=SyncData.merge("devA",new HashMap<>(),BookmarkTreeSync.treeLocal(t),known,new HashMap<>());
  assertTrue(r.own.get(f.id).deleted);assertTrue(r.own.get(b.id).deleted);assertTrue(r.ownChanged);assertEquals(0,r.local.size());
 }
 @Test public void twoDevicesMergeFolderMoveAndEdit(){
  BookmarkTree t=new BookmarkTree();Node f=t.addFolder("root","F",1);Node b=t.addBookmark("root","B","https://b/",2);
  Map<String,String> base=BookmarkTreeSync.treeLocal(t);
  SyncData.Result a=SyncData.merge("devA",new HashMap<>(),base,new HashMap<>(),new HashMap<>());
  t.move(b.id,f.id);
  SyncData.Result a2=SyncData.merge("devA",a.own,BookmarkTreeSync.treeLocal(t),a.known,new HashMap<>());
  Map<String,SyncEngine.Rec> forB=new HashMap<>(a2.own);
  SyncData.Result bres=SyncData.merge("devB",new HashMap<>(),new HashMap<>(),new HashMap<>(),forB);
  BookmarkTree onB=BookmarkTreeSync.fromMerged(bres.local);
  assertEquals(f.id,onB.get(b.id).parent);assertEquals("F",onB.get(f.id).title);
 }
 @Test public void conflictingMovesCannotCreateACycle(){
  Map<String,String> m=new HashMap<>();
  m.put("a",BookmarkRecord.encode(new Node("a","b",true,"A",null,0,1)));m.put("b",BookmarkRecord.encode(new Node("b","a",true,"B",null,0,2)));
  m.put("c",BookmarkRecord.encode(new Node("c","b",false,"C","https://c/",0,3)));
  BookmarkTree t=BookmarkTreeSync.fromMerged(m);
  assertEquals(3,t.size());for(String id:new String[]{"a","b","c"})assertEquals("root",t.path(id).get(0).id);
 }
 @Test public void reconcileFlatAddsOldClientUrlsAndAppliesTheirDeletions(){
  BookmarkTree t=new BookmarkTree();Node f=t.addFolder("root","F",1);t.addBookmark(f.id,"Keep","https://keep/",2);t.addBookmark("root","Gone","https://gone/",3);
  int n=BookmarkTreeSync.reconcileFlat(t,Arrays.asList("https://keep/","https://new-from-old/","javascript:evil","ftp://x/"),9);
  assertEquals(2,n);
  assertEquals(new HashSet<>(Arrays.asList("https://keep/","https://new-from-old/")),t.urls());
  assertEquals("root",t.findInFolder("root","https://new-from-old/").parent);assertNotNull(t.findInFolder(f.id,"https://keep/"));
  assertEquals(0,BookmarkTreeSync.reconcileFlat(t,t.urls(),10));
 }
 @Test public void foldersAreInvisibleToTheLegacyStream(){
  BookmarkTree t=new BookmarkTree();t.addFolder("root","Only a folder",1);
  assertTrue(BookmarkTreeSync.flatLocal(t).isEmpty());
 }
}
