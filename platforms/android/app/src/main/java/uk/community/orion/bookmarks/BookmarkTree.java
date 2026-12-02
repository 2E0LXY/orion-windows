package uk.community.orion.bookmarks;

import java.util.*;

/**
 * Bookmark folders and bookmarks. Pure Java so every operation is JVM-testable.
 * The virtual root folder (id {@link #ROOT}, "Mobile bookmarks") always exists, is never deleted, moved or synced.
 */
public final class BookmarkTree {
 public static final String ROOT="root",ROOT_TITLE="Mobile bookmarks";
 public enum Sort{MANUAL,NEWEST,OLDEST,AZ,ZA}

 public static final class Node {
  public final String id;public String parent;public final boolean folder;public String title;public String url;public int order;public long added;
  /** Raw JSON object text of sync fields this version does not understand; written back untouched. */
  public String extra;
  public Node(String id,String parent,boolean folder,String title,String url,int order,long added){this.id=id;this.parent=parent;this.folder=folder;this.title=title;this.url=url;this.order=order;this.added=added;}
  public Node copy(){Node n=new Node(id,parent,folder,title,url,order,added);n.extra=extra;return n;}
 }
 /** A deleted subtree, kept so Undo can put it back where it was. */
 public static final class Removed {
  public final List<Node> nodes;public final String parent;public final int index;
  Removed(List<Node> n,String p,int i){nodes=n;parent=p;index=i;}
 }
 public static final class FolderChoice {
  public final Node folder;public final int depth;
  FolderChoice(Node f,int d){folder=f;depth=d;}
 }

 private final Map<String,Node> nodes=new LinkedHashMap<>();

 public BookmarkTree(){nodes.put(ROOT,new Node(ROOT,null,true,ROOT_TITLE,null,0,0));}

 public Node get(String id){return id==null?null:nodes.get(id);}
 public boolean contains(String id){return id!=null&&nodes.containsKey(id);}
 public int size(){return nodes.size()-1;}

 private static String cleanTitle(String title,String fallback){String t=title==null?"":title.trim();return t.isEmpty()?fallback:t;}
 static String hostOf(String url){
  if(url==null)return "";int s=url.indexOf("://");String r=s>=0?url.substring(s+3):url;
  int e=r.length();for(int i=0;i<r.length();i++){char c=r.charAt(i);if(c=='/'||c=='?'||c=='#'){e=i;break;}}
  String h=r.substring(0,e);int at=h.lastIndexOf('@');if(at>=0)h=h.substring(at+1);return h.isEmpty()?url:h;
 }

 public List<Node> children(String parent){
  List<Node> out=new ArrayList<>();
  for(Node n:nodes.values())if(n!=nodes.get(ROOT)&&parent.equals(n.parent))out.add(n);
  out.sort(MANUAL);return out;
 }
 private static final Comparator<Node> MANUAL=(a,b)->{int c=Integer.compare(a.order,b.order);if(c!=0)return c;c=Long.compare(a.added,b.added);return c!=0?c:a.id.compareTo(b.id);};
 private void renumber(String parent){int i=0;for(Node n:children(parent))n.order=i++;}

 public Node addBookmark(String parent,String title,String url,long now){
  Node p=get(parent);if(p==null||!p.folder||url==null||url.trim().isEmpty())return null;
  String u=url.trim();Node n=new Node(Hashing.randomId(),parent,false,cleanTitle(title,hostOf(u)),u,children(parent).size(),now);
  nodes.put(n.id,n);return n;
 }
 public Node addFolder(String parent,String title,long now){
  Node p=get(parent);if(p==null||!p.folder)return null;
  Node n=new Node(Hashing.randomId(),parent,true,cleanTitle(title,"New folder"),null,children(parent).size(),now);
  nodes.put(n.id,n);return n;
 }
 /** Folders ignore url. Returns false for unknown ids, the root, or a blank url on a bookmark. */
 public boolean edit(String id,String title,String url){
  Node n=get(id);if(n==null||id.equals(ROOT))return false;
  if(n.folder){n.title=cleanTitle(title,n.title);return true;}
  if(url==null||url.trim().isEmpty())return false;
  n.url=url.trim();n.title=cleanTitle(title,hostOf(n.url));return true;
 }
 /** True when {@code id} is {@code ancestor} or lies anywhere below it. */
 public boolean inSubtree(String ancestor,String id){
  int guard=nodes.size()+2;
  for(Node n=get(id);n!=null&&guard-->0;n=get(n.parent))if(n.id.equals(ancestor))return true;
  return false;
 }
 public boolean canMove(String id,String newParent){
  Node n=get(id),p=get(newParent);
  return n!=null&&p!=null&&!id.equals(ROOT)&&p.folder&&!inSubtree(id,newParent);
 }
 /** Moves to the end of newParent. Refuses cycles (a folder into itself or its own child). */
 public boolean move(String id,String newParent){return move(id,newParent,-1);}
 public boolean move(String id,String newParent,int index){
  if(!canMove(id,newParent))return false;
  Node n=get(id);String old=n.parent;
  List<Node> sib=children(newParent);sib.remove(n);
  int at=index<0||index>sib.size()?sib.size():index;sib.add(at,n);n.parent=newParent;
  int i=0;for(Node s:sib)s.order=i++;
  if(old!=null&&!old.equals(newParent))renumber(old);
  return true;
 }
 public int moveAll(Collection<String> ids,String newParent){
  int moved=0;for(String id:ids)if(move(id,newParent))moved++;return moved;
 }
 /** delta -1 = up, +1 = down within the current manual order. False at either end. */
 public boolean moveBy(String id,int delta){
  Node n=get(id);if(n==null||id.equals(ROOT))return false;
  List<Node> sib=children(n.parent);int i=sib.indexOf(n),j=i+delta;
  if(i<0||j<0||j>=sib.size())return false;
  sib.remove(i);sib.add(j,n);int k=0;for(Node s:sib)s.order=k++;return true;
 }

 private void collect(Node n,List<Node> out){out.add(n.copy());for(Node c:children(n.id))collect(c,out);}
 public Removed delete(String id){
  Node n=get(id);if(n==null||id.equals(ROOT))return null;
  List<Node> sub=new ArrayList<>();collect(n,sub);
  int idx=children(n.parent).indexOf(n);String parent=n.parent;
  for(Node s:sub)nodes.remove(s.id);
  renumber(parent);
  return new Removed(sub,parent,idx);
 }
 /** Deletes several; a selected folder already covers selected items inside it. Restore with {@link #restoreAll}. */
 public List<Removed> deleteAll(Collection<String> ids){
  List<Removed> out=new ArrayList<>();
  Set<String> want=new LinkedHashSet<>(ids);
  for(String id:want){
   boolean covered=false;
   for(Node a=get(id)==null?null:get(get(id).parent);a!=null&&!covered;a=get(a.parent))if(want.contains(a.id))covered=true;
   if(covered)continue;
   Removed r=delete(id);if(r!=null)out.add(r);
  }
  return out;
 }
 /** Puts a deleted subtree back. Falls back to the root if its folder is gone. Returns nodes restored. */
 public int restore(Removed r){
  if(r==null||r.nodes.isEmpty())return 0;
  String parent=contains(r.parent)&&get(r.parent).folder?r.parent:ROOT;
  int count=0;
  Node top=r.nodes.get(0).copy();
  if(nodes.containsKey(top.id))return 0;
  top.parent=parent;
  List<Node> sib=children(parent);int at=Math.max(0,Math.min(r.index,sib.size()));
  nodes.put(top.id,top);count++;sib.add(at,top);int i=0;for(Node s:sib)s.order=i++;
  for(int k=1;k<r.nodes.size();k++){Node c=r.nodes.get(k).copy();if(!nodes.containsKey(c.id)){nodes.put(c.id,c);count++;}}
  return count;
 }
 public int restoreAll(List<Removed> list){int n=0;for(int i=list.size()-1;i>=0;i--)n+=restore(list.get(i));return n;}

 /** Folders as an indented pre-order list, skipping any subtree rooted at an excluded id (e.g. folders being moved). */
 public List<FolderChoice> folderChoices(Collection<String> exclude){
  List<FolderChoice> out=new ArrayList<>();walk(get(ROOT),0,exclude==null?Collections.<String>emptySet():new HashSet<>(exclude),out);return out;
 }
 private void walk(Node f,int depth,Set<String> ex,List<FolderChoice> out){
  out.add(new FolderChoice(f,depth));
  for(Node c:children(f.id))if(c.folder&&!ex.contains(c.id))walk(c,depth+1,ex,out);
 }
 /** Root-first chain ending at id (inclusive); empty for unknown ids. */
 public List<Node> path(String id){
  LinkedList<Node> out=new LinkedList<>();int guard=nodes.size()+2;
  for(Node n=get(id);n!=null&&guard-->0;n=get(n.parent))out.addFirst(n);
  return out;
 }

 private static Comparator<Node> comparator(Sort s){
  switch(s){
   case NEWEST:return (a,b)->{int c=Long.compare(b.added,a.added);return c!=0?c:MANUAL.compare(a,b);};
   case OLDEST:return (a,b)->{int c=Long.compare(a.added,b.added);return c!=0?c:MANUAL.compare(a,b);};
   case AZ:return (a,b)->{int c=a.title.compareToIgnoreCase(b.title);return c!=0?c:MANUAL.compare(a,b);};
   case ZA:return (a,b)->{int c=b.title.compareToIgnoreCase(a.title);return c!=0?c:MANUAL.compare(a,b);};
   default:return MANUAL;
  }
 }
 /** Manual keeps the user's order. Other modes list folders first, then bookmarks, each sorted. */
 public List<Node> sorted(List<Node> in,Sort s){
  List<Node> out=new ArrayList<>(in);
  if(s==null||s==Sort.MANUAL)return out;
  Comparator<Node> c=comparator(s);
  out.sort((a,b)->a.folder!=b.folder?(a.folder?-1:1):c.compare(a,b));
  return out;
 }
 public List<Node> children(String parent,Sort s){return sorted(children(parent),s);}

 /** Every folder and bookmark (any depth) whose title or URL contains every word of the query. Empty query = nothing. */
 public List<Node> search(String query,Sort s){
  List<Node> out=new ArrayList<>();
  String q=query==null?"":query.trim().toLowerCase(Locale.ROOT);if(q.isEmpty())return out;
  String[] words=q.split("\\s+");
  for(Node n:nodes.values()){
   if(n.id.equals(ROOT))continue;
   String hay=(n.title+" "+(n.url==null?"":n.url)).toLowerCase(Locale.ROOT);boolean ok=true;
   for(String w:words)if(!hay.contains(w)){ok=false;break;}
   if(ok)out.add(n);
  }
  out.sort(MANUAL);
  return s==null||s==Sort.MANUAL?out:sorted(out,s);
 }
 /** All bookmarks below a folder (depth first, manual order), for "Open all". */
 public List<Node> bookmarksIn(String folder){
  List<Node> out=new ArrayList<>();Node f=get(folder);if(f!=null&&f.folder)gather(f,out);return out;
 }
 private void gather(Node f,List<Node> out){for(Node c:children(f.id)){if(c.folder)gather(c,out);else out.add(c);}}
 public Set<String> urls(){Set<String> s=new LinkedHashSet<>();for(Node n:nodes.values())if(!n.folder&&n.url!=null)s.add(n.url);return s;}
 public Node findInFolder(String folder,String url){for(Node c:children(folder))if(!c.folder&&url.equals(c.url))return c;return null;}
 /** How many of the urls importUrls would add to that folder. */
 public int countNew(String folder,Collection<String> urls){int n=0;for(String u:urls)if(findInFolder(folder,u)==null)n++;return n;}
 /** Adds each url not already in the folder. Returns how many were added. */
 public int importUrls(String folder,Collection<String> urls,long now){
  int added=0;for(String u:urls)if(findInFolder(folder,u)==null&&addBookmark(folder,null,u,now)!=null)added++;return added;
 }
 /** Copies of every node except the root, parents before children. */
 public List<Node> snapshot(){
  List<Node> out=new ArrayList<>();for(Node c:children(ROOT))collectInto(c,out);return out;
 }
 private void collectInto(Node n,List<Node> out){out.add(n.copy());for(Node c:children(n.id))collectInto(c,out);}

 /** Builds a tree from untrusted nodes (storage or sync): drops junk, adopts orphans into the root, breaks parent cycles. */
 public static BookmarkTree fromNodes(Collection<Node> in){
  BookmarkTree t=new BookmarkTree();
  if(in==null)return t;
  for(Node n:in){
   if(n==null||n.id==null||n.id.isEmpty()||n.id.equals(ROOT)||t.nodes.containsKey(n.id))continue;
   if(!n.folder&&(n.url==null||n.url.trim().isEmpty()))continue;
   Node c=n.copy();c.title=cleanTitle(c.title,c.folder?"New folder":hostOf(c.url));if(c.folder)c.url=null;
   t.nodes.put(c.id,c);
  }
  for(Node n:t.nodes.values()){
   if(n.id.equals(ROOT))continue;
   Node p=t.nodes.get(n.parent);if(p==null||!p.folder)n.parent=ROOT;
  }
  for(Node n:t.nodes.values()){
   if(n.id.equals(ROOT))continue;
   int guard=t.nodes.size()+2;Node a=t.nodes.get(n.parent);
   while(a!=null&&!a.id.equals(ROOT)&&guard-->0){if(a.id.equals(n.id)){n.parent=ROOT;break;}a=t.nodes.get(a.parent);}
  }
  Set<String> parents=new HashSet<>();for(Node n:t.nodes.values())if(n.parent!=null)parents.add(n.parent);
  for(String p:parents)t.renumber(p);
  return t;
 }
}
