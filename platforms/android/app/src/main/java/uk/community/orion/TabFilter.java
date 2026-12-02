package uk.community.orion;

import java.util.*;

/** Live filter for the tab switcher search box. Pure Java. */
final class TabFilter {
 private TabFilter(){}
 /** Every word of the query must appear in the title or the URL, case-insensitively. A blank query matches everything. */
 static boolean matches(String title,String url,String query){
  if(query==null)return true;String q=query.trim().toLowerCase(Locale.ROOT);if(q.isEmpty())return true;
  String hay=((title==null?"":title)+" "+(url==null?"":url)).toLowerCase(Locale.ROOT);
  for(String w:q.split("\\s+"))if(!hay.contains(w))return false;
  return true;
 }
 static List<Integer> filter(List<String> titles,List<String> urls,String query){
  List<Integer> out=new ArrayList<>();
  for(int i=0;i<titles.size();i++)if(matches(titles.get(i),urls.get(i),query))out.add(i);
  return out;
 }
}
