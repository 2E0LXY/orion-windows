package uk.community.orion;

import java.util.*;

/** Decides which tabs belong in the "Inactive tabs" group. Pure Java. */
final class TabGrouping {
 private TabGrouping(){}
 static final long WEEK_MS=7L*24*60*60*1000;
 static final int UNUSED=1,DUPLICATE=2;

 static final class Entry {
  final int index;final String url,title;final long lastActive;final boolean selected;
  Entry(int index,String url,String title,long lastActive,boolean selected){this.index=index;this.url=url;this.title=title;this.lastActive=lastActive;this.selected=selected;}
 }
 static final class Result {
  /** tab index -> UNUSED or DUPLICATE (a tab that is both counts as DUPLICATE). */
  final Map<Integer,Integer> reasons;
  Result(Map<Integer,Integer> r){reasons=r;}
  List<Integer> indices(){return new ArrayList<>(reasons.keySet());}
  int count(){return reasons.size();}
  int count(int reason){int n=0;for(int r:reasons.values())if(r==reason)n++;return n;}
  boolean contains(int index){return reasons.containsKey(index);}
 }

 /**
  * Duplicates: tabs sharing a normalised URL; the selected copy (else the most recently used, else the earliest) is kept, the rest are listed.
  * Unused: not used for {@code inactiveMs}. The selected tab is never listed.
  */
 static Result classify(List<Entry> tabs,long now,long inactiveMs){
  Map<Integer,Integer> out=new TreeMap<>();
  Map<String,List<Entry>> groups=new LinkedHashMap<>();
  for(Entry e:tabs){String k=UrlNorm.normalise(e.url);if(k!=null){List<Entry> g=groups.get(k);if(g==null)groups.put(k,g=new ArrayList<>());g.add(e);}}
  for(List<Entry> g:groups.values()){
   if(g.size()<2)continue;
   Entry keep=g.get(0);
   for(Entry e:g){
    if(keep.selected)break;
    if(e.selected||e.lastActive>keep.lastActive)keep=e;
   }
   for(Entry e:g)if(e!=keep)out.put(e.index,DUPLICATE);
  }
  for(Entry e:tabs){
   if(e.selected||out.containsKey(e.index))continue;
   if(now-e.lastActive>=inactiveMs)out.put(e.index,UNUSED);
  }
  return new Result(out);
 }
}
