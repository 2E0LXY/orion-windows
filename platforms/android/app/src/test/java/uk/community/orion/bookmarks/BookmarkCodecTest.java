package uk.community.orion.bookmarks;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;
import uk.community.orion.bookmarks.BookmarkTree.Node;

public class BookmarkCodecTest {
 @Test public void migrationKeepsEveryUrlAlphabeticalInRoot(){
  List<String> old=Arrays.asList("https://z.example/","https://a.example/x?y=1#f","http://plain.example","https://a.example/x?y=1#f");
  BookmarkTree t=BookmarkCodec.fromFlat(old,1000);
  List<Node> kids=t.children(BookmarkTree.ROOT);
  assertEquals(3,kids.size());
  assertEquals("http://plain.example",kids.get(0).url);assertEquals("https://a.example/x?y=1#f",kids.get(1).url);assertEquals("https://z.example/",kids.get(2).url);
  assertEquals("a.example",kids.get(1).title);
  assertEquals(new TreeSet<>(old),new TreeSet<>(t.urls()));
  assertEquals(Hashing.id24("https://z.example/"),kids.get(2).id);
 }
 @Test public void migrationOfEmptyOrNullIsJustTheRoot(){
  assertEquals(0,BookmarkCodec.fromFlat(null,1).size());assertEquals(0,BookmarkCodec.fromFlat(new ArrayList<String>(),1).size());
  assertEquals(0,BookmarkCodec.fromFlat(Arrays.asList("","  ",null),1).size());
 }
 @Test public void flatJsonBackupRoundTrips(){
  List<String> old=Arrays.asList("https://a/","https://b/?q=\"x\"");
  BookmarkCodec.Parsed p=BookmarkCodec.fromFlatJson(BookmarkCodec.flatToJson(old),5);
  assertFalse(p.corrupt);assertEquals(new TreeSet<>(old),new TreeSet<>(p.tree.urls()));
 }
 @Test public void flatJsonAcceptsObjectsAndSkipsJunk(){
  BookmarkCodec.Parsed p=BookmarkCodec.fromFlatJson("[\"https://a/\",{\"url\":\"https://b/\",\"title\":\"Bee\"},42,null,{\"x\":1},\"\",\"https://a/\"]",5);
  assertFalse(p.corrupt);assertEquals(4,p.skipped);assertEquals(2,p.tree.size());
  assertEquals("Bee",p.tree.children(BookmarkTree.ROOT).get(1).title);
 }
 @Test public void corruptInputNeverThrowsAndYieldsEmptyTree(){
  for(String bad:new String[]{null,"","{","not json","[1,2","\u0000\u0001","{\"nodes\":5}","{\"version\":2}"}){
   BookmarkCodec.Parsed a=BookmarkCodec.fromFlatJson(bad,1),b=BookmarkCodec.fromJson(bad);
   assertTrue("flat:"+bad,a.corrupt);assertTrue("v2:"+bad,b.corrupt);assertEquals(0,a.tree.size());assertEquals(0,b.tree.size());
  }
  assertTrue(BookmarkCodec.fromFlatJson("{\"a\":1}",1).corrupt);
 }
 @Test public void jsonRoundTripKeepsFoldersOrderTitlesAndUnknownFields(){
  BookmarkTree t=new BookmarkTree();Node f=t.addFolder(BookmarkTree.ROOT,"Work",10);Node b=t.addBookmark(f.id,"Docs","https://docs/",20);
  Node c=t.addBookmark(BookmarkTree.ROOT,"Top","https://top/",30);b.extra="{\"zz\":{\"k\":[1,2]}}";
  String json=BookmarkCodec.toJson(t);
  BookmarkCodec.Parsed p=BookmarkCodec.fromJson(json);
  assertFalse(p.corrupt);assertEquals(3,p.tree.size());
  assertEquals(Arrays.asList("Work","Top"),BookmarkTreeTest.titles(p.tree.children(BookmarkTree.ROOT)));
  assertEquals("Docs",p.tree.children(f.id).get(0).title);assertEquals(f.id,p.tree.get(b.id).parent);
  assertEquals(20L,p.tree.get(b.id).added);assertTrue(p.tree.get(b.id).extra.contains("\"zz\""));
  assertEquals(json,BookmarkCodec.toJson(p.tree));assertNotNull(c);
 }
 @Test public void fromJsonSkipsBadNodesButKeepsGoodOnes(){
  String j="{\"version\":2,\"nodes\":[{\"id\":\"a\",\"u\":\"https://a/\",\"t\":\"A\"},{\"id\":5},{\"id\":\"b\"},\"x\",{\"id\":\"f\",\"f\":true,\"t\":\"F\",\"p\":\"missing\"}]}";
  BookmarkCodec.Parsed p=BookmarkCodec.fromJson(j);
  assertFalse(p.corrupt);assertEquals(3,p.skipped);assertEquals(2,p.tree.size());assertEquals(BookmarkTree.ROOT,p.tree.get("f").parent);
 }
}
