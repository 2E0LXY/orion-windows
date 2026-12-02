package uk.community.orion.sync;
import java.util.*;

/**
 * Turns local state into owned sync records and back. Works for any keyed collection:
 * bookmarks/reading list/history (id = url hash, payload = item JSON) and settings (id = pref key, payload = typed value).
 * known = what this device had (id -> payload) after the previous sync; it is how local edits and deletions are detected.
 */
public final class SyncData {
 private SyncData(){}
 public static final class Result {
  public final Map<String,String> local;public final Map<String,SyncEngine.Rec> own;public final Map<String,String> known;public final boolean ownChanged;
  Result(Map<String,String> l,Map<String,SyncEngine.Rec> o,Map<String,String> k,boolean c){local=l;own=o;known=k;ownChanged=c;}
 }
 public static Result merge(String device,Map<String,SyncEngine.Rec> own,Map<String,String> local,Map<String,String> known,Map<String,SyncEngine.Rec> merged){return merge(device,own,local,known,merged,true,Integer.MAX_VALUE);}
 /** tombstones=false: items missing locally (e.g. evicted by a size cap) are simply no longer offered, never deleted elsewhere.
  *  maxOwn caps how many live records this device keeps publishing (newest lamport first). */
 public static Result merge(String device,Map<String,SyncEngine.Rec> own,Map<String,String> local,Map<String,String> known,Map<String,SyncEngine.Rec> merged,boolean tombstones,int maxOwn){
  Map<String,SyncEngine.Rec> mine=new HashMap<>(own);
  long clock=0;
  for(SyncEngine.Rec r:merged.values())clock=Math.max(clock,r.lamport);
  for(SyncEngine.Rec r:mine.values())clock=Math.max(clock,r.lamport);
  long next=clock+1;boolean changed=false;
  for(Map.Entry<String,String> e:local.entrySet()){
   String before=known.get(e.getKey());
   if(before==null||!before.equals(e.getValue())){mine.put(e.getKey(),new SyncEngine.Rec(e.getKey(),next,false,device,e.getValue()));changed=true;}
  }
  if(tombstones){for(String id:known.keySet())if(!local.containsKey(id)){mine.put(id,new SyncEngine.Rec(id,next,true,device,""));changed=true;}}
  else{for(String id:new ArrayList<>(mine.keySet()))if(!local.containsKey(id)&&known.containsKey(id)){mine.remove(id);changed=true;}}
  if(mine.size()>maxOwn){List<SyncEngine.Rec> all=new ArrayList<>(mine.values());all.sort((x,y)->Long.compare(y.lamport,x.lamport));for(int i=maxOwn;i<all.size();i++)mine.remove(all.get(i).id);changed=true;}
  Map<String,SyncEngine.Rec> view=new HashMap<>(merged);
  for(SyncEngine.Rec r:mine.values()){SyncEngine.Rec cur=view.get(r.id);if(cur==null||r.lamport>cur.lamport||(r.lamport==cur.lamport&&r.device.compareTo(cur.device)>=0))view.put(r.id,r);}
  Map<String,String> out=new HashMap<>();
  for(SyncEngine.Rec r:view.values())if(!r.deleted)out.put(r.id,r.payload);
  return new Result(out,mine,new HashMap<>(out),changed);
 }
}
