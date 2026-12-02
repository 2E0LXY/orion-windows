package uk.community.orion;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class SiteZoomTest {
 @Test public void hostKeyNormalises(){
  assertEquals("example.com",SiteZoom.hostKey("https://www.Example.com/a?b=1"));
  assertEquals("sub.example.com",SiteZoom.hostKey("http://sub.example.com:8080/"));
  assertNull(SiteZoom.hostKey("about:blank"));assertNull(SiteZoom.hostKey(null));assertNull(SiteZoom.hostKey("javascript:1"));assertNull(SiteZoom.hostKey("not a url"));
 }
 @Test public void clampAndSnap(){
  assertEquals(50,SiteZoom.clamp(10));assertEquals(300,SiteZoom.clamp(900));assertEquals(120,SiteZoom.snap(117));assertEquals(50,SiteZoom.snap(0));
 }
 @Test public void setLookupResetAndGlobalFallback(){
  Map<String,Integer> m=new TreeMap<>();
  m=SiteZoom.with(m,"https://www.news.example/x",150);
  assertEquals(150,SiteZoom.effective(m,"https://news.example/other",100));
  assertEquals(100,SiteZoom.effective(m,"https://different.example/",100));
  assertEquals(125,SiteZoom.effective(m,"about:blank",125));
  m=SiteZoom.without(m,"NEWS.example");assertTrue(m.isEmpty());
  Map<String,Integer> same=SiteZoom.with(m,"about:blank",150);assertTrue(same.isEmpty());
  assertEquals(300,(int)SiteZoom.with(m,"https://a.example",999).get("a.example"));
 }
 @Test public void jsonRoundTripAndBadInput(){
  Map<String,Integer> m=new TreeMap<>();m.put("a.example",120);m.put("b.example",80);
  assertEquals(m,SiteZoom.parse(SiteZoom.toJson(m)));
  assertTrue(SiteZoom.parse(null).isEmpty());assertTrue(SiteZoom.parse("").isEmpty());assertTrue(SiteZoom.parse("{broken").isEmpty());assertTrue(SiteZoom.parse("[1,2]").isEmpty());
  Map<String,Integer> p=SiteZoom.parse("{\"ok.example\":500,\"low.example\":1,\"str.example\":\"x\",\"\":5}");
  assertEquals(2,p.size());assertEquals(300,(int)p.get("ok.example"));assertEquals(50,(int)p.get("low.example"));
 }
 @Test public void listIsCapped(){
  Map<String,Integer> m=new TreeMap<>();for(int i=0;i<SiteZoom.MAX_SITES;i++)m.put("h"+i+".example",100);
  assertEquals(SiteZoom.MAX_SITES,SiteZoom.with(m,"https://new.example/",120).size());
  assertEquals(130,(int)SiteZoom.with(m,"https://h1.example/",130).get("h1.example"));
 }
}
