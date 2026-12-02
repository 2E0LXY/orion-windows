package uk.community.orion.bookmarks;

import java.text.SimpleDateFormat;
import java.util.*;

/** Naming for folders the app creates itself. Pure Java. */
public final class FolderNames {
 private FolderNames(){}
 /** "2 Dec 2026" in British English, e.g. for "Bookmark all" from selected tabs. */
 public static String dated(long millis,TimeZone zone){
  SimpleDateFormat f=new SimpleDateFormat("d MMM yyyy",Locale.UK);f.setTimeZone(zone==null?TimeZone.getDefault():zone);return f.format(new Date(millis));
 }
 /** base, or "base (2)", "base (3)"... so a folder name is not repeated inside one parent. */
 public static String unique(String base,Collection<String> existing){
  Set<String> have=new HashSet<>();for(String e:existing)have.add(e.toLowerCase(Locale.ROOT));
  if(!have.contains(base.toLowerCase(Locale.ROOT)))return base;
  for(int i=2;;i++){String c=base+" ("+i+")";if(!have.contains(c.toLowerCase(Locale.ROOT)))return c;}
 }
}
