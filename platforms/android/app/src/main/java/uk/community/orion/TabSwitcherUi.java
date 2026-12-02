package uk.community.orion;

import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.*;
import java.util.*;
import uk.community.orion.bookmarks.BookmarkTree;
import uk.community.orion.bookmarks.FolderNames;

/** Full-screen tab switcher: search, inactive group, overflow menu and multi-select. All decisions live in TabGrouping/TabFilter/UrlNorm. */
final class TabSwitcherUi {
 private final MainActivity a;
 private Dialog dialog;
 private LinearLayout list;
 private FrameLayout undoHost;
 private TextView title;
 private Button back,more,selectAll;
 private HorizontalScrollView actions;
 private Button[] actionButtons;
 private EditText search;
 private String query="";
 private boolean selecting=false,inactiveOpen=false;
 private final Set<WebView> picked=Collections.newSetFromMap(new IdentityHashMap<WebView,Boolean>());

 TabSwitcherUi(MainActivity activity){a=activity;}

 void show(){
  dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar){@Override public void onBackPressed(){if(!handleBack())super.onBackPressed();}};
  LinearLayout page=new LinearLayout(a);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);

  LinearLayout header=new LinearLayout(a);header.setOrientation(LinearLayout.HORIZONTAL);header.setGravity(Gravity.CENTER_VERTICAL);
  back=flat("‹","Close tab switcher",()->{if(selecting)exitSelect();else dialog.dismiss();});back.setTextSize(24);
  title=new TextView(a);title.setTextColor(Theme.text);title.setTextSize(20);title.setTypeface(null,android.graphics.Typeface.BOLD);if(android.os.Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
  selectAll=flat("All","Select all tabs",()->{for(WebView w:a.tabs)picked.add(w);render();});
  more=flat("⋮","Tab switcher menu",()->overflow(more));more.setTextSize(22);
  header.addView(back,new LinearLayout.LayoutParams(a.dp(48),-2));
  header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
  header.addView(selectAll);header.addView(more,new LinearLayout.LayoutParams(a.dp(48),-2));
  page.addView(header,new LinearLayout.LayoutParams(-1,-2));

  search=new EditText(a);search.setSingleLine(true);search.setHint("Search tabs");search.setContentDescription("Search tabs by title or address");
  search.setTextColor(Theme.text);search.setHintTextColor(Theme.sub);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
  search.setOnEditorActionListener((v,action,e)->{hideKeyboard();return true;});
  search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int x,int y,int z){}public void onTextChanged(CharSequence s,int x,int y,int z){query=s.toString();render();}public void afterTextChanged(Editable e){}});
  LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.setMargins(a.dp(12),0,a.dp(12),a.dp(4));page.addView(search,sp);

  ScrollView scroll=new ScrollView(a);list=new LinearLayout(a);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);
  page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  undoHost=new FrameLayout(a);page.addView(undoHost,new LinearLayout.LayoutParams(-1,-2));

  actions=new HorizontalScrollView(a);LinearLayout row=new LinearLayout(a);row.setOrientation(LinearLayout.HORIZONTAL);actions.addView(row);
  actionButtons=new Button[]{
   flat("Close","Close selected tabs",()->actCloseSelected()),
   flat("Bookmark all","Bookmark selected tabs into a new folder",()->actBookmarkSelected()),
   flat("Share links","Share links of selected tabs",()->actShareSelected()),
   flat("Move to new window","Move selected tabs to a new window",()->actMoveSelected())};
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
  return false;
 }
 private void hideKeyboard(){InputMethodManager m=(InputMethodManager)a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);if(m!=null)m.hideSoftInputFromWindow(search.getWindowToken(),0);}
 private void exitSelect(){selecting=false;picked.clear();render();}

 private Button flat(String text,String description,Runnable action){
  Button b=new Button(a);b.setText(text);b.setAllCaps(false);b.setTextColor(Theme.text);b.setBackgroundColor(0);b.setMinHeight(a.dp(48));b.setMinWidth(a.dp(48));b.setContentDescription(description);
  b.setOnClickListener(v->action.run());return b;
 }

 // ---------------------------------------------------------------- rendering
 private void render(){
  list.removeAllViews();
  List<WebView> ts=new ArrayList<>(a.tabs);picked.retainAll(ts);
  long now=System.currentTimeMillis();
  List<TabGrouping.Entry> entries=new ArrayList<>();
  for(int i=0;i<ts.size();i++)entries.add(new TabGrouping.Entry(i,a.tabUrl(ts.get(i)),a.tabTitle(ts.get(i)),a.tabLastActive(ts.get(i)),i==a.selected));
  TabGrouping.Result group=TabGrouping.classify(entries,now,TabGrouping.WEEK_MS);
  List<Integer> active=new ArrayList<>(),inactive=new ArrayList<>();
  for(int i=0;i<ts.size();i++){
   if(!TabFilter.matches(a.tabTitle(ts.get(i)),a.tabUrl(ts.get(i)),query))continue;
   (group.contains(i)?inactive:active).add(i);
  }
  title.setText(selecting?picked.size()+" selected":"Tabs ("+ts.size()+")");
  back.setText(selecting?"✕":"‹");back.setContentDescription(selecting?"Cancel selection":"Close tab switcher");
  selectAll.setVisibility(selecting?View.VISIBLE:View.GONE);more.setVisibility(selecting?View.GONE:View.VISIBLE);
  actions.setVisibility(selecting?View.VISIBLE:View.GONE);
  for(Button b:actionButtons){b.setEnabled(!picked.isEmpty());b.setAlpha(picked.isEmpty()?.4f:1f);}
  boolean plain=!selecting&&query.trim().isEmpty();
  if(plain)extraRows();
  for(int i:active)list.addView(tabRow(ts,i,null,false));
  if(!inactive.isEmpty())inactiveGroup(ts,inactive,group,now);
  if(list.getChildCount()==0)list.addView(note(query.trim().isEmpty()?"No tabs open":"No tabs match your search"));
 }
 private TextView note(String text){TextView t=new TextView(a);t.setText(text);t.setTextColor(Theme.sub);t.setTextSize(15);t.setPadding(a.dp(16),a.dp(16),a.dp(16),a.dp(16));return t;}

 private void extraRows(){
  if(a.sync!=null&&a.sync.enabled())list.addView(linkRow("Tabs from other devices","Open tabs synced from your other devices",()->{dialog.dismiss();a.otherDevicesTabs();}));
  if(!a.closedTabs.isEmpty())list.addView(linkRow("Reopen closed tab",shorten(a.closedTabs.get(0)),()->{String u=a.closedTabs.remove(0);dialog.dismiss();a.openInNewTab(u);}));
  if(!a.getPreferences(0).getStringSet("archived_tabs",Collections.<String>emptySet()).isEmpty())list.addView(linkRow("Archived tabs","Pages you archived to restore later",()->{dialog.dismiss();a.archivedTabs();}));
 }
 private String shorten(String u){return u.length()>60?u.substring(0,57)+"...":u;}
 private View linkRow(String head,String sub,Runnable action){
  LinearLayout r=new LinearLayout(a);r.setOrientation(LinearLayout.VERTICAL);r.setPadding(a.dp(16),a.dp(10),a.dp(16),a.dp(10));r.setMinimumHeight(a.dp(56));
  TextView h=new TextView(a);h.setText(head);h.setTextColor(Theme.accent);h.setTextSize(16);r.addView(h);
  TextView s=new TextView(a);s.setText(sub);s.setTextColor(Theme.sub);s.setTextSize(13);s.setMaxLines(1);s.setEllipsize(android.text.TextUtils.TruncateAt.END);r.addView(s);
  r.setContentDescription(head+". "+sub);r.setClickable(true);r.setOnClickListener(v->action.run());return r;
 }

 private void inactiveGroup(List<WebView> ts,List<Integer> inactive,TabGrouping.Result group,long now){
  int n=inactive.size();
  String label=n+(n==1?" inactive item":" inactive items")+" - Unused or duplicate tabs";
  LinearLayout head=new LinearLayout(a);head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(a.dp(16),a.dp(8),a.dp(8),a.dp(8));head.setMinimumHeight(a.dp(56));
  GradientDrawable bg=new GradientDrawable();bg.setColor(Theme.panel);bg.setCornerRadius(a.dp(10));head.setBackground(bg);
  TextView t=new TextView(a);t.setText(label);t.setTextColor(Theme.text);t.setTextSize(15);head.addView(t,new LinearLayout.LayoutParams(0,-2,1));
  TextView chevron=new TextView(a);chevron.setText(inactiveOpen?"▾":"▸");chevron.setTextColor(Theme.sub);chevron.setTextSize(18);chevron.setPadding(a.dp(12),0,a.dp(12),0);head.addView(chevron);
  head.setContentDescription(label+", "+(inactiveOpen?"expanded":"collapsed")+". Double tap to "+(inactiveOpen?"collapse":"expand"));
  head.setClickable(true);head.setOnClickListener(v->{inactiveOpen=!inactiveOpen;render();});
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(a.dp(8),a.dp(8),a.dp(8),a.dp(4));list.addView(head,lp);
  if(!inactiveOpen)return;
  if(!selecting){
   Button closeAll=flat("Close all inactive","Close all "+n+" inactive tabs",()->{
    List<WebView> victims=new ArrayList<>();for(int i:inactive)victims.add(ts.get(i));closeWithUndo(victims,n+(n==1?" inactive tab closed":" inactive tabs closed"));});
   closeAll.setTextColor(Theme.accent);list.addView(closeAll);
  }
  for(int i:inactive){
   Integer reason=group.reasons.get(i);String why;
   if(reason!=null&&reason==TabGrouping.DUPLICATE)why="Duplicate of a more recent tab";
   else{long days=Math.max(7,(now-a.tabLastActive(ts.get(i)))/(24L*60*60*1000));why="Not used for "+days+" days";}
   list.addView(tabRow(ts,i,why,true));
  }
 }

 private View tabRow(List<WebView> ts,int index,String reason,boolean inactiveRow){
  WebView w=ts.get(index);String ttl=a.tabTitle(w),url=a.tabUrl(w);boolean web=a.allowed(url);boolean current=index==a.selected;
  LinearLayout row=new LinearLayout(a);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(a.dp(12),a.dp(6),a.dp(4),a.dp(6));row.setMinimumHeight(a.dp(64));
  boolean on=picked.contains(w);
  if(selecting){CheckBox cb=new CheckBox(a);cb.setChecked(on);cb.setClickable(false);cb.setFocusable(false);cb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(cb);}
  LinearLayout col=new LinearLayout(a);col.setOrientation(LinearLayout.VERTICAL);
  TextView t=new TextView(a);t.setText(ttl);t.setTextColor(current?Theme.accent:Theme.text);t.setTextSize(16);t.setMaxLines(2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);if(current)t.setTypeface(null,android.graphics.Typeface.BOLD);col.addView(t);
  if(web){TextView u=new TextView(a);u.setText(url);u.setTextColor(Theme.sub);u.setTextSize(12);u.setMaxLines(1);u.setEllipsize(android.text.TextUtils.TruncateAt.END);col.addView(u);}
  if(reason!=null){TextView r=new TextView(a);r.setText(reason);r.setTextColor(Theme.accent);r.setTextSize(12);col.addView(r);}
  if(inactiveRow&&!selecting){
   Button restore=flat("Restore","Restore tab "+ttl+" to active tabs",()->{a.markTabUsed(w);render();});
   restore.setTextColor(Theme.accent);restore.setMinWidth(0);restore.setPadding(0,0,a.dp(12),0);
   LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);col.addView(restore,rp);
  }
  row.addView(col,new LinearLayout.LayoutParams(0,-2,1));
  if(!selecting){
   Button x=flat("✕","Close tab "+ttl,()->closeWithUndo(Collections.singletonList(w),"Tab closed"));x.setTextColor(Theme.sub);
   row.addView(x,new LinearLayout.LayoutParams(a.dp(48),-2));
  }
  row.setContentDescription(ttl+(web?", "+url:"")+(current?", current tab":"")+(reason==null?"":", "+reason)+(selecting?(on?", selected":", not selected"):""));
  row.setClickable(true);
  row.setOnClickListener(v->{if(selecting){if(!picked.remove(w))picked.add(w);render();}else{dialog.dismiss();a.show(a.tabs.indexOf(w));}});
  row.setOnLongClickListener(v->{if(!selecting){selecting=true;picked.add(w);hideKeyboard();render();}return true;});
  if(current&&!selecting){GradientDrawable bg=new GradientDrawable();bg.setColor(Theme.panel);bg.setCornerRadius(a.dp(10));row.setBackground(bg);}
  return row;
 }

 // ---------------------------------------------------------------- closing with Undo
 private void closeWithUndo(List<WebView> victims,String message){
  List<String> urls=new ArrayList<>();
  for(WebView w:a.tabs)if(victims.contains(w)){String u=a.tabUrl(w);if(a.allowed(u))urls.add(u);}
  a.closeTabs(victims,true);
  picked.clear();selecting=false;render();
  if(!urls.isEmpty())UndoBar.show(a,undoHost,message,"Undo",()->{a.reopenTabs(urls);render();});
 }

 // ---------------------------------------------------------------- overflow menu
 private void overflow(View anchor){
  PopupMenu m=new PopupMenu(a,anchor);
  m.getMenu().add(0,1,0,"New tab");
  m.getMenu().add(0,2,1,"New Incognito tab");
  m.getMenu().add(0,3,2,"Close all tabs").setEnabled(!a.tabs.isEmpty());
  m.getMenu().add(0,4,3,"Select tabs").setEnabled(!a.tabs.isEmpty());
  m.getMenu().add(0,5,4,"Close duplicate tabs").setEnabled(!duplicateTabs().isEmpty());
  m.getMenu().add(0,6,5,"Delete browsing data");
  m.getMenu().add(0,7,6,"Settings");
  m.setOnMenuItemClickListener(i->{
   switch(i.getItemId()){
    case 1:dialog.dismiss();a.newTab();break;
    case 2:dialog.dismiss();if(a.geckoIncognito)Toast.makeText(a,"Only one Incognito tab is supported. Showing it.",Toast.LENGTH_SHORT).show();else a.openIncognito();break;
    case 3:confirmCloseAll();break;
    case 4:selecting=true;picked.clear();hideKeyboard();render();break;
    case 5:{List<WebView> d=duplicateTabs();if(!d.isEmpty())closeWithUndo(d,d.size()+(d.size()==1?" duplicate tab closed":" duplicate tabs closed"));break;}
    case 6:dialog.dismiss();a.clearBrowsingData();break;
    case 7:dialog.dismiss();a.settings();break;
    default:return false;
   }
   return true;
  });
  m.show();
 }
 private List<WebView> duplicateTabs(){
  List<WebView> ts=new ArrayList<>(a.tabs);List<TabGrouping.Entry> es=new ArrayList<>();
  for(int i=0;i<ts.size();i++)es.add(new TabGrouping.Entry(i,a.tabUrl(ts.get(i)),a.tabTitle(ts.get(i)),a.tabLastActive(ts.get(i)),i==a.selected));
  TabGrouping.Result r=TabGrouping.classify(es,System.currentTimeMillis(),Long.MAX_VALUE);
  List<WebView> out=new ArrayList<>();for(int i:r.indices())out.add(ts.get(i));return out;
 }
 private void confirmCloseAll(){
  int n=a.tabs.size();
  new AlertDialog.Builder(a).setTitle("Close all "+n+(n==1?" tab?":" tabs?")).setMessage("Closed tabs go to Reopen closed tab, and you can undo straight away.")
   .setNegativeButton("Cancel",null).setPositiveButton("Close all",(d,i)->closeWithUndo(new ArrayList<>(a.tabs),n+(n==1?" tab closed":" tabs closed"))).show();
 }

 // ---------------------------------------------------------------- selection actions
 private List<WebView> pickedInOrder(){List<WebView> out=new ArrayList<>();for(WebView w:a.tabs)if(picked.contains(w))out.add(w);return out;}
 private List<String> pickedUrls(){List<String> out=new ArrayList<>();for(WebView w:pickedInOrder()){String u=a.tabUrl(w);if(a.allowed(u))out.add(u);}return out;}
 private void actCloseSelected(){List<WebView> v=pickedInOrder();if(v.isEmpty())return;closeWithUndo(v,v.size()+(v.size()==1?" tab closed":" tabs closed"));}
 private void actBookmarkSelected(){
  List<WebView> ws=pickedInOrder();int count=0;for(WebView w:ws)if(a.allowed(a.tabUrl(w)))count++;
  if(count==0){Toast.makeText(a,"Selected tabs have no web pages to bookmark",Toast.LENGTH_SHORT).show();return;}
  final long now=System.currentTimeMillis();final int total=count;
  String name=a.bookmarkStore().edit(t->{
   List<String> names=new ArrayList<>();for(BookmarkTree.Node c:t.children(BookmarkTree.ROOT))if(c.folder)names.add(c.title);
   BookmarkTree.Node f=t.addFolder(BookmarkTree.ROOT,FolderNames.unique(FolderNames.dated(now,TimeZone.getDefault()),names),now);
   for(WebView w:ws){String u=a.tabUrl(w);if(a.allowed(u))t.addBookmark(f.id,a.tabTitle(w),u,now);}
   return f.title;
  });
  Toast.makeText(a,total+(total==1?" tab":" tabs")+" bookmarked in \""+name+"\"",Toast.LENGTH_LONG).show();
  exitSelect();
 }
 private void actShareSelected(){
  List<String> urls=pickedUrls();if(urls.isEmpty()){Toast.makeText(a,"Selected tabs have no web pages to share",Toast.LENGTH_SHORT).show();return;}
  a.shareText(android.text.TextUtils.join("\n",urls));
 }
 private void actMoveSelected(){
  List<String> urls=pickedUrls();if(urls.isEmpty()){Toast.makeText(a,"Only tabs with web pages can move",Toast.LENGTH_SHORT).show();return;}
  if(!a.openWindowWithUrls(urls))return;
  List<WebView> moved=new ArrayList<>();for(WebView w:pickedInOrder())if(a.allowed(a.tabUrl(w)))moved.add(w);
  a.closeTabs(moved,false);exitSelect();
 }
}
