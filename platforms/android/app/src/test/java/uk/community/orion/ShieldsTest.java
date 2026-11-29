package uk.community.orion;

import static org.junit.Assert.*;
import org.junit.Test;

public class ShieldsTest {
 @Test public void stripsTrackingKeepsOthers(){
  assertEquals("https://a.com/p?id=3",Shields.stripTracking("https://a.com/p?utm_source=x&id=3&fbclid=abc"));
  assertEquals("https://a.com/p",Shields.stripTracking("https://a.com/p?utm_medium=m&gclid=z"));
  assertEquals("https://a.com/p?q=1#top",Shields.stripTracking("https://a.com/p?q=1&msclkid=1#top"));
  assertEquals("https://a.com/p?q=1",Shields.stripTracking("https://a.com/p?q=1"));
  assertEquals("javascript:alert(1)",Shields.stripTracking("javascript:alert(1)"));
 }
 @Test public void deAmp(){
  assertEquals("https://example.com/story",Shields.deAmp("https://www.google.com/amp/s/example.com/story"));
  assertEquals("https://example.com/story",Shields.deAmp("https://example.com/story/amp"));
  assertEquals("https://example.com/story?x=1",Shields.deAmp("https://example.com/story?amp=1&x=1"));
  assertEquals("https://example.com/story",Shields.deAmp("https://example.com/story"));
 }
 @Test public void httpsUpgrade(){
  assertEquals("https://a.com/x",Shields.upgradeHttps("http://a.com/x"));
  assertEquals("https://a.com/x",Shields.upgradeHttps("https://a.com/x"));
 }
 @Test public void youtube(){
  assertTrue(Shields.isYouTube("m.youtube.com"));assertTrue(Shields.isYouTube("youtube.com"));assertFalse(Shields.isYouTube("notyoutube.com"));
  assertEquals("",Shields.youtubeCss(false,false,false,false,false));
  assertTrue(Shields.youtubeCss(true,false,false,false,false).contains("shorts"));
  assertFalse(Shields.injectCssScript("a{b:'c'}").contains("'c'}"));
 }
}
