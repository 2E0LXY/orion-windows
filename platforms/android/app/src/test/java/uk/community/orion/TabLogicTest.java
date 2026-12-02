package uk.community.orion;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class TabLogicTest {
 static final long NOW=1_800_000_000_000L,DAY=24L*60*60*1000;
 static TabGrouping.Entry e(int i,String url,long ago,boolean sel){return new TabGrouping.Entry(i,url,"t"+i,NOW-ago,sel);}

 @Test public void normaliseIgnoresCaseFragmentSlashAndTracking(){
  String n=UrlNorm.normalise("https://Example.COM/page/?utm_source=x&id=3#top");
  assertEquals("https://example.com/page?id=3",n);
  assertEquals("https://example.com",UrlNorm.normalise("https://EXAMPLE.com/"));
  assertEquals("https://example.com",UrlNorm.normalise("https://example.com:443"));
  assertEquals("http://example.com:8080/a",UrlNorm.normalise("http://example.com:8080/a//"));
  assertEquals("https://a.com/p",UrlNorm.normalise("https://a.com/p?fbclid=1&gclid=2"));
  assertEquals("https://a.com/p?q=A",UrlNorm.normalise("https://a.com/p?q=A"));
 }
 @Test public void normaliseKeepsDifferentThingsApart(){
  assertNotEquals(UrlNorm.normalise("http://a.com/x"),UrlNorm.normalise("https://a.com/x"));
  assertNotEquals(UrlNorm.normalise("https://a.com/x?id=1"),UrlNorm.normalise("https://a.com/x?id=2"));
  assertNotEquals(UrlNorm.normalise("https://a.com/X"),UrlNorm.normalise("https://a.com/x"));
 }
 @Test public void normaliseRejectsNonWeb(){
  assertNull(UrlNorm.normalise(null));assertNull(UrlNorm.normalise(""));assertNull(UrlNorm.normalise("javascript:alert(1)"));
  assertNull(UrlNorm.normalise("about:blank"));assertNull(UrlNorm.normalise("https://bad host/"));assertNull(UrlNorm.normalise("orion://home"));
  assertFalse(UrlNorm.same("about:blank","about:blank"));
  assertTrue(UrlNorm.same("https://a.com/x/","https://A.com/x#y"));
 }

 @Test public void duplicatesKeepMostRecentlyUsed(){
  List<TabGrouping.Entry> t=Arrays.asList(e(0,"https://a.com/x",3*DAY,false),e(1,"https://A.com/x/",1*DAY,false),e(2,"https://a.com/x?utm_medium=m",2*DAY,false),e(3,"https://b.com",0,true));
  TabGrouping.Result r=TabGrouping.classify(t,NOW,TabGrouping.WEEK_MS);
  assertEquals(Arrays.asList(0,2),r.indices());
  assertEquals(2,r.count(TabGrouping.DUPLICATE));assertFalse(r.contains(1));
 }
 @Test public void selectedCopyIsAlwaysTheSurvivor(){
  List<TabGrouping.Entry> t=Arrays.asList(e(0,"https://a.com/x",0,false),e(1,"https://a.com/x",5*DAY,true));
  TabGrouping.Result r=TabGrouping.classify(t,NOW,TabGrouping.WEEK_MS);
  assertEquals(Collections.singletonList(0),r.indices());
 }
 @Test public void unusedAfterSevenDaysButNotSelectedNorFresh(){
  List<TabGrouping.Entry> t=Arrays.asList(e(0,"https://a.com",7*DAY,false),e(1,"https://b.com",7*DAY-1,false),e(2,"https://c.com",30*DAY,true),e(3,null,10*DAY,false));
  TabGrouping.Result r=TabGrouping.classify(t,NOW,TabGrouping.WEEK_MS);
  assertEquals(Arrays.asList(0,3),r.indices());
  assertEquals(2,r.count(TabGrouping.UNUSED));assertEquals(0,r.count(TabGrouping.DUPLICATE));
 }
 @Test public void duplicateReasonWinsOverUnused(){
  List<TabGrouping.Entry> t=Arrays.asList(e(0,"https://a.com",20*DAY,false),e(1,"https://a.com",10*DAY,false));
  TabGrouping.Result r=TabGrouping.classify(t,NOW,TabGrouping.WEEK_MS);
  assertEquals(Integer.valueOf(TabGrouping.DUPLICATE),r.reasons.get(0));assertEquals(Integer.valueOf(TabGrouping.UNUSED),r.reasons.get(1));
 }
 @Test public void blankTabsAreNeverDuplicates(){
  List<TabGrouping.Entry> t=Arrays.asList(e(0,null,0,false),e(1,"",0,false),e(2,"about:blank",0,false));
  assertEquals(0,TabGrouping.classify(t,NOW,TabGrouping.WEEK_MS).count());
  assertEquals(0,TabGrouping.classify(new ArrayList<>(),NOW,TabGrouping.WEEK_MS).count());
 }

 @Test public void filterMatchesTitleAndUrlAllWords(){
  assertTrue(TabFilter.matches("Orion Browser","https://example.com/news","orion NEWS"));
  assertFalse(TabFilter.matches("Orion","https://example.com","orion bing"));
  assertTrue(TabFilter.matches(null,"https://example.com",""));assertTrue(TabFilter.matches("x","y",null));
  assertEquals(Arrays.asList(1),TabFilter.filter(Arrays.asList("A","Weather today"),Arrays.asList("https://a","https://b"),"weather"));
 }
}
