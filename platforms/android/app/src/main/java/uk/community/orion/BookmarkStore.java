package uk.community.orion;

import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import uk.community.orion.bookmarks.BookmarkCodec;
import uk.community.orion.bookmarks.BookmarkTree;

/**
 * Persists the bookmark tree in files/bookmarks-v2.json.
 * One-time migration: the old flat URL set (preference "bookmarks") is first copied to files/bookmarks-backup-v1.json, then turned into
 * bookmarks in "Mobile bookmarks". The preference is kept as a flat mirror of every saved URL, so rolling back or older readers
 * (cookie host list, legacy sync stream) keep working and nothing is lost if the new file is damaged.
 */
final class BookmarkStore {
 static final String FILE="bookmarks-v2.json",BACKUP="bookmarks-backup-v1.json",MIRROR="bookmarks";
 private static final Object LOCK=new Object();
 interface Edit<R>{R apply(BookmarkTree tree);}
 private final File dir;private final SharedPreferences prefs;
 BookmarkStore(File dir,SharedPreferences prefs){this.dir=dir;this.prefs=prefs;}

 BookmarkTree load(){synchronized(LOCK){return loadLocked();}}
 /** Loads, applies the edit, saves. The edit's result is returned. */
 <R> R edit(Edit<R> edit){synchronized(LOCK){BookmarkTree t=loadLocked();R r=edit.apply(t);saveLocked(t);return r;}}
 void replace(BookmarkTree t){synchronized(LOCK){saveLocked(t);}}

 private BookmarkTree loadLocked(){
  File f=new File(dir,FILE);
  if(f.isFile()){
   try{
    BookmarkCodec.Parsed p=BookmarkCodec.fromJson(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));
    if(!p.corrupt)return p.tree;
    f.renameTo(new File(dir,"bookmarks-v2.corrupt-"+System.currentTimeMillis()+".json"));
   }catch(Exception ignored){}
  }
  Set<String> old=prefs.getStringSet(MIRROR,java.util.Collections.<String>emptySet());
  File backup=new File(dir,BACKUP);
  if(!backup.isFile()){
   try{write(backup,BookmarkCodec.flatToJson(old));}
   catch(Exception e){return BookmarkCodec.fromFlat(old,System.currentTimeMillis());} // no backup, no migration: keep working in memory only
  }
  BookmarkTree t=BookmarkCodec.fromFlat(old,System.currentTimeMillis());
  try{write(f,BookmarkCodec.toJson(t));}catch(Exception ignored){}
  return t;
 }
 private void saveLocked(BookmarkTree t){
  try{write(new File(dir,FILE),BookmarkCodec.toJson(t));}catch(Exception e){return;}
  prefs.edit().putStringSet(MIRROR,new java.util.HashSet<>(t.urls())).apply();
 }
 private static void write(File target,String text)throws Exception{
  File tmp=new File(target.getPath()+".tmp");
  try(FileOutputStream out=new FileOutputStream(tmp)){out.write(text.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
  if(!tmp.renameTo(target)){tmp.delete();throw new java.io.IOException("rename failed");}
 }
}
