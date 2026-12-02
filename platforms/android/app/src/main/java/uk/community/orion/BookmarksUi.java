package uk.community.orion;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import uk.community.orion.bookmarks.BookmarkTree;
import uk.community.orion.bookmarks.BookmarkTree.Node;
import uk.community.orion.bookmarks.BookmarkTree.Sort;

/** Bookmarks screen: folders, breadcrumb, search, sort, per-item menu and multi-select. Tree rules live in BookmarkTree. */
final class BookmarksUi {
 private static final String[] SORT_LABELS={"Manual","Newest first","Oldest first","A to Z","Z to A"};
 private final MainActivity a;
 private final BookmarkStore store;
 private Dialog dialog;
 private LinearLayout list,crumbs;
 private HorizontalScrollView crumbScroll,actions;
 private FrameLayout undoHost;
 private TextView title;
 private Button back,more,sortButton,selectAll;
 private EditText search;
 private String folder=BookmarkTree.ROOT,query="";
 private boolean selecting=false;
 private final Set<String> picked=new LinkedHashSet<>();
 private Sort sort;
 private Button[] actionButtons;

 BookmarksUi(MainActivity activity){a=activity;store=activity.bookmarkStore();int s=a.getPreferences(0).getInt("bookmark_sort",0);sort=Sort.values()[Math.max(0,Math.min(Sort.values().length-1,s))];}

 // ---------------------------------------------------------------- screen
 void show(){
  dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar){@Override public void onBackPressed(){if(!handleBack())super.onBackPressed();}};
  LinearLayout page=new LinearLayout(a);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);

  LinearLayout header=new LinearLayout(a);header.setOrientation(LinearLayout.HORIZONTAL);header.setGravity(Gravity.CENTER_VERTICAL);
  back=flat("‹","Close bookmarks",()->{if(!handleBack())dialog.dismiss();});back.setTextSize(24);
  title=new TextView(a);title.setTextColor(Theme.text);title.setTextSize(20);title.setTypeface(null,android.graphics.Typeface.BOLD);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);if(android.os.Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
  selectAll=flat("All","Select all in this list",()->{for(Node n:visible(store.load()))picked.add(n.id);render();});
  more=flat("⋮","Bookmarks menu",()->headerMenu(more));more.setTextSize(22);
  header.addView(back,new LinearLayout.LayoutParams(a.dp(48),-2));
  header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
  header.addView(selectAll);header.addView(more,new LinearLayout.LayoutParams(a.dp(48),-2));
  page.addView(header,new LinearLayout.LayoutParams(-1,-2));

  search=new EditText(a);search.setSingleLine(true);search.setHint("Search bookmarks");search.setContentDescription("Search all bookmarks by title or address");
  search.setTextColor(Theme.text);search.setHintTextColor(Theme.sub);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
  search.setOnEditorActionListener((v,action,e)->{hideKeyboard();return true;});
  search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int x,int y,int z){}public void onTextChanged(CharSequence s,int x,int y,int z){query=s.toString().trim();render();}public void afterTextChanged(Editable e){}});
  LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.setMargins(a.dp(12),0,a.dp(12),0);page.addView(search,sp);

  sortButton=flat("","Sort bookmarks",()->chooseSort());sortButton.setTextColor(Theme.accent);
  page.addView(sortButton,new LinearLayout.LayoutParams(-2,-2));

  crumbScroll=new HorizontalScrollView(a);crumbScroll.setHorizontalScrollBarEnabled(false);crumbs=new LinearLayout(a);crumbs.setOrientation(LinearLayout.HORIZONTAL);crumbs.setGravity(Gravity.CENTER_VERTICAL);crumbScroll.addView(crumbs);
  page.addView(crumbScroll,new LinearLayout.LayoutParams(-1,-2));

  ScrollView scroll=new ScrollView(a);list=new LinearLayout(a);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);
  page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  undoHost=new FrameLayout(a);page.addView(undoHost,new LinearLayout.LayoutParams(-1,-2));

  actions=new HorizontalScrollView(a);LinearLayout row=new LinearLayout(a);row.setOrientation(LinearLayout.HORIZONTAL);actions.addView(row);
  actionButtons=new Button[]{
   flat("Delete","Delete selected bookmarks",()->deleteSelected()),
   flat("Move to...","Move selected bookmarks to a folder",()->moveSelected()),
   flat("Open all","Open selected bookmarks in new tabs",()->openSelected())};
  for(Button b:actionButtons){b.setTextColor(Theme.accent);row.addView(b);}
  actions.setBackgroundColor(Theme.panel);page.addView(actions,new LinearLayout.LayoutParams(-1,-2));

  dialog.setContentView(page);dialog.show();
  dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  a.safeDialogInsets(page,dialog);
  render();
 }

 private boolean handleBack(){
  if(selecting){exitSelect();return true;}
  if(!query.isEmpty()){search.setText("");return true;}
  if(!folder.equals(BookmarkTree.ROOT)){Node f=store.load().get(folder);folder=f==null||f.parent==null?BookmarkTree.ROOT:f.parent;render();return true;}
  return false;
 }
 private void hideKeyboard(){InputMethodManager m=(InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);if(m!=null)m.hideSoftInputFromWindow(search.getWindowToken(),0);}
 private void exitSelect(){selecting=false;picked.clear();render();}
 private Button flat(String text,String description,Runnable action){
  Button b=new Button(a);b.setText(text);b.setAllCaps(false);b.setTextColor(Theme.text);b.setBackgroundColor(0);b.setMinHeight(a.dp(48));b.setMinWidth(a.dp(48));b.setContentDescription(description);
  b.setOnClickListener(v->action.run());return b;
 }

 private List<Node> visible(BookmarkTree t){return query.isEmpty()?t.children(folder,sort):t.search(query,sort);}

 // ---------------------------------------------------------------- rendering
 private void render(){
  BookmarkTree t=store.load();
  if(!t.contains(folder)||!t.get(folder).folder)folder=BookmarkTree.ROOT;
  List<Node> items=visible(t);
  Set<String> alive=new HashSet<>();for(Node n:t.snapshot())alive.add(n.id);picked.retainAll(alive);
  boolean searching=!query.isEmpty();
  String where=t.get(folder).title;
  title.setText(selecting?picked.size()+" selected":searching?"Search results":where);
  back.setText(selecting?"✕":"‹");
  back.setContentDescription(selecting?"Cancel selection":searching?"Clear search":folder.equals(BookmarkTree.ROOT)?"Close bookmarks":"Back to "+t.get(t.get(folder).parent==null?BookmarkTree.ROOT:t.get(folder).parent).title);
  selectAll.setVisibility(selecting?View.VISIBLE:View.GONE);more.setVisibility(selecting?View.GONE:View.VISIBLE);
  actions.setVisibility(selecting?View.VISIBLE:View.GONE);
  for(Button b:actionButtons){b.setEnabled(!picked.isEmpty());b.setAlpha(picked.isEmpty()?.4f:1f);}
  sortButton.setText("Sort: "+SORT_LABELS[sort.ordinal()]+" ▾");sortButton.setContentDescription("Sort bookmarks. Currently "+SORT_LABELS[sort.ordinal()]);
  sortButton.setVisibility(selecting?View.GONE:View.VISIBLE);
  renderCrumbs(t,searching||selecting);
  list.removeAllViews();
  for(int i=0;i<items.size();i++)list.addView(row(t,items.get(i),searching));
  if(items.isEmpty()){
   TextView empty=new TextView(a);empty.setTextColor(Theme.sub);empty.setTextSize(15);empty.setPadding(a.dp(16),a.dp(16),a.dp(16),a.dp(16));
   empty.setText(searching?"No matching bookmarks":"Nothing here yet. Use the menu to add a bookmark or a new folder.");list.addView(empty);
  }
 }

 private void renderCrumbs(BookmarkTree t,boolean hide){
  crumbs.removeAllViews();crumbScroll.setVisibility(hide?View.GONE:View.VISIBLE);if(hide)return;
  List<Node> path=t.path(folder);
  for(int i=0;i<path.size();i++){
   Node n=path.get(i);boolean last=i==path.size()-1;
   if(i>0){TextView sep=new TextView(a);sep.setText("›");sep.setTextColor(Theme.sub);sep.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);crumbs.addView(sep);}
   if(last){TextView cur=new TextView(a);cur.setText(n.title);cur.setTextColor(Theme.text);cur.setTypeface(null,android.graphics.Typeface.BOLD);cur.setPadding(a.dp(8),a.dp(12),a.dp(8),a.dp(12));cur.setContentDescription("Current folder "+n.title);crumbs.addView(cur);}
   else crumbs.addView(flat(n.title,"Go to folder "+n.title,()->{folder=n.id;render();}));
  }
 }

 private View row(BookmarkTree t,Node n,boolean searching){
  LinearLayout row=new LinearLayout(a);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(a.dp(12),a.dp(6),a.dp(4),a.dp(6));row.setMinimumHeight(a.dp(64));
  boolean on=picked.contains(n.id);
  if(selecting){CheckBox cb=new CheckBox(a);cb.setChecked(on);cb.setClickable(false);cb.setFocusable(false);cb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(cb);}
  TextView tile=new TextView(a);tile.setGravity(Gravity.CENTER);tile.setTextSize(16);tile.setTextColor(n.folder?Theme.accent:Theme.text);
  GradientDrawable tb=new GradientDrawable();tb.setColor(Theme.panel);tb.setCornerRadius(a.dp(8));tile.setBackground(tb);
  String letter=n.title.isEmpty()?"?":n.title.substring(0,1).toUpperCase(Locale.ROOT);tile.setText(n.folder?"▸":letter);tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
  LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(a.dp(40),a.dp(40));tp.setMargins(0,0,a.dp(12),0);row.addView(tile,tp);
  LinearLayout col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);
  TextView tt=new TextView(a);tt.setText(n.title);tt.setTextColor(Theme.text);tt.setTextSize(16);tt.setMaxLines(2);tt.setEllipsize(android.text.TextUtils.TruncateAt.END);col.addView(tt);
  String sub;
  if(n.folder){int c=t.children(n.id).size();sub=c==1?"1 item":c+" items";}else sub=n.url;
  TextView st=new TextView(a);st.setText(sub);st.setTextColor(Theme.sub);st.setTextSize(12);st.setMaxLines(1);st.setEllipsize(android.text.TextUtils.TruncateAt.END);col.addView(st);
  String loc="";
  if(searching){StringBuilder b=new StringBuilder();List<Node> p=t.path(n.parent);for(int i=0;i<p.size();i++){if(i>0)b.append(" › ");b.append(p.get(i).title);}loc=b.toString();
   TextView lt=new TextView(a);lt.setText("in "+loc);lt.setTextColor(Theme.accent);lt.setTextSize(12);lt.setMaxLines(1);lt.setEllipsize(android.text.TextUtils.TruncateAt.END);col.addView(lt);}
  row.addView(col,new LinearLayout.LayoutParams(0,-2,1));
  if(!selecting){Button dots=flat("⋮","More options for "+(n.folder?"folder ":"")+n.title,()->{});dots.setTextSize(20);dots.setOnClickListener(v->itemMenu(dots,n.id));row.addView(dots,new LinearLayout.LayoutParams(a.dp(48),-2));}
  row.setContentDescription((n.folder?"Folder ":"Bookmark ")+n.title+", "+sub+(loc.isEmpty()?"":", in "+loc)+(selecting?(on?", selected":", not selected"):""));
  row.setClickable(true);
  row.setOnClickListener(v->{
   if(selecting){if(!picked.remove(n.id))picked.add(n.id);render();}
   else if(n.folder){folder=n.id;search.setText("");render();}
   else{dialog.dismiss();a.navigate(n.url);}
  });
  row.setOnLongClickListener(v->{if(!selecting){selecting=true;picked.add(n.id);hideKeyboard();render();}return true;});
  return row;
 }

 // ---------------------------------------------------------------- menus
 private void headerMenu(View anchor){
  PopupMenu m=new PopupMenu(a,anchor);
  m.getMenu().add(0,1,0,"New folder");m.getMenu().add(0,2,1,"Add bookmark");m.getMenu().add(0,3,2,"Select").setEnabled(!visible(store.load()).isEmpty());
  m.getMenu().add(0,4,3,"Import bookmarks");
  m.setOnMenuItemClickListener(i->{
   switch(i.getItemId()){
    case 1:editDialog(null,true,folder,()->render());break;
    case 2:editDialog(null,false,folder,()->render());break;
    case 3:selecting=true;picked.clear();hideKeyboard();render();break;
    case 4:dialog.dismiss();a.pickImport(MainActivity.BOOKMARK_IMPORT_REQUEST);break;
    default:return false;
   }
   return true;
  });
  m.show();
 }

 private void itemMenu(View anchor,String id){
  BookmarkTree t=store.load();Node n=t.get(id);if(n==null)return;
  List<Node> sib=t.children(n.parent);int at=sib.indexOf(n);
  boolean manual=sort==Sort.MANUAL&&query.isEmpty();
  PopupMenu m=new PopupMenu(a,anchor);int o=0;
  m.getMenu().add(0,1,o++,"Select");
  m.getMenu().add(0,2,o++,"Edit");
  if(!n.folder)m.getMenu().add(0,3,o++,"Copy link");
  m.getMenu().add(0,4,o++,"Move to...");
  m.getMenu().add(0,5,o++,"Delete");
  m.getMenu().add(0,6,o++,"Move up").setEnabled(manual&&at>0);
  m.getMenu().add(0,7,o++,"Move down").setEnabled(manual&&at>=0&&at<sib.size()-1);
  if(!n.folder){m.getMenu().add(0,8,o++,"Open in new tab");m.getMenu().add(0,9,o++,"Open in Incognito tab");}
  else m.getMenu().add(0,10,o++,"Open all").setEnabled(!t.bookmarksIn(id).isEmpty());
  m.setOnMenuItemClickListener(i->{
   switch(i.getItemId()){
    case 1:selecting=true;picked.clear();picked.add(id);hideKeyboard();render();break;
    case 2:editDialog(id,n.folder,n.parent,()->render());break;
    case 3:copyLink(n.url);break;
    case 4:moveTo(Collections.singletonList(id));break;
    case 5:delete(Collections.singletonList(id));break;
    case 6:store.edit(tr->tr.moveBy(id,-1));render();break;
    case 7:store.edit(tr->tr.moveBy(id,1));render();break;
    case 8:dialog.dismiss();a.openInNewTab(n.url);break;
    case 9:dialog.dismiss();openIncognito(n.url);break;
    case 10:openAll(t.bookmarksIn(id));break;
    default:return false;
   }
   return true;
  });
  m.show();
 }

 private void copyLink(String url){
  ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
  if(cm!=null){cm.setPrimaryClip(ClipData.newPlainText("Bookmark link",url));Toast.makeText(a,"Link copied",Toast.LENGTH_SHORT).show();}
 }
 private void openIncognito(String url){
  if(!a.allowed(url))return;
  if(!a.geckoIncognito)a.openIncognito();
  if(a.geckoActive&&a.geckoIncognito)a.loadGeckoUrl(url);
 }

 private void chooseSort(){
  new AlertDialog.Builder(a).setTitle("Sort bookmarks").setSingleChoiceItems(SORT_LABELS,sort.ordinal(),(d,i)->{
   sort=Sort.values()[i];a.getPreferences(0).edit().putInt("bookmark_sort",i).apply();d.dismiss();render();
  }).setNegativeButton("Cancel",null).show();
 }

 // ---------------------------------------------------------------- delete, move, open
 private void delete(List<String> ids){
  List<BookmarkTree.Removed> removed=store.edit(t->t.deleteAll(ids));
  if(removed.isEmpty())return;
  int count=0;for(BookmarkTree.Removed r:removed)count+=r.nodes.size();
  String msg=removed.size()==1&&removed.get(0).nodes.size()==1?"Deleted \""+removed.get(0).nodes.get(0).title+"\"":"Deleted "+count+(count==1?" item":" items");
  picked.clear();selecting=false;render();
  UndoBar.show(a,undoHost,msg,"Undo",()->{store.edit(t->t.restoreAll(removed));render();});
 }
 private void moveTo(List<String> ids){
  BookmarkTree t=store.load();Node first=t.get(ids.get(0));
  chooseFolder("Move to",ids,first==null?BookmarkTree.ROOT:first.parent,target->{
   int moved=store.edit(tr->tr.moveAll(ids,target));
   Toast.makeText(a,moved==0?"Nothing moved":moved==1?"Moved 1 item":"Moved "+moved+" items",Toast.LENGTH_SHORT).show();
   picked.clear();selecting=false;render();
  });
 }
 private void openAll(List<Node> nodes){
  List<String> urls=new ArrayList<>();for(Node n:nodes)if(a.allowed(n.url))urls.add(n.url);
  if(urls.isEmpty()){Toast.makeText(a,"No web bookmarks to open",Toast.LENGTH_SHORT).show();return;}
  int room=Math.max(0,20-a.tabs.size());
  if(room==0){Toast.makeText(a,"20 tabs open. Close a tab first.",Toast.LENGTH_SHORT).show();return;}
  final List<String> go=urls.size()>room?new ArrayList<>(urls.subList(0,room)):urls;
  String q=urls.size()>room?"Only "+room+" more tabs fit (20 maximum). Open the first "+room+"?":(go.size()>5?"Open "+go.size()+" bookmarks in new tabs?":null);
  Runnable open=()->{dialog.dismiss();for(String u:go)a.openInNewTab(u);};
  if(q==null)open.run();
  else new AlertDialog.Builder(a).setTitle("Open in new tabs").setMessage(q).setNegativeButton("Cancel",null).setPositiveButton("Open",(d,i)->open.run()).show();
 }
 private void deleteSelected(){if(!picked.isEmpty())delete(new ArrayList<>(picked));}
 private void moveSelected(){if(!picked.isEmpty())moveTo(new ArrayList<>(picked));}
 private void openSelected(){
  BookmarkTree t=store.load();List<Node> nodes=new ArrayList<>();
  for(String id:picked){Node n=t.get(id);if(n==null)continue;if(n.folder)nodes.addAll(t.bookmarksIn(id));else nodes.add(n);}
  openAll(nodes);
 }

 // ---------------------------------------------------------------- folder chooser
 /** Lists folders (excluding the subtrees of {@code exclude}) and reports the picked folder id. */
 void chooseFolder(String heading,Collection<String> exclude,String current,java.util.function.Consumer<String> chosen){
  BookmarkTree t=store.load();List<BookmarkTree.FolderChoice> fs=t.folderChoices(exclude);
  String[] names=new String[fs.size()];int cur=-1;
  for(int i=0;i<fs.size();i++){
   StringBuilder b=new StringBuilder();for(int d=0;d<fs.get(i).depth;d++)b.append("    ");b.append(fs.get(i).folder.title);names[i]=b.toString();
   if(fs.get(i).folder.id.equals(current))cur=i;
  }
  new AlertDialog.Builder(a).setTitle(heading).setSingleChoiceItems(names,cur,(d,i)->{d.dismiss();chosen.accept(fs.get(i).folder.id);}).setNegativeButton("Cancel",null).show();
 }

 // ---------------------------------------------------------------- add / edit
 /** id == null adds a new bookmark or folder under {@code parent}; otherwise edits that node. */
 void editDialog(String id,boolean folderMode,String parent,Runnable done){
  BookmarkTree t=store.load();Node existing=id==null?null:t.get(id);
  if(id!=null&&existing==null)return;
  final boolean isFolder=existing!=null?existing.folder:folderMode;
  final String[] target={existing!=null?existing.parent:(t.contains(parent)?parent:BookmarkTree.ROOT)};
  ScrollView sv=new ScrollView(a);LinearLayout form=new LinearLayout(a);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(a.dp(20),a.dp(8),a.dp(20),0);sv.addView(form);
  EditText name=new EditText(a);name.setSingleLine(true);name.setHint(isFolder?"Folder name":"Name");name.setContentDescription(isFolder?"Folder name":"Bookmark name");
  name.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);if(existing!=null)name.setText(existing.title);form.addView(name);
  EditText url=null;
  if(!isFolder){url=new EditText(a);url.setSingleLine(true);url.setHint("https://example.com");url.setContentDescription("Bookmark address");url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);if(existing!=null)url.setText(existing.url);form.addView(url);}
  Button folderButton=new Button(a);folderButton.setAllCaps(false);folderButton.setMinHeight(a.dp(48));
  Runnable label=()->{Node f=store.load().get(target[0]);String n=f==null?BookmarkTree.ROOT_TITLE:f.title;folderButton.setText("Folder: "+n);folderButton.setContentDescription("Folder: "+n+". Double tap to choose another folder");};
  label.run();
  folderButton.setOnClickListener(v->chooseFolder("Save in folder",existing==null?null:Collections.singletonList(existing.id),target[0],f->{target[0]=f;label.run();}));
  form.addView(folderButton);
  final EditText urlField=url;
  AlertDialog d=new AlertDialog.Builder(a).setTitle(id==null?(isFolder?"New folder":"Add bookmark"):(isFolder?"Edit folder":"Edit bookmark")).setView(sv)
   .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
  d.show();
  name.requestFocus();
  d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   String nm=name.getText().toString().trim();String u=urlField==null?null:urlField.getText().toString().trim();
   if(!isFolder&&!a.allowed(u)){urlField.setError("Enter a valid HTTP or HTTPS address");urlField.requestFocus();return;}
   if(isFolder&&nm.isEmpty()&&existing!=null){name.setError("Enter a folder name");name.requestFocus();return;}
   final long now=System.currentTimeMillis();
   store.edit(tr->{
    if(existing==null){if(isFolder)tr.addFolder(target[0],nm,now);else tr.addBookmark(target[0],nm,u,now);}
    else{tr.edit(existing.id,nm,u);if(!target[0].equals(existing.parent))tr.move(existing.id,target[0]);}
    return null;
   });
   d.dismiss();if(done!=null)done.run();
  });
 }

 /** Used by the legacy entry points: null adds a bookmark in the root, otherwise edits the bookmark with that address. */
 void editByUrl(String old,Runnable done){
  if(old==null){editDialog(null,false,BookmarkTree.ROOT,done);return;}
  BookmarkTree t=store.load();
  for(Node n:t.snapshot())if(!n.folder&&old.equals(n.url)){editDialog(n.id,false,n.parent,done);return;}
  if(done!=null)done.run();
 }

 // ---------------------------------------------------------------- import
 /** Files chosen with "Import bookmarks": the user picks the destination folder, then confirms. */
 void importInto(Set<String> imported){
  chooseFolder("Import into folder",null,BookmarkTree.ROOT,target->{
   BookmarkTree t=store.load();Node f=t.get(target);int fresh=t.countNew(target,imported);
   new AlertDialog.Builder(a).setTitle("Import bookmarks?")
    .setMessage(imported.size()+" valid bookmarks found. "+fresh+" are new in \""+(f==null?BookmarkTree.ROOT_TITLE:f.title)+"\". Existing bookmarks will be kept.")
    .setNegativeButton("Cancel",null).setPositiveButton("Import",(d,i)->{
     final long now=System.currentTimeMillis();int added=store.edit(tr->tr.importUrls(target,imported,now));
     Toast.makeText(a,added+" bookmarks imported",Toast.LENGTH_LONG).show();
    }).show();
  });
 }
}
