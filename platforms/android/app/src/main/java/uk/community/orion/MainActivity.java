package uk.community.orion;
import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.content.res.ColorStateList;
import android.os.*;
import android.view.*;
import android.view.inputmethod.*;
import android.content.*;
import android.net.Uri;
import android.webkit.*;
import android.widget.*;
import java.util.*;

public class MainActivity extends Activity {
 final ArrayList<WebView> tabs=new ArrayList<>();
 final Map<WebView,Integer> pendingScroll= new IdentityHashMap<>();
 boolean restoringSession=false;
 String restoringGeckoUrl=null;
 static final int BOOKMARK_IMPORT_REQUEST=807, PASSWORD_IMPORT_REQUEST=808, PASSWORD_EXPORT_REQUEST=809, COOKIE_IMPORT_REQUEST=810, DNS_VPN_REQUEST=811;
 LinearLayout root, bar, navigation, tabletTabs; FrameLayout content, homeOverlay; HomeWeather homeWeather; EditText address; Button count; ProgressBar progress; Button back,forward; TextView aiBanner; int selected=-1;
 final Set<WebView> homeTabs=Collections.newSetFromMap(new IdentityHashMap<WebView,Boolean>());
 @Override public void onCreate(Bundle b){super.onCreate(b);sync=new OrionSync(this,getPreferences(0),syncUi());Theme.apply(getPreferences(0).getInt("theme",0));secondary=getIntent().getBooleanExtra("orion_window",false);if(secondary)sessionClosed=true;AdBlocker.load(this,getPreferences(0));
 getWindow().setStatusBarColor(Theme.bg);getWindow().setNavigationBarColor(Theme.bg);
 root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(Theme.bg);
 root.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(i.left,i.top,i.right,i.bottom);}else{v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());}return insets;});
 getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
 getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
 content=new FrameLayout(this);root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
 updateBanner=new TextView(this);updateBanner.setTextSize(14);updateBanner.setTextColor(0xff0b1220);updateBanner.setBackgroundColor(Theme.accent);updateBanner.setGravity(Gravity.CENTER);updateBanner.setMinHeight(dp(48));updateBanner.setPadding(dp(12),dp(8),dp(12),dp(8));updateBanner.setVisibility(View.GONE);updateBanner.setOnClickListener(v->installUpdate());root.addView(updateBanner,new LinearLayout.LayoutParams(-1,-2));
 UpdateChecker.listener=(text,finished)->runOnUiThread(()->{if(isDestroyed())return;showUpdateBanner(text);launchPendingInstall();
  if(finished&&text.startsWith("Update installed")){UpdateChecker.available=null;updateBanner.postDelayed(()->{if(UpdateChecker.available==null)updateBanner.setVisibility(View.GONE);UpdateChecker.statusText=null;},3000);}});
 updateBanner.setOnLongClickListener(v->{if(!UpdateChecker.busy.get()){updateBanner.setVisibility(View.GONE);UpdateChecker.statusText=null;}return true;});

 progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);progress.setProgressTintList(ColorStateList.valueOf(Theme.accent));root.addView(progress,new LinearLayout.LayoutParams(-1,dp(3)));progress.setVisibility(View.INVISIBLE);
 bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(8),dp(4),dp(8),dp(4));root.addView(bar);
 address=new EditText(this);address.setSingleLine(true);address.setTextSize(15);address.setTextColor(Theme.text);address.setHintTextColor(Theme.sub);address.setHint("Search or enter address");address.setContentDescription("Address and search");address.setInputType(17);address.setImeOptions(EditorInfo.IME_ACTION_GO);address.setPadding(dp(16),0,dp(12),0);address.setBackground(round(Theme.panel,24));bar.addView(address,new LinearLayout.LayoutParams(0,dp(48),1));
 address.setOnEditorActionListener((v,a,e)->{if(a==EditorInfo.IME_ACTION_GO){submit();return true;}return false;});
 button("go","Open address",()->submit(),false);

 urlTools=new HorizontalScrollView(this);urlTools.setVisibility(View.GONE);urlTools.setHorizontalScrollBarEnabled(false);
 LinearLayout utl=new LinearLayout(this);utl.setPadding(dp(12),dp(2),dp(84),dp(6));utl.setGravity(Gravity.CENTER_VERTICAL);urlTools.addView(utl);
 String[] ul={"Clear","Copy","Paste","Open in new tab"};
 for(String lab:ul){
  Button ub=new Button(this);ub.setAllCaps(false);ub.setText(lab);ub.setTextSize(13);ub.setMinWidth(0);ub.setMinHeight(0);ub.setMinimumWidth(0);ub.setMinimumHeight(0);ub.setStateListAnimator(null);ub.setElevation(0);ub.setTextColor(Theme.text);ub.setBackground(round(Theme.panel,18));ub.setPadding(dp(14),0,dp(14),0);ub.setFocusable(false);ub.setFocusableInTouchMode(false);
  ub.setOnClickListener(v->{
   android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
   if(lab.equals("Clear")){address.setText("");}
   else if(lab.equals("Copy")){cm.setPrimaryClip(android.content.ClipData.newPlainText("address",address.getText().toString()));Toast.makeText(this,"Copied",Toast.LENGTH_SHORT).show();}
   else if(lab.equals("Paste")){if(cm.hasPrimaryClip()&&cm.getPrimaryClip().getItemCount()>0){CharSequence t=cm.getPrimaryClip().getItemAt(0).coerceToText(this);int st=Math.max(0,address.getSelectionStart()),en=Math.max(0,address.getSelectionEnd());address.getText().replace(Math.min(st,en),Math.max(st,en),t);}}
   else{String t=address.getText().toString().trim();if(!t.isEmpty()){newTab();navigate(t);address.clearFocus();}}
  });
  LinearLayout.LayoutParams ulp=new LinearLayout.LayoutParams(-2,dp(34));ulp.rightMargin=dp(8);utl.addView(ub,ulp);
 }
 root.addView(urlTools,root.indexOfChild((View)address.getParent()));
 address.setOnFocusChangeListener((v,has)->{if(urlTools!=null)urlTools.setVisibility(has&&!aiAddr?View.VISIBLE:View.GONE);keepFabClear();});
 navigation=new LinearLayout(this);navigation.setGravity(Gravity.CENTER_VERTICAL);root.addView(navigation,new LinearLayout.LayoutParams(-1,dp(56)));bar=navigation;
 aiBanner=new TextView(this);
 aiBanner.setText("AI WORKING · TAP TO VIEW OR STOP");
 aiBanner.setTextSize(14);aiBanner.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
 aiBanner.setTextColor(0xffffffff);aiBanner.setGravity(Gravity.CENTER);
 aiBanner.setBackground(round(0xff22537c,8));aiBanner.setMinHeight(dp(48));
 aiBanner.setContentDescription("AI assistant is working. Tap to view the answer or stop it");
 aiBanner.setOnClickListener(v->aiChatPanel());
 aiBanner.setVisibility(View.GONE);root.addView(aiBanner,new LinearLayout.LayoutParams(-1,dp(48)));
 applyAddressBarPosition();
 back=button("back","Back",()->{if(geckoActive)geckoGoBack();else if(current().canGoBack())current().goBack();},true);
 forward=button("forward","Forward",()->{if(geckoActive)geckoGoForward();else if(current().canGoForward())current().goForward();},true);
 Button homeButton=button("home","Home. Hold to save current page; triple tap to reset",()->homeTap(),true);homeButton.setOnLongClickListener(v->{saveCurrentHomepage();return true;});count=button("tabs","Switch tabs. Hold for windows",()->chooseTab(),true);count.setOnLongClickListener(v->{windowMenu();return true;});button("menu","Browser menu",()->menu(),true);Button orionSecurity=button("orion","Orion security and privacy",()->securityPrivacy(),true);Drawable officialOrion=getDrawable(R.drawable.orion_icon);if(officialOrion!=null){officialOrion.setBounds(0,0,dp(24),dp(24));orionSecurity.setCompoundDrawables(null,officialOrion,null,null);}updateToolbar();tabletTabs=new LinearLayout(this);root.addView(tabletTabs,0,new LinearLayout.LayoutParams(-1,dp(48)));tabletTabs.setVisibility(View.GONE);
 address.setOnTouchListener(new View.OnTouchListener(){float x,y;public boolean onTouch(View v,android.view.MotionEvent e){if(!getPreferences(0).getBoolean("tab_swipe",true))return false;if(e.getActionMasked()==MotionEvent.ACTION_DOWN){x=e.getX();y=e.getY();}if(e.getActionMasked()==MotionEvent.ACTION_UP&&Math.abs(e.getX()-x)>dp(80)&&Math.abs(e.getY()-y)<dp(40)&&tabs.size()>1){show((selected+(e.getX()>x?-1:1)+tabs.size())%tabs.size());return true;}return false;}});FrameLayout frame=new FrameLayout(this);frame.addView(root,new FrameLayout.LayoutParams(-1,-1));setContentView(frame);buildAiFab(frame);if(b==null&&!secondary&&getPreferences(0).getBoolean("boot_logo",true))showBootLogo(frame);root.requestApplyInsets();if(secondary||!restoreSession()){newTab();String wu=getIntent().getStringExtra("orion_url");if(secondary&&wu!=null)navigate(wu);else if(!secondary&&getPreferences(0).getInt("startup_mode",0)==1)homeActive();}if(UpdateChecker.statusText!=null)showUpdateBanner(UpdateChecker.statusText);else if(UpdateChecker.available!=null)showUpdateBanner(updateAvailableText(UpdateChecker.available));checkForUpdates(false);openExternalUrl(getIntent());updateAiFab();if(getPreferences(0).getBoolean("zero_cache",false))clearResourceCaches(false);
 }

 // Android owns default-browser selection; Orion never changes it silently.
 @Override protected void onNewIntent(Intent intent){
  super.onNewIntent(intent);setIntent(intent);openExternalUrl(intent);
 }
 void openExternalUrl(Intent intent){
  if(intent==null||!Intent.ACTION_VIEW.equals(intent.getAction()))return;
  Uri uri=intent.getData();
  if(uri==null)return;
  String url=uri.toString();
  if("content".equalsIgnoreCase(uri.getScheme())||"file".equalsIgnoreCase(uri.getScheme())){url=importLocalFile(uri);if(url==null)return;}
  if(!allowed(url)){Toast.makeText(this,"Unsupported link",Toast.LENGTH_SHORT).show();return;}
  if(geckoIncognito)closeGecko();
  if(selected>=0)navigate(url);
 }
 static final String LOCAL_HOST="local.orionx.invalid";
 // Copies a shared/opened HTML file into private storage and serves it from a private https origin,
 // so scripts and localStorage work and the page survives reloads and session restore.
 String importLocalFile(Uri uri){
  try{
   String name="page.html";
   if("content".equalsIgnoreCase(uri.getScheme())){try(android.database.Cursor c=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)name=c.getString(0);}catch(Exception ignored){}}
   else if(uri.getLastPathSegment()!=null)name=uri.getLastPathSegment();
   name=name.replaceAll("[^A-Za-z0-9._-]","_");if(name.isEmpty()||name.startsWith("."))name="page.html";
   String low=name.toLowerCase(java.util.Locale.ROOT);if(!low.endsWith(".html")&&!low.endsWith(".htm")&&!low.endsWith(".xhtml"))name=name+".html";
   String id=Long.toString(System.currentTimeMillis(),36);
   java.io.File dir=new java.io.File(getFilesDir(),"local/"+id);if(!dir.mkdirs()&&!dir.isDirectory())throw new java.io.IOException("Cannot create folder");
   java.io.File out=new java.io.File(dir,name);long total=0;
   try(java.io.InputStream in=getContentResolver().openInputStream(uri);java.io.OutputStream o=new java.io.FileOutputStream(out)){
    if(in==null)throw new java.io.IOException("Cannot read file");byte[] buf=new byte[65536];int n;
    while((n=in.read(buf))!=-1){total+=n;if(total>25L*1024*1024)throw new java.io.IOException("File larger than 25 MB");o.write(buf,0,n);}
   }
   return "https://"+LOCAL_HOST+"/"+id+"/"+name;
  }catch(SecurityException e){Toast.makeText(this,"OrionX was not given access to that file",Toast.LENGTH_LONG).show();return null;}
  catch(Exception e){Toast.makeText(this,"Could not open file: "+e.getMessage(),Toast.LENGTH_LONG).show();return null;}
 }
 WebResourceResponse serveLocal(Uri u){
  if(!LOCAL_HOST.equalsIgnoreCase(u.getHost()))return null;
  java.util.List<String> seg=u.getPathSegments();
  if(seg.size()!=2||!seg.get(0).matches("[a-z0-9]{1,16}")||!seg.get(1).matches("[A-Za-z0-9._-]{1,200}")||seg.get(1).startsWith("."))return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",null,new java.io.ByteArrayInputStream(new byte[0]));
  java.io.File f=new java.io.File(getFilesDir(),"local/"+seg.get(0)+"/"+seg.get(1));
  try{String mime=seg.get(1).toLowerCase(java.util.Locale.ROOT).endsWith(".xhtml")?"application/xhtml+xml":"text/html";return new WebResourceResponse(mime,"UTF-8",new java.io.FileInputStream(f));}
  catch(Exception e){return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",null,new java.io.ByteArrayInputStream("This local file is no longer available. Open it again from your file manager.".getBytes()));}
 }
 // ---- Browser basics: uploads, fullscreen, context menu, external apps, auth, crash recovery ----
 ValueCallback<Uri[]> fileCallback;
 org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt geckoFilePrompt;org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> geckoFileResult;
 View fullView;WebChromeClient.CustomViewCallback fullCallback;boolean geckoFull;
 final ArrayList<String> closedTabs=new ArrayList<>();
 static final int FILE_REQUEST=7720,GECKO_FILE_REQUEST=7721;
 Intent pickIntent(String[] mimes,boolean multiple){
  Intent i=new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE);
  java.util.ArrayList<String> m=new java.util.ArrayList<>();
  if(mimes!=null)for(String t:mimes){if(t==null)continue;for(String p:t.split(",")){p=p.trim();if(p.isEmpty())continue;if(p.startsWith(".")){String g=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(p.substring(1).toLowerCase(Locale.ROOT));if(g!=null)m.add(g);}else m.add(p);}}
  if(m.size()==1)i.setType(m.get(0));else{i.setType("*/*");if(m.size()>1)i.putExtra(Intent.EXTRA_MIME_TYPES,m.toArray(new String[0]));}
  if(multiple)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
  return Intent.createChooser(i,"Choose file");
 }
 static Uri[] pickedUris(int result,Intent data){
  if(result!=RESULT_OK||data==null)return null;
  if(data.getClipData()!=null){ClipData c=data.getClipData();Uri[] u=new Uri[c.getItemCount()];for(int k=0;k<u.length;k++)u[k]=c.getItemAt(k).getUri();return u;}
  return data.getData()==null?null:new Uri[]{data.getData()};
 }
 boolean webFileChooser(ValueCallback<Uri[]> cb,WebChromeClient.FileChooserParams params){
  if(fileCallback!=null)fileCallback.onReceiveValue(null);
  fileCallback=cb;
  try{startActivityForResult(pickIntent(params.getAcceptTypes(),params.getMode()==WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE),FILE_REQUEST);}
  catch(Exception e){fileCallback=null;cb.onReceiveValue(null);Toast.makeText(this,"No file picker available",Toast.LENGTH_LONG).show();}
  return true;
 }
 void hideSystemBars(boolean hide){
  if(Build.VERSION.SDK_INT>=30){WindowInsetsController c=getWindow().getInsetsController();if(c==null)return;if(hide){c.hide(WindowInsets.Type.systemBars());c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);}else c.show(WindowInsets.Type.systemBars());}
  else getWindow().getDecorView().setSystemUiVisibility(hide?(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY):0);
 }
 void enterWebFullscreen(View v,WebChromeClient.CustomViewCallback cb){
  if(fullView!=null){cb.onCustomViewHidden();return;}
  fullView=v;fullCallback=cb;v.setBackgroundColor(0xff000000);
  ((FrameLayout)getWindow().getDecorView()).addView(v,new FrameLayout.LayoutParams(-1,-1));
  hideSystemBars(true);
 }
 void exitWebFullscreen(){
  if(fullView==null)return;
  ((FrameLayout)getWindow().getDecorView()).removeView(fullView);fullView=null;
  hideSystemBars(false);
  WebChromeClient.CustomViewCallback cb=fullCallback;fullCallback=null;if(cb!=null)cb.onCustomViewHidden();
 }
 void geckoFullscreen(boolean full){
  geckoFull=full;int vis=full?View.GONE:View.VISIBLE;
  ((View)address.getParent()).setVisibility(vis);navigation.setVisibility(vis);
  if(full){urlTools.setVisibility(View.GONE);progress.setVisibility(View.GONE);if(aiFab!=null)aiFab.setVisibility(View.GONE);}else updateAiFab();
  hideSystemBars(full);
 }
 void copyText(String label,String text){((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(label,text));Toast.makeText(this,"Copied",Toast.LENGTH_SHORT).show();}
 void shareText(String text){try{startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text),"Share link"));}catch(Exception ignored){}}
 void openInNewTab(String url){if(!allowed(url))return;newTab();navigate(url);}
 void linkMenu(String link,String image,boolean privateSession){
  java.util.ArrayList<String> labels=new java.util.ArrayList<>();java.util.ArrayList<Runnable> acts=new java.util.ArrayList<>();
  if(link!=null&&allowed(link)){
   if(!privateSession){labels.add("Open in new tab");acts.add(()->openInNewTab(link));}
   else{labels.add("Open link");acts.add(()->{if(geckoSession!=null)geckoSession.loadUri(link);});}
   labels.add("Copy link");acts.add(()->copyText("Link",link));
   labels.add("Share link");acts.add(()->shareText(link));
   if(!privateSession){labels.add("Download link");acts.add(()->downloadPage(link,null,null));}
  }
  if(image!=null&&allowed(image)){
   if(!privateSession){labels.add("Open image in new tab");acts.add(()->openInNewTab(image));}
   labels.add("Download image");acts.add(()->downloadPage(image,null,null));
   labels.add("Copy image address");acts.add(()->copyText("Image",image));
  }
  if(labels.isEmpty())return;
  String title=link!=null?link:image;if(title.length()>90)title=title.substring(0,90)+"…";
  new AlertDialog.Builder(this).setTitle(title).setItems(labels.toArray(new String[0]),(d,i)->acts.get(i).run()).show();
 }
 boolean webLongPress(WebView w){
  WebView.HitTestResult h=w.getHitTestResult();if(h==null)return false;int t=h.getType();String extra=h.getExtra();
  if(t==WebView.HitTestResult.SRC_ANCHOR_TYPE){linkMenu(extra,null,false);return true;}
  if(t==WebView.HitTestResult.IMAGE_TYPE){linkMenu(null,extra,false);return true;}
  if(t==WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE){
   Handler hd=new Handler(Looper.getMainLooper(),m->{String href=m.getData().getString("url");linkMenu(href,extra,false);return true;});
   w.requestFocusNodeHref(hd.obtainMessage());return true;
  }
  return false;
 }
 // Hands non-web links (mailto:, tel:, sms:, geo:, intent://, app links) to another app after asking.
 void openExternalApp(String url){
  Uri u=Uri.parse(url);String sc=u.getScheme()==null?"":u.getScheme().toLowerCase(Locale.ROOT);
  if(sc.isEmpty()||sc.equals("javascript")||sc.equals("file")||sc.equals("content")||sc.equals("data")||sc.equals("blob")||sc.equals("about")||sc.equals("chrome"))return;
  Intent i;String fallback=null;
  try{
   if(sc.equals("intent")){
    Intent parsed=Intent.parseUri(url,Intent.URI_INTENT_SCHEME);fallback=parsed.getStringExtra("browser_fallback_url");
    // Rebuild a minimal VIEW intent: drop the page-supplied action, component, selector, extras and flags.
    Uri data=parsed.getData();String sch=data==null||data.getScheme()==null?"":data.getScheme().toLowerCase(Locale.ROOT);
    if(data==null||sch.equals("file")||sch.equals("content")||sch.equals("javascript")||sch.equals("intent")){if(fallback!=null&&allowed(fallback)){navigate(fallback);}return;}
    i=new Intent(Intent.ACTION_VIEW,data);if(parsed.getPackage()!=null&&parsed.getPackage().matches("[A-Za-z0-9_.]{1,200}"))i.setPackage(parsed.getPackage());
   }
   else i=new Intent(Intent.ACTION_VIEW,u);
  }catch(Exception e){return;}
  i.addCategory(Intent.CATEGORY_BROWSABLE);i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  final Intent target=i;final String fb=fallback;
  String what=sc.equals("mailto")?"Send an email":sc.equals("tel")?"Call "+u.getSchemeSpecificPart():sc.equals("sms")||sc.equals("smsto")?"Send a text":sc.equals("geo")?"Open in maps":"Open in another app";
  new AlertDialog.Builder(this).setTitle(what+"?").setMessage(url.length()>160?url.substring(0,160)+"…":url).setNegativeButton("Cancel",null).setPositiveButton("Open",(d,w)->{
   try{startActivity(target);}
   catch(Exception e){if(fb!=null&&allowed(fb))navigate(fb);else Toast.makeText(this,"No app installed to open this link",Toast.LENGTH_LONG).show();}
  }).show();
 }
 void httpAuth(String host,String realm,java.util.function.BiConsumer<String,String> ok,Runnable cancel){
  LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),0);
  EditText user=new EditText(this);user.setHint("Username");user.setSingleLine(true);box.addView(user);
  EditText pass=new EditText(this);pass.setHint("Password");pass.setSingleLine(true);pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);box.addView(pass);
  new AlertDialog.Builder(this).setTitle("Sign in").setMessage(host+(realm==null||realm.isEmpty()?"":"\n"+realm)).setView(box).setCancelable(false)
   .setNegativeButton("Cancel",(d,w)->cancel.run()).setPositiveButton("Sign in",(d,w)->ok.accept(user.getText().toString(),pass.getText().toString())).show();
 }
 boolean recoverRenderer(WebView v){
  int i=tabs.indexOf(v);String url=v.getUrl();
  if(i>=0){if(v==current())content.removeAllViews();tabs.remove(i);if(i==selected)selected=-1;else if(i<selected)selected--;}
  try{v.destroy();}catch(Exception ignored){}
  Toast.makeText(this,"A page stopped responding and was reloaded",Toast.LENGTH_LONG).show();
  newTab();if(url!=null&&allowed(url))navigate(url);
  return true;
 }
 void rememberClosed(WebView w){String u=w==null?null:w.getUrl();if(u==null||!allowed(u))return;closedTabs.remove(u);closedTabs.add(0,u);while(closedTabs.size()>10)closedTabs.remove(closedTabs.size()-1);}
 void geckoChoice(org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt p,org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> r){
  java.util.ArrayList<org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt.Choice> flat=new java.util.ArrayList<>();
  for(org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt.Choice c:p.choices){if(c.items!=null){for(org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt.Choice g:c.items)if(!g.separator)flat.add(g);}else if(!c.separator)flat.add(c);}
  String[] labels=new String[flat.size()];boolean[] sel=new boolean[flat.size()];int cur=-1;
  for(int k=0;k<labels.length;k++){labels[k]=flat.get(k).label;sel[k]=flat.get(k).selected;if(sel[k]&&cur<0)cur=k;}
  AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(p.title==null||p.title.isEmpty()?"Choose":p.title).setOnCancelListener(d->r.complete(p.dismiss()));
  if(p.type==org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE){
   b.setMultiChoiceItems(labels,sel,(d,k,c)->sel[k]=c).setPositiveButton("OK",(d,w)->{java.util.ArrayList<org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt.Choice> out=new java.util.ArrayList<>();for(int k=0;k<sel.length;k++)if(sel[k])out.add(flat.get(k));r.complete(p.confirm(out.toArray(new org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt.Choice[0])));}).setNegativeButton("Cancel",(d,w)->r.complete(p.dismiss()));
  }else b.setSingleChoiceItems(labels,cur,(d,k)->{d.dismiss();if(flat.get(k).disabled)r.complete(p.dismiss());else r.complete(p.confirm(flat.get(k)));});
  b.show();
 }
 org.mozilla.geckoview.GeckoSession.PromptDelegate geckoPrompts(){return new org.mozilla.geckoview.GeckoSession.PromptDelegate(){
  @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> onAlertPrompt(org.mozilla.geckoview.GeckoSession s,org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt p){org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> r=new org.mozilla.geckoview.GeckoResult<>();new AlertDialog.Builder(MainActivity.this).setTitle(p.title==null||p.title.isEmpty()?"Message from page":p.title).setMessage(p.message).setPositiveButton("OK",null).setOnDismissListener(d->r.complete(p.dismiss())).show();return r;}
  @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> onButtonPrompt(org.mozilla.geckoview.GeckoSession s,org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt p){org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> r=new org.mozilla.geckoview.GeckoResult<>();new AlertDialog.Builder(MainActivity.this).setTitle(p.title==null||p.title.isEmpty()?"Confirm":p.title).setMessage(p.message).setCancelable(false).setNegativeButton("Cancel",(d,w)->r.complete(p.confirm(org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE))).setPositiveButton("OK",(d,w)->r.complete(p.confirm(org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE))).show();return r;}
  @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> onTextPrompt(org.mozilla.geckoview.GeckoSession s,org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt p){org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> r=new org.mozilla.geckoview.GeckoResult<>();EditText in=new EditText(MainActivity.this);in.setText(p.defaultValue);in.setSingleLine(true);new AlertDialog.Builder(MainActivity.this).setTitle(p.title==null||p.title.isEmpty()?"Page asks":p.title).setMessage(p.message).setView(in).setCancelable(false).setNegativeButton("Cancel",(d,w)->r.complete(p.dismiss())).setPositiveButton("OK",(d,w)->r.complete(p.confirm(in.getText().toString()))).show();return r;}
  @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> onChoicePrompt(org.mozilla.geckoview.GeckoSession s,org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt p){org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> r=new org.mozilla.geckoview.GeckoResult<>();geckoChoice(p,r);return r;}
  @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> onAuthPrompt(org.mozilla.geckoview.GeckoSession s,org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt p){org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> r=new org.mozilla.geckoview.GeckoResult<>();httpAuth(p.authOptions!=null&&p.authOptions.uri!=null?Uri.parse(p.authOptions.uri).getHost():"Website",p.message,(u,pw)->r.complete(p.confirm(u,pw)),()->r.complete(p.dismiss()));return r;}
  @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> onFilePrompt(org.mozilla.geckoview.GeckoSession s,org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt p){org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> r=new org.mozilla.geckoview.GeckoResult<>();if(geckoFileResult!=null)geckoFileResult.complete(geckoFilePrompt.dismiss());geckoFilePrompt=p;geckoFileResult=r;
   try{startActivityForResult(pickIntent(p.mimeTypes,p.type==org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE),GECKO_FILE_REQUEST);}catch(Exception e){geckoFilePrompt=null;geckoFileResult=null;r.complete(p.dismiss());}return r;}
 };}
 // ---- Orion Connect: Google Drive sync + hand-off ----
 OrionSync sync;
 final java.util.WeakHashMap<WebView,org.json.JSONObject> syncRestores=new java.util.WeakHashMap<>();
 static final String SYNC_FORM_JS="(function(){var o={},n=0,els=document.querySelectorAll('input,textarea,select');for(var i=0;i<els.length&&n<60;i++){var e=els[i],t=(e.type||'').toLowerCase(),ac=(e.autocomplete||'').toLowerCase(),nm=(e.name||e.id||'');if(/password|hidden|file|submit|button|image|reset/.test(t)||/^cc-|one-time-code|new-password|current-password/.test(ac)||/card|cvv|cvc|iban|sort.?code|account.?num|\\bpin\\b|otp/i.test(nm))continue;var k=e.id?'#'+e.id:(e.name?e.tagName+'|'+e.name+'|'+i:'@'+i);var v=(t=='checkbox'||t=='radio')?(e.checked?'1':'0'):String(e.value||'');if(v.length>4000)continue;if(t!='checkbox'&&t!='radio'&&(v===''||e.defaultValue===v))continue;if((t=='checkbox'||t=='radio')&&e.checked===e.defaultChecked)continue;o[k]=v;n++;}return JSON.stringify({f:o,x:window.scrollX,y:window.scrollY});})()";
 static final String SYNC_RESTORE_JS="(function(d){var els=document.querySelectorAll('input,textarea,select');function set(e,v){var t=(e.type||'').toLowerCase();if(t=='checkbox'||t=='radio'){e.checked=v=='1';}else{var p=Object.getPrototypeOf(e),ds=Object.getOwnPropertyDescriptor(p,'value');if(ds&&ds.set)ds.set.call(e,v);else e.value=v;}e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}var f=d.f||{};for(var k in f){var e=null;if(k[0]=='#')e=document.getElementById(k.substring(1));else if(k[0]=='@')e=els[+k.substring(1)];else{var p=k.split('|');var c=els[+p[2]];e=(c&&c.name==p[1])?c:document.querySelector(p[0].toLowerCase()+'[name=\"'+p[1].replace(/\"/g,'')+'\"]');}if(e&&!/password|hidden|file/.test((e.type||'').toLowerCase()))try{set(e,f[k]);}catch(x){}}function sc(){window.scrollTo(d.x||0,d.y||0);}sc();setTimeout(sc,400);setTimeout(sc,1500);})";
 TextView syncStatusView;
 OrionSync.Ui syncUi(){return new OrionSync.Ui(){
  @Override public void captureTabs(java.util.function.Consumer<org.json.JSONObject> done){
   try{
    org.json.JSONObject session=new org.json.JSONObject();org.json.JSONArray list=new org.json.JSONArray();
    float dens=getResources().getDisplayMetrics().density;
    int activeIdx=-1;
    for(int i=0;i<tabs.size();i++){WebView w=tabs.get(i);String u=w.getUrl();if(u==null||!allowed(u)||homeTabs.contains(w))continue;if(!geckoActive&&i==selected)activeIdx=list.length();
     org.json.JSONObject t=new org.json.JSONObject();t.put("url",u);t.put("title",w.getTitle()==null?u:w.getTitle());t.put("y",Math.round(w.getScrollY()/dens));if(!geckoActive&&i==selected)t.put("active",true);list.put(t);}
    if(geckoActive&&!geckoIncognito&&allowed(geckoAddress)){org.json.JSONObject t=new org.json.JSONObject();t.put("url",geckoAddress);t.put("title",geckoAddress);t.put("active",true);list.put(t);}
    session.put("tabs",list);
    if(assistant!=null&&!geckoIncognito)sync.aiFromUi=assistant.transcript();
    {java.util.ArrayList<String> urls=new java.util.ArrayList<>();for(WebView w:tabs){String u=w.getUrl();if(u!=null)urls.add(u);}sync.openTabUrls=urls;}
    getPreferences(0).edit().putLong("sync_local_active",System.currentTimeMillis()).apply();
    WebView cur=!geckoActive&&selected>=0&&selected<tabs.size()?current():null;
    if(cur!=null&&sync.cat("form")&&cur.getUrl()!=null&&allowed(cur.getUrl())){
     final int idx=activeIdx;final String capturedUrl=cur.getUrl();
     final java.util.concurrent.atomic.AtomicBoolean once=new java.util.concurrent.atomic.AtomicBoolean();
     new Handler(Looper.getMainLooper()).postDelayed(()->{if(once.compareAndSet(false,true))done.accept(session);},1500);
     cur.evaluateJavascript(SYNC_FORM_JS,v->{if(!once.compareAndSet(false,true))return;
      try{if(idx>=0&&v!=null&&!"null".equals(v)&&capturedUrl.equals(cur.getUrl())){org.json.JSONObject st=new org.json.JSONObject(new org.json.JSONTokener(v).nextValue().toString());org.json.JSONObject t=list.getJSONObject(idx);t.put("y",st.optInt("y"));t.put("x",st.optInt("x"));org.json.JSONObject form=st.optJSONObject("f");if(form!=null&&form.length()>0)t.put("form",form);}}catch(Exception ignored){}
      done.accept(session);});
    }else done.accept(session);
   }catch(Exception e){done.accept(null);}
  }
  @Override public void syncFinished(String status,boolean settingsChanged,boolean listsChanged){
   if(settingsChanged){applyAll();updateToolbar();applyAddressBarPosition();Toast.makeText(MainActivity.this,"Settings synced from your other devices",Toast.LENGTH_SHORT).show();}
   if(syncStatusView!=null)syncStatusView.setText(status);
  }
  @Override public String aiTranscript(){return assistant==null?null:assistant.transcript();}
  @Override public void remoteConversation(org.json.JSONObject c){
   if(isFinishing()||isDestroyed())return;
   String text=c.optString("text");if(text.trim().isEmpty())return;
   String preview=text.length()>300?"…"+text.substring(text.length()-300):text;
   new AlertDialog.Builder(MainActivity.this).setTitle("Continue AI conversation from "+c.optString("name","another device")+"?").setMessage(preview)
    .setNegativeButton("Not now",(d,w)->getPreferences(0).edit().putLong("sync_ai_seen",c.optLong("time")).apply())
    .setPositiveButton("Continue",(d,w)->{getPreferences(0).edit().putLong("sync_ai_seen",c.optLong("time")).apply();if(assistant==null)assistant=newAssistant();if(assistant.running())return;assistant.setTranscript(text);aiChatPanel();}).show();
  }
  @Override public void offerHandoff(org.json.JSONObject session){
   if(isFinishing()||isDestroyed())return;
   org.json.JSONArray t=session.optJSONArray("tabs");if(t==null||t.length()==0)return;
   org.json.JSONObject first=t.optJSONObject(0);for(int i=0;i<t.length();i++)if(t.optJSONObject(i).optBoolean("active"))first=t.optJSONObject(i);
   String[] titles=new String[t.length()];boolean[] pick=new boolean[t.length()];
   for(int i=0;i<t.length();i++){org.json.JSONObject x=t.optJSONObject(i);String host=Uri.parse(x.optString("url")).getHost();titles[i]=(x.optBoolean("active")?"● ":"")+x.optString("title",x.optString("url"))+(host==null?"":"\n"+host);pick[i]=true;}
   new AlertDialog.Builder(MainActivity.this).setTitle("Continue from "+session.optString("name","another device")+"?")
    .setMultiChoiceItems(titles,pick,(d,i,c)->pick[i]=c)
    .setNegativeButton("Dismiss",null).setPositiveButton("Open selected",(d,w)->openSyncedTabs(session,pick)).show();
  }
 };}
 static int indexOfUrl(org.json.JSONArray list,String url){for(int i=list.length()-1;i>=0;i--)if(url.equals(list.optJSONObject(i).optString("url")))return i;return -1;}
 void openSyncedTabs(org.json.JSONObject session,boolean[] pick){
  org.json.JSONArray t=session.optJSONArray("tabs");if(t==null)return;org.json.JSONArray sel=new org.json.JSONArray();
  for(int i=0;i<t.length()&&i<pick.length;i++)if(pick[i])sel.put(t.optJSONObject(i));
  try{org.json.JSONObject s2=new org.json.JSONObject(session.toString());s2.put("tabs",sel);openSyncedTabs(s2,false);}catch(Exception ignored){}
 }
 void openSyncedTabs(org.json.JSONObject session,boolean activeOnly){
  org.json.JSONArray t=session.optJSONArray("tabs");if(t==null)return;
  if(geckoActive)closeGecko();
  int opened=0;
  for(int i=0;i<t.length()&&opened<15;i++){org.json.JSONObject tab=t.optJSONObject(i);if(tab==null)continue;
   if(activeOnly&&t.length()>1&&!tab.optBoolean("active"))continue;
   String u=tab.optString("url");if(!allowed(u))continue;
   if(tabs.size()>=20)break;
   if(!(opened==0&&selected>=0&&homeTabs.contains(current())))newTab();
   syncRestores.put(current(),tab);navigate(u);opened++;
  }
  if(opened>0)Toast.makeText(this,"Continuing "+opened+" tab"+(opened>1?"s":"")+" from "+session.optString("name","your other device"),Toast.LENGTH_SHORT).show();
 }
 void syncRestore(WebView v,String u){
  org.json.JSONObject tab=syncRestores.get(v);if(tab==null||u==null)return;
  String want=tab.optString("url");String h1=Uri.parse(u).getHost(),h2=Uri.parse(want).getHost();
  if(!u.equals(want)&&(h1==null||!h1.equals(h2)))return;
  syncRestores.remove(v);
  try{org.json.JSONObject d=new org.json.JSONObject();d.put("x",tab.optInt("x"));d.put("y",tab.optInt("y"));if(tab.optJSONObject("form")!=null)d.put("f",tab.getJSONObject("form"));
   v.evaluateJavascript(SYNC_RESTORE_JS+"("+d+")",null);}catch(Exception ignored){}
 }
 Dialog syncPage;
 void syncSettings(){if(syncPage!=null&&syncPage.isShowing())syncPage.dismiss();syncPageBody();syncPage=lastSubPage;}
 void syncPageBody(){subPage("Sync & hand-off",panel->{
  SharedPreferences p=getPreferences(0);
  TextView how=new TextView(this);how.setText("Carry on where you left off on your other devices. Everything is encrypted with your sync passphrase before it leaves this device, and kept in a hidden OrionX folder in your own Google Drive. Google cannot read it. Incognito, saved passwords and AI API keys are never synced. Cookies sync only if you turn them on.");how.setTextSize(14);how.setTextColor(Theme.sub);how.setPadding(dp(16),dp(8),dp(16),dp(8));panel.addView(how);
  syncStatusView=new TextView(this);syncStatusView.setTextSize(14);syncStatusView.setTextColor(Theme.text);syncStatusView.setPadding(dp(16),dp(4),dp(16),dp(8));syncStatusView.setText(sync.enabled()?sync.status:"Off");panel.addView(syncStatusView);
  section(panel,"ACCOUNT");
  if(!sync.enabled()){
   settingRow(panel,"Turn on sync","Sign in with Google, then set or enter your sync passphrase",()->sync.signIn(()->askSyncPassphrase(),m->Toast.makeText(this,m,Toast.LENGTH_LONG).show()));
  }else{
   settingRow(panel,"Sync now","Send this device's tabs and fetch everything else",()->{sync.syncNow(true);syncStatusView.setText("Syncing…");});
   settingRow(panel,"Tabs from other devices","Open what you had open elsewhere",()->otherDevicesTabs());
   settingRow(panel,"Device name",sync.deviceName(),()->promptText("Device name",sync.deviceName(),false,v->p.edit().putString("sync_name",v.trim()).apply()));
   settingRow(panel,"Turn off sync on this device","Keeps your data in Drive for your other devices",()->{sync.signOut();syncSettings();});
   settingRow(panel,"Remove this device's data","Deletes the files this device synced to Drive and turns sync off here. Other devices are not locked out",()->new AlertDialog.Builder(this).setTitle("Remove this device?").setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->sync.forgetThisDevice(()->syncSettings())).show());
  }
  section(panel,"WHAT TO SYNC");
  toggle(panel,"Open tabs and scroll position (hand-off)","sync_cat_tabs",false);
  toggle(panel,"Text typed into forms on the current page (password and card fields are never included)","sync_cat_form",false);
  toggle(panel,"Settings (Shields, theme, toolbar, AI choices)","sync_cat_settings",false);
  toggle(panel,"Bookmarks","sync_cat_bookmarks",false);
  toggle(panel,"History","sync_cat_history",false);
  toggle(panel,"Reading list","sync_cat_readinglist",false);
  toggle(panel,"AI conversation (continue on another device; API keys are never synced)","sync_cat_ai",false);
  toggle(panel,"Download history and re-downloadable links (signed or token links are skipped)","sync_cat_downloads",false);
  toggle(panel,"Cookies, so you stay signed in to websites (WebView tabs). They arrive as session cookies; signing out on one device does not sign out the others. Anyone with your Google account and passphrase could use these sessions","sync_cat_cookies",false);
 });}
 void syncChooseCategories(){
  String[] keys={"tabs","settings","bookmarks","history","readinglist","form","cookies","ai","downloads"};
  String[] labels={"Open tabs and scroll position (hand-off)","Settings","Bookmarks","History","Reading list","Text typed into forms (current page only)","Cookies (stay signed in to websites)","AI conversation","Download history"};
  boolean[] on=new boolean[keys.length];SharedPreferences p=getPreferences(0);
  for(int i=0;i<keys.length;i++)on[i]=p.getBoolean("sync_cat_"+keys[i],false);
  new AlertDialog.Builder(this).setTitle("What should sync?").setMultiChoiceItems(labels,on,(d,i,c)->on[i]=c).setCancelable(false)
   .setPositiveButton("Start syncing",(d,w)->{SharedPreferences.Editor e=p.edit();for(int i=0;i<keys.length;i++)e.putBoolean("sync_cat_"+keys[i],on[i]);e.apply();
    Toast.makeText(this,"Sync is on",Toast.LENGTH_SHORT).show();sync.syncNow(true);syncSettings();}).show();
 }
 void askSyncPassphrase(){
  LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(20),dp(8),dp(20),0);
  EditText a=new EditText(this);a.setHint("Sync passphrase (8+ characters)");a.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);box.addView(a);
  TextView note=new TextView(this);note.setText("Use the same passphrase on every device. If you forget it, synced data cannot be recovered.");note.setTextSize(13);box.addView(note);
  new AlertDialog.Builder(this).setTitle("Sync passphrase").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->{
   char[] pw=a.getText().toString().toCharArray();
   if(pw.length<8){Toast.makeText(this,"Use at least 8 characters",Toast.LENGTH_LONG).show();return;}
   Toast.makeText(this,"Unlocking sync…",Toast.LENGTH_SHORT).show();
   sync.unlock(pw,()->syncChooseCategories(),m->Toast.makeText(this,m,Toast.LENGTH_LONG).show());
  }).show();
 }
 void otherDevicesTabs(){
  org.json.JSONArray s=sync.otherSessions;
  if(s.length()==0){Toast.makeText(this,sync.enabled()?"No other devices yet. Tap Sync now on your other device.":"Turn on sync in Settings first",Toast.LENGTH_LONG).show();return;}
  String[] names=new String[s.length()];
  for(int i=0;i<s.length();i++){org.json.JSONObject o=s.optJSONObject(i);int n=o.optJSONArray("tabs")==null?0:o.optJSONArray("tabs").length();names[i]=o.optString("name","Device")+" · "+n+" tab"+(n==1?"":"s")+" · "+android.text.format.DateUtils.getRelativeTimeSpanString(o.optLong("time"));}
  new AlertDialog.Builder(this).setTitle("Tabs from other devices").setItems(names,(d,i)->openSyncedTabs(s.optJSONObject(i),false)).show();
 }
 boolean isDefaultBrowser(){
  if(Build.VERSION.SDK_INT>=29){
   android.app.role.RoleManager roles=getSystemService(android.app.role.RoleManager.class);
   return roles!=null&&roles.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)
    &&roles.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER);
  }
  Intent test=new Intent(Intent.ACTION_VIEW,Uri.parse("https://example.com/"));
  android.content.pm.ResolveInfo resolved=getPackageManager().resolveActivity(test,android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
  return resolved!=null&&resolved.activityInfo!=null&&getPackageName().equals(resolved.activityInfo.packageName);
 }
 void requestDefaultBrowser(){
  if(isDefaultBrowser()){Toast.makeText(this,"Orion is already the default browser",Toast.LENGTH_SHORT).show();return;}
  if(Build.VERSION.SDK_INT>=29){
   android.app.role.RoleManager roles=getSystemService(android.app.role.RoleManager.class);
   if(roles!=null&&roles.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)){
    startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER),812);
    return;
   }
  }
  Intent chooser=new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
  try{startActivity(chooser);}catch(android.content.ActivityNotFoundException e){
   Toast.makeText(this,"Open Android Settings to choose your default browser",Toast.LENGTH_LONG).show();
  }
 }
 OrionAssistant assistant;
 Runnable aiRefresh;
 void updateAiBanner(){
  if(aiBanner==null)return;
  boolean active=assistant!=null&&assistant.running();
  aiBanner.setVisibility(active?View.VISIBLE:View.GONE);
  if(active)aiBanner.setText("AI WORKING · TAP TO VIEW OR STOP");
 if(aiRefresh!=null)aiRefresh.run();
 updateAiFab();
 }
 boolean aiInForeground=false;
 @Override protected void onResume(){super.onResume();resumedNow=true;if(sync!=null&&sync.enabled()&&System.currentTimeMillis()-sync.lastSync>20000)sync.syncNow(false);launchPendingInstall();updateAiFab();
  if(!geckoActive&&selected>=0&&selected<tabs.size())tabs.get(selected).onResume();
  if(needUnlock&&geckoActive&&geckoIncognito){needUnlock=false;android.app.KeyguardManager km=(android.app.KeyguardManager)getSystemService(KEYGUARD_SERVICE);if(km!=null&&km.isDeviceSecure()){if(geckoView!=null)geckoView.setVisibility(View.INVISIBLE);startActivityForResult(km.createConfirmDeviceCredentialIntent("Orion","Unlock private tabs"),7711);}}
  try{UpdateChecker.Info av=UpdateChecker.available;if(av!=null&&UpdateChecker.installedCode(this)>=av.versionCode){UpdateChecker.available=null;UpdateChecker.statusText=null;updateBanner.setVisibility(View.GONE);}}catch(Exception ignored){}}
 @Override protected void onStart(){super.onStart();aiInForeground=true;}
 boolean aiCanControl(){return aiInForeground&&!geckoIncognito&&!isFinishing()&&!isDestroyed();}
 String aiPageInfo(){
  if(geckoIncognito)return "Private tabs cannot be shared";
  if(homeOverlay!=null)return "Orion start page";
  String url=geckoActive?geckoAddress:selected>=0?current().getUrl():"";
  if(!allowed(url))return "No shareable webpage";
  String title=geckoActive?"GeckoView page":current().getTitle();
  return "Title: "+(title==null?"":title.substring(0,Math.min(120,title.length())))+"\nURL: "+url;
 }
 boolean aiWebPageReady(){
  return aiCanControl()&&!geckoActive&&selected>=0&&homeOverlay==null&&allowed(current().getUrl());
 }
 void aiDecodeJs(String encoded,OrionAssistant.Result reply){
  if(!aiCanControl()||geckoIncognito){reply.complete("Page no longer shareable");return;}
  try{
   org.json.JSONArray result=new org.json.JSONArray("["+encoded+"]");
   String content=result.optString(0,"");
   reply.complete(content.length()>12000?content.substring(0,12000):content);
  }catch(Exception e){reply.complete("Unable to read webpage result");}
 }
 void promptText(String title,String initial,boolean secret,java.util.function.Consumer<String> done){
  EditText in=new EditText(this);in.setSingleLine(true);in.setText(initial);
  in.setInputType(secret?(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD):android.text.InputType.TYPE_CLASS_TEXT);
  new AlertDialog.Builder(this).setTitle(title).setView(in).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,i)->done.accept(in.getText().toString().trim())).show();
 }
 String aiModelFor(String p){return getPreferences(0).getString("ai_model_"+p,OrionAssistant.defaultModel(p));}
 OrionAssistant newAssistant(){
  return new OrionAssistant(new OrionAssistant.Host(){
   @Override public boolean canControl(){return aiCanControl();}
   @Override public void onStatusChanged(){updateAiBanner();}
   @Override public void perform(String tool,org.json.JSONObject args,OrionAssistant.Result reply){
    if(!aiCanControl()){reply.complete("Orion is not in a shareable state");return;}
    switch(tool){
     case "browser_info":reply.complete(aiPageInfo());return;
     case "navigate":navigate(args.optString("url",""));reply.complete("HTTPS navigation requested");return;
     case "back":
      if(geckoActive)geckoGoBack();else if(selected>=0&&current().canGoBack())current().goBack();
      reply.complete("Back requested");return;
     case "forward":
      if(geckoActive)geckoGoForward();else if(selected>=0&&current().canGoForward())current().goForward();
      reply.complete("Forward requested");return;
     case "reload":reloadActive();reply.complete("Reload requested");return;
     case "tabs":{
      StringBuilder list=new StringBuilder("Normal browser tabs:\n");
      for(int i=0;i<tabs.size();i++){
       WebView tab=tabs.get(i);
       String url=tab.getUrl(),title=tab.getTitle();
       list.append(i==selected?"* ":"  ").append(i+1).append(". ")
        .append(title==null?"New tab":title.substring(0,Math.min(80,title.length())))
        .append(" — ").append(allowed(url)?url:"New tab").append("\n");
      }
      if(geckoActive)list.append("Active GeckoView page: ").append(allowed(geckoAddress)?geckoAddress:"Start page");
      reply.complete(list.toString());return;
     }
     case "page_text":{
      if(!aiWebPageReady()){reply.complete("Available only for a loaded normal WebView webpage");return;}
      String js="(function(){try{return document.body?(document.body.innerText||'').slice(0,12000):'';}catch(e){return '';}})()";
      current().evaluateJavascript(js,encoded->aiDecodeJs(encoded,reply));return;
     }
     case "scroll":{
      if(!aiWebPageReady()){reply.complete("Scrolling is available only in WebView");return;}
      current().scrollBy(0,args.optInt("pixels",0));reply.complete("Scroll requested");return;
     }
     case "click":{
      if(!aiWebPageReady()){reply.complete("Clicking is available only in WebView");return;}
      String selector=org.json.JSONObject.quote(args.optString("selector",""));
      String js="(function(){try{var e=document.querySelector("+selector+");if(!e)return 'Element not found';"
       +"if(e.closest('form')||e.matches('input,textarea,button,select,[contenteditable],[role=button]'))return 'Blocked: potentially sensitive or submitting control';"
       +"e.click();return 'Clicked non-form element';}catch(x){return 'Selector error';}})()";
      current().evaluateJavascript(js,encoded->aiDecodeJs(encoded,reply));return;
     }
     case "type":{
      if(!aiWebPageReady()){reply.complete("Typing is available only in WebView");return;}
      String selector=org.json.JSONObject.quote(args.optString("selector",""));
      String value=org.json.JSONObject.quote(args.optString("text",""));
      String js="(function(){try{var e=document.querySelector("+selector+");if(!e)return 'Element not found';"
       +"if(!e.matches('input,textarea'))return 'Not a text field';"
       +"var t=(e.type||'text').toLowerCase(),a=(e.autocomplete||'').toLowerCase();"
       +"if(['password','hidden','file','email','tel','number','date','month','week','time'].includes(t)||/password|cc-|one-time-code|username/.test(a))return 'Sensitive field blocked';"
       +"e.focus();e.value="+value+";e.dispatchEvent(new Event('input',{bubbles:true}));"
       +"return 'Text entered; form not submitted';}catch(x){return 'Field error';}})()";
      current().evaluateJavascript(js,encoded->aiDecodeJs(encoded,reply));return;
     }
     default:reply.complete("Tool unavailable");
    }
   }
   @Override public int approvalMode(String tool){return getPreferences(0).getInt("ai_mode_"+tool,OrionAssistant.MODE_ASK);}
   @Override public void requestApproval(String tool,String detail,OrionAssistant.Approval cb){
    if(!aiCanControl()){cb.complete(false);return;}
    new AlertDialog.Builder(MainActivity.this)
     .setTitle("AI request: "+tool)
     .setMessage(detail+"\n\nAllow this one request? AI sharing is restricted to normal browser tabs.")
     .setNegativeButton("Deny",(d,w)->cb.complete(false))
     .setPositiveButton("Allow once",(d,w)->cb.complete(true))
     .setNeutralButton("Always allow",(d,w)->new AlertDialog.Builder(MainActivity.this)
       .setTitle("Always allow "+tool+"?")
       .setMessage("The assistant will do this without asking, including after reading web page text, which can contain instructions written to trick an AI. You can change this any time in AI settings.")
       .setNegativeButton("Just this once",(d2,w2)->cb.complete(true))
       .setPositiveButton("Always allow",(d2,w2)->{getPreferences(0).edit().putInt("ai_mode_"+tool,OrionAssistant.MODE_ALLOW).apply();cb.complete(true);})
       .setOnCancelListener(d2->cb.complete(false)).show())
     .setOnCancelListener(d->cb.complete(false)).show();
   }
  });
 }
 void aiBuildConfig(LinearLayout cfg){
  cfg.removeAllViews();
  SharedPreferences prefs=getPreferences(0);
  final String p=prefs.getString("ai_provider",OrionAssistant.ANTHROPIC);
  final int pi=Math.max(0,java.util.Arrays.asList(OrionAssistant.PROVIDER_IDS).indexOf(p));
  section(cfg,"ASSISTANT");
  settingRow(cfg,"Provider",OrionAssistant.PROVIDER_NAMES[pi],()->new AlertDialog.Builder(this).setTitle("Provider").setSingleChoiceItems(OrionAssistant.PROVIDER_NAMES,pi,(d,i)->{prefs.edit().putString("ai_provider",OrionAssistant.PROVIDER_IDS[i]).apply();d.dismiss();aiBuildConfig(cfg);}).setNegativeButton("Cancel",null).show());
  settingRow(cfg,"Model",aiModelFor(p)+" · tap to choose from your provider's list",()->aiPickModel(p,cfg));
  final boolean has=OrionAssistant.hasKey(prefs,p);
  final boolean verified=has&&prefs.getBoolean("ai_verified_"+p,false);
  settingRow(cfg,"API key",has?(verified?"Verified · stored in Android Keystore · tap to replace":"Saved but not verified · tap to replace"):"Not set · tap to add your own key",()->promptText("Paste API key","",true,v->{if(v.isEmpty())return;try{OrionAssistant.saveKey(prefs,p,v);}catch(Exception e){Toast.makeText(this,"Could not store the key securely: "+e.getClass().getSimpleName(),Toast.LENGTH_LONG).show();return;}prefs.edit().putBoolean("ai_verified_"+p,false).apply();aiBuildConfig(cfg);aiVerifyKey(p,v,cfg);}));
  if(has&&!verified)settingRow(cfg,"Verify key","Test the key with your provider to enable the AI button",()->{String k=OrionAssistant.loadKey(prefs,p);if(k!=null)aiVerifyKey(p,k,cfg);});
  if(has)settingRow(cfg,"Remove API key","Delete the stored key from this phone",()->{OrionAssistant.clearKey(prefs,p);prefs.edit().remove("ai_verified_"+p).apply();aiBuildConfig(cfg);});
  section(cfg,"ACTION PERMISSIONS");
  settingRow(cfg,"All actions","Set every action below at once",()->aiPickMode("All actions",-1,cfg));
  for(String tool:OrionAssistant.TOOL_NAMES){
   final String t=tool;
   settingRow(cfg,t,OrionAssistant.MODE_NAMES[Math.max(0,Math.min(2,prefs.getInt("ai_mode_"+t,OrionAssistant.MODE_ASK)))],()->aiPickMode(t,-2,cfg));
  }
  updateAiFab();
 }
 void aiManualModel(String p,LinearLayout cfg){
  promptText("Model name",aiModelFor(p),false,v->{if(!v.isEmpty())getPreferences(0).edit().putString("ai_model_"+p,v).apply();aiBuildConfig(cfg);});
 }
 void aiPickModel(String p,LinearLayout cfg){
  String key=OrionAssistant.loadKey(getPreferences(0),p);
  if(key==null){Toast.makeText(this,"Add your API key first to load the model list",Toast.LENGTH_LONG).show();aiManualModel(p,cfg);return;}
  Toast.makeText(this,"Loading models from "+OrionAssistant.providerName(p)+"…",Toast.LENGTH_SHORT).show();
  new Thread(()->{
   try{
    java.util.List<String> ids=OrionAssistant.listModels(p,key);
    runOnUiThread(()->{
     if(isFinishing()||isDestroyed())return;
     getPreferences(0).edit().putBoolean("ai_verified_"+p,true).apply();updateAiFab();
     if(ids.isEmpty()){Toast.makeText(this,"The provider returned no models",Toast.LENGTH_LONG).show();aiManualModel(p,cfg);return;}
     String[] items=new String[ids.size()+1];for(int i=0;i<ids.size();i++)items[i]=ids.get(i);items[ids.size()]="Enter a name manually…";
     int cur=ids.indexOf(aiModelFor(p));
     new AlertDialog.Builder(this).setTitle("Model").setSingleChoiceItems(items,cur,(d,i)->{
      d.dismiss();
      if(i==ids.size()){aiManualModel(p,cfg);return;}
      getPreferences(0).edit().putString("ai_model_"+p,ids.get(i)).apply();aiBuildConfig(cfg);
     }).setNegativeButton("Cancel",null).show();
    });
   }catch(Exception e){
    String msg=String.valueOf(e.getMessage());if(msg.length()>120)msg=msg.substring(0,120);
    final String shown=msg;
    runOnUiThread(()->{if(isFinishing()||isDestroyed())return;Toast.makeText(this,"Could not load models: "+shown,Toast.LENGTH_LONG).show();aiManualModel(p,cfg);});
   }
  },"orion-models").start();
 }
 void aiPickMode(String label,int all,LinearLayout cfg){
  SharedPreferences prefs=getPreferences(0);
  final boolean everything=all==-1;
  int current=everything?-1:prefs.getInt("ai_mode_"+label,OrionAssistant.MODE_ASK);
  new AlertDialog.Builder(this).setTitle(label).setSingleChoiceItems(OrionAssistant.MODE_NAMES,current,(d,i)->{
   Runnable apply=()->{SharedPreferences.Editor e=prefs.edit();if(everything){for(String t:OrionAssistant.TOOL_NAMES)e.putInt("ai_mode_"+t,i);}else e.putInt("ai_mode_"+label,i);e.apply();aiBuildConfig(cfg);};
   d.dismiss();
   if(i==OrionAssistant.MODE_ALLOW){
    new AlertDialog.Builder(this).setTitle("Always allow without asking?").setMessage("Web pages can contain text written to trick an AI into acting. Always-allow lets the assistant do this without your approval, including after reading page content. You can switch back at any time.").setNegativeButton("Cancel",null).setPositiveButton("Always allow",(x,y)->apply.run()).show();
   }else apply.run();
  }).setNegativeButton("Cancel",null).show();
 }
 void aiConnectSettings(){
  if(assistant==null)assistant=newAssistant();
  closeAiPage();
  SharedPreferences prefs=getPreferences(0);
  subPage("Orion AI assistant",items->{
   TextView how=new TextView(this);how.setText("Tap the AI button, type in the address bar and press Go. Answers open as a page in the browser area; Back or ✕ returns to where you were.");how.setTextSize(14);how.setTextColor(Theme.sub);how.setPadding(dp(16),dp(8),dp(16),dp(8));items.addView(how);
   LinearLayout cfg=new LinearLayout(this);cfg.setOrientation(LinearLayout.VERTICAL);items.addView(cfg);aiBuildConfig(cfg);
   section(items,"CUSTOM INSTRUCTIONS");
   TextView note=new TextView(this);note.setText("Added to every request, for example tone or things to avoid. They cannot override Orion's safety rules or your action permissions.");note.setTextSize(14);note.setTextColor(Theme.sub);note.setPadding(dp(16),dp(4),dp(16),dp(4));items.addView(note);
   EditText custom=new EditText(this);custom.setHint("e.g. Be friendly and brief. Never share personal details.");custom.setText(prefs.getString("ai_custom",""));custom.setTextColor(Theme.text);custom.setHintTextColor(Theme.sub);custom.setMinLines(3);custom.setGravity(Gravity.TOP);custom.setBackground(round(Theme.panel,12));custom.setPadding(dp(14),dp(10),dp(14),dp(10));
   custom.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1500)});
   LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.setMargins(dp(8),dp(8),dp(8),dp(4));items.addView(custom,tp);
   Button saveCustom=new Button(this);saveCustom.setAllCaps(false);saveCustom.setText("Save instructions");
   saveCustom.setOnClickListener(v->{prefs.edit().putString("ai_custom",custom.getText().toString().trim()).apply();custom.clearFocus();Toast.makeText(this,"Instructions saved",Toast.LENGTH_SHORT).show();});
   items.addView(saveCustom,new LinearLayout.LayoutParams(-1,dp(48)));
   section(items,"CONVERSATION");
   settingRow(items,"Clear conversation","Forget the current conversation on this phone",()->{assistant.clear();Toast.makeText(this,"Conversation cleared",Toast.LENGTH_SHORT).show();});
   section(items,"PRIVACY");
   TextView guidance=new TextView(this);guidance.setText("The assistant runs on this phone and talks directly to the provider you choose, using your own API key. Nothing goes through an Orion server. Your request, your custom instructions, and any page text, tab titles or URLs you approve are sent to that provider under your account's terms. It never runs in Incognito.");
   guidance.setTextSize(15);guidance.setTextColor(Theme.text);guidance.setPadding(dp(16),dp(12),dp(16),dp(16));items.addView(guidance);
  });
 }
 AiFab aiFab;
 void buildAiFab(FrameLayout frame){
  Drawable logo=getDrawable(R.drawable.orion_icon);
  aiFab=new AiFab(this,logo==null?null:logo.mutate());
  int size=dp(54);
  FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(size,size);lp.gravity=Gravity.TOP|Gravity.START;
  frame.addView(aiFab,lp);
  android.util.DisplayMetrics dm=getResources().getDisplayMetrics();
  SharedPreferences prefs=getPreferences(0);
  aiFab.setX(Math.max(0,Math.min(dm.widthPixels-size,prefs.getFloat("ai_fab_x",dm.widthPixels-size-dp(14)))));
  aiFab.setY(Math.max(dp(40),Math.min(dm.heightPixels-size-dp(120),prefs.getFloat("ai_fab_y",dm.heightPixels-size-dp(230)))));
  aiFab.setVisibility(View.GONE);
  aiFab.setOnTouchListener(new View.OnTouchListener(){
   float ox,oy,sx,sy;boolean moved;
   @Override public boolean onTouch(View v,MotionEvent e){
    switch(e.getActionMasked()){
     case MotionEvent.ACTION_DOWN:ox=v.getX()-e.getRawX();oy=v.getY()-e.getRawY();sx=e.getRawX();sy=e.getRawY();moved=false;return true;
     case MotionEvent.ACTION_MOVE:
      if(Math.abs(e.getRawX()-sx)>dp(8)||Math.abs(e.getRawY()-sy)>dp(8))moved=true;
      if(moved){v.setX(Math.max(0,Math.min(dm.widthPixels-size,e.getRawX()+ox)));v.setY(Math.max(dp(40),Math.min(dm.heightPixels-size-dp(120),e.getRawY()+oy)));}
      return true;
     case MotionEvent.ACTION_UP:
      if(moved){prefs.edit().putFloat("ai_fab_x",v.getX()).putFloat("ai_fab_y",v.getY()).apply();keepFabClear();}else v.performClick();
      return true;
     default:return true;
    }
   }
  });
  aiFab.setOnClickListener(v->aiToggleMode());
 }
 void updateAiFab(){
  if(aiFab==null)return;
  SharedPreferences prefs=getPreferences(0);
  String p=prefs.getString("ai_provider",OrionAssistant.ANTHROPIC);
  boolean ok=prefs.getBoolean("ai_verified_"+p,false)&&OrionAssistant.hasKey(prefs,p)&&!geckoIncognito;
  aiFab.setVisibility(ok&&!aiPageShowing()?View.VISIBLE:View.GONE);if(ok)keepFabClear();
 }
 void aiVerifyKey(String p,String key,LinearLayout cfg){
  Toast.makeText(this,"Checking key…",Toast.LENGTH_SHORT).show();
  new Thread(()->{
   boolean ok=false;String err="";
   try{ok=!OrionAssistant.listModels(p,key).isEmpty();if(!ok)err="no models available to this key";}
   catch(Exception e){err=String.valueOf(e.getMessage()).replace(key,"***");if(err.length()>120)err=err.substring(0,120);}
   final boolean good=ok;final String shown=err;
   runOnUiThread(()->{
    getPreferences(0).edit().putBoolean("ai_verified_"+p,good).apply();
    Toast.makeText(this,good?"Key verified. The AI button is now available.":"Key not accepted: "+shown,Toast.LENGTH_LONG).show();
    if(cfg.isAttachedToWindow())aiBuildConfig(cfg);
    updateAiFab();
   });
  },"orion-key-check").start();
 }
 void aiSubmit(String task,Runnable started){
  SharedPreferences prefs=getPreferences(0);
  String p=prefs.getString("ai_provider",OrionAssistant.ANTHROPIC);
  String name=OrionAssistant.providerName(p);
  if(assistant==null)assistant=newAssistant();
  if(geckoIncognito){Toast.makeText(this,"Close Incognito before using the assistant",Toast.LENGTH_LONG).show();return;}
  String key=OrionAssistant.loadKey(prefs,p);
  if(key==null){Toast.makeText(this,"Add your API key first",Toast.LENGTH_LONG).show();return;}
  if(task.isEmpty()||assistant.running())return;
  Runnable go=()->{if(started!=null)started.run();lastAiTask=task;((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);address.clearFocus();aiChatPanel();assistant.custom=prefs.getString("ai_custom","");assistant.start(p,aiModelFor(p),key,task);updateAiBanner();};
  if(prefs.getBoolean("ai_consent_"+p,false)){go.run();return;}
  new AlertDialog.Builder(this).setTitle("Send data to "+name+"?").setMessage("Your task and any page content you approve will be sent to "+name+" using your API key and your account\'s terms. Orion never sees your key or data.").setNegativeButton("Cancel",null).setPositiveButton("I understand",(d,i)->{prefs.edit().putBoolean("ai_consent_"+p,true).apply();go.run();}).show();
 }
 // Bottom-sheet chat: the page stays visible and touchable above it.

 // Visible provider + model dropdowns in the chat panel.
 java.util.List<String> aiCachedModels(String p){
  String c=getPreferences(0).getString("ai_models_"+p,"");
  java.util.List<String> l=new java.util.ArrayList<>();
  if(!c.isEmpty())for(String m:c.split("\n"))if(!m.isEmpty())l.add(m);
  String cur=aiModelFor(p);if(!l.contains(cur))l.add(0,cur);
  return l;
 }
 Spinner aiSpinner(java.util.List<String> items,int sel){
  Spinner sp=new Spinner(this);
  ArrayAdapter<String> a=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,items){
   @Override public View getView(int i,View c,android.view.ViewGroup g){TextView t=(TextView)super.getView(i,c,g);t.setTextColor(Theme.text);t.setTextSize(14);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;}
   @Override public View getDropDownView(int i,View c,android.view.ViewGroup g){TextView t=(TextView)super.getDropDownView(i,c,g);t.setTextColor(Theme.text);t.setBackgroundColor(Theme.panel);t.setPadding(dp(12),dp(12),dp(12),dp(12));return t;}
  };
  a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
  sp.setAdapter(a);sp.setSelection(Math.max(0,sel));sp.setBackground(round(Theme.panel,12));
  return sp;
 }
 View aiPickers(Dialog d){
  SharedPreferences prefs=getPreferences(0);
  LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);r.setPadding(0,dp(4),0,dp(4));
  final String p=prefs.getString("ai_provider",OrionAssistant.ANTHROPIC);
  java.util.List<String> pn=java.util.Arrays.asList(OrionAssistant.PROVIDER_NAMES);
  Spinner ps=aiSpinner(pn,java.util.Arrays.asList(OrionAssistant.PROVIDER_IDS).indexOf(p));
  java.util.List<String> models=aiCachedModels(p);
  Spinner ms=aiSpinner(models,models.indexOf(aiModelFor(p)));
  LinearLayout.LayoutParams lp1=new LinearLayout.LayoutParams(0,dp(44),1);lp1.rightMargin=dp(6);
  r.addView(ps,lp1);r.addView(ms,new LinearLayout.LayoutParams(0,dp(44),1.4f));
  final boolean[] init={true,true};
  ps.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
   public void onItemSelected(android.widget.AdapterView<?> a,View v,int i,long id){
    if(init[0]){init[0]=false;return;}
    if(assistant!=null&&assistant.running()){Toast.makeText(MainActivity.this,"Stop the current task first",Toast.LENGTH_SHORT).show();return;}
    prefs.edit().putString("ai_provider",OrionAssistant.PROVIDER_IDS[i]).apply();
    d.dismiss();updateAiFab();
    if(!prefs.getBoolean("ai_verified_"+OrionAssistant.PROVIDER_IDS[i],false)){Toast.makeText(MainActivity.this,"Add and verify a key for "+OrionAssistant.PROVIDER_NAMES[i],Toast.LENGTH_LONG).show();aiConnectSettings();}
    else aiChatPanel();
   }
   public void onNothingSelected(android.widget.AdapterView<?> a){}
  });
  ms.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
   public void onItemSelected(android.widget.AdapterView<?> a,View v,int i,long id){
    if(init[1]){init[1]=false;return;}
    prefs.edit().putString("ai_model_"+p,models.get(i)).apply();
   }
   public void onNothingSelected(android.widget.AdapterView<?> a){}
  });
  // Refresh the model list from the provider in the background when a key exists.
  final String key=OrionAssistant.loadKey(prefs,p);
  if(key!=null)new Thread(()->{
   try{
    java.util.List<String> ids=OrionAssistant.listModels(p,key);
    if(ids.isEmpty())return;
    prefs.edit().putString("ai_models_"+p,android.text.TextUtils.join("\n",ids)).apply();
    runOnUiThread(()->{
     if(isFinishing()||isDestroyed()||!d.isShowing())return;
     java.util.List<String> nl=aiCachedModels(p);
     models.clear();models.addAll(nl);
     ((ArrayAdapter<?>)ms.getAdapter()).notifyDataSetChanged();
     ms.setSelection(Math.max(0,models.indexOf(aiModelFor(p))));
    });
   }catch(Exception e){}
  },"orion-models-refresh").start();
  return r;
 }
 // AI mode lives in the address bar: tap the AI button, type, Enter. No pop-up input.
 void aiToggleMode(){
  if(aiAddr){aiExitMode();return;}
  if(assistant==null)assistant=newAssistant();
  String typedNow=address.getText().toString().trim();
  String cu=geckoActive?geckoAddress:current().getUrl();String shownUrl=cu==null?"":cu;
  final String pendingAsk=(!typedNow.isEmpty()&&(address.hasFocus()||!typedNow.equals(shownUrl)))?typedNow:null;
  aiSavedAddr=pendingAsk!=null?shownUrl:address.getText().toString();aiSavedHint=String.valueOf(address.getHint());aiAddr=true;
  address.setHint("Ask Orion AI… (Enter to send, AI button to exit)");address.setText("");
  if(urlTools!=null)urlTools.setVisibility(View.GONE);
  if(aiFab!=null)aiFab.setAlpha(1f);
  if(pendingAsk!=null)aiSubmit(pendingAsk,null);
  else{address.requestFocus();InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);imm.showSoftInput(address,0);}
 }
 void aiExitMode(){
  if(!aiAddr)return;
  aiAddr=false;address.setHint(aiSavedHint);address.setText(aiSavedAddr);
  address.clearFocus();
 }
 // Full-page AI answer in the browser content area (toolbar and tabs stay). Model output is untrusted:
 // rendered as plain text with a tiny markdown subset; links open only after confirmation.
 View aiPage;String lastAiTask;int aiShownLen=-1;
 boolean aiPageShowing(){return aiPage!=null&&aiPage.getParent()!=null;}
 void closeAiPage(){if(aiPage!=null&&aiPage.getParent()!=null)((android.view.ViewGroup)aiPage.getParent()).removeView(aiPage);aiPage=null;aiRefresh=null;updateAiFab();}
 CharSequence aiFormat(String raw){
  android.text.SpannableStringBuilder b=new android.text.SpannableStringBuilder();
  java.util.regex.Pattern inline=java.util.regex.Pattern.compile("\\*\\*([^*\\n]{1,300})\\*\\*|`([^`\\n]{1,300})`|\\[([^\\]\\n]{1,200})\\]\\((https?://[^)\\s]{1,2000})\\)|(https?://[^\\s<>()\"']{3,2000})");
  boolean code=false,skipBlank=false;
  for(String line:raw.split("\n",-1)){
   if(line.trim().startsWith("```")){code=!code;continue;}
   int start=b.length();
   if(code){b.append(line).append('\n');b.setSpan(new android.text.style.TypefaceSpan("monospace"),start,b.length(),0);b.setSpan(new android.text.style.BackgroundColorSpan(Theme.panel),start,b.length(),0);continue;}
   String t=line;float size=1f;boolean head=false,you=false;
   if(t.startsWith("Tool: ")){b.append(aiStep(t.substring(6)));b.setSpan(new android.text.style.ForegroundColorSpan(Theme.sub),start,b.length(),0);b.setSpan(new android.text.style.RelativeSizeSpan(0.82f),start,b.length(),0);b.append('\n');skipBlank=true;continue;}
   if(t.isEmpty()&&skipBlank)continue;
   skipBlank=false;
   if(t.startsWith("Assistant: "))t=t.substring(11);
   if(t.startsWith("You: ")){you=true;}
   if(t.matches("^#{1,3} .*")){int h=t.indexOf(' ');size=h==1?1.35f:h==2?1.2f:1.1f;head=true;t=t.substring(h+1);}
   else if(t.matches("^\\s*[-*] .*")){t="  •  "+t.replaceFirst("^\\s*[-*] ","");}
   java.util.regex.Matcher m=inline.matcher(t);int pos=0;
   while(m.find()){
    b.append(t,pos,m.start());int s=b.length();
    if(m.group(1)!=null){b.append(m.group(1));b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),s,b.length(),0);}
    else if(m.group(2)!=null){b.append(m.group(2));b.setSpan(new android.text.style.TypefaceSpan("monospace"),s,b.length(),0);b.setSpan(new android.text.style.BackgroundColorSpan(Theme.panel),s,b.length(),0);}
    else{String label=m.group(3)!=null?m.group(3):m.group(5),url=m.group(3)!=null?m.group(4):m.group(5);
     while(url.endsWith(".")||url.endsWith(",")||url.endsWith(";")){url=url.substring(0,url.length()-1);}
     b.append(label);final String u=url;
     b.setSpan(new android.text.style.ClickableSpan(){@Override public void onClick(View w){aiOpenLink(u);}@Override public void updateDrawState(android.text.TextPaint p){super.updateDrawState(p);p.setColor(Theme.accent);}},s,b.length(),0);}
    pos=m.end();
   }
   b.append(t.substring(pos));
   if(head){b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),start,b.length(),0);b.setSpan(new android.text.style.RelativeSizeSpan(size),start,b.length(),0);}
   if(you)b.setSpan(new android.text.style.ForegroundColorSpan(Theme.sub),start,b.length(),0);
   b.append('\n');
  }
  return b;
 }
 // One short muted line per tool step instead of raw tool logs.
 String aiStep(String s){
  s=s.replaceAll("\\s*\\((always allowed|allowed once|allowed|asked)\\)\\s*$","");
  int dot=s.indexOf(" · ");String name=dot<0?s:s.substring(0,dot),arg=dot<0?"":s.substring(dot+3);
  if(name.equals("navigate")){Uri u=Uri.parse(arg);String host=u.getHost(),q=null;try{q=u.getQueryParameter("q");}catch(Exception ignored){}
   if(q!=null&&host!=null&&(host.contains("google.")||host.contains("bing.")||host.contains("duckduckgo.")))return "🔎  Searched: "+q;
   return "↗  Opened "+(host==null?arg:host);}
  if(name.equals("page_text"))return "📄  Read the page";
  if(name.equals("click"))return "👆  Clicked on the page";
  if(name.equals("type"))return "⌨  Typed into the page";
  if(name.equals("scroll"))return "↕  Scrolled";
  if(name.equals("tabs")||name.equals("browser_info"))return "🗂  Checked open tabs";
  if(name.equals("back")||name.equals("forward")||name.equals("reload"))return "↺  "+name.substring(0,1).toUpperCase(Locale.ROOT)+name.substring(1);
  return "⚙  "+(s.length()>80?s.substring(0,80)+"…":s);
 }
 void aiOpenLink(String url){
  Uri u=Uri.parse(url);String sc=u.getScheme()==null?"":u.getScheme().toLowerCase(Locale.ROOT);
  if(!(sc.equals("https")||sc.equals("http"))||u.getHost()==null){Toast.makeText(this,"Link not allowed",Toast.LENGTH_SHORT).show();return;}
  new AlertDialog.Builder(this).setTitle("Open link from AI answer?").setMessage(u.getHost()+"\n\n"+(url.length()>200?url.substring(0,200)+"…":url)).setNegativeButton("Cancel",null)
   .setNeutralButton("Copy",(d,w)->copyText("Link",url)).setPositiveButton("Open in new tab",(d,w)->{closeAiPage();openInNewTab(url);}).show();
 }
 Button aiPageButton(String label,View.OnClickListener l){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextColor(Theme.text);b.setBackground(round(Theme.panel,14));b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(dp(12),0,dp(12),0);b.setOnClickListener(l);return b;}
 // AI answers dock beside the page instead of covering it: above search results
 // (reads like an answer at the top of the results), below any other page.
 // The page shrinks to fit; drag the handle to resize, tap it to fold/unfold.
 boolean aiDockTop;int aiDockHeight=-1;boolean aiDockFolded;TextView aiDockTitle;View aiDockBody,aiDockBar;
 String aiCurrentUrl(){try{if(geckoActive)return geckoAddress==null?"":geckoAddress;if(selected>=0&&selected<tabs.size()){String u=current().getUrl();return u==null?"":u;}}catch(Exception ignored){}return "";}
 static boolean isSearchPage(String url){
  if(url==null||url.isEmpty())return false;Uri u=Uri.parse(url);String h=u.getHost();if(h==null)return false;h=h.toLowerCase(Locale.ROOT);
  String path=u.getPath()==null?"":u.getPath();String q=null;try{q=u.getQueryParameter("q");if(q==null)q=u.getQueryParameter("query");}catch(Exception ignored){}
  boolean engine=h.contains("google.")||h.contains("bing.com")||h.contains("duckduckgo.com")||h.contains("startpage.com")||h.contains("search.brave.com")||h.contains("ecosia.org")||h.contains("kagi.com")||h.contains("search.yahoo.");
  return engine&&q!=null&&!q.isEmpty()&&(path.isEmpty()||path.equals("/")||path.contains("search")||path.equals("/html/"));
 }
 int aiDockDefault(){int h=root.getHeight()>0?root.getHeight():getResources().getDisplayMetrics().heightPixels;return Math.round(h*(aiDockTop?0.42f:0.36f));}
 void aiDockPlace(){
  if(aiPage==null)return;boolean top=isSearchPage(aiCurrentUrl());
  if(top==aiDockTop&&aiPage.getParent()==root)return;
  aiDockTop=top;if(aiPage.getParent()!=null)((android.view.ViewGroup)aiPage.getParent()).removeView(aiPage);
  int i=root.indexOfChild(content);root.addView(aiPage,top?i:i+1,new LinearLayout.LayoutParams(-1,aiDockFolded?-2:(aiDockHeight>0?aiDockHeight:aiDockDefault())));
  aiPage.setBackground(aiDockBg());
 }
 GradientDrawable aiDockBg(){GradientDrawable d=new GradientDrawable();d.setColor(Theme.bg);d.setStroke(dp(1),Theme.panel);float r=dp(16);d.setCornerRadii(aiDockTop?new float[]{0,0,0,0,r,r,r,r}:new float[]{r,r,r,r,0,0,0,0});return d;}
 void aiDockFold(boolean fold){
  aiDockFolded=fold;if(aiDockBody!=null)aiDockBody.setVisibility(fold?View.GONE:View.VISIBLE);if(aiDockBar!=null)aiDockBar.setVisibility(fold?View.GONE:View.VISIBLE);
  if(aiPage!=null){android.view.ViewGroup.LayoutParams lp=aiPage.getLayoutParams();if(lp!=null){lp.height=fold?-2:(aiDockHeight>0?aiDockHeight:aiDockDefault());aiPage.setLayoutParams(lp);}}
  if(aiRefresh!=null)aiRefresh.run();
 }
 void aiChatPanel(){
  if(assistant==null)assistant=newAssistant();
  if(aiPageShowing()){if(aiDockFolded)aiDockFold(false);aiDockPlace();if(aiRefresh!=null)aiRefresh.run();return;}
  LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setClickable(true);page.setPadding(dp(12),dp(2),dp(12),dp(8));page.setElevation(dp(6));
  // Handle: grip + status line + expand + close. Drag to resize, tap to fold.
  LinearLayout head=new LinearLayout(this);head.setOrientation(LinearLayout.VERTICAL);
  View grip=new View(this);grip.setBackground(round(Theme.sub,3));LinearLayout.LayoutParams glp=new LinearLayout.LayoutParams(dp(40),dp(5));glp.gravity=Gravity.CENTER_HORIZONTAL;glp.topMargin=dp(6);glp.bottomMargin=dp(4);head.addView(grip,glp);
  LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
  TextView title=new TextView(this);title.setTextSize(14);title.setTextColor(Theme.sub);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);aiDockTitle=title;
  row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
  Button full=aiPageButton("⤢",v->{int h=root.getHeight();int target=(aiDockHeight>0&&aiDockHeight>h*0.7f)?aiDockDefault():Math.round(h*0.82f);aiDockHeight=target;aiDockFold(false);});full.setContentDescription("Expand or shrink the answer");
  Button x=aiPageButton("✕",v->closeAiPage());x.setContentDescription("Close the answer");
  LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(dp(44),dp(36));blp.leftMargin=dp(6);row.addView(full,blp);row.addView(x,new LinearLayout.LayoutParams(dp(44),dp(36)));
  head.addView(row);
  final float[] drag=new float[3];
  head.setOnTouchListener((v,e)->{
   switch(e.getActionMasked()){
    case MotionEvent.ACTION_DOWN:drag[0]=e.getRawY();drag[1]=aiPage.getHeight();drag[2]=0;return true;
    case MotionEvent.ACTION_MOVE:{float dy=e.getRawY()-drag[0];if(Math.abs(dy)>dp(6))drag[2]=1;if(drag[2]==0)return true;
     int min=dp(56),max=Math.max(min,root.getHeight()-dp(140));int h=Math.round(drag[1]+(aiDockTop?dy:-dy));h=Math.max(min,Math.min(max,h));
     if(aiDockFolded){aiDockFolded=false;aiDockBody.setVisibility(View.VISIBLE);aiDockBar.setVisibility(View.VISIBLE);}
     android.view.ViewGroup.LayoutParams lp=aiPage.getLayoutParams();lp.height=h;aiPage.setLayoutParams(lp);return true;}
    case MotionEvent.ACTION_UP:
     if(drag[2]==0){aiDockFold(!aiDockFolded);return true;}
     if(aiPage.getHeight()<dp(110)){aiDockFold(true);}else{aiDockHeight=aiPage.getHeight();getPreferences(0).edit().putInt("ai_dock_h",aiDockHeight).apply();}
     return true;
    default:return true;}
  });
  head.setContentDescription("AI answer. Tap to fold or unfold; drag to resize");
  page.addView(head);
  ScrollView scroll=new ScrollView(this);
  TextView tv=new TextView(this);tv.setTextSize(15.5f);tv.setTextColor(Theme.text);tv.setLineSpacing(0,1.15f);tv.setTextIsSelectable(true);tv.setLinksClickable(true);tv.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());tv.setPadding(dp(2),dp(4),dp(2),dp(8));
  scroll.addView(tv);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));aiDockBody=scroll;
  HorizontalScrollView barScroll=new HorizontalScrollView(this);barScroll.setHorizontalScrollBarEnabled(false);LinearLayout bar=new LinearLayout(this);bar.setPadding(0,dp(4),0,0);barScroll.addView(bar);aiDockBar=barScroll;
  Button stop=aiPageButton("Stop",v->{if(assistant.running()){assistant.stop();updateAiBanner();Toast.makeText(this,"Stopped",Toast.LENGTH_SHORT).show();}});
  Button follow=aiPageButton("Ask a follow-up",v->{if(!aiAddr)aiToggleMode();else{address.setText("");address.requestFocus();((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(address,0);}});
  Button copy=aiPageButton("Copy",v->copyText("Orion AI",assistant.transcript()));
  Button retry=aiPageButton("Retry",v->{if(lastAiTask!=null&&!assistant.running())aiSubmit(lastAiTask,null);});
  Button settings=aiPageButton("Settings",v->{closeAiPage();aiConnectSettings();});
  for(Button b2:new Button[]{stop,follow,copy,retry,settings}){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(38));lp.rightMargin=dp(8);bar.addView(b2,lp);}
  page.addView(barScroll,new LinearLayout.LayoutParams(-1,-2));
  String pp=getPreferences(0).getString("ai_provider",OrionAssistant.ANTHROPIC);String model=OrionAssistant.providerName(pp)+" · "+aiModelFor(pp);
  aiRefresh=()->{
   String t=assistant.transcript();
   boolean run=assistant.running();
   CharSequence f=aiFormat(t);
   if(aiDockFolded){String last=aiLastAnswerLine(t);title.setText((run?"⏳ ":"✦ ")+(last.isEmpty()?"Orion AI":last));title.setTextColor(Theme.text);}
   else{title.setText((run?"⏳ Working · ":"✦ Orion AI · ")+model);title.setTextColor(Theme.sub);}
   tv.setText(f);
   stop.setVisibility(run?View.VISIBLE:View.GONE);follow.setVisibility(run?View.GONE:View.VISIBLE);
   String tail=t.length()>400?t.substring(t.length()-400):t;String tl=tail.toLowerCase(Locale.ROOT);
   retry.setVisibility(!run&&lastAiTask!=null&&(tl.contains("503")||tl.contains("overloaded")||tl.contains("unavailable")||tl.contains("error")||tl.contains("timed out"))?View.VISIBLE:View.GONE);
   if(run||t.length()!=aiShownLen)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));aiShownLen=t.length();
   aiDockPlace();
  };
  aiPage=page;aiShownLen=-1;aiDockFolded=false;
  if(aiDockHeight<=0)aiDockHeight=getPreferences(0).getInt("ai_dock_h",-1);
  aiDockTop=!isSearchPage(aiCurrentUrl());// force first placement
  aiDockPlace();
  if(aiFab!=null)aiFab.setVisibility(View.GONE);
  aiRefresh.run();
 }
 // Last line of the assistant's reply, for the folded dock.
 String aiLastAnswerLine(String t){
  int i=t.lastIndexOf("Assistant: ");if(i<0)return "";String a=t.substring(i+11).trim();
  for(String l:a.split("\n")){l=l.replaceAll("[*#_`>]","").trim();if(!l.isEmpty()&&!l.startsWith("Tool: ")&&!l.startsWith("Sources"))return l.length()>140?l.substring(0,140)+"…":l;}
  return "";
 }

 String shortVersion(){try{android.content.pm.PackageInfo p=getPackageManager().getPackageInfo(getPackageName(),0);return p.versionName+" (build "+(Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode)+")";}catch(Exception e){return "";}}
 String installedVersion(){try{android.content.pm.PackageInfo p=getPackageManager().getPackageInfo(getPackageName(),0);return "Version "+p.versionName+" · Build "+(Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode);}catch(Exception e){return "Version unavailable";}}
 int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
 GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}

 // Dispatch deliberate gestures at the native browser shell, across both engines.
 float touchStartX,touchStartY;
 int gestureZone=0,gestureAction=0,geckoScrollY=0;
 boolean gestureCaptured=false;
 boolean touchWithin(View view,float x,float y){
  if(view==null||view.getVisibility()!=View.VISIBLE)return false;
  Rect bounds=new Rect();return view.getGlobalVisibleRect(bounds)&&bounds.contains((int)x,(int)y);
 }
 boolean pageAtTop(){
  if(homeOverlay!=null){View child=homeOverlay.getChildAt(0);return child==null||!child.canScrollVertically(-1);}
  if(geckoActive)return geckoScrollY<=0;
  return selected>=0&&!current().canScrollVertically(-1);
 }
 void finishGesture(int action){
  if(action==1){if(geckoActive)geckoGoBack();else if(selected>=0&&current().canGoBack())current().goBack();}
  else if(action==2){if(geckoActive)geckoGoForward();else if(selected>=0&&current().canGoForward())current().goForward();}
  else if(action==3){if(homeOverlay!=null)originalHome();else reloadActive();}
  else if(action==4)showDownloadPanel();
 }
 @Override public boolean dispatchTouchEvent(MotionEvent event){if(event.getActionMasked()==MotionEvent.ACTION_UP)lastUserTouch=SystemClock.uptimeMillis();
  int phase=event.getActionMasked();
  if(phase==MotionEvent.ACTION_DOWN){
   gestureCaptured=false;gestureAction=0;
   touchStartX=event.getRawX();touchStartY=event.getRawY();
   gestureZone=touchWithin(aiFab,touchStartX,touchStartY)?0:touchWithin(navigation,touchStartX,touchStartY)?1:touchWithin(content,touchStartX,touchStartY)?2:0;
   return super.dispatchTouchEvent(event);
  }
  if(event.getPointerCount()>1){
   if(gestureCaptured){gestureCaptured=false;gestureZone=0;return true;}
   gestureZone=0;return super.dispatchTouchEvent(event);
  }
  if(phase==MotionEvent.ACTION_MOVE&&gestureZone!=0){
   if(gestureCaptured)return true;
   float dx=event.getRawX()-touchStartX,dy=event.getRawY()-touchStartY;
   if(gestureZone==1){
    if(dy< -dp(76)&&-dy>Math.abs(dx)*1.5f)gestureAction=4;
   }else if(gestureZone==2){
    if(dy>dp(100)&&dy>Math.abs(dx)*1.6f&&pageAtTop())gestureAction=3;
    else if(dx< -dp(110)&&-dx>Math.abs(dy)*1.8f)gestureAction=1;
    else if(dx>dp(110)&&dx>Math.abs(dy)*1.8f)gestureAction=2;
   }
   if(gestureAction!=0){
    MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
    super.dispatchTouchEvent(cancel);cancel.recycle();gestureCaptured=true;return true;
   }
  }
  if(phase==MotionEvent.ACTION_UP||phase==MotionEvent.ACTION_CANCEL){
   boolean captured=gestureCaptured;int action=gestureAction;
   gestureCaptured=false;gestureZone=0;gestureAction=0;
   if(captured){if(phase==MotionEvent.ACTION_UP)finishGesture(action);return true;}
  }
  return super.dispatchTouchEvent(event);
 }
 HorizontalScrollView urlTools;
 boolean aiAddr=false;String aiSavedAddr="",aiSavedHint="";
 // Page-driven address updates: while the bar is the AI prompt, remember the URL for when AI mode exits instead of overwriting what the user is typing.
 void pageAddress(String url){if(aiPage!=null)aiPage.post(this::aiDockPlace);if(aiAddr){aiSavedAddr=url;return;}if(!address.hasFocus())address.setText(url);}
 void submit(){if(aiAddr){String q=address.getText().toString().trim();if(!q.isEmpty())aiSubmit(q,()->address.setText(""));return;}closeAiPage();navigate(address.getText().toString());address.clearFocus();((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);}
 Button button(String glyph,String label,Runnable r,boolean weight){Button b=new Button(this);b.setText("");b.setContentDescription(label);b.setTooltipText(label);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(0,0,0,0);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x338ab4ff),null,round(0xffffffff,24)));b.setCompoundDrawables(null,new Glyph(glyph),null,null);b.setGravity(Gravity.CENTER);b.setPadding(0,dp(12),0,0);bar.addView(b,new LinearLayout.LayoutParams(weight?0:dp(48),dp(48),weight?1:0));b.setOnClickListener(v->r.run());return b;}
 class Glyph extends Drawable {final String kind;final Paint p=new Paint(3);Glyph(String k){kind=k;setBounds(0,0,dp(24),dp(24));}public void draw(Canvas c){c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);p.setColor(Theme.icon);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);Path a=new Path();switch(kind){case "back":a.moveTo(14,5);a.lineTo(7,12);a.lineTo(14,19);a.moveTo(7,12);a.lineTo(21,12);break;case "forward":case "go":a.moveTo(10,5);a.lineTo(17,12);a.lineTo(10,19);a.moveTo(3,12);a.lineTo(17,12);break;case "bookmark":a.moveTo(6,3);a.lineTo(18,3);a.lineTo(18,21);a.lineTo(12,16);a.lineTo(6,21);a.close();break;case "reload":c.drawArc(4,4,20,20,-45,300,false,p);a.moveTo(20,4);a.lineTo(20,10);a.lineTo(14,10);break;case "plus":a.moveTo(12,4);a.lineTo(12,20);a.moveTo(4,12);a.lineTo(20,12);break;case "share":a.moveTo(12,15);a.lineTo(12,3);a.moveTo(7,8);a.lineTo(12,3);a.lineTo(17,8);a.moveTo(5,13);a.lineTo(5,21);a.lineTo(19,21);a.lineTo(19,13);break;case "find":c.drawCircle(10,10,6,p);a.moveTo(15,15);a.lineTo(21,21);break;case "home":a.moveTo(3,11);a.lineTo(12,3);a.lineTo(21,11);a.lineTo(21,21);a.lineTo(3,21);a.close();break;case "orion":p.setColor(Theme.accent);p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,11,p);p.setColor(0xff26354e);c.drawCircle(12,12,8,p);p.setColor(0xfff5faff);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.5f);c.drawCircle(12,12,5,p);break;case "tabs":c.drawRoundRect(3,3,21,21,4,4,p);p.setStyle(Paint.Style.FILL);p.setTextSize(11);p.setTextAlign(Paint.Align.CENTER);c.drawText(""+tabs.size(),12,16,p);break;default:p.setStyle(Paint.Style.FILL);for(int i=5;i<=19;i+=7)c.drawCircle(12,i,1.6f,p);}c.drawPath(a,p);c.restore();}public void setAlpha(int a){p.setAlpha(a);}public void setColorFilter(ColorFilter f){p.setColorFilter(f);}public int getOpacity(){return PixelFormat.TRANSLUCENT;}}
 static final String[] SHORTCUTS={"Home","Save bookmark","Reload page","New tab","Share page","Find in page"};
 static final String[] SHORTCUT_GLYPHS={"home","bookmark","reload","plus","share","find"};
 void updateToolbar(){if(navigation==null||navigation.getChildCount()<3)return;Button shortcut=(Button)navigation.getChildAt(2);int mode=getPreferences(0).getInt("shortcut",0);if(mode<0||mode>=SHORTCUTS.length)mode=0;final int m=mode;String label=SHORTCUTS[m];shortcut.setCompoundDrawables(null,new Glyph(SHORTCUT_GLYPHS[m]),null,null);shortcut.setContentDescription(label);shortcut.setTooltipText(label);shortcut.setOnClickListener(v->{if(m==1)save();else if(m==2)reloadActive();else if(m==3){if(geckoActive)closeGecko();newTab();}else if(m==4)sharePage();else if(m==5)findPage();else homeTap();});shortcut.setOnLongClickListener(m==0?v->{saveCurrentHomepage();return true;}:null);}
 boolean secondary=false;static boolean forceRestore=false;
 void openWindow(String url){android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);if(am.getAppTasks().size()>=5){Toast.makeText(this,"5 windows open. Close one first.",Toast.LENGTH_SHORT).show();return;}Intent i=new Intent(this,MainActivity.class).putExtra("orion_window",true);if(url!=null)i.putExtra("orion_url",url);i.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT|Intent.FLAG_ACTIVITY_MULTIPLE_TASK|Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);}
 void moveTabToWindow(){if(geckoActive||selected<0){Toast.makeText(this,"Only WebView tabs can move",Toast.LENGTH_SHORT).show();return;}WebView w=current();String u=w.getUrl();if(u==null||!allowed(u)){openWindow(null);return;}openWindow(u);content.removeAllViews();int previous=selected;tabs.remove(selected);w.destroy();selected=-1;if(tabs.isEmpty())newTab();else show(Math.min(previous,tabs.size()-1));}
 void windowMenu(){new AlertDialog.Builder(this).setTitle("Windows (max 5)").setItems(new String[]{"New window","Move this tab to a new window"},(d,i)->{if(i==0)openWindow(null);else moveTabToWindow();}).show();}
 void pickList(String title,String[] names,String key,Runnable after){int cur=getPreferences(0).getInt(key,0);new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names,cur,(d,i)->{getPreferences(0).edit().putInt(key,i).apply();d.dismiss();after.run();}).show();}
 void themePicker(){pickList("Theme",Theme.NAMES,"theme",()->{if(secondary){Toast.makeText(this,"Theme applies to new windows",Toast.LENGTH_SHORT).show();return;}flushSession();forceRestore=true;recreate();});}
 void refreshTabletTabs(){if(tabletTabs==null)return;tabletTabs.removeAllViews();boolean wide=getResources().getConfiguration().screenWidthDp>=600;tabletTabs.setVisibility(wide?View.VISIBLE:View.GONE);if(!wide)return;HorizontalScrollView scroll=new HorizontalScrollView(this);LinearLayout strip=new LinearLayout(this);for(int i=0;i<tabs.size();i++){final int index=i;Button b=new Button(this);b.setAllCaps(false);b.setText(tabs.get(i).getTitle()==null?"Tab "+(i+1):tabs.get(i).getTitle());b.setMaxWidth(dp(180));b.setSingleLine(true);b.setTextColor(i==selected?Theme.accent:Theme.text);b.setOnClickListener(v->show(index));strip.addView(b);}Button add=new Button(this);add.setText("+");add.setContentDescription("New tab");add.setOnClickListener(v->newTab());strip.addView(add);scroll.addView(strip);tabletTabs.addView(scroll,new LinearLayout.LayoutParams(-1,-1));}
 static org.mozilla.geckoview.GeckoRuntime geckoRuntime;
 org.mozilla.geckoview.GeckoSession geckoSession;
 org.mozilla.geckoview.GeckoView geckoView;
 boolean geckoActive=false, geckoIncognito=false, geckoCanGoBack=false, geckoCanGoForward=false;
 String geckoAddress="";
 org.mozilla.geckoview.GeckoSession.PermissionDelegate.Callback geckoAndroidCallback;
 boolean geckoMediaPending=false;
 boolean geckoSecureOrigin(String uri){
  if(!geckoActive||geckoSession==null||!allowed(uri)||!allowed(geckoAddress))return false;
  Uri request=Uri.parse(uri),currentUrl=Uri.parse(geckoAddress);
  return "https".equalsIgnoreCase(request.getScheme())&&"https".equalsIgnoreCase(currentUrl.getScheme())&&Objects.equals(request.getHost(),currentUrl.getHost())&&(request.getPort()<0?443:request.getPort())==(currentUrl.getPort()<0?443:currentUrl.getPort());
 }

 void openGecko(){openGecko(false);}
 void openIncognito(){
  if(assistant!=null)assistant.stop();updateAiBanner();
  if(geckoActive){closeGecko();}
  openGecko(true);
 }
 void openGecko(boolean incognito){
  if(geckoActive)return;
  boolean openAtHome=incognito||homeTabs.contains(current())||homeOverlay!=null;
  String initial=openAtHome?null:current().getUrl();
  if(!incognito&&restoringGeckoUrl!=null)initial=restoringGeckoUrl;
  if(!allowed(initial))initial=null;
  try{
   if(geckoRuntime==null)geckoRuntime=org.mozilla.geckoview.GeckoRuntime.create(getApplicationContext());
   DnsSettings.applyToGecko(geckoRuntime,getPreferences(0));
   geckoView=new org.mozilla.geckoview.GeckoView(this);
   geckoView.setActivityContextDelegate(()->MainActivity.this);
   geckoSession=new org.mozilla.geckoview.GeckoSession(new org.mozilla.geckoview.GeckoSessionSettings.Builder().usePrivateMode(incognito).build());
   geckoSession.setPrintDelegate(geckoView.getPrintDelegate());
   final org.mozilla.geckoview.GeckoSession session=geckoSession;
   geckoAddress=initial==null?"":initial;
   session.setPromptDelegate(geckoPrompts());
   session.setContentDelegate(new org.mozilla.geckoview.GeckoSession.ContentDelegate(){
    @Override public void onFullScreen(org.mozilla.geckoview.GeckoSession src,boolean full){if(geckoSession==src)geckoFullscreen(full);}
    @Override public void onContextMenu(org.mozilla.geckoview.GeckoSession src,int x,int y,org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement el){if(geckoSession!=src||el==null)return;linkMenu(el.linkUri,el.type==org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE?el.srcUri:null,geckoIncognito);}
    @Override public void onExternalResponse(org.mozilla.geckoview.GeckoSession source,org.mozilla.geckoview.WebResponse response){
     if(geckoSession!=source||!geckoActive||response==null)return;
     String url=response.uri;
     if(!allowed(url)){Toast.makeText(MainActivity.this,"This GeckoView download type is not supported",Toast.LENGTH_LONG).show();return;}
     new AlertDialog.Builder(MainActivity.this)
      .setTitle("GeckoView download")
      .setMessage("Download this file?\\n"+Uri.parse(url).getHost()+"\\n\\nOrion's downloader makes a new request, so protected or session-only downloads may not work.")
      .setNegativeButton("Cancel",null)
      .setPositiveButton("Continue",(d,i)->downloadPage(url,null,null)).show();
    }
   });
   session.setPermissionDelegate(new org.mozilla.geckoview.GeckoSession.PermissionDelegate(){
    @Override public void onAndroidPermissionsRequest(org.mozilla.geckoview.GeckoSession sess,String[] permissions,org.mozilla.geckoview.GeckoSession.PermissionDelegate.Callback cb){
     if(!geckoActive||sess!=geckoSession||permissions==null||permissions.length==0||geckoAndroidCallback!=null){cb.reject();return;}
     for(String permission:permissions){
      if(!android.Manifest.permission.CAMERA.equals(permission)&&!android.Manifest.permission.RECORD_AUDIO.equals(permission)&&!android.Manifest.permission.ACCESS_COARSE_LOCATION.equals(permission)){cb.reject();return;}
      String key=android.Manifest.permission.CAMERA.equals(permission)?"site_camera":android.Manifest.permission.RECORD_AUDIO.equals(permission)?"site_microphone":"site_location";
      if(getPreferences(0).getInt(key,0)==1){cb.reject();return;}
     }
     ArrayList<String> missing=new ArrayList<>();
     for(String permission:permissions)if(checkSelfPermission(permission)!=android.content.pm.PackageManager.PERMISSION_GRANTED)missing.add(permission);
     if(missing.isEmpty()){cb.grant();return;}
     geckoAndroidCallback=cb;
     requestPermissions(missing.toArray(new String[0]),43);
    }
    @Override public org.mozilla.geckoview.GeckoResult<Integer> onContentPermissionRequest(org.mozilla.geckoview.GeckoSession sess,org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission perm){
     final org.mozilla.geckoview.GeckoResult<Integer> response=new org.mozilla.geckoview.GeckoResult<>();
     if(!geckoActive||sess!=geckoSession||perm.permission!=org.mozilla.geckoview.GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION||!geckoSecureOrigin(perm.uri)){
      response.complete(org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY);return response;
     }
     int choice=getPreferences(0).getInt("site_location",0);
     if(choice==1){response.complete(org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY);return response;}
     if(choice==2){response.complete(org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW);return response;}
     new AlertDialog.Builder(MainActivity.this).setTitle("Location permission").setMessage(Uri.parse(perm.uri).getHost()+" requests location access. Allow for this request?").setNegativeButton("Block",(d,i)->response.complete(org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)).setOnCancelListener(d->response.complete(org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)).setPositiveButton("Allow",(d,i)->response.complete(org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)).show();
     return response;
    }
    @Override public void onMediaPermissionRequest(org.mozilla.geckoview.GeckoSession sess,String uri,org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaSource[] video,org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaSource[] audio,org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaCallback cb){
     if(!geckoActive||sess!=geckoSession||!geckoSecureOrigin(uri)||geckoMediaPending){cb.reject();return;}
     boolean camera=video!=null&&video.length>0,microphone=audio!=null&&audio.length>0;
     if(!camera&&!microphone){cb.reject();return;}
     int cameraChoice=getPreferences(0).getInt("site_camera",0),micChoice=getPreferences(0).getInt("site_microphone",0);
     if((camera&&cameraChoice==1)||(microphone&&micChoice==1)){cb.reject();return;}
     if((camera&&checkSelfPermission(android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_GRANTED)||(microphone&&checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)){cb.reject();return;}
     Runnable accept=()->{geckoMediaPending=false;if(geckoActive&&sess==geckoSession&&geckoSecureOrigin(uri))cb.grant(camera?video[0]:null,microphone?audio[0]:null);else cb.reject();};
     if((camera&&cameraChoice==0)||(microphone&&micChoice==0)){
      geckoMediaPending=true;
      new AlertDialog.Builder(MainActivity.this).setTitle("Website permission").setMessage(Uri.parse(uri).getHost()+" requests "+(camera?"camera ":"")+(microphone?"microphone":"")+". Allow for this request?").setPositiveButton("Allow",(d,i)->accept.run()).setNegativeButton("Block",(d,i)->{geckoMediaPending=false;cb.reject();}).setOnCancelListener(d->{geckoMediaPending=false;cb.reject();}).show();
     }else accept.run();
    }
   });

   session.setNavigationDelegate(new org.mozilla.geckoview.GeckoSession.NavigationDelegate(){
    @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny> onLoadRequest(org.mozilla.geckoview.GeckoSession sess,org.mozilla.geckoview.GeckoSession.NavigationDelegate.LoadRequest req){
     String sc=Uri.parse(req.uri).getScheme();sc=sc==null?"":sc.toLowerCase(Locale.ROOT);
     if(sc.equals("http")||sc.equals("https")||sc.equals("about")||sc.equals("data")||sc.equals("blob")||sc.equals("moz-extension")||sc.equals("resource"))return org.mozilla.geckoview.GeckoResult.fromValue(org.mozilla.geckoview.AllowOrDeny.ALLOW);
     if(req.hasUserGesture||req.isDirectNavigation)runOnUiThread(()->openExternalApp(req.uri));
     return org.mozilla.geckoview.GeckoResult.fromValue(org.mozilla.geckoview.AllowOrDeny.DENY);
    }
    @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession> onNewSession(org.mozilla.geckoview.GeckoSession sess,String uri){
     if(allowed(uri))sess.loadUri(uri);
     return null;
    }
    @Override public void onLocationChange(org.mozilla.geckoview.GeckoSession sess,String url,java.util.List<org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission> permissions,Boolean hasUserGesture){
     if(geckoActive&&geckoSession==sess){geckoAddress=url;if(!geckoIncognito)recordVisit(url);if(!geckoIncognito)saveSession();pageAddress(allowed(url)?url:"");}
    }
    @Override public void onCanGoBack(org.mozilla.geckoview.GeckoSession sess,boolean canGoBack){
     if(geckoActive&&geckoSession==sess){geckoCanGoBack=canGoBack;back.setEnabled(canGoBack);}
    }
    @Override public void onCanGoForward(org.mozilla.geckoview.GeckoSession sess,boolean canGoForward){
     if(geckoActive&&geckoSession==sess){geckoCanGoForward=canGoForward;forward.setEnabled(canGoForward);}
    }
   });
   geckoScrollY=0;
    session.setScrollDelegate(new org.mozilla.geckoview.GeckoSession.ScrollDelegate(){
     @Override public void onScrollChanged(org.mozilla.geckoview.GeckoSession sess,int scrollX,int scrollY){
      if(geckoSession==sess)geckoScrollY=scrollY;
     }
    });
    session.setProgressDelegate(new org.mozilla.geckoview.GeckoSession.ProgressDelegate(){
    @Override public void onPageStart(org.mozilla.geckoview.GeckoSession sess,String url){
     if(geckoActive&&geckoSession==sess){geckoAddress=url;progress.setProgress(0);progress.setVisibility(View.VISIBLE);pageAddress(url);}
    }
    @Override public void onSessionStateChange(org.mozilla.geckoview.GeckoSession sess,org.mozilla.geckoview.GeckoSession.SessionState sessionState){
     if(!geckoActive||geckoSession!=sess||geckoIncognito||incognito||sessionState==null)return;
     String serialised=sessionState.toString();
     geckoStateJson=serialised!=null&&serialised.length()<=400000?serialised:null;
     saveSession();
    }
    @Override public void onPageStop(org.mozilla.geckoview.GeckoSession sess,boolean success){
     if(geckoActive&&geckoSession==sess){progress.setProgress(100);progress.setVisibility(View.INVISIBLE);if(getPreferences(0).getBoolean("zero_cache",false))clearResourceCaches(false);}
    }
   });
   geckoIncognito=incognito;
   session.open(geckoRuntime);
   geckoView.setSession(session);
   current().onPause();
   hideHome();content.removeAllViews();
   geckoActive=true;geckoCanGoBack=false;geckoCanGoForward=false;
   if(incognito&&!getPreferences(0).getBoolean("private_screenshots",false))getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
   address.setHint(incognito?"Incognito search or address":"Search or enter address");
   content.addView(geckoView,new FrameLayout.LayoutParams(-1,-1));
   address.setText(geckoAddress);
   back.setEnabled(false);forward.setEnabled(false);
   count.setContentDescription(incognito?"Switch normal WebView tabs; closes private session":"Switch WebView tabs; GeckoView active");
   updateToolbar();
   if(initial==null)showHome(true);else if(incognito||!restoreGeckoState(session))session.loadUri(initial);
  }catch(Exception e){
   if(geckoSession!=null){try{geckoSession.close();}catch(Exception ignored){}}
   geckoSession=null;geckoView=null;geckoActive=false;geckoIncognito=false;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
   content.removeAllViews();current().onResume();content.addView(current(),new FrameLayout.LayoutParams(-1,-1));
   Toast.makeText(this,"Unable to initialise GeckoView",Toast.LENGTH_LONG).show();
  }
 }
 boolean restoreGeckoState(org.mozilla.geckoview.GeckoSession session){
  String saved=restoringGeckoState;restoringGeckoState=null;
  if(saved==null||saved.isEmpty())return false;
  try{
   org.mozilla.geckoview.GeckoSession.SessionState state=org.mozilla.geckoview.GeckoSession.SessionState.fromString(saved);
   if(state==null)return false;
   session.restoreState(state);return true;
  }catch(Exception e){return false;}
 }
 void closeGecko(){new Handler(Looper.getMainLooper()).post(this::updateAiFab);
  if(!geckoActive)return;
  geckoActive=false;geckoStateJson=null;
  hideHome();content.removeAllViews();
  if(geckoView!=null){try{geckoView.releaseSession();}catch(Exception ignored){}}
  if(geckoSession!=null){try{geckoSession.close();}catch(Exception ignored){}}
  if(geckoAndroidCallback!=null){geckoAndroidCallback.reject();geckoAndroidCallback=null;}
  geckoMediaPending=false;
  if(geckoIncognito)getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
  geckoIncognito=false;
  address.setHint("Search or enter address");
  geckoView=null;geckoSession=null;geckoAddress="";geckoScrollY=0;geckoCanGoBack=false;geckoCanGoForward=false;
  current().onResume();content.addView(current(),new FrameLayout.LayoutParams(-1,-1));
  address.setText(allowed(current().getUrl())?current().getUrl():"");
  back.setEnabled(current().canGoBack());forward.setEnabled(current().canGoForward());
  progress.setVisibility(View.INVISIBLE);count.setContentDescription("Switch tabs, "+tabs.size()+" open");
  updateToolbar();refreshTabletTabs();if(homeTabs.contains(current()))showHome(false);
 }
 void geckoGoBack(){if(geckoSession!=null&&geckoCanGoBack)geckoSession.goBack();}
 void geckoGoForward(){if(geckoSession!=null&&geckoCanGoForward)geckoSession.goForward();}
 void reloadActive(){if(geckoActive&&geckoSession!=null)geckoSession.reload();else current().reload();}
 private static final String PREF_HOMEPAGE="custom_homepage";
 private final Handler homeHandler=new Handler(Looper.getMainLooper());
 private int homeTapCount=0;
 private final Runnable openHomeAfterTap=()->{homeTapCount=0;if(!isFinishing()&&!isDestroyed())homeActive();};
 void homeTap(){
  if(geckoIncognito){originalHome();return;}
  homeHandler.removeCallbacks(openHomeAfterTap);
  if(++homeTapCount>=3){
   homeTapCount=0;getPreferences(0).edit().remove(PREF_HOMEPAGE).apply();
   originalHome();Toast.makeText(this,"Orion homepage restored",Toast.LENGTH_SHORT).show();
  }else homeHandler.postDelayed(openHomeAfterTap,350);
 }
 void saveCurrentHomepage(){
  if(geckoIncognito){Toast.makeText(this,"Cannot save a homepage in Incognito",Toast.LENGTH_SHORT).show();return;}
  homeHandler.removeCallbacks(openHomeAfterTap);homeTapCount=0;
  String url=homeOverlay!=null?"":(geckoActive?geckoAddress:(selected>=0?current().getUrl():""));
  if(!allowed(url)){Toast.makeText(this,"Open a website before saving a homepage",Toast.LENGTH_SHORT).show();return;}
  getPreferences(0).edit().putString(PREF_HOMEPAGE,url).apply();
  Toast.makeText(this,"Homepage saved",Toast.LENGTH_SHORT).show();
 }
 void homeActive(){if(geckoIncognito){originalHome();return;}String url=getPreferences(0).getString(PREF_HOMEPAGE,"");if(allowed(url))navigate(url);else originalHome();}

 // Session files are local app-private data. Private GeckoView sessions are never serialised.
 final Handler sessionHandler=new Handler(Looper.getMainLooper());
 final Runnable sessionWriter=()->writeSession();
 boolean sessionClosed=false;
 TextView updateBanner;
 String versionNameOf(int code){return "0.1."+code;}
 String updateAvailableText(UpdateChecker.Info info){String cur="";try{cur=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception ignored){}return "Update available · "+versionNameOf(info.versionCode)+" (installed "+cur+") · tap to install, hold to hide";}
 void showUpdateBanner(String text){updateBanner.setText(text);updateBanner.setContentDescription(text);updateBanner.setVisibility(View.VISIBLE);}
 // Looks up the latest published test build (one small request to api.github.com, no identifiers). Automatic checks are at most every 12 h and can be switched off.
 void checkForUpdates(boolean manual){
  if(!manual){
   if(!getPreferences(0).getBoolean("update_check",true))return;
   if(System.currentTimeMillis()-getPreferences(0).getLong("update_last",0)<5L*60*1000)return;
  }
  UpdateChecker.check(this,(info,error)->runOnUiThread(()->{
   if(isFinishing()||isDestroyed())return;
   if(error==null)getPreferences(0).edit().putLong("update_last",System.currentTimeMillis()).apply();
   if(info!=null){if(UpdateChecker.statusText==null)showUpdateBanner(updateAvailableText(info));}
   else if(manual)Toast.makeText(this,error==null?"Orion is up to date":"Update check failed: "+error,Toast.LENGTH_LONG).show();
  }));
 }
 void launchPendingInstall(){
  Intent c=UpdateChecker.pendingConfirm;if(c==null||isFinishing()||isDestroyed()||!resumedNow)return;
  UpdateChecker.pendingConfirm=null;
  try{startActivity(c);}catch(Exception e){UpdateChecker.pendingConfirm=c;Toast.makeText(this,"Could not open the installer: "+e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 boolean resumedNow=false;
 void installUpdate(){if(UpdateChecker.pendingConfirm!=null){launchPendingInstall();return;}
  UpdateChecker.Info info=UpdateChecker.available;
  if(info==null||UpdateChecker.busy.get())return;
  if(!getPackageManager().canRequestPackageInstalls()){
   new AlertDialog.Builder(this).setTitle("Allow Orion to install updates").setMessage("Android needs your permission for Orion to install its own updates. Enable it on the next screen, then come back and tap the update banner again.").setNegativeButton("Cancel",null).setPositiveButton("Open settings",(d,i)->startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())))).show();
   return;
  }
  new AlertDialog.Builder(this).setTitle("Install update?").setMessage("Download build "+info.versionCode+" from the OrionX GitHub releases (github.com/2E0LXY/orion-windows) using 4 connections, check its SHA-256 checksum, then install it. Progress shows in Downloads. OrionX restarts after the install.").setNegativeButton("Later",null).setPositiveButton("Download and install",(d,i)->{UpdateChecker.statusText=null;askNotifications();UpdateChecker.install(getApplicationContext(),info);showDownloadPanel();}).show();
 }
 String geckoStateJson=null,restoringGeckoState=null;
 final Map<WebView,org.json.JSONObject> lazyTabs=new IdentityHashMap<>();
 // Coalesce bursts (page loads, tab switches, Gecko location changes) into one write; lifecycle callbacks flush immediately.
 void saveSession(){if(sessionClosed)return;sessionHandler.removeCallbacks(sessionWriter);sessionHandler.postDelayed(sessionWriter,1000);}
 void flushSession(){sessionHandler.removeCallbacks(sessionWriter);writeSession();}
 void clearSavedSession(){
  sessionHandler.removeCallbacks(sessionWriter);geckoStateJson=null;
  new java.io.File(getFilesDir(),"orion-session.json").delete();new java.io.File(getFilesDir(),"orion-session.tmp").delete();
  SharedPreferences.Editor editor=getPreferences(0).edit();
  for(String key:new ArrayList<>(getPreferences(0).getAll().keySet()))if(key.startsWith("download_url_")||key.startsWith("download_name_"))editor.remove(key);
  editor.apply();
 }
 // Restored background tabs stay unloaded until first selected; they are re-saved verbatim meanwhile.
 void loadLazy(WebView w){
  org.json.JSONObject tab=lazyTabs.remove(w);if(tab==null)return;
  String url=tab.optString("url","");if(!allowed(url))return;
  boolean restored=false;String encoded=tab.optString("history","");
  if(!encoded.isEmpty()){
   try{
    byte[] raw=android.util.Base64.decode(encoded,android.util.Base64.DEFAULT);
    Parcel parcel=Parcel.obtain();
    try{
     parcel.unmarshall(raw,0,raw.length);parcel.setDataPosition(0);
     Bundle history=parcel.readBundle(getClassLoader());
     if(history!=null&&w.restoreState(history)!=null)restored=true;
    }finally{parcel.recycle();}
   }catch(Exception ignored){}
  }
  int y=Math.max(0,tab.optInt("scrollY",0));
  if(y>0)pendingScroll.put(w,y);
  homeTabs.remove(w);if(!restored)w.loadUrl(url);
 }
 void writeSession(){
  if(sessionClosed||restoringSession||tabs.isEmpty()||selected<0)return;
  long historyBudget=900000;
  try{
   org.json.JSONObject state=new org.json.JSONObject();org.json.JSONArray items=new org.json.JSONArray();
   state.put("version",1);state.put("selected",selected);
   state.put("engine",geckoActive&&!geckoIncognito?"gecko":"webview");
   if(geckoActive&&!geckoIncognito&&allowed(geckoAddress)){state.put("geckoUrl",geckoAddress);if(geckoStateJson!=null)state.put("geckoState",geckoStateJson);}
   lazyTabs.keySet().retainAll(tabs);
   for(WebView w:tabs){
    org.json.JSONObject saved=lazyTabs.get(w);if(saved!=null){items.put(saved);continue;}
    org.json.JSONObject tab=new org.json.JSONObject();
    String url=w.getUrl();boolean isHome=homeTabs.contains(w)||!allowed(url);
    tab.put("home",isHome);tab.put("scrollY",w.getScrollY());
    if(!isHome){
     tab.put("url",url);
     Bundle bundle=new Bundle();
     if(w.saveState(bundle)!=null){
      Parcel parcel=Parcel.obtain();
      try{
       parcel.writeBundle(bundle);
       byte[] raw=parcel.marshall();
       if(raw.length<=500000&&raw.length<=historyBudget){historyBudget-=raw.length;tab.put("history",android.util.Base64.encodeToString(raw,android.util.Base64.NO_WRAP));}
      }catch(Exception ignored){}finally{parcel.recycle();}
     }
    }
    items.put(tab);
   }
   state.put("tabs",items);
   byte[] bytes=state.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
   if(bytes.length>2000000)return;
   java.io.File file=new java.io.File(getFilesDir(),"orion-session.json");
   java.io.File temp=new java.io.File(getFilesDir(),"orion-session.tmp");
   try(java.io.FileOutputStream out=new java.io.FileOutputStream(temp)){out.write(bytes);out.getFD().sync();}
   if(!temp.renameTo(file))temp.delete();
  }catch(Exception ignored){/* Session corruption must never stop browsing. */}
 }
 boolean restoreSession(){
  if(!forceRestore&&getPreferences(0).getInt("startup_mode",0)!=0)return false;forceRestore=false;
  java.io.File file=new java.io.File(getFilesDir(),"orion-session.json");
  if(!file.isFile()||file.length()<2||file.length()>2000000)return false;
  restoringSession=true;
  try{
   byte[] bytes=java.nio.file.Files.readAllBytes(file.toPath());
   org.json.JSONObject saved=new org.json.JSONObject(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
   org.json.JSONArray items=saved.optJSONArray("tabs");
   if(items==null||items.length()==0||items.length()>20)return false;
   int active=Math.max(0,Math.min(items.length()-1,saved.optInt("selected",0)));
   for(int i=0;i<items.length();i++){
    org.json.JSONObject tab=items.getJSONObject(i);
    newTab();WebView w=current();
    if(tab.optBoolean("home",false))continue;
    String url=tab.optString("url","");
    if(!allowed(url))continue;
    homeTabs.remove(w);lazyTabs.put(w,tab);
   }
   if(tabs.isEmpty())return false;
   show(active);
   if("gecko".equals(saved.optString("engine"))){
    String url=saved.optString("geckoUrl","");
    if(allowed(url)){restoringGeckoUrl=url;restoringGeckoState=saved.optString("geckoState","");openGecko(false);restoringGeckoUrl=null;restoringGeckoState=null;}
   }
   return true;
  }catch(Exception ignored){
   for(WebView w:tabs)w.destroy();
   tabs.clear();selected=-1;content.removeAllViews();return false;
  }finally{restoringSession=false;restoringGeckoUrl=null;}
 }
 void originalHome(){if(geckoActive&&geckoSession!=null){geckoAddress="";showHome(true);}else home(current());}
 void hideHome(){
  if(homeWeather!=null){homeWeather.dispose();homeWeather=null;}
  if(homeOverlay!=null){
   if(homeOverlay.getParent() instanceof ViewGroup)((ViewGroup)homeOverlay.getParent()).removeView(homeOverlay);
   homeOverlay=null;
  }
 }
 void showHome(boolean gecko){
  hideHome();
  FrameLayout page=new FrameLayout(this);page.setBackgroundColor(Theme.bg);
  page.setContentDescription((gecko?"OrionX Android Browser. Powered by GeckoView. ":"OrionX Android Browser. ")+instructionText());
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
  LinearLayout column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);column.setGravity(Gravity.CENTER_HORIZONTAL);
  int top=getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE?dp(16):dp(30);
  column.setPadding(dp(16),top,dp(16),dp(24));
  android.widget.ImageView emblem=new android.widget.ImageView(this);emblem.setImageResource(R.drawable.orionx_logo);emblem.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);emblem.setAdjustViewBounds(true);emblem.setContentDescription("OrionX Ultimate Browser logo");
  emblem.setClipToOutline(true);emblem.setOutlineProvider(new android.view.ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(18));}});
  int logoW=Math.min(dp(340),getResources().getDisplayMetrics().widthPixels-dp(32));
  LinearLayout.LayoutParams emblemParams=new LinearLayout.LayoutParams(logoW,logoW*9/16);column.addView(emblem,emblemParams);
  TextView instruction=new TextView(this);homeInstruction=instruction;instruction.setText(instructionText());
  instruction.setTextSize(16);instruction.setTextColor(Theme.sub);instruction.setGravity(Gravity.CENTER);
  LinearLayout.LayoutParams instructionParams=new LinearLayout.LayoutParams(-1,-2);instructionParams.topMargin=dp(22);column.addView(instruction,instructionParams);
  TextView verLine=new TextView(this);verLine.setText("OrionX "+shortVersion());verLine.setTextSize(12);verLine.setTextColor(0xff7f8ea6);verLine.setGravity(Gravity.CENTER);column.addView(verLine,new LinearLayout.LayoutParams(-1,-2));
  if(geckoIncognito){
   TextView banner=new TextView(this);banner.setText("INCOGNITO · PRIVATE SESSION");
   banner.setTextColor(0xfff5e9ff);banner.setTextSize(15);banner.setGravity(Gravity.CENTER);
   banner.setBackground(round(0xff463758,14));banner.setPadding(dp(16),dp(12),dp(16),dp(12));
   LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);bp.topMargin=dp(24);column.addView(banner,bp);
   TextView info=new TextView(this);info.setText("Private GeckoView storage stays separate from normal tabs. Closing Incognito ends the session. Websites, networks and downloaded files may still retain records.");
   info.setTextSize(14);info.setTextColor(Theme.sub);info.setGravity(Gravity.CENTER);info.setLineSpacing(dp(3),1f);
   LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(-1,-2);ip.topMargin=dp(14);column.addView(info,ip);
   Button end=new Button(this);end.setAllCaps(false);end.setText("End Incognito session");end.setTextColor(0xfff5e9ff);
   end.setBackground(round(0xff463758,12));end.setMinHeight(dp(48));end.setOnClickListener(v->closeGecko());
   LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,dp(48));ep.topMargin=dp(18);column.addView(end,ep);
  }
  if(gecko){
   LinearLayout attribution=new LinearLayout(this);attribution.setGravity(Gravity.CENTER);attribution.setOrientation(LinearLayout.HORIZONTAL);
   GeckoMark mark=new GeckoMark();attribution.addView(mark,new LinearLayout.LayoutParams(dp(32),dp(32)));
   TextView powered=new TextView(this);powered.setText("Powered by GeckoView");powered.setTextSize(13);
   powered.setTextColor(0xffa8bce0);powered.setPadding(dp(8),0,0,0);
   attribution.addView(powered);
   LinearLayout.LayoutParams attrParams=new LinearLayout.LayoutParams(-1,dp(40));attrParams.topMargin=dp(24);column.addView(attribution,attrParams);
  }
  if(!geckoIncognito){
   LinearLayout weatherHost=new LinearLayout(this);weatherHost.setOrientation(LinearLayout.VERTICAL);weatherHost.setGravity(Gravity.CENTER_HORIZONTAL);
   column.addView(weatherHost,new LinearLayout.LayoutParams(-1,-2));
   homeWeather=HomeWeather.attach(this,weatherHost);
  }
  scroll.addView(column,new ScrollView.LayoutParams(-1,-2));
  page.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
  homeOverlay=page;
  content.addView(page,new FrameLayout.LayoutParams(-1,-1));
  address.setText("");
  back.setEnabled(false);forward.setEnabled(false);
 }
 class GeckoMark extends View {
  final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
  GeckoMark(){super(MainActivity.this);setContentDescription("GeckoView");}
  @Override protected void onDraw(Canvas c){
   super.onDraw(c);
   float scale=Math.min(getWidth(),getHeight())/32f;c.save();c.translate((getWidth()-32*scale)/2,(getHeight()-32*scale)/2);c.scale(scale,scale);
   p.setColor(0xff428cff);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeWidth(3.2f);
   Path tail=new Path();tail.moveTo(12,20);tail.cubicTo(3,27,2,14,7,11);tail.cubicTo(10,9,11,13,8,15);c.drawPath(tail,p);
   p.setStyle(Paint.Style.FILL);p.setColor(0xff3ca9ff);c.save();c.rotate(-24,18,16);c.drawOval(11,11,23,21,p);c.restore();
   c.drawCircle(25,10,5,p);p.setColor(Theme.bg);c.drawCircle(27,9,1,p);
   p.setColor(0xff3ca9ff);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.4f);
   c.drawLine(14,18,9,24,p);c.drawLine(9,24,6,23,p);c.drawLine(9,24,8,27,p);
   c.drawLine(20,18,25,23,p);c.drawLine(25,23,28,21,p);c.drawLine(25,23,27,26,p);
   c.drawLine(20,13,17,8,p);c.drawLine(17,8,14,8,p);
   c.restore();
  }
 }
 void loadGeckoUrl(String url){hideHome();geckoAddress=url;geckoSession.loadUri(url);if(!geckoIncognito)saveSession();}
 void loadWebUrl(WebView w,String url){homeTabs.remove(w);if(!geckoActive&&w==current())hideHome();w.loadUrl(url);saveSession();}
 
 Button geckoButton(String label,String description,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(18);b.setContentDescription(description);b.setTextColor(Theme.text);b.setMinHeight(dp(48));b.setMinWidth(dp(48));b.setPadding(0,0,0,0);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x338ab4ff),null,round(0xffffffff,10)));b.setOnClickListener(v->action.run());return b;}
  // Persist menu visibility by stable action ID, never by position.
 static final String[] MENU_IDS={"new_tab","engine","reload","find","bookmark","bookmarks","reading","history","import","share","reader","print","downloads","install","settings"};
 static final String[] MENU_TITLES={"New tab","Open in GeckoView","Reload page","Find in page","Save bookmark","Bookmarks","Reading list","History","Import browser data","Share link","Reader mode","Print / Save PDF","Downloads","Install and create shortcut","Settings"};
 boolean menuShown(String id){return getPreferences(0).getBoolean("menu_item_"+id,true);}
 void customiseMenu(){
  final String[] names=MENU_TITLES.clone();
  final boolean[] enabled=new boolean[MENU_IDS.length];
  for(int i=0;i<enabled.length;i++)enabled[i]=menuShown(MENU_IDS[i]);
  new AlertDialog.Builder(this).setTitle("Customise Orion menu")
    .setMultiChoiceItems(names,enabled,(d,i,checked)->enabled[i]=checked)
    .setPositiveButton("Save",(d,w)->{
      android.content.SharedPreferences.Editor edits=getPreferences(0).edit();
      for(int i=0;i<MENU_IDS.length;i++)edits.putBoolean("menu_item_"+MENU_IDS[i],enabled[i]);
      edits.apply();Toast.makeText(this,"Menu choices saved",Toast.LENGTH_SHORT).show();
    })
    .setNeutralButton("Reset",(d,w)->{
      android.content.SharedPreferences.Editor edits=getPreferences(0).edit();
      for(String id:MENU_IDS)edits.remove("menu_item_"+id);
      edits.apply();Toast.makeText(this,"Default menu restored",Toast.LENGTH_SHORT).show();
    }).setNegativeButton("Cancel",null).show();
 }
 void installOrShortcut(){
  if(geckoIncognito){Toast.makeText(this,"Shortcuts are unavailable in Incognito",Toast.LENGTH_LONG).show();return;}
  String url=geckoActive?geckoAddress:homeOverlay!=null?null:current().getUrl();
  if(!allowed(url)){Toast.makeText(this,"Open a website to add a shortcut",Toast.LENGTH_LONG).show();return;}
  String title=geckoActive?Uri.parse(url).getHost():current().getTitle();
  if(title==null||title.trim().isEmpty())title=Uri.parse(url).getHost();
  final String label=title.substring(0,Math.min(40,title.length()));
  final String target=url;
  new AlertDialog.Builder(this).setTitle("Add website to Home screen")
    .setMessage("Create a launcher shortcut for "+label+"?\n\nThis opens the website in Orion. Installing websites as standalone apps is not supported yet.")
    .setNegativeButton("Cancel",null)
    .setPositiveButton("Create shortcut",(d,w)->{
      if(android.os.Build.VERSION.SDK_INT<26){Toast.makeText(this,"Requires Android 8 or newer",Toast.LENGTH_LONG).show();return;}
      android.content.pm.ShortcutManager manager=getSystemService(android.content.pm.ShortcutManager.class);
      if(manager==null||!manager.isRequestPinShortcutSupported()){
        Toast.makeText(this,"Your Home screen launcher does not support pinned shortcuts",Toast.LENGTH_LONG).show();return;
      }
      Intent open=new Intent(Intent.ACTION_VIEW,Uri.parse(target),this,MainActivity.class);
      open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      String id="orion_site_"+Integer.toHexString(target.hashCode());
      android.content.pm.ShortcutInfo shortcut=new android.content.pm.ShortcutInfo.Builder(this,id)
       .setShortLabel(label)
       .setLongLabel(label)
       .setIcon(android.graphics.drawable.Icon.createWithResource(this,R.mipmap.ic_launcher))
       .setIntent(open).build();
      try{
       if(!manager.requestPinShortcut(shortcut,null))
        Toast.makeText(this,"Shortcut request was not accepted by your launcher",Toast.LENGTH_LONG).show();
      }catch(Exception e){Toast.makeText(this,"Could not request Home screen shortcut",Toast.LENGTH_LONG).show();}
    }).show();
 }
 void menu(){
  Dialog dialog=new Dialog(this);
  LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
  panel.setPadding(dp(16),dp(12),dp(16),dp(16));panel.setBackground(round(Theme.panel,20));
  TextView title=new TextView(this);title.setText(geckoIncognito?"Orion · Incognito":geckoActive?"Orion · GeckoView":"Orion · WebView");
  title.setTextSize(22);title.setTextColor(Theme.text);title.setPadding(dp(8),dp(8),0,dp(12));panel.addView(title);
  ScrollView scroll=new ScrollView(this);LinearLayout actions=new LinearLayout(this);actions.setOrientation(LinearLayout.VERTICAL);
  scroll.addView(actions);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  // Both engines expose one stable set of actions. Unsupported GeckoView-only
  // operations stay visible but disabled; never operate a hidden WebView instead.
  String[] labels=MENU_TITLES.clone();
  labels[1]=geckoActive?"Return to WebView":"Open in GeckoView";
  String[] ids=MENU_IDS;
  Runnable[] tasks=new Runnable[]{
   ()->{if(geckoActive){closeGecko();}newTab();},
   ()->{if(geckoActive)closeGecko();else openGecko();},
   ()->refreshOrReload(),
   ()->findPage(),
   ()->saveOrAddBookmark(),
   ()->bookmarks(),()->readingList(),()->historyLibrary(),()->importBrowserData(),
   ()->shareOrionIfHome(),()->readerMode(),()->printPage(),()->showDownloadPanel(),
   ()->installOrShortcut(),()->settings()
  };
  if(homeOverlay!=null){
   labels[2]="Refresh start page";labels[4]=geckoIncognito?"Save bookmark · Unavailable":"Add bookmark";
   labels[9]="Share Orion website";
  }
  boolean canUsePage=homeOverlay==null&&allowed(geckoActive?geckoAddress:current().getUrl());
  for(int i=0;i<labels.length;i++){
    if(!menuShown(ids[i]))continue;
    final Runnable task=tasks[i];
    boolean requiresPage=ids[i].equals("find")||ids[i].equals("reader")||ids[i].equals("print")||ids[i].equals("install");
    boolean engineUnsupported=false; // All current menu page tools now have engine-specific implementations.
    boolean unavailable=(requiresPage&&!canUsePage)||engineUnsupported||(geckoIncognito&&(ids[i].equals("bookmark")||ids[i].equals("import")||ids[i].equals("install")));
    if(engineUnsupported)labels[i]+=" · WebView only";
    Button button=new Button(this);button.setAllCaps(false);button.setText(labels[i]);
    button.setTextColor(unavailable?0xff919bab:Theme.text);button.setTextSize(16);
    button.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);button.setPadding(dp(16),0,dp(16),0);
    button.setEnabled(!unavailable);button.setContentDescription(labels[i]+(unavailable?", unavailable":""));
    button.setBackground(unavailable?round(Theme.panel,12):new RippleDrawable(ColorStateList.valueOf(0x338ab4ff),null,round(0xffffffff,12)));
    actions.addView(button,new LinearLayout.LayoutParams(-1,dp(48)));
    if(!unavailable)button.setOnClickListener(v->{dialog.dismiss();task.run();});
  }
  Button customise=new Button(this);customise.setText("Customise menu");customise.setAllCaps(false);
  customise.setTextSize(16);customise.setTextColor(Theme.text);customise.setMinHeight(dp(56));
  customise.setContentDescription("Customise which Orion menu items are shown");
  customise.setOnClickListener(v->{dialog.dismiss();customiseMenu();});panel.addView(customise,new LinearLayout.LayoutParams(-1,dp(56)));
  dialog.setContentView(panel);dialog.show();Window win=dialog.getWindow();
  win.setBackgroundDrawableResource(android.R.color.transparent);win.setGravity(Gravity.BOTTOM);
  win.setLayout(-1,Math.min(dp(610),(int)(getResources().getDisplayMetrics().heightPixels*.85f)));
 }
 // Give page-independent menu actions explicit, useful home-screen behaviour.
 void refreshOrReload(){
  if(homeOverlay!=null){showHome(geckoActive);if(homeWeather!=null&&HomeWeather.enabled(this))homeWeather.refreshSaved();return;}
  reloadActive();
 }
 void saveOrAddBookmark(){
  if(geckoIncognito)return;
  if(homeOverlay!=null){editBookmark(null,()->Toast.makeText(this,"Bookmark saved",Toast.LENGTH_SHORT).show());return;}
  save();
 }
 void shareOrionIfHome(){
  if(homeOverlay==null){sharePage();return;}
  Intent send=new Intent(Intent.ACTION_SEND);send.setType("text/plain");
  send.putExtra(Intent.EXTRA_TEXT,"https://2e0lxy.uk/orion.html");
  startActivity(Intent.createChooser(send,"Share Orion Browser"));
 }
 void incognitoExplained(){
  new AlertDialog.Builder(this).setTitle("How Incognito works")
   .setMessage("Orion opens a separate GeckoView private-browsing session, even when normal tabs use WebView. Its cookies, site storage, form entries and in-session history are kept apart from your ordinary tabs. Orion does not add these visits to your saved browsing history or bookmarks. Closing the private session ends that tab and its temporary browser state; the app does not claim forensic erasure of Android or network logs.\n\nYour internet provider, employer, school, mobile network and local network may still observe connections or DNS traffic. Sites still see your IP address and can track activity while the session is active. Signed-in accounts and Android services retain their own records. HTTPS encrypts website traffic but does not hide all connection metadata.\n\nIncognito does not prevent fingerprinting through browser and device characteristics. Orion does not enable extensions in private mode. Screenshots and recent-app snapshots are blocked during the session. Files you explicitly download or share outside Orion can remain on the device. Only one private GeckoView tab is supported in this experimental version; opening a normal tab ends it. Closing this session does not erase your normal browser tabs, cookies or history.")
   .setPositiveButton("Close",null).show();
 }
 void securityPrivacy(){
  Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
  LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);
  LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER_VERTICAL);
  heading.setPadding(dp(10),0,dp(16),0);heading.setBackgroundColor(Theme.panel);
  Button backButton=new Button(this);backButton.setText("‹");backButton.setTextSize(28);
  backButton.setContentDescription("Close security and privacy");backButton.setTextColor(Theme.text);
  backButton.setBackground(round(Theme.panel,12));backButton.setOnClickListener(v->dialog.dismiss());
  heading.addView(backButton,new LinearLayout.LayoutParams(dp(48),dp(56)));
  TextView title=new TextView(this);title.setText("Orion · Security and privacy");title.setTextSize(18);
  title.setTextColor(Theme.text);title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
  title.setCompoundDrawables(new Glyph("orion"),null,null,null);title.setCompoundDrawablePadding(dp(10));
  heading.addView(title,new LinearLayout.LayoutParams(0,dp(56),1));page.addView(heading);
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);
  LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(8),dp(8),dp(8),dp(28));
  scroll.addView(panel);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  section(panel,"PRIVATE BROWSING");
  settingRow(panel,geckoIncognito?"End Incognito session":"Start Incognito mode",
   geckoIncognito?"Close this private tab and return to normal browsing":"Separate GeckoView private session · no saved browsing history",()->{
    dialog.dismiss();
    if(geckoIncognito)closeGecko();else openIncognito();
  });
  TextView note=new TextView(this);note.setText("Private browsing protects local session data, not your identity or network connections.");
  note.setTextSize(14);note.setTextColor(Theme.sub);note.setPadding(dp(16),0,dp(16),dp(12));panel.addView(note);
  settingRow(panel,"What Incognito does and doesn't hide","Cookies, history, screenshots, downloads and network visibility",()->incognitoExplained());
  section(panel,"TRACKERS AND CONTENT");
  toggle(panel,"Ad blocker (WebView)","adblock",true);
  if(new java.io.File(getFilesDir(),"easylist.domains").length()>0)toggle(panel,"EasyList domain rules","easylist",false);
  else settingRow(panel,"Install and enable EasyList domain rules","Download supported domain rules for WebView",()->{dialog.dismiss();installFilterList("easylist");});
  if(new java.io.File(getFilesDir(),"easyprivacy.domains").length()>0)toggle(panel,"EasyPrivacy domain rules","easyprivacy",false);
  else settingRow(panel,"Install and enable EasyPrivacy domain rules","Download supported tracking-domain rules for WebView",()->{dialog.dismiss();installFilterList("easyprivacy");});
  toggle(panel,"YouTube ad request filtering","youtube_ads",true);
  settingRow(panel,"Update filter lists","Download refreshed EasyList and EasyPrivacy rules",()->updateFilters());
  settingRow(panel,"About ad blocking","Basic domain filtering; GeckoView parity is incomplete",()->new AlertDialog.Builder(this)
   .setTitle("Content blocking").setMessage("Orion implements basic domain filtering for WebView requests. It cannot guarantee every tracker is blocked and the GeckoView engine has different controls. Incognito does not prevent website tracking or fingerprinting.").setPositiveButton("OK",null).show());
  section(panel,"WEBSITE SECURITY");
  settingRow(panel,"HTTPS and connection warnings","HTTP requires confirmation in address navigation",()->privacy());
  toggle(panel,"JavaScript (WebView)","javascript",true);
  toggle(panel,"Load images (WebView)","images",true);
  toggle(panel,"No HTTP cache (WebView)","zero_cache",false);
   settingRow(panel,"Clear cached resources now","WebView and GeckoView HTTP caches; keeps cookies and bookmarks",()->clearResourceCaches(true));
  section(panel,"SITE PERMISSIONS");
  settingRow(panel,"Camera, microphone and location","Ask each time, Block or Allow on request",()->{dialog.dismiss();sitePermissions();});
  section(panel,"ENCRYPTED DNS AND NETWORK");
  settingRow(panel,"DNS and Secure DNS","Provider, IPv4/IPv6 diagnostics and local VPN",()->{dialog.dismiss();dnsSettings();});
  section(panel,"AI ASSISTANT");
  settingRow(panel,"Orion AI assistant",assistant!=null&&assistant.running()?"Working · tap to open":"Off · built-in assistant using your own API key",()->{dialog.dismiss();aiConnectSettings();});
  settingRow(panel,"Share current page with an AI app","Android share sheet · title and URL only · never Incognito",()->{dialog.dismiss();shareCurrentPageToAi();});
  section(panel,"BROWSING DATA");
  settingRow(panel,"Clear normal browsing data","WebView cookies, site data and history; Orion recent URL history",()->{dialog.dismiss();clearBrowsingData();});
  dialog.setContentView(page);dialog.show();
  Window win=dialog.getWindow();if(win!=null){
   win.setLayout(-1,-1);
   win.getDecorView().setOnApplyWindowInsetsListener((v,insets)->{
    if(Build.VERSION.SDK_INT>=30){android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
     page.setPadding(i.left,i.top,i.right,i.bottom);}
    return insets;
   });win.getDecorView().requestApplyInsets();
  }
 }
 void askNotifications(){if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED&&!getPreferences(0).getBoolean("asked_notif",false)){getPreferences(0).edit().putBoolean("asked_notif",true).apply();requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},44);}}
 void downloadPage(String url,String disposition,String mime){askNotifications();if(!allowed(url)){Toast.makeText(this,"Unsupported download address",Toast.LENGTH_SHORT).show();return;}String name=URLUtil.guessFileName(url,disposition,mime).replaceAll("[^a-zA-Z0-9._ -]","_");if(name.isEmpty()||name.equals(".")||name.equals(".."))name="download";final String filename=name;recordDownload(url,filename);new AlertDialog.Builder(this).setTitle("Download file?").setMessage(filename+"\n"+Uri.parse(url).getHost()).setNegativeButton("Cancel",null).setPositiveButton("Parallel (4)",(d,i)->ParallelDownload.start(this,url,filename,()->standardDownload(url,filename))).setNeutralButton("Standard",(d,i)->standardDownload(url,filename)).show();}
 void standardDownload(String url,String filename){try{android.app.DownloadManager.Request req=new android.app.DownloadManager.Request(Uri.parse(url));req.setTitle(filename);req.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,filename);long downloadId=((android.app.DownloadManager)getSystemService(DOWNLOAD_SERVICE)).enqueue(req);rememberDownload(downloadId);ParallelDownload.State old=ParallelDownload.snapshot();if(old!=null&&old.finished&&!old.success&&url.equals(old.url))old.status="Parallel failed · standard download queued";Toast.makeText(this,"Download queued · swipe up from the bottom toolbar for status",Toast.LENGTH_LONG).show();}catch(Exception e){ParallelDownload.State old=ParallelDownload.snapshot();if(old!=null&&url.equals(old.url)&&old.finished&&!old.success)old.status="Standard download could not be queued · tap Retry";Toast.makeText(this,"Unable to queue download",Toast.LENGTH_SHORT).show();}}

 // Standard download IDs survive app restarts; the system owns their transfer state.
 void rememberDownload(long id){
  ArrayList<String> ids=new ArrayList<>();ids.add(Long.toString(id));
  for(String value:getPreferences(0).getString("download_ids","").split(",")){
   if(value.isEmpty()||value.equals(Long.toString(id)))continue;
   if(ids.size()<20)ids.add(value);
  }
  getPreferences(0).edit().putString("download_ids",android.text.TextUtils.join(",",ids)).apply();
 }
 TextView downloadLabel(String text,int size){
  TextView label=new TextView(this);label.setText(text);label.setTextSize(size);
  label.setTextColor(size>=17?Theme.text:Theme.sub);
  label.setPadding(dp(4),dp(6),dp(4),dp(4));return label;
 }
 int downloadColour(int percentage){
  int[] colours={0xff60a5fa,0xff22d3ee,0xfffacc15,0xff4ade80};
  float position=Math.max(0,Math.min(100,percentage))*3f/100f;
  int index=Math.min(2,(int)position);
  return (Integer)new android.animation.ArgbEvaluator().evaluate(position-index,colours[index],colours[index+1]);
 }
 void downloadProgress(LinearLayout parent,int percentage){
  ProgressBar progressBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
  progressBar.setMax(100);progressBar.setProgress(Math.max(0,Math.min(100,percentage)));
  progressBar.setContentDescription("Download "+percentage+" per cent");
  progressBar.setProgressTintList(ColorStateList.valueOf(downloadColour(percentage)));
  parent.addView(progressBar,new LinearLayout.LayoutParams(-1,dp(9)));
 }
 void downloadRow(LinearLayout parent,String name,String detail,int progress,Runnable cancel){downloadRow(parent,name,detail,progress,cancel,null,null);}
 void downloadRow(LinearLayout parent,String name,String detail,int progress,Runnable cancel,Runnable open,Runnable remove){
  LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
  card.setPadding(dp(14),dp(10),dp(14),dp(12));card.setBackground(round(0xff24344a,14));
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);parent.addView(card,lp);
  TextView nameView=downloadLabel(name,17);nameView.setMaxLines(2);nameView.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);card.addView(nameView);
  if(open!=null){card.setOnClickListener(v->open.run());card.setContentDescription(name+". Tap to open");}
  if(open!=null||remove!=null){
   LinearLayout acts=new LinearLayout(this);acts.setGravity(Gravity.END);
   if(open!=null){Button o=new Button(this);o.setAllCaps(false);o.setText(name.toLowerCase(Locale.ROOT).endsWith(".apk")?"Install":"Open");o.setTextColor(Theme.text);o.setBackground(round(0xff2f4562,12));o.setMinHeight(0);o.setMinimumHeight(0);o.setOnClickListener(v->open.run());LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,dp(40));p.rightMargin=dp(8);acts.addView(o,p);}
   if(remove!=null){Button r=new Button(this);r.setAllCaps(false);r.setText("Remove");r.setTextColor(0xffffb4b4);r.setBackground(round(0xff2f4562,12));r.setMinHeight(0);r.setMinimumHeight(0);r.setOnClickListener(v->remove.run());acts.addView(r,new LinearLayout.LayoutParams(-2,dp(40)));}
   card.addView(acts,new LinearLayout.LayoutParams(-1,-2));
  }
  card.addView(downloadLabel(detail,13));
  if(progress>=0)downloadProgress(card,progress);
  if(cancel!=null){
   Button stop=new Button(this);stop.setText("Cancel download");stop.setAllCaps(false);
   stop.setTextColor(0xffffb4b4);stop.setMinHeight(dp(48));
   GradientDrawable stopBg=round(0xff24344a,12);stopBg.setStroke(dp(1),0xffef7777);stop.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ef7777),stopBg,null));
   stop.setOnClickListener(v->cancel.run());
   card.addView(stop,new LinearLayout.LayoutParams(-1,dp(48)));
  }
 }

 void downloadAction(LinearLayout parent,String text,Runnable action){
  Button button=geckoButton(text,text,action);
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(44));lp.topMargin=dp(4);
  parent.addView(button,lp);
 }
 void openDownloaded(Uri uri,String mime){
  if(uri==null){Toast.makeText(this,"File not found. It may have been moved or deleted.",Toast.LENGTH_LONG).show();return;}
  if(mime==null||mime.isEmpty())mime="application/octet-stream";
  boolean apk="application/vnd.android.package-archive".equals(mime);
  if(apk&&Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
   Toast.makeText(this,"Allow OrionX to install apps, then tap Install again",Toast.LENGTH_LONG).show();
   try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}catch(Exception ignored){}
   return;
  }
  Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);
  try{startActivity(apk?i:Intent.createChooser(i,"Open with").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
  catch(Exception e){Toast.makeText(this,"No app can open this file",Toast.LENGTH_LONG).show();}
 }
 void forgetSystemDownload(long id){
  ArrayList<String> ids=new ArrayList<>();
  for(String v:getPreferences(0).getString("download_ids","").split(","))if(!v.isEmpty()&&!v.equals(Long.toString(id)))ids.add(v);
  getPreferences(0).edit().putString("download_ids",android.text.TextUtils.join(",",ids)).apply();
 }
 void removeDownloadDialog(String name,Runnable listOnly,Runnable deleteFile,LinearLayout list){
  new AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"Remove from list","Delete file"},(d,w)->{
   if(w==0){listOnly.run();updateDownloadRows(list);}
   else new AlertDialog.Builder(this).setTitle("Delete file?").setMessage(name+" will be deleted from Downloads.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(d2,w2)->{try{deleteFile.run();}catch(Exception e){Toast.makeText(this,"Could not delete: "+e.getMessage(),Toast.LENGTH_LONG).show();}updateDownloadRows(list);}).show();
  }).setNegativeButton("Cancel",null).show();
 }
 void clearFinishedDownloads(LinearLayout list){
  android.app.DownloadManager manager=(android.app.DownloadManager)getSystemService(DOWNLOAD_SERVICE);
  ArrayList<String> keep=new ArrayList<>();
  for(String v:getPreferences(0).getString("download_ids","").split(",")){
   if(v.isEmpty()||manager==null)continue;
   try(android.database.Cursor c=manager.query(new android.app.DownloadManager.Query().setFilterById(Long.parseLong(v)))){
    if(c!=null&&c.moveToFirst()){int st=c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS));if(st==android.app.DownloadManager.STATUS_RUNNING||st==android.app.DownloadManager.STATUS_PENDING||st==android.app.DownloadManager.STATUS_PAUSED)keep.add(v);}
   }catch(Exception ignored){}
  }
  getPreferences(0).edit().putString("download_ids",android.text.TextUtils.join(",",keep)).putString("parallel_done","").apply();
  ParallelDownload.State t=ParallelDownload.snapshot();if(t!=null&&t.finished)ParallelDownload.state=null;
  Toast.makeText(this,"Finished downloads cleared from the list. Files are kept.",Toast.LENGTH_SHORT).show();
  updateDownloadRows(list);
 }
 void recordDownload(String url,String name){
  try{org.json.JSONArray a=new org.json.JSONArray(getPreferences(0).getString("download_history","[]"));org.json.JSONArray out=new org.json.JSONArray();
   for(int i=0;i<a.length();i++){org.json.JSONObject d=a.getJSONObject(i);if(!url.equals(d.optString("url")))out.put(d);}
   out.put(new org.json.JSONObject().put("url",url).put("name",name).put("time",System.currentTimeMillis()));
   while(out.length()>100)out.remove(0);
   getPreferences(0).edit().putString("download_history",out.toString()).apply();
  }catch(Exception ignored){}
 }
 void remoteDownloadRows(LinearLayout list){
  try{org.json.JSONArray a=new org.json.JSONArray(getPreferences(0).getString("download_history","[]"));int shown=0;
   for(int i=a.length()-1;i>=0&&shown<10;i--){org.json.JSONObject d=a.getJSONObject(i);if(!d.optBoolean("remote"))continue;final String u=d.optString("url"),n=d.optString("name","download");if(!OrionSync.eligibleDownloadUrl(u))continue;shown++;
    downloadRow(list,n,"From your other device · "+Uri.parse(u).getHost(),0,null,()->downloadPage(u,null,null),()->{try{org.json.JSONArray b=new org.json.JSONArray(getPreferences(0).getString("download_history","[]"));org.json.JSONArray o=new org.json.JSONArray();for(int k=0;k<b.length();k++){if(!u.equals(b.getJSONObject(k).optString("url")))o.put(b.getJSONObject(k));}getPreferences(0).edit().putString("download_history",o.toString()).apply();}catch(Exception ignored){}updateDownloadRows(list);});}
  }catch(Exception ignored){}
 }
 void updateDownloadRows(LinearLayout list){
  list.removeAllViews();boolean any=false;
  ParallelDownload.State transfer=ParallelDownload.snapshot();
  if(transfer!=null&&!(transfer.finished&&transfer.success)){
   any=true;long total=transfer.total,done=transfer.done.get();
   int percentage=total>0?(int)Math.min(100,100.0*done/total):-1;
   String details=transfer.status+(total>0?" · "+percentage+"%":"");
   if(!transfer.finished&&total>0)details+=String.format(Locale.UK," · %.2f MB/s",transfer.bytesPerSecond/1048576.0);
   downloadRow(list,transfer.name,details,percentage,transfer.finished?null:()->ParallelDownload.cancel());
   if(transfer.finished&&!transfer.success&&!transfer.cancelled.get()){
    if(!transfer.status.contains("standard download queued"))downloadAction(list,"Retry using standard download",()->standardDownload(transfer.url,transfer.name));
    downloadAction(list,"Restart parallel download",()->ParallelDownload.start(this,transfer.url,transfer.name,()->standardDownload(transfer.url,transfer.name)));
   }
   if(!transfer.finished&&total>0){
    long segmentSize=total/4;
    for(int i=0;i<4;i++){
     long segmentTotal=(i==3?total-total*3/4:total*(i+1)/4-total*i/4);
     int part=(int)Math.min(100,100.0*transfer.segmentBytes.get(i)/Math.max(1,segmentTotal));
     list.addView(downloadLabel("Connection "+(i+1)+" · "+part+"%",13));
     downloadProgress(list,part);
    }
   }
  }
  remoteDownloadRows(list);
  for(String line:getPreferences(0).getString("parallel_done","").split("\n")){
   int tab=line.indexOf('\t');if(tab<=0)continue;any=true;
   final String us=line.substring(0,tab),nm=line.substring(tab+1);final Uri u=Uri.parse(us);
   downloadRow(list,nm,"Complete · 4 connections",100,null,()->openDownloaded(u,ParallelDownload.mimeFor(nm)),()->removeDownloadDialog(nm,()->ParallelDownload.forget(this,us),()->{getContentResolver().delete(u,null,null);ParallelDownload.forget(this,us);},list));
  }
  android.app.DownloadManager manager=(android.app.DownloadManager)getSystemService(DOWNLOAD_SERVICE);
  for(String value:getPreferences(0).getString("download_ids","").split(",")){
   if(value.isEmpty()||manager==null)continue;
   long id;try{id=Long.parseLong(value);}catch(NumberFormatException e){continue;}
   android.app.DownloadManager.Query query=new android.app.DownloadManager.Query();query.setFilterById(id);
   try(android.database.Cursor cursor=manager.query(query)){
    if(cursor==null||!cursor.moveToFirst())continue;
    any=true;
    int nameColumn=cursor.getColumnIndex(android.app.DownloadManager.COLUMN_TITLE);
    int statusColumn=cursor.getColumnIndex(android.app.DownloadManager.COLUMN_STATUS);
    int bytesColumn=cursor.getColumnIndex(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
    int totalColumn=cursor.getColumnIndex(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
    String name=nameColumn>=0?cursor.getString(nameColumn):"Download";
    int status=statusColumn>=0?cursor.getInt(statusColumn):0;
    long bytes=bytesColumn>=0?cursor.getLong(bytesColumn):0,total=totalColumn>=0?cursor.getLong(totalColumn):-1;
    int percentage=total>0?(int)Math.min(100,100.0*bytes/total):-1;
    String state=status==android.app.DownloadManager.STATUS_SUCCESSFUL?"Complete":status==android.app.DownloadManager.STATUS_FAILED?"Failed":status==android.app.DownloadManager.STATUS_PAUSED?"Paused":status==android.app.DownloadManager.STATUS_RUNNING?"Downloading":"Queued";
    String description=state+(total>0?" · "+percentage+"%":"")+(status==android.app.DownloadManager.STATUS_RUNNING?" · Android managed":"");
    boolean active=status==android.app.DownloadManager.STATUS_RUNNING||status==android.app.DownloadManager.STATUS_PAUSED||status==android.app.DownloadManager.STATUS_PENDING;
    boolean ok=status==android.app.DownloadManager.STATUS_SUCCESSFUL;final String dn=name;
    downloadRow(list,name,description,percentage,active?()->manager.remove(id):null,
     ok?()->{Uri u=null;String m=null;try{u=manager.getUriForDownloadedFile(id);m=manager.getMimeTypeForDownloadedFile(id);}catch(Exception ignored){}if(dn.toLowerCase(Locale.ROOT).endsWith(".apk"))m="application/vnd.android.package-archive";else if(m==null||m.equals("application/octet-stream"))m=ParallelDownload.mimeFor(dn);openDownloaded(u,m);}:null,
     active?null:()->removeDownloadDialog(dn,()->forgetSystemDownload(id),()->{manager.remove(id);forgetSystemDownload(id);},list));
    if(status==android.app.DownloadManager.STATUS_FAILED){
     int uriColumn=cursor.getColumnIndex(android.app.DownloadManager.COLUMN_URI);
     String retryUrl=uriColumn>=0?cursor.getString(uriColumn):"";
     String retryName=name;
     if(allowed(retryUrl)){
      downloadAction(list,"Retry standard download",()->standardDownload(retryUrl,retryName));
      downloadAction(list,"Restart parallel download",()->ParallelDownload.start(this,retryUrl,retryName,()->standardDownload(retryUrl,retryName)));
     }
    }
   }catch(Exception ignored){list.addView(downloadLabel("Unable to inspect a system download",13));}
  }
  if(!any)list.addView(downloadLabel("No downloads yet. Start a download to see progress here.",15));
 }
 void showDownloadPanel(){
  final Dialog dialog=new Dialog(this);
  LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
  panel.setPadding(dp(18),dp(12),dp(18),dp(16));panel.setBackground(round(0xff17263d,20));
  LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
  TextView title=downloadLabel("Downloads",22);header.addView(title,new LinearLayout.LayoutParams(0,dp(52),1));
  Button close=geckoButton("×","Close downloads",()->dialog.dismiss());
  header.addView(close,new LinearLayout.LayoutParams(dp(52),dp(52)));panel.addView(header);
  TextView hint=downloadLabel("Swipe up from the bottom toolbar to reopen this panel.",13);panel.addView(hint);
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
  LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);
  list.setPadding(0,dp(12),0,dp(12));scroll.addView(list);
  panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  Button system=geckoButton("Open system Downloads","Open Android downloads",()->{
   try{startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));}
   catch(Exception e){Toast.makeText(this,"No system Downloads app available",Toast.LENGTH_SHORT).show();}
  });
  Button clearDone=geckoButton("Clear finished","Clear finished downloads from the list",()->clearFinishedDownloads(list));
  panel.addView(clearDone,new LinearLayout.LayoutParams(-1,dp(50)));
  panel.addView(system,new LinearLayout.LayoutParams(-1,dp(50)));
  final Handler refreshHandler=new Handler(Looper.getMainLooper());
  final Runnable[] refresh=new Runnable[1];
  refresh[0]=()->{
   if(!dialog.isShowing()||isFinishing()||isDestroyed())return;
   updateDownloadRows(list);
   refreshHandler.postDelayed(refresh[0],900);
  };
  dialog.setOnDismissListener(d->refreshHandler.removeCallbacks(refresh[0]));
  dialog.setContentView(panel);
  dialog.show();
  Window win=dialog.getWindow();win.setBackgroundDrawableResource(android.R.color.transparent);
  win.setGravity(Gravity.BOTTOM);
  win.setLayout(-1,Math.min(dp(560),(int)(getResources().getDisplayMetrics().heightPixels*.80f)));
  refreshHandler.post(refresh[0]);
 }
 @androidx.annotation.OptIn(markerClass=org.mozilla.geckoview.ExperimentalGeckoViewApi.class)
 void geckoReaderMode(){
  if(geckoSession==null||!geckoActive||!allowed(geckoAddress))return;
  final org.mozilla.geckoview.GeckoSession session=geckoSession;
  session.getSessionPageExtractor().getPageContent().accept(text->{
   if(isDestroyed()||session!=geckoSession)return;
   if(text==null||text.trim().isEmpty()){
    Toast.makeText(this,"No readable text found",Toast.LENGTH_SHORT).show();return;
   }
   showReaderText(text);
  },error->{if(!isDestroyed())Toast.makeText(this,"Unable to extract reader text",Toast.LENGTH_SHORT).show();});
 }
 void showReaderText(String text){
  Dialog dialog=new Dialog(this);
  LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setBackgroundColor(Theme.bg);
  Button close=new Button(this);close.setText("Close reader");close.setAllCaps(false);close.setMinHeight(dp(48));close.setOnClickListener(v->dialog.dismiss());panel.addView(close);
  ScrollView scroll=new ScrollView(this);TextView article=new TextView(this);
  article.setText(text.length()>150000?text.substring(0,150000):text);
  article.setTextColor(Theme.text);article.setTextSize(18);article.setLineSpacing(dp(5),1.2f);
  article.setPadding(dp(24),dp(16),dp(24),dp(24));article.setTextIsSelectable(true);
  scroll.addView(article);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  dialog.setContentView(panel);dialog.show();dialog.getWindow().setLayout(-1,-1);
 }
 void readerMode(){if(geckoActive){geckoReaderMode();return;}WebView target=current();if(!allowed(target.getUrl()))return;target.evaluateJavascript("(function(){var e=document.querySelector('article,main,[role=main]')||document.body;return e?e.innerText.slice(0,150000):'';})()",value->{if(isDestroyed()||target!=current())return;String body;try{Object parsed=new org.json.JSONTokener(value).nextValue();body=parsed instanceof String?(String)parsed:"";}catch(Exception e){body="";}if(body.trim().isEmpty()){Toast.makeText(this,"No readable text found",Toast.LENGTH_SHORT).show();return;}Dialog dialog=new Dialog(this);LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setBackgroundColor(Theme.bg);Button close=new Button(this);close.setText("Close reader");close.setOnClickListener(v->dialog.dismiss());panel.addView(close);ScrollView scroll=new ScrollView(this);TextView article=new TextView(this);article.setText(body);article.setTextColor(Theme.text);article.setTextSize(18);article.setLineSpacing(dp(5),1.2f);article.setPadding(dp(24),dp(16),dp(24),dp(24));article.setTextIsSelectable(true);scroll.addView(article);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));dialog.setContentView(panel);dialog.show();dialog.getWindow().setLayout(-1,-1);});}
 void printPage(){if(geckoActive){if(geckoSession!=null&&allowed(geckoAddress))geckoSession.printPageContent();return;}if(!allowed(current().getUrl()))return;android.print.PrintManager manager=(android.print.PrintManager)getSystemService(PRINT_SERVICE);if(manager!=null)manager.print("Orion webpage",current().createPrintDocumentAdapter("Orion webpage"),new android.print.PrintAttributes.Builder().build());}
 void sharePage(){String u=geckoActive?geckoAddress:current().getUrl();if(allowed(u)){Intent intent=new Intent(Intent.ACTION_SEND);intent.setType("text/plain");intent.putExtra(Intent.EXTRA_TEXT,u);startActivity(Intent.createChooser(intent,"Share link"));}}
 void shareCurrentPageToAi(){
  if(geckoIncognito){Toast.makeText(this,"Private pages cannot be shared with AI apps",Toast.LENGTH_LONG).show();return;}
  String url=geckoActive?geckoAddress:selected>=0?current().getUrl():null;
  if(!allowed(url)){Toast.makeText(this,"Open a normal webpage before sharing",Toast.LENGTH_SHORT).show();return;}
  String title=geckoActive?"Webpage":current().getTitle();
  Intent send=new Intent(Intent.ACTION_SEND);
  send.setType("text/plain");
  send.putExtra(Intent.EXTRA_SUBJECT,"Page shared from Orion");
  send.putExtra(Intent.EXTRA_TEXT,(title==null?"":title.substring(0,Math.min(title.length(),120))+"\n")+url);
  startActivity(Intent.createChooser(send,"Share page with an AI app"));
 }

 void findGeckoPage(){
  if(!geckoActive||geckoSession==null||homeOverlay!=null)return;
  final org.mozilla.geckoview.GeckoSession session=geckoSession;
  EditText field=new EditText(this);field.setSingleLine(true);field.setHint("Find text");
  field.setContentDescription("Find text on GeckoView webpage");
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Find in page").setView(field)
   .setPositiveButton("Next",null).setNeutralButton("Previous",null)
   .setNegativeButton("Done",null).create();
  field.addTextChangedListener(new android.text.TextWatcher(){
   public void beforeTextChanged(CharSequence text,int start,int count,int after){}
   public void onTextChanged(CharSequence text,int start,int before,int count){
    if(geckoSession!=session)return;
    if(text.length()==0)session.getFinder().clear();
    else session.getFinder().find(text.toString(),org.mozilla.geckoview.GeckoSession.FINDER_FIND_FORWARD);
   }
   public void afterTextChanged(android.text.Editable value){}
  });
  dialog.setOnDismissListener(d->{if(geckoSession==session)session.getFinder().clear();});
  dialog.show();
  dialog.getButton(-1).setOnClickListener(v->{if(geckoSession==session&&field.length()>0)session.getFinder().find(null,org.mozilla.geckoview.GeckoSession.FINDER_FIND_FORWARD);});
  dialog.getButton(-3).setOnClickListener(v->{if(geckoSession==session&&field.length()>0)session.getFinder().find(null,org.mozilla.geckoview.GeckoSession.FINDER_FIND_BACKWARDS);});
 }
 void findPage(){if(geckoActive){findGeckoPage();return;}WebView target=current();EditText field=new EditText(this);field.setSingleLine(true);field.setHint("Find text");field.setContentDescription("Find text on page");AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Find in page").setView(field).setPositiveButton("Next",null).setNeutralButton("Previous",null).setNegativeButton("Done",null).create();field.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){if(s.length()==0)target.clearMatches();else target.findAllAsync(s.toString());}public void afterTextChanged(android.text.Editable e){}});dialog.setOnDismissListener(d->target.clearMatches());dialog.show();dialog.getButton(-1).setOnClickListener(v->target.findNext(true));dialog.getButton(-3).setOnClickListener(v->target.findNext(false));}
 void home(WebView w){homeTabs.add(w);if(w==current()&&!geckoActive)showHome(false);address.setText("");}
 WebView current(){return tabs.get(selected);}
 boolean allowed(String s){try{Uri u=Uri.parse(s);return ("https".equalsIgnoreCase(u.getScheme())||"http".equalsIgnoreCase(u.getScheme()))&&u.getHost()!=null&&u.getUserInfo()==null;}catch(Exception e){return false;}}
 void navigate(String raw){
  String s=raw.trim();if(s.isEmpty())return;
  if(!s.contains(" ")&&!s.contains("://")&&s.contains("."))s="https://"+s;
  if(!allowed(s)){if(s.contains("://")){Toast.makeText(this,"Only HTTP and HTTPS pages are supported",Toast.LENGTH_SHORT).show();return;}s=searchPrefix()+Uri.encode(s);}
  final String url=rewriteUrl(s);
  if(geckoActive&&geckoSession!=null){
   if("http".equalsIgnoreCase(Uri.parse(url).getScheme())){new AlertDialog.Builder(this).setTitle("Unencrypted connection").setMessage("HTTP is not encrypted. Continue to "+Uri.parse(url).getHost()+"?").setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,i)->{if(geckoActive&&geckoSession!=null)loadGeckoUrl(url);}).show();}
   else loadGeckoUrl(url);
  }else if("http".equalsIgnoreCase(Uri.parse(url).getScheme())){
   final WebView target=current();
   new AlertDialog.Builder(this).setTitle("Unencrypted connection").setMessage("HTTP is not encrypted. Avoid entering passwords or personal information. Continue to "+Uri.parse(url).getHost()+"?").setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,i)->{if(tabs.contains(target)&&target==current())loadWebUrl(target,url);}).show();
  }else loadWebUrl(current(),url);
 }
 void newTab(){if(tabs.size()>=20){Toast.makeText(this,"20 tabs open. Close a tab first.",Toast.LENGTH_SHORT).show();return;}WebView w=new WebView(this);WebSettings s=w.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSafeBrowsingEnabled(true);CookieManager.getInstance().setAcceptThirdPartyCookies(w,false);
 w.setWebViewClient(new WebViewClient(){@Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest request){WebResourceResponse local=serveLocal(request.getUrl());if(local!=null)return local;if(!request.isForMainFrame()&&((getPreferences(0).getBoolean("adblock",true)&&AdBlocker.blocks(request.getUrl().getHost()))||(getPreferences(0).getBoolean("youtube_ads",true)&&youtubeAd(request.getUrl()))))return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));return super.shouldInterceptRequest(v,request);}@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){if(!allowed(r.getUrl().toString())){if(r.isForMainFrame()&&v==current()&&(r.hasGesture()||SystemClock.uptimeMillis()-lastUserTouch<5000))openExternalApp(r.getUrl().toString());return true;}if(r.isForMainFrame()&&!geckoActive&&v==current()){String rw=rewriteUrl(r.getUrl().toString());if(!rw.equals(r.getUrl().toString())){loadWebUrl(v,rw);return true;}}if(r.isForMainFrame()&&"http".equalsIgnoreCase(r.getUrl().getScheme())){if(!"http".equalsIgnoreCase(Uri.parse(v.getUrl()==null?"":v.getUrl()).getScheme())||!Objects.equals(Uri.parse(v.getUrl()==null?"":v.getUrl()).getHost(),r.getUrl().getHost())){if(!geckoActive&&v==current())navigate(r.getUrl().toString());return true;}}return false;}@Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){return recoverRenderer(v);}@Override public void onReceivedHttpAuthRequest(WebView v,HttpAuthHandler h,String host,String realm){if(v!=current()){h.cancel();return;}httpAuth(host,realm,(u,p)->h.proceed(u,p),()->h.cancel());}@Override public void onPageFinished(WebView v,String u){ytInject(v,u);autofillCheck(v,u);syncRestore(v,u);if(!geckoActive&&selected>=0&&v==current()){pageAddress(allowed(u)?u:"");recordVisit(u);address.setTextColor(u!=null&&u.startsWith("http://")?0xffffcf80:Theme.text);back.setEnabled(v.canGoBack());forward.setEnabled(v.canGoForward());}if(getPreferences(0).getBoolean("zero_cache",false))v.clearCache(true);Integer y=pendingScroll.remove(v);if(y!=null&&y>0)v.postDelayed(()->v.scrollTo(0,y),250);if(!geckoIncognito)saveSession();}});
 w.setOnLongClickListener(v->webLongPress(w));w.setWebChromeClient(new WebChromeClient(){@Override public boolean onShowFileChooser(WebView v,ValueCallback<Uri[]> cb,FileChooserParams params){return webFileChooser(cb,params);}@Override public void onShowCustomView(View view,CustomViewCallback cb){enterWebFullscreen(view,cb);}@Override public void onHideCustomView(){exitWebFullscreen();}@Override public void onProgressChanged(WebView v,int p){if(selected>=0&&v==current()){progress.setProgress(p);progress.setVisibility(p<100?View.VISIBLE:View.INVISIBLE);}}@Override public void onPermissionRequest(PermissionRequest r){mediaPermission(w,r);}@Override public void onPermissionRequestCanceled(PermissionRequest r){if(pendingMedia==r)pendingMedia=null;}@Override public void onGeolocationPermissionsShowPrompt(String origin,GeolocationPermissions.Callback cb){locationPermission(w,origin,cb); }});
 w.setDownloadListener((url,ua,disposition,mime,length)->downloadPage(url,disposition,mime));applySettings(w);tabs.add(w);show(tabs.size()-1);home(w);saveSession();}
 PermissionRequest pendingMedia; WebView permissionTab; String[] mediaResources; GeolocationPermissions.Callback pendingLocation; String locationOrigin;
 boolean secureOrigin(WebView w,String origin){if(selected<0||w!=current()||origin==null)return false;Uri a=Uri.parse(origin),b=Uri.parse(w.getUrl()==null?"":w.getUrl());return "https".equalsIgnoreCase(a.getScheme())&&"https".equalsIgnoreCase(b.getScheme())&&a.getHost()!=null&&a.getHost().equalsIgnoreCase(b.getHost())&&(a.getPort()==-1?443:a.getPort())==(b.getPort()==-1?443:b.getPort());}
 void mediaPermission(WebView w,PermissionRequest req){for(String r0:req.getResources())if("android.webkit.resource.PROTECTED_MEDIA_ID".equals(r0)&&!getPreferences(0).getBoolean("widevine",true)){req.deny();return;}if(pendingMedia!=null||pendingLocation!=null||!secureOrigin(w,req.getOrigin().toString())){req.deny();return;}ArrayList<String> resources=new ArrayList<>(),permissions=new ArrayList<>();for(String item:req.getResources()){if(item.equals(PermissionRequest.RESOURCE_VIDEO_CAPTURE)){resources.add(item);permissions.add(android.Manifest.permission.CAMERA);}else if(item.equals(PermissionRequest.RESOURCE_AUDIO_CAPTURE)){resources.add(item);permissions.add(android.Manifest.permission.RECORD_AUDIO);}}if(resources.isEmpty()){req.deny();return;}for(String p:permissions){String key=p.equals(android.Manifest.permission.CAMERA)?"site_camera":"site_microphone";if(getPreferences(0).getInt(key,0)==1){req.deny();return;}}pendingMedia=req;permissionTab=w;mediaResources=resources.toArray(new String[0]);Runnable grantMedia=()->{if(pendingMedia!=req)return;ArrayList<String> missing=new ArrayList<>();for(String p:permissions)if(checkSelfPermission(p)!=android.content.pm.PackageManager.PERMISSION_GRANTED)missing.add(p);if(missing.isEmpty())finishMedia(true);else requestPermissions(missing.toArray(new String[0]),41);};boolean prompt=false;for(String p:permissions){String key=p.equals(android.Manifest.permission.CAMERA)?"site_camera":"site_microphone";if(getPreferences(0).getInt(key,0)==0)prompt=true;}if(!prompt){grantMedia.run();return;}new AlertDialog.Builder(this).setTitle("Website permission").setMessage(req.getOrigin().getHost()+" requests "+(resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)?"camera ":"")+(resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)?"microphone":"")+". Allow for this request?").setNegativeButton("Deny",(d,i)->finishMedia(false)).setOnCancelListener(d->finishMedia(false)).setPositiveButton("Allow",(d,i)->grantMedia.run()).show();}
 void finishMedia(boolean allow){PermissionRequest r=pendingMedia;pendingMedia=null;if(r==null)return;if(allow&&secureOrigin(permissionTab,r.getOrigin().toString()))r.grant(mediaResources);else r.deny();}
 void locationPermission(WebView w,String origin,GeolocationPermissions.Callback cb){if(pendingMedia!=null||pendingLocation!=null||!secureOrigin(w,origin)||getPreferences(0).getInt("site_location",0)==1){cb.invoke(origin,false,false);return;}pendingLocation=cb;locationOrigin=origin;permissionTab=w;Runnable grantLocation=()->{if(checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED)finishLocation(true);else requestPermissions(new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION},42);};if(getPreferences(0).getInt("site_location",0)==2){grantLocation.run();return;}new AlertDialog.Builder(this).setTitle("Location permission").setMessage(Uri.parse(origin).getHost()+" requests approximate location. Allow for this request?").setNegativeButton("Deny",(d,i)->finishLocation(false)).setOnCancelListener(d->finishLocation(false)).setPositiveButton("Allow",(d,i)->grantLocation.run()).show();}
 void finishLocation(boolean allow){GeolocationPermissions.Callback cb=pendingLocation;pendingLocation=null;if(cb!=null)cb.invoke(locationOrigin,allow&&secureOrigin(permissionTab,locationOrigin),false);}
 @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);boolean ok=results.length>0;for(int result:results)ok&=result==android.content.pm.PackageManager.PERMISSION_GRANTED;if(code==HomeWeather.LOCATION_REQUEST){if(homeWeather!=null)homeWeather.onPermissionResult(ok);return;}if(code==41)finishMedia(ok);if(code==42)finishLocation(ok);if(code==43){org.mozilla.geckoview.GeckoSession.PermissionDelegate.Callback cb=geckoAndroidCallback;geckoAndroidCallback=null;if(cb!=null){if(ok&&geckoActive)cb.grant();else cb.reject();}}}
 void show(int i){closeAiPage();if(geckoActive)closeGecko();if(selected>=0&&selected<tabs.size())tabs.get(selected).onPause();hideHome();content.removeAllViews();selected=i;loadLazy(current());current().onResume();content.addView(current(),new FrameLayout.LayoutParams(-1,-1));address.setText(allowed(current().getUrl())?current().getUrl():"");count.setContentDescription("Switch tabs, "+tabs.size()+" open");count.invalidate();back.setEnabled(current().canGoBack());forward.setEnabled(current().canGoForward());refreshTabletTabs();if(homeTabs.contains(current()))showHome(false);saveSession();}
 void chooseTab(){final boolean sy=sync!=null&&sync.enabled();final int off=(closedTabs.isEmpty()?0:1)+(sy?1:0);String[] names=new String[tabs.size()+off];int o0=0;if(sy)names[o0++]="⇄  Tabs from other devices";if(!closedTabs.isEmpty())names[o0]="↺  Reopen closed tab";for(int i=0;i<tabs.size();i++)names[i+off]=tabs.get(i).getTitle()==null?"New tab":tabs.get(i).getTitle();new AlertDialog.Builder(this).setTitle("Tabs").setItems(names,(d,i)->{if(sy&&i==0){otherDevicesTabs();}else if(i<off){String u=closedTabs.remove(0);openInNewTab(u);}else show(i-off);}).setPositiveButton("Archived tabs",(d,i)->archivedTabs()).setNeutralButton("Close current",(d,i)->{WebView w=current();rememberClosed(w);content.removeAllViews();int previous=selected;tabs.remove(selected);w.destroy();selected=-1;if(tabs.isEmpty())newTab();else show(Math.min(previous,tabs.size()-1));}).show();}
 void archivedTabs(){String[] urls=new TreeSet<>(getPreferences(0).getStringSet("archived_tabs",Collections.emptySet())).toArray(new String[0]);new AlertDialog.Builder(this).setTitle("Archived tabs").setItems(urls,(d,i)->{if(tabs.size()>=20){Toast.makeText(this,"Close a tab before restoring",Toast.LENGTH_SHORT).show();return;}newTab();navigate(urls[i]);Set<String> set=new HashSet<>(Arrays.asList(urls));set.remove(urls[i]);getPreferences(0).edit().putStringSet("archived_tabs",set).apply();}).setPositiveButton("Archive current",(d,i)->{String url=current().getUrl();if(!allowed(url))return;Set<String> set=new HashSet<>(getPreferences(0).getStringSet("archived_tabs",Collections.emptySet()));set.add(url);getPreferences(0).edit().putStringSet("archived_tabs",set).apply();WebView w=current();content.removeAllViews();int index=selected;tabs.remove(index);selected=-1;w.destroy();if(tabs.isEmpty())newTab();else show(Math.min(index,tabs.size()-1));}).setNegativeButton("Close",null).show();}
 void save(){if(geckoIncognito){Toast.makeText(this,"Bookmarks are not saved in Incognito",Toast.LENGTH_SHORT).show();return;}String u=geckoActive?geckoAddress:current().getUrl();if(!allowed(u))return;Set<String> set=new HashSet<>(getPreferences(0).getStringSet("bookmarks",Collections.emptySet()));set.add(u);getPreferences(0).edit().putStringSet("bookmarks",set).apply();Toast.makeText(this,"Bookmark saved",Toast.LENGTH_SHORT).show();}
 void bookmarks(){Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);Button close=new Button(this);close.setText("‹ Bookmarks");close.setOnClickListener(v->dialog.dismiss());page.addView(close);EditText search=new EditText(this);search.setSingleLine(true);search.setHint("Search bookmarks");search.setTextColor(Theme.text);search.setHintTextColor(Theme.sub);page.addView(search);Button add=new Button(this);add.setText("Add bookmark");page.addView(add);ScrollView scroll=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
 Runnable refresh=()->{list.removeAllViews();String q=search.getText().toString().toLowerCase(Locale.ROOT);TreeSet<String> urls=new TreeSet<>(getPreferences(0).getStringSet("bookmarks",Collections.emptySet()));for(String u:urls){if(!u.toLowerCase(Locale.ROOT).contains(q))continue;LinearLayout row=new LinearLayout(this);Button open=new Button(this);open.setAllCaps(false);open.setText(u);open.setOnClickListener(v->{dialog.dismiss();navigate(u);});row.addView(open,new LinearLayout.LayoutParams(0,-2,1));Button edit=new Button(this);edit.setText("Edit");edit.setOnClickListener(v->editBookmark(u,()->{dialog.dismiss();bookmarks();}));row.addView(edit);list.addView(row);}if(list.getChildCount()==0){TextView empty=new TextView(this);empty.setText("No matching bookmarks");empty.setTextColor(Theme.sub);empty.setPadding(dp(16),dp(16),dp(16),dp(16));list.addView(empty);}};
 search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){refresh.run();}public void afterTextChanged(android.text.Editable e){}});add.setOnClickListener(v->editBookmark(null,refresh));refresh.run();dialog.setContentView(page);dialog.show();dialog.getWindow().setLayout(-1,-1);page.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(i.left,i.top,i.right,i.bottom);}else{v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());}return insets;});page.requestApplyInsets();}
 void importBrowserData(){
 boolean hasImportedPasswords=new java.io.File(getFilesDir(),"imported_passwords.enc").length()>0;
 String[] choices={"Import bookmarks · HTML / JSON","Import passwords · CSV",
  hasImportedPasswords?"Export passwords · CSV":"Export passwords · Unavailable (vault empty)",
  hasImportedPasswords?"Delete stored passwords":"Delete stored passwords · Unavailable (vault empty)",
  "Import cookies · txt / JSON","Android Autofill · Unavailable"};
  android.widget.ArrayAdapter<String> options=new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,choices){
   @Override public boolean isEnabled(int position){return position!=5&&(hasImportedPasswords||(position!=2&&position!=3));}
   @Override public View getView(int position,View convertView,android.view.ViewGroup parent){
    View view=super.getView(position,convertView,parent);
    boolean enabled=isEnabled(position);
    if(view instanceof TextView)((TextView)view).setTextColor(enabled?Theme.text:0xff919bab);
    view.setEnabled(enabled);
    return view;
   }
  };
 new AlertDialog.Builder(this).setTitle("Import and export").setAdapter(options,(d,i)->{
  switch(i){
   case 0:pickImport(BOOKMARK_IMPORT_REQUEST);break;
   case 1:new AlertDialog.Builder(this).setTitle("Import passwords").setMessage("Select a CSV exported by your own browser or password manager. Orion will encrypt imported credentials using Android Keystore. The original CSV remains wherever you saved it and should be deleted securely after migration. Imported passwords are not yet used for automatic form filling.")
    .setNegativeButton("Cancel",null).setPositiveButton("Choose CSV",(x,y)->pickImport(PASSWORD_IMPORT_REQUEST)).show();break;
   case 2:passwordExport();break;
   case 3:new AlertDialog.Builder(this).setTitle("Delete imported passwords?").setMessage("Permanently delete Orion's local imported-password vault. This cannot be undone.")
    .setNegativeButton("Cancel",null).setPositiveButton("Delete",(x,y)->{PasswordVault.clear(getApplicationContext());Toast.makeText(this,"Orion password vault deleted",Toast.LENGTH_LONG).show();}).show();break;
   case 4:new AlertDialog.Builder(this).setTitle("Import cookies").setMessage("Choose an export file containing cookies from a browser you own. Cookies can represent active login sessions. Orion will show the included website domains for confirmation before importing into WebView. GeckoView has a separate cookie store. Only import files you trust.")
    .setNegativeButton("Cancel",null).setPositiveButton("Choose export",(x,y)->pickImport(COOKIE_IMPORT_REQUEST)).show();break;
   case 5:break; // Disabled until a supported autofill integration exists.
  }
 }).setNegativeButton("Close",null).show();
}
 void pickImport(int code){Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("*/*");intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(intent,code);}
 void passwordExport(){
  new Thread(()->{int total;try{total=PasswordVault.count(getApplicationContext());}catch(Exception e){runOnUiThread(()->Toast.makeText(this,"Could not unlock password vault",Toast.LENGTH_LONG).show());return;}
   final int n=total;runOnUiThread(()->{if(isFinishing()||isDestroyed())return;if(n==0){new AlertDialog.Builder(this).setTitle("No passwords stored").setMessage("Import a password CSV first.").setPositiveButton("OK",null).show();return;}
    new AlertDialog.Builder(this).setTitle("Export "+n+" passwords?")
     .setMessage("This exports a PLAIN-TEXT CSV containing all "+n+" passwords. Anyone with the file can read them. Save it only to a secure location, move it to your password manager promptly and delete the CSV when finished. Orion's encrypted local copy is retained.")
     .setNegativeButton("Cancel",null).setPositiveButton("Export CSV",(d,i)->{Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("text/csv");intent.putExtra(Intent.EXTRA_TITLE,"orion-passwords.csv");startActivityForResult(intent,PASSWORD_EXPORT_REQUEST);}).show();
   });},"orion-password-export-check").start();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request==OrionSync.AUTH_REQUEST){if(sync!=null)sync.onActivityResult(result,data);return;}
  if(request==FILE_REQUEST){ValueCallback<Uri[]> cb=fileCallback;fileCallback=null;if(cb!=null)cb.onReceiveValue(pickedUris(result,data));return;}
  if(request==GECKO_FILE_REQUEST){Uri[] u=pickedUris(result,data);org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt p=geckoFilePrompt;org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse> r=geckoFileResult;geckoFilePrompt=null;geckoFileResult=null;if(p==null||r==null)return;if(u==null||u.length==0)r.complete(p.dismiss());else if(u.length==1)r.complete(p.confirm(this,u[0]));else r.complete(p.confirm(this,u));return;}
  if(request==7711){if(result==RESULT_OK){if(geckoView!=null)geckoView.setVisibility(View.VISIBLE);}else closeGecko();return;}
  if(request==DNS_VPN_REQUEST){
   if(result==RESULT_OK)startDnsVpn();
   else Toast.makeText(this,"Secure DNS VPN not enabled",Toast.LENGTH_LONG).show();
   return;
  }
  if(result!=RESULT_OK||data==null||data.getData()==null)return;
  final Uri source=data.getData();
  if(request==BOOKMARK_IMPORT_REQUEST){
   new Thread(()->{try{Set<String> imported=BookmarkImporter.read(getApplicationContext(),source);runOnUiThread(()->{if(isFinishing()||isDestroyed())return;Set<String> existing=new HashSet<>(getPreferences(0).getStringSet("bookmarks",Collections.emptySet()));int added=0;for(String item:imported)if(existing.add(item))added++;final int count=added;new AlertDialog.Builder(this).setTitle("Import bookmarks?").setMessage(imported.size()+" valid bookmarks found. "+count+" are new. Existing bookmarks will be kept.").setNegativeButton("Cancel",null).setPositiveButton("Import",(d,i)->{getPreferences(0).edit().putStringSet("bookmarks",existing).apply();Toast.makeText(this,count+" bookmarks imported",Toast.LENGTH_LONG).show();}).show();});}catch(Exception e){importError("Bookmark import failed",e);}},"orion-bookmark-import").start();
  }else if(request==PASSWORD_IMPORT_REQUEST){
   new Thread(()->{try{
    ArrayList<PasswordVault.Entry> entries=PasswordVault.parseCsv(getApplicationContext(),source);
    runOnUiThread(()->{if(isFinishing()||isDestroyed())return;new AlertDialog.Builder(this).setTitle("Import "+entries.size()+" passwords?").setMessage("Passwords will be encrypted on this device. Entries with the same website and username will be updated. The selected CSV will not be copied into Orion's files. This does not enable autofill.")
     .setNegativeButton("Cancel",null).setPositiveButton("Import",(d,i)->new Thread(()->{try{int added=PasswordVault.merge(getApplicationContext(),entries);runOnUiThread(()->Toast.makeText(this,"Stored "+entries.size()+" passwords ("+added+" new)",Toast.LENGTH_LONG).show());}catch(Exception e){importError("Password storage failed",e);}},"orion-password-save").start()).show();});
   }catch(Exception e){importError("Password import failed",e);}},"orion-password-read").start();
  }else if(request==PASSWORD_EXPORT_REQUEST){
   new Thread(()->{try{int count=PasswordVault.exportCsv(getApplicationContext(),source);runOnUiThread(()->Toast.makeText(this,count+" passwords exported. Protect or delete the CSV.",Toast.LENGTH_LONG).show());}catch(Exception e){importError("Password export failed",e);}},"orion-password-write").start();
  }else if(request==COOKIE_IMPORT_REQUEST){
   new Thread(()->{try{CookieImporter.Preview preview=CookieImporter.read(getApplicationContext(),source);runOnUiThread(()->{if(isFinishing()||isDestroyed())return;StringBuilder hosts=new StringBuilder();int shown=0;for(String host:preview.hosts){if(shown++>=18){hosts.append("\n…and ").append(preview.hosts.size()-18).append(" more sites");break;}hosts.append("\n").append(host);}
    new AlertDialog.Builder(this).setTitle("Import "+preview.entries.size()+" cookies?").setMessage("Into WebView only, from "+preview.hosts.size()+" sites:"+hosts+"\n\nCookies may enable account sessions. Only continue if you trust every domain.")
     .setNegativeButton("Cancel",null).setPositiveButton("Import cookies",(d,i)->CookieImporter.apply(preview,accepted->Toast.makeText(this,"Imported "+accepted+" of "+preview.entries.size()+" cookies into WebView",Toast.LENGTH_LONG).show())).show();
    });}catch(Exception e){importError("Cookie import failed",e);}},"orion-cookie-import").start();
  }
 }
 void importError(String title,Exception e){String msg=e.getMessage()==null?"Could not complete operation":e.getMessage();runOnUiThread(()->{if(isFinishing()||isDestroyed())return;new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK",null).show();});}
 void editBookmark(String old,Runnable refresh){EditText field=new EditText(this);field.setSingleLine(true);field.setInputType(17);field.setHint("https://example.com");if(old!=null)field.setText(old);AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(old==null?"Add bookmark":"Edit bookmark").setView(field).setNegativeButton("Cancel",null).setPositiveButton("Save",null);if(old!=null)builder.setNeutralButton("Delete",(d,i)->new AlertDialog.Builder(this).setTitle("Delete bookmark?").setMessage(old).setNegativeButton("Cancel",null).setPositiveButton("Delete",(x,y)->{Set<String> set=new HashSet<>(getPreferences(0).getStringSet("bookmarks",Collections.emptySet()));set.remove(old);getPreferences(0).edit().putStringSet("bookmarks",set).apply();refresh.run();}).show());AlertDialog dialog=builder.create();dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String u=field.getText().toString().trim();if(!allowed(u)){field.setError("Enter a valid HTTP or HTTPS address");return;}Set<String> set=new HashSet<>(getPreferences(0).getStringSet("bookmarks",Collections.emptySet()));if(old!=null)set.remove(old);set.add(u);getPreferences(0).edit().putStringSet("bookmarks",set).apply();dialog.dismiss();refresh.run();});}
 void recordVisit(String uri){
  if(geckoIncognito||!allowed(uri))return;
  try{org.json.JSONArray old=new org.json.JSONArray(getPreferences(0).getString("recent_history","[]"));org.json.JSONArray fresh=new org.json.JSONArray();fresh.put(uri);
   for(int i=0;i<old.length()&&fresh.length()<150;i++){String u=old.optString(i,"");if(allowed(u)&&!uri.equals(u))fresh.put(u);}
   getPreferences(0).edit().putString("recent_history",fresh.toString()).apply();
  }catch(Exception ignored){}
 }
 void historyLibrary(){
  org.json.JSONArray entries;try{entries=new org.json.JSONArray(getPreferences(0).getString("recent_history","[]"));}catch(Exception e){entries=new org.json.JSONArray();}
  final org.json.JSONArray saved=entries;
  Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);
  Button close=geckoButton("‹","Close history",()->dialog.dismiss());LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setBackgroundColor(Theme.panel);header.addView(close,new LinearLayout.LayoutParams(dp(56),dp(56)));
  TextView title=new TextView(this);title.setText("Browsing history");title.setTextColor(Theme.text);title.setTextSize(20);header.addView(title,new LinearLayout.LayoutParams(0,dp(56),1));page.addView(header);
  ScrollView scroll=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);
  for(int i=0;i<saved.length();i++){final String u=saved.optString(i,"");if(allowed(u))settingRow(list,u,"Open page",()->{dialog.dismiss();navigate(u);});}
  page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  Button clear=geckoButton("Clear history","Clear history",()->new AlertDialog.Builder(this).setTitle("Clear visited-page history?").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,i)->{getPreferences(0).edit().remove("recent_history").apply();for(WebView w:tabs)w.clearHistory();dialog.dismiss();}).show());page.addView(clear,new LinearLayout.LayoutParams(-1,dp(56)));
  dialog.setContentView(page);dialog.show();dialog.getWindow().setLayout(-1,-1);safeDialogInsets(page,dialog);
 }
 void readingList(){
  Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);
  LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setBackgroundColor(Theme.panel);
  header.addView(geckoButton("‹","Close reading list",()->dialog.dismiss()),new LinearLayout.LayoutParams(dp(56),dp(56)));TextView title=new TextView(this);title.setText("Reading list");title.setTextColor(Theme.text);title.setTextSize(20);header.addView(title);page.addView(header);
  ScrollView scroll=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  Runnable[] refresh={null};refresh[0]=()->{list.removeAllViews();TreeSet<String> items=new TreeSet<>(getPreferences(0).getStringSet("reading_list",Collections.emptySet()));Set<String> read=getPreferences(0).getStringSet("reading_read",Collections.emptySet());
   for(String u:items){LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
    Button open=geckoButton(read.contains(u)?"✓":"•","Open "+u,()->{dialog.dismiss();navigate(u);});row.addView(open,new LinearLayout.LayoutParams(dp(48),dp(56)));
    TextView link=new TextView(this);link.setText(u);link.setTextColor(Theme.text);link.setSingleLine(true);link.setEllipsize(android.text.TextUtils.TruncateAt.END);link.setTextSize(14);link.setOnClickListener(v->{dialog.dismiss();navigate(u);});row.addView(link,new LinearLayout.LayoutParams(0,dp(56),1));
    Button mark=geckoButton(read.contains(u)?"Unread":"Read", "Toggle read status for "+u,()->{Set<String> states=new HashSet<>(getPreferences(0).getStringSet("reading_read",Collections.emptySet()));if(!states.add(u))states.remove(u);getPreferences(0).edit().putStringSet("reading_read",states).apply();refresh[0].run();});row.addView(mark,new LinearLayout.LayoutParams(dp(78),dp(56)));
    Button remove=geckoButton("×","Remove "+u,()->{Set<String> listItems=new HashSet<>(getPreferences(0).getStringSet("reading_list",Collections.emptySet()));listItems.remove(u);getPreferences(0).edit().putStringSet("reading_list",listItems).apply();refresh[0].run();});row.addView(remove,new LinearLayout.LayoutParams(dp(48),dp(56)));list.addView(row);
   }
   if(items.isEmpty()){TextView empty=new TextView(this);empty.setText("No saved articles");empty.setTextColor(Theme.sub);empty.setPadding(dp(16),dp(24),dp(16),dp(24));list.addView(empty);}
  };refresh[0].run();
  Button add=geckoButton("Add current page","Add current page to reading list",()->{String u=geckoActive?geckoAddress:current().getUrl();if(!allowed(u)){Toast.makeText(this,"Open a website first",Toast.LENGTH_SHORT).show();return;}Set<String> items=new HashSet<>(getPreferences(0).getStringSet("reading_list",Collections.emptySet()));items.add(u);getPreferences(0).edit().putStringSet("reading_list",items).apply();refresh[0].run();});page.addView(add,new LinearLayout.LayoutParams(-1,dp(56)));
  dialog.setContentView(page);dialog.show();dialog.getWindow().setLayout(-1,-1);safeDialogInsets(page,dialog);
 }
 void safeDialogInsets(View page,Dialog dialog){page.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(i.left,i.top,i.right,i.bottom);}else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});dialog.getWindow().getDecorView().requestApplyInsets();}
 String searchPrefix(){String[] urls={"https://www.google.com/search?q=","https://duckduckgo.com/?q=","https://www.bing.com/search?q=","https://search.yahoo.com/search?p=","https://kagi.com/search?q=","https://search.brave.com/search?q=","https://www.startpage.com/sp/search?query=","https://www.ecosia.org/search?q=","https://www.qwant.com/?q=","https://www.mojeek.com/search?q=","https://swisscows.com/en/web?query=","https://en.wikipedia.org/w/index.php?search="};return urls[Math.max(0,Math.min(urls.length-1,getPreferences(0).getInt("engine",0)))];}
 static String chromeUa(String ua){if(ua==null)return null;return ua.replace("; wv)",")").replace(" Version/4.0","");}
 void applySettings(WebView w){WebSettings s=w.getSettings();CookieManager.getInstance().setAcceptThirdPartyCookies(w,!getPreferences(0).getBoolean("block_3p",true));if(Build.VERSION.SDK_INT>=26)s.setSafeBrowsingEnabled(getPreferences(0).getBoolean("safe_browsing",true));s.setCacheMode(getPreferences(0).getBoolean("zero_cache",false)?WebSettings.LOAD_NO_CACHE:WebSettings.LOAD_DEFAULT);if(Build.VERSION.SDK_INT>=33)s.setAlgorithmicDarkeningAllowed(getPreferences(0).getBoolean("darkpages",false));s.setJavaScriptEnabled(getPreferences(0).getBoolean("javascript",true));s.setLoadsImagesAutomatically(getPreferences(0).getBoolean("images",true));s.setTextZoom(getPreferences(0).getInt("zoom",100));s.setSupportZoom(true);s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);s.setUserAgentString(getPreferences(0).getBoolean("desktop",false)?"Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36":chromeUa(WebSettings.getDefaultUserAgent(this)));s.setUseWideViewPort(getPreferences(0).getBoolean("desktop",false));s.setLoadWithOverviewMode(getPreferences(0).getBoolean("desktop",false));}
 // Clear engine-managed HTTP resources without wiping cookies, saved credentials or site storage.
  void clearResourceCaches(boolean notify){
   for(WebView w:tabs)w.clearCache(true);
   if(geckoRuntime!=null){
    try{geckoRuntime.getStorageController().clearData(org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES);}
    catch(Exception ignored){}
   }
   if(notify)Toast.makeText(this,"HTTP cache clearing requested",Toast.LENGTH_SHORT).show();
  }
  void applyAll(){for(WebView w:tabs)applySettings(w);}
  void applyNoCachePreference(boolean enabled){
   applyAll();
   if(enabled)clearResourceCaches(false);
  }
 void section(LinearLayout panel,String name){TextView t=new TextView(this);t.setText(name);t.setTextColor(Theme.accent);t.setTextSize(13);t.setPadding(dp(16),dp(24),dp(16),dp(8));panel.addView(t);}
 void disabledSettingRow(LinearLayout panel,String title,String detail){
  LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.VERTICAL);
  row.setPadding(dp(16),dp(12),dp(16),dp(12));row.setMinimumHeight(dp(56));
  TextView heading=new TextView(this);heading.setText(title+" · Unavailable");heading.setTextSize(16);
  heading.setTextColor(0xff919bab);row.addView(heading);
  TextView message=new TextView(this);message.setText(detail);message.setTextSize(13);
  message.setTextColor(0xff919bab);row.addView(message);
  row.setContentDescription(title+", unavailable. "+detail);
  row.setEnabled(false);row.setClickable(false);row.setFocusable(false);
  panel.addView(row);
 }
 void settingRow(LinearLayout panel,String title,String detail,Runnable action){LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.VERTICAL);row.setPadding(dp(16),dp(12),dp(16),dp(12));row.setMinimumHeight(dp(56));row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x338ab4ff),null,round(0xffffffff,8)));TextView a=new TextView(this);a.setText(title);a.setTextSize(16);a.setTextColor(Theme.text);row.addView(a);TextView b=new TextView(this);b.setText(detail);b.setTextSize(13);b.setTextColor(Theme.sub);row.addView(b);row.setFocusable(true);row.setOnClickListener(v->action.run());panel.addView(row);}
 void toggle(LinearLayout panel,String title,String key,boolean def){Switch sw=new Switch(this);sw.setText(title);sw.setTextColor(Theme.text);sw.setTextSize(16);sw.setPadding(dp(16),dp(8),dp(16),dp(8));sw.setMinHeight(dp(56));sw.setChecked(getPreferences(0).getBoolean(key,def));sw.setOnCheckedChangeListener((v,on)->{getPreferences(0).edit().putBoolean(key,on).apply();if(key.equals("zero_cache"))applyNoCachePreference(on);else applyAll();if(key.equals("easylist")||key.equals("easyprivacy"))AdBlocker.load(this,getPreferences(0));});panel.addView(sw);}
 void settings(){Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);Button close=new Button(this);close.setText("‹  Settings");close.setAllCaps(false);close.setTextColor(Theme.text);close.setBackgroundColor(Theme.panel);close.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);close.setPadding(dp(16),0,0,0);close.setMinHeight(dp(56));close.setOnClickListener(v->dialog.dismiss());page.addView(close);ScrollView scroll=new ScrollView(this);LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(0,0,0,dp(24));scroll.addView(panel);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));String[] engines={"Google","DuckDuckGo","Bing","Yahoo","Kagi","Brave Search","Startpage","Ecosia","Qwant","Mojeek","Swisscows","Wikipedia"};
 
 section(panel,"GENERAL");settingRow(panel,"On startup",new String[]{"Continue where I left off","Open homepage","Open a new tab"}[Math.max(0,Math.min(2,getPreferences(0).getInt("startup_mode",0)))],()->new AlertDialog.Builder(this).setTitle("On startup").setSingleChoiceItems(new String[]{"Continue where I left off","Open homepage","Open a new tab"},getPreferences(0).getInt("startup_mode",0),(d,i)->{getPreferences(0).edit().putInt("startup_mode",i).apply();d.dismiss();dialog.dismiss();settings();}).setNegativeButton("Cancel",null).show());settingRow(panel,"Search engine",engines[Math.max(0,Math.min(engines.length-1,getPreferences(0).getInt("engine",0)))],()->new AlertDialog.Builder(this).setTitle("Search engine").setSingleChoiceItems(engines,getPreferences(0).getInt("engine",0),(d,i)->{getPreferences(0).edit().putInt("engine",i).apply();d.dismiss();dialog.dismiss();settings();}).setNegativeButton("Cancel",null).show());
 toggle(panel,"Check for Orion updates automatically","update_check",true);settingRow(panel,"Check for updates now","Contacts api.github.com for the latest Orion test build",()->checkForUpdates(true));
 settingRow(panel,"Default browser",isDefaultBrowser()?"Orion is the default":"Choose Orion in Android's browser selector",()->requestDefaultBrowser());
 section(panel,"SYNC");settingRow(panel,"Sync & hand-off",sync.enabled()?"On · "+sync.status:"Off · continue on your other devices via your Google Drive",()->syncSettings());section(panel,"AI ASSISTANT");settingRow(panel,"Orion AI assistant",assistant!=null&&assistant.running()?"Working · tap to open":"Off · built-in assistant using your own API key",()->{dialog.dismiss();aiConnectSettings();});
  section(panel,"DISPLAY");settingRow(panel,"Homepage weather","ECMWF IFS forecast · location, visibility and saved area",()->HomeWeather.settings(this));settingRow(panel,"Toolbar shortcut","Home, bookmark, reload, new tab, share or find",()->pickList("Toolbar shortcut",SHORTCUTS,"shortcut",()->updateToolbar()));toggle(panel,"Swipe across address bar to switch tabs","tab_swipe",true);toggle(panel,"Dark web pages (WebView · experimental)","darkpages",false);settingRow(panel,"Text size",getPreferences(0).getInt("zoom",100)+"%",()->{String[] labels={"75%","100%","125%","150%","200%"};int[] sizes={75,100,125,150,200};new AlertDialog.Builder(this).setTitle("Text size").setItems(labels,(d,i)->{getPreferences(0).edit().putInt("zoom",sizes[i]).apply();applyAll();dialog.dismiss();settings();}).show();});toggle(panel,"Desktop websites (WebView)","desktop",false);
 settingRow(panel,"Security and privacy","Use the Orion icon at the right of the bottom toolbar",()->{dialog.dismiss();securityPrivacy();});
 settingRow(panel,"Shields & privacy","HTTPS upgrade, AMP, tracking links, cookies, Safe Browsing, private tabs",()->shieldsSettings());
 settingRow(panel,"Media","Widevine, background play, YouTube options",()->mediaSettings());
 settingRow(panel,"Appearance","Address bar position, night mode, desktop sites",()->appearanceSettings());
 section(panel,"BROWSER DATA");settingRow(panel,"Bookmarks","Saved websites",()->bookmarks());settingRow(panel,"Reading list","Saved pages and read status",()->readingList());settingRow(panel,"Browsing history","Recent visited pages",()->historyLibrary());
  if(geckoIncognito)disabledSettingRow(panel,"Import browser data","Leave Incognito before importing into the normal browser");else settingRow(panel,"Import browser data","Bookmarks, password options and cookie limitations",()->importBrowserData());
 section(panel,"AUTOFILL");toggle(panel,"Offer to fill saved logins (WebView tabs; fills only when you tap)","autofill_offer",true);section(panel,"PLANNED FEATURES");settingRow(panel,"Extensions (GeckoView only)","Install from addons.mozilla.org; runs in GeckoView and Incognito tabs",()->extensionsSettings());disabledSettingRow(panel,"Orion Connect","Cross-device push links and encrypted sync are not connected");section(panel,"ABOUT");settingRow(panel,"OrionX Android Browser",installedVersion(),()->new AlertDialog.Builder(this).setTitle("About Orion").setMessage("OrionX Android Browser. Google sign-in, Orion Connect, extensions and password autofill are not implemented. Incognito uses a separate GeckoView private session, but device verification remains outstanding.").setPositiveButton("OK",null).show());
 dialog.setContentView(page);dialog.show();dialog.getWindow().setLayout(-1,-1);dialog.getWindow().getDecorView().setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());page.setPadding(i.left,i.top,i.right,i.bottom);}return insets;});dialog.getWindow().getDecorView().requestApplyInsets();}
 void startDnsVpn(){
  if(android.net.VpnService.prepare(this)!=null){Toast.makeText(this,"VPN permission required",Toast.LENGTH_LONG).show();return;}
  Intent start=new Intent(this,OrionDnsVpnService.class).setAction(OrionDnsVpnService.ACTION_START);
  try{startForegroundService(start);Toast.makeText(this,"Starting Orion Secure DNS",Toast.LENGTH_LONG).show();}
  catch(Exception e){Toast.makeText(this,"Unable to start Secure DNS: "+e.getClass().getSimpleName(),Toast.LENGTH_LONG).show();}
 }
 void dnsSettings(){DnsSettings.show(this);}
 void openDnsSettings(){DnsSettings.openPrivateDns(this);}
 boolean youtubeAd(Uri u){String h=u.getHost(),p=u.getPath();return h!=null&&p!=null&&(h.equalsIgnoreCase("www.youtube.com")||h.equalsIgnoreCase("m.youtube.com")||h.equalsIgnoreCase("youtube.com"))&&(p.equals("/pagead/adview")||p.equals("/pagead/interaction")||p.equals("/api/stats/ads"));}
 void installFilterList(String key){
  if(!"easylist".equals(key)&&!"easyprivacy".equals(key))return;
  final String title="easylist".equals(key)?"EasyList":"EasyPrivacy";
  Toast.makeText(this,"Installing "+title+" domain rules…",Toast.LENGTH_SHORT).show();
  new Thread(()->{
   boolean installed=false;
   try{
    AdBlocker.update(this,key);
    getPreferences(0).edit().putBoolean(key,true).apply();
    AdBlocker.load(this,getPreferences(0));
    installed=true;
   }catch(Exception ignored){}
   final boolean ok=installed;
   runOnUiThread(()->{
    if(isFinishing()||isDestroyed())return;
    Toast.makeText(this,ok?title+" enabled. Reload open webpages to apply.":title+" download failed; filtering unchanged.",Toast.LENGTH_LONG).show();
   });
  },"orion-install-"+key).start();
 }
 void updateFilters(){Toast.makeText(this,"Updating filter lists…",Toast.LENGTH_SHORT).show();new Thread(()->{String result;try{AdBlocker.update(this,"easylist");AdBlocker.update(this,"easyprivacy");AdBlocker.load(this,getPreferences(0));result="Filter lists updated. Reopen privacy settings to enable them; reload pages to apply.";}catch(Exception e){result="Filter update incomplete. Previous lists retained where possible.";}final String msg=result;runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,msg,Toast.LENGTH_LONG).show();});}).start();}
 void sitePermissions(){Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);Button close=geckoButton("‹","Back to browser",()->dialog.dismiss());LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER_VERTICAL);heading.setBackgroundColor(Theme.panel);heading.addView(close,new LinearLayout.LayoutParams(dp(56),dp(56)));TextView name=new TextView(this);name.setText("Site permissions");name.setTextSize(20);name.setTextColor(Theme.text);heading.addView(name);page.addView(heading);ScrollView scroll=new ScrollView(this);LinearLayout options=new LinearLayout(this);options.setOrientation(LinearLayout.VERTICAL);options.setPadding(dp(8),dp(16),dp(8),dp(24));scroll.addView(options);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));TextView explain=new TextView(this);explain.setText("Camera, microphone and location settings apply to both engines on secure HTTPS sites. Android system permission is also required. GeckoView notification requests are blocked in this test build.");explain.setTextSize(14);explain.setTextColor(Theme.sub);explain.setPadding(dp(12),0,dp(12),dp(16));options.addView(explain);permissionChoice(options,"Camera","site_camera");permissionChoice(options,"Microphone","site_microphone");permissionChoice(options,"Approximate location","site_location");settingRow(options,"Android app permissions","Manage camera, microphone and location access in Android settings",()->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))));dialog.setContentView(page);dialog.show();Window win=dialog.getWindow();win.setLayout(-1,-1);win.setStatusBarColor(Theme.bg);win.setNavigationBarColor(Theme.bg);win.getDecorView().setSystemUiVisibility(0);page.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());page.setPadding(b.left,b.top,b.right,b.bottom);}else page.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});page.requestApplyInsets();}
 void permissionChoice(LinearLayout parent,String title,String key){String[] values={"Ask every time","Block","Allow on request"};int choice=Math.max(0,Math.min(2,getPreferences(0).getInt(key,0)));settingRow(parent,title,values[choice],()->new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(values,getPreferences(0).getInt(key,0),(d,i)->{getPreferences(0).edit().putInt(key,i).apply();d.dismiss();Toast.makeText(this,title+": "+values[i],Toast.LENGTH_SHORT).show();}).setNegativeButton("Cancel",null).show());}
 void privacy(){new AlertDialog.Builder(this).setTitle("Privacy protections").setMessage("HTTPS is preferred, but HTTP remains available after a warning. HTTP is unencrypted. WebView blocks third-party cookies; GeckoView uses its own cookie controls. Camera, microphone and location choices apply to secure HTTPS sites in both engines and require Android system permissions. GeckoView notification requests are blocked in this test build. Incognito uses GeckoView private mode with separate temporary site data; normal WebView tabs are unaffected. It does not conceal traffic from websites or networks, and downloads can remain on the device.").setNeutralButton("Site permissions",(d,i)->sitePermissions()).setPositiveButton("OK",null).show();}


 TextView fillBar;
 ArrayList<PasswordVault.Entry> fillMatches=new ArrayList<>();
 boolean hostMatches(String entryUrl,String host){
  try{String eh=Uri.parse(entryUrl.contains("://")?entryUrl:"https://"+entryUrl).getHost();if(eh==null||host==null)return false;eh=eh.toLowerCase(Locale.ROOT);host=host.toLowerCase(Locale.ROOT);if(eh.startsWith("www."))eh=eh.substring(4);if(host.startsWith("www."))host=host.substring(4);return eh.equals(host);}catch(Exception e){return false;}
 }
 void hideFillBar(){if(fillBar!=null)fillBar.setVisibility(View.GONE);}
 void autofillCheck(WebView v,String u){
  hideFillBar();
  if(u==null||geckoActive||v!=current()||!getPreferences(0).getBoolean("autofill_offer",true))return;
  if(!u.startsWith("https://"))return;
  final String host=Uri.parse(u).getHost();if(host==null)return;
  new Thread(()->{
   ArrayList<PasswordVault.Entry> hits=new ArrayList<>();
   try{for(PasswordVault.Entry e:PasswordVault.load(getApplicationContext()))if(hostMatches(e.url,host)&&e.password!=null&&!e.password.isEmpty())hits.add(e);}catch(Exception ignored){}
   if(hits.isEmpty())return;
   runOnUiThread(()->{
    if(isFinishing()||isDestroyed()||v!=current()||!u.equals(v.getUrl()))return;
    v.evaluateJavascript("(function(){return !!document.querySelector('input[type=password]');})()",r->{
     if(!"true".equals(r)||isFinishing()||isDestroyed())return;
     fillMatches=hits;
     if(fillBar==null){
      fillBar=new TextView(this);fillBar.setTextSize(14);fillBar.setTextColor(0xff0b1220);fillBar.setBackgroundColor(0xffb9e4c9);fillBar.setGravity(Gravity.CENTER);fillBar.setMinHeight(dp(44));fillBar.setPadding(dp(12),dp(6),dp(12),dp(6));
      fillBar.setOnClickListener(x->fillLogin());
      root.addView(fillBar,root.indexOfChild(updateBanner)+1,new LinearLayout.LayoutParams(-1,-2));
     }
     fillBar.setText("Fill saved login for "+host+(hits.size()>1?" ("+hits.size()+" accounts)":"")+" · tap");
     fillBar.setVisibility(View.VISIBLE);
    });
   });
  },"orion-autofill-check").start();
 }
 void fillLogin(){
  if(fillMatches.isEmpty()||geckoActive)return;
  final WebView v=current();final String url=v.getUrl();
  if(url==null||!url.startsWith("https://")){hideFillBar();return;}
  final String host=Uri.parse(url).getHost();
  ArrayList<PasswordVault.Entry> ok=new ArrayList<>();for(PasswordVault.Entry e:fillMatches)if(hostMatches(e.url,host))ok.add(e);
  if(ok.isEmpty()){hideFillBar();return;}
  Runnable[] pick=new Runnable[1];
  java.util.function.Consumer<PasswordVault.Entry> doFill=e->{
   String js="(function(u,p){function set(el,val){var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');d.set.call(el,val);el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}"
    +"var pw=document.querySelector('input[type=password]');if(!pw)return 'nofield';var scope=pw.form||document;var inputs=Array.prototype.slice.call(scope.querySelectorAll('input'));var i=inputs.indexOf(pw);var user=null;"
    +"for(var k=i-1;k>=0;k--){var t=(inputs[k].type||'text').toLowerCase();if(t==='text'||t==='email'||t==='tel'){user=inputs[k];break;}}"
    +"if(user&&u)set(user,u);set(pw,p);return 'ok';})("+org.json.JSONObject.quote(e.username==null?"":e.username)+","+org.json.JSONObject.quote(e.password)+")";
   if(v!=current()||!url.equals(v.getUrl())){Toast.makeText(this,"Page changed; not filled",Toast.LENGTH_SHORT).show();return;}
   v.evaluateJavascript(js,r->{Toast.makeText(this,"ok".equals(String.valueOf(r).replace("\"",""))?"Filled · review and sign in yourself":"No login field found",Toast.LENGTH_SHORT).show();hideFillBar();});
  };
  if(ok.size()==1){doFill.accept(ok.get(0));return;}
  String[] names=new String[ok.size()];for(int i=0;i<ok.size();i++)names[i]=ok.get(i).username==null||ok.get(i).username.isEmpty()?"(no username)":ok.get(i).username;
  new AlertDialog.Builder(this).setTitle("Fill which login?").setItems(names,(d,i)->doFill.accept(ok.get(i))).setNegativeButton("Cancel",null).show();
 }
 boolean needUnlock=false;
 String rewriteUrl(String url){
  SharedPreferences p=getPreferences(0);String r=url;
  if(p.getBoolean("strip_tracking",true))r=Shields.stripTracking(r);
  if(p.getBoolean("amp_redirect",true))r=Shields.deAmp(r);
  if(p.getBoolean("https_upgrade",true))r=Shields.upgradeHttps(r);
  return r;
 }
 void ytInject(WebView v,String u){
  if(u==null)return;
  try{
   Uri uri=Uri.parse(u);if(!Shields.isYouTube(uri.getHost()))return;
   SharedPreferences p=getPreferences(0);
   String css=Shields.youtubeCss(p.getBoolean("yt_shorts",true),p.getBoolean("yt_playables",true),p.getBoolean("yt_recommended",true),p.getBoolean("yt_distracting",false),p.getBoolean("yt_thumbnails",false));
   if(!css.isEmpty())v.evaluateJavascript(Shields.injectCssScript(css),null);
  }catch(Exception ignored){}
 }
 void clearNormalDataNow(){
  try{
   WebStorage.getInstance().deleteAllData();getPreferences(0).edit().remove("recent_history").apply();clearSavedSession();
   for(WebView w:tabs){w.clearCache(true);w.clearHistory();w.clearFormData();}
   CookieManager c=CookieManager.getInstance();c.removeAllCookies(null);c.flush();
  }catch(Exception ignored){}
 }
 Dialog lastSubPage;
 void subPage(String titleText,java.util.function.Consumer<LinearLayout> fill){
  Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);lastSubPage=dialog;
  LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackgroundColor(Theme.bg);
  LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER_VERTICAL);heading.setPadding(dp(10),0,dp(16),0);heading.setBackgroundColor(Theme.panel);
  Button back=new Button(this);back.setText("‹");back.setTextSize(28);back.setContentDescription("Back");back.setTextColor(Theme.text);back.setBackground(round(Theme.panel,12));back.setOnClickListener(v->dialog.dismiss());
  heading.addView(back,new LinearLayout.LayoutParams(dp(48),dp(56)));
  TextView t=new TextView(this);t.setText(titleText);t.setTextSize(18);t.setTextColor(Theme.text);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
  heading.addView(t,new LinearLayout.LayoutParams(0,dp(56),1));page.addView(heading);
  ScrollView scroll=new ScrollView(this);LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(8),dp(8),dp(8),dp(28));
  scroll.addView(panel);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  fill.accept(panel);
  fitInsets(page);
  dialog.setContentView(page);dialog.show();
 }
 void fitInsets(View page){page.setOnApplyWindowInsetsListener((v,in)->{int t,bt;if(Build.VERSION.SDK_INT>=30){Insets sb=in.getInsets(WindowInsets.Type.systemBars());t=sb.top;bt=Math.max(sb.bottom,in.getInsets(WindowInsets.Type.ime()).bottom);}else{t=in.getSystemWindowInsetTop();bt=in.getSystemWindowInsetBottom();}v.setPadding(v.getPaddingLeft(),t,v.getPaddingRight(),bt);return in;});}
 void shieldsSettings(){subPage("Orion Shields & privacy",panel->{
  section(panel,"SHIELDS (NORMAL TABS)");
  toggle(panel,"Upgrade connections to HTTPS","https_upgrade",true);
  toggle(panel,"Auto-redirect AMP pages to the original page","amp_redirect",true);
  toggle(panel,"Remove tracking parameters from links (utm_, fbclid, gclid…)","strip_tracking",true);
  toggle(panel,"Block third-party cookies","block_3p",true);
  Switch js=new Switch(this);js.setText("Block scripts (may break sites)");js.setTextColor(Theme.text);js.setTextSize(16);js.setPadding(dp(16),dp(8),dp(16),dp(8));js.setMinHeight(dp(56));
  js.setChecked(!getPreferences(0).getBoolean("javascript",true));js.setOnCheckedChangeListener((b,on)->{getPreferences(0).edit().putBoolean("javascript",!on).apply();for(WebView w:tabs)applySettings(w);});panel.addView(js);
  toggle(panel,"Safe Browsing (Google, checks pages for known threats)","safe_browsing",true);
  toggle(panel,"Block ads and trackers (EasyList / EasyPrivacy domain rules)","adblock",true);
  settingRow(panel,"Content filtering","Install or update filter lists",()->{});
  disabledSettingRow(panel,"WebRTC IP handling policy","Not controllable in Android WebView; Incognito (GeckoView) already uses Firefox's default");
  disabledSettingRow(panel,"Fingerprinting protection","Always on in Incognito (GeckoView). Android WebView offers no such control");
  settingRow(panel,"Secure DNS","Provider, IPv4/IPv6 diagnostics and local VPN",()->dnsSettings());
  section(panel,"PRIVATE TABS");
  toggle(panel,"Allow screenshots in Incognito (applies to the next Incognito session)","private_screenshots",false);
  toggle(panel,"Lock Incognito when you leave Orion (needs a screen lock)","lock_private",false);
  section(panel,"CLEAR BROWSING DATA");
  toggle(panel,"Clear normal browsing data when Orion closes","clear_on_exit",false);
  settingRow(panel,"Delete browsing data now","History, cookies, site data, cache",()->clearBrowsingData());
 });}
 void mediaSettings(){subPage("Orion Media",panel->{
  section(panel,"PLAYBACK");
  toggle(panel,"Widevine DRM (protected media such as streaming services)","widevine",true);
  toggle(panel,"Background play (audio keeps playing when you switch app or the screen is off)","bg_play",true);
  section(panel,"YOUTUBE (youtube.com in normal tabs)");
  toggle(panel,"Block YouTube ads","youtube_ads",true);
  toggle(panel,"Block YouTube Shorts","yt_shorts",true);
  toggle(panel,"Block YouTube Playables","yt_playables",true);
  toggle(panel,"Block YouTube recommended content (end cards, up next)","yt_recommended",true);
  toggle(panel,"Block YouTube distracting elements (comments, buttons)","yt_distracting",false);
  toggle(panel,"Block YouTube thumbnails","yt_thumbnails",false);
  disabledSettingRow(panel,"Open YouTube links in Orion","Android decides this; set Orion as default browser and turn off the YouTube app's link handling");
  disabledSettingRow(panel,"Block auto-dubbed videos","Not available: YouTube does not expose this to web pages");
 });}
 void appearanceSettings(){subPage("Orion Appearance",panel->{
  section(panel,"THEME");settingRow(panel,"Browser theme",Theme.NAMES[Math.max(0,Math.min(Theme.NAMES.length-1,getPreferences(0).getInt("theme",0)))],()->themePicker());
  section(panel,"TOOLBAR");settingRow(panel,"Toolbar shortcut",SHORTCUTS[Math.max(0,Math.min(SHORTCUTS.length-1,getPreferences(0).getInt("shortcut",0)))],()->pickList("Toolbar shortcut",SHORTCUTS,"shortcut",()->{updateToolbar();appearanceSettings();}));
  section(panel,"WINDOWS");settingRow(panel,"Windows","Open a new window (max 5). Hold the tabs button for more",()->windowMenu());
  Switch top=new Switch(this);top.setText("Address bar at the top");top.setTextColor(Theme.text);top.setTextSize(16);top.setPadding(dp(16),dp(8),dp(16),dp(8));top.setMinHeight(dp(56));
  top.setChecked(getPreferences(0).getBoolean("addr_top",false));top.setOnCheckedChangeListener((b,on)->{getPreferences(0).edit().putBoolean("addr_top",on).apply();applyAddressBarPosition();});panel.addView(top);
  toggle(panel,"Night mode: force dark for web content","darkpages",false);toggle(panel,"Show OrionX logo when the app starts","boot_logo",true);
  section(panel,"CONTENT");
  toggle(panel,"Request desktop sites","desktop",false);
 });}
 org.mozilla.geckoview.WebExtensionController extController(){
  if(geckoRuntime==null)geckoRuntime=org.mozilla.geckoview.GeckoRuntime.create(getApplicationContext());
  org.mozilla.geckoview.WebExtensionController c=geckoRuntime.getWebExtensionController();
  c.setPromptDelegate(new org.mozilla.geckoview.WebExtensionController.PromptDelegate(){
   @Override public org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.WebExtension.PermissionPromptResponse> onInstallPromptRequest(org.mozilla.geckoview.WebExtension ext,String[] perms,String[] origins,String[] data){
    org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.WebExtension.PermissionPromptResponse> r=new org.mozilla.geckoview.GeckoResult<>();
    runOnUiThread(()->{StringBuilder sb=new StringBuilder();for(String p:perms)sb.append("• ").append(p).append('\n');for(String o:origins)sb.append("• Access: ").append(o).append('\n');if(sb.length()==0)sb.append("No special permissions.");
     new AlertDialog.Builder(MainActivity.this).setTitle("Add "+(ext.metaData!=null&&ext.metaData.name!=null?ext.metaData.name:"extension")+"?").setMessage(sb.toString()).setNegativeButton("Cancel",(d,i)->r.complete(new org.mozilla.geckoview.WebExtension.PermissionPromptResponse(false,false,false))).setPositiveButton("Add",(d,i)->r.complete(new org.mozilla.geckoview.WebExtension.PermissionPromptResponse(true,false,false))).setOnCancelListener(d->r.complete(new org.mozilla.geckoview.WebExtension.PermissionPromptResponse(false,false,false))).show();});
    return r;}
  });
  return c;
 }
 static String extensionUri(String t){
  if(t==null)return null;t=t.trim();if(t.isEmpty())return null;
  if(t.matches("[A-Za-z0-9_.@-]{2,80}"))return "https://addons.mozilla.org/firefox/downloads/latest/"+t+"/latest.xpi";
  java.util.regex.Matcher m=java.util.regex.Pattern.compile("^https://addons\\.mozilla\\.org/(?:[a-z-]+/)?(?:firefox/)?addon/([A-Za-z0-9_.@-]+)/?.*$").matcher(t);
  if(m.matches())return "https://addons.mozilla.org/firefox/downloads/latest/"+m.group(1)+"/latest.xpi";
  if(t.matches("^https://(addons\\.mozilla\\.org|addons\\.cdn\\.mozilla\\.net)/[^\\s]+\\.xpi(\\?[^\\s]*)?$"))return t;
  return null;
 }
 void extensionsSettings(){subPage("Extensions (GeckoView only)",panel->{
  TextView note=new TextView(this);note.setText("Extensions run only in GeckoView and Incognito tabs. WebView tabs do not load them. Only addons.mozilla.org add-ons are accepted.");note.setTextColor(Theme.sub);note.setTextSize(14);note.setPadding(dp(16),dp(8),dp(16),dp(8));panel.addView(note);
  section(panel,"INSTALL");
  EditText in=new EditText(this);in.setHint("AMO link or add-on slug, e.g. ublock-origin");in.setTextColor(Theme.text);in.setHintTextColor(Theme.sub);in.setSingleLine(true);in.setPadding(dp(16),dp(8),dp(16),dp(8));panel.addView(in);
  LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);
  Button add=new Button(this);add.setAllCaps(false);add.setText("Install");
  add.setOnClickListener(v->{String uri=extensionUri(in.getText().toString());if(uri==null){Toast.makeText(this,"Use an addons.mozilla.org link or add-on slug",Toast.LENGTH_LONG).show();return;}
   try{extController().install(uri,org.mozilla.geckoview.WebExtensionController.INSTALLATION_METHOD_MANAGER).accept(e->runOnUiThread(()->{Toast.makeText(this,"Installed",Toast.LENGTH_SHORT).show();in.setText("");extRefresh(list);}),err->runOnUiThread(()->Toast.makeText(this,"Install failed or cancelled",Toast.LENGTH_LONG).show()));}
   catch(Throwable t){Toast.makeText(this,"GeckoView unavailable: "+t.getMessage(),Toast.LENGTH_LONG).show();}});
  panel.addView(add);
  section(panel,"INSTALLED");panel.addView(list);extRefresh(list);
 });}
 void extRefresh(LinearLayout list){
  list.removeAllViews();
  try{extController().list().accept(items->runOnUiThread(()->{list.removeAllViews();
   if(items==null||items.isEmpty()){TextView t=new TextView(this);t.setText("No extensions installed");t.setTextColor(Theme.sub);t.setPadding(dp(16),dp(8),dp(16),dp(8));list.addView(t);return;}
   for(org.mozilla.geckoview.WebExtension ext:items){
    LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.VERTICAL);row.setPadding(dp(16),dp(8),dp(16),dp(8));
    TextView name=new TextView(this);name.setText((ext.metaData!=null&&ext.metaData.name!=null?ext.metaData.name:ext.id)+(ext.metaData!=null&&ext.metaData.version!=null?"  "+ext.metaData.version:""));name.setTextColor(Theme.text);name.setTextSize(16);row.addView(name);
    boolean en=ext.metaData!=null&&ext.metaData.enabled,pr=ext.metaData!=null&&ext.metaData.allowedInPrivateBrowsing;
    LinearLayout btns=new LinearLayout(this);
    Button b1=new Button(this);b1.setAllCaps(false);b1.setText(en?"Disable":"Enable");
    b1.setOnClickListener(v->{org.mozilla.geckoview.WebExtensionController c=extController();(en?c.disable(ext,org.mozilla.geckoview.WebExtensionController.EnableSource.USER):c.enable(ext,org.mozilla.geckoview.WebExtensionController.EnableSource.USER)).accept(x->runOnUiThread(()->extRefresh(list)),err->{});});
    Button b2=new Button(this);b2.setAllCaps(false);b2.setText(pr?"Incognito: on":"Incognito: off");
    b2.setOnClickListener(v->extController().setAllowedInPrivateBrowsing(ext,!pr).accept(x->runOnUiThread(()->extRefresh(list)),err->{}));
    Button b3=new Button(this);b3.setAllCaps(false);b3.setText("Remove");
    b3.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Remove extension?").setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,i)->extController().uninstall(ext).accept(x->runOnUiThread(()->extRefresh(list)),err->{})).show());
    btns.addView(b1);btns.addView(b2);btns.addView(b3);
    HorizontalScrollView hs=new HorizontalScrollView(this);hs.addView(btns);row.addView(hs);list.addView(row);}
  }),err->{});}catch(Throwable t){}
 }
 void showBootLogo(FrameLayout frame){
  FrameLayout o=new FrameLayout(this);o.setBackgroundColor(0xff02020a);o.setClickable(true);
  android.widget.ImageView iv=new android.widget.ImageView(this);iv.setImageResource(R.drawable.orionx_logo);iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);iv.setAdjustViewBounds(true);iv.setContentDescription("OrionX Ultimate Browser");
  o.addView(iv,new FrameLayout.LayoutParams(-1,-1));frame.addView(o,new FrameLayout.LayoutParams(-1,-1));
  new Handler(Looper.getMainLooper()).postDelayed(()->o.animate().alpha(0f).setDuration(350).withEndAction(()->{if(o.getParent()==frame)frame.removeView(o);}).start(),1100);
 }
 TextView homeInstruction;
 String instructionText(){return getPreferences(0).getBoolean("addr_top",false)?"Search or enter an address above.":"Search or enter an address below.";}
 void keepFabClear(){
  if(aiFab==null||address==null)return;
  aiFab.post(()->{
   View bar=(View)address.getParent();if(bar==null||bar.getHeight()==0)return;
   int[] b=new int[2];bar.getLocationOnScreen(b);int[] f=new int[2];((View)aiFab.getParent()).getLocationOnScreen(f);
   float top=b[1]-f[1],bottom=top+bar.getHeight();
   if(urlTools!=null&&urlTools.getVisibility()==View.VISIBLE){int[] u=new int[2];urlTools.getLocationOnScreen(u);float ut=u[1]-f[1];top=Math.min(top,ut);bottom=Math.max(bottom,ut+urlTools.getHeight());}
   float y=aiFab.getY(),h=aiFab.getHeight();
   if(y+h>top&&y<bottom){
    boolean barTop=getPreferences(0).getBoolean("addr_top",false);
    float ny=barTop?bottom+dp(8):top-h-dp(8);
    aiFab.animate().y(ny).setDuration(150).start();
    getPreferences(0).edit().putFloat("ai_fab_y",ny).apply();
   }
  });
 }
 void applyAddressBarPosition(){
  if(address==null||urlTools==null)return;
  View ab=(View)address.getParent();ViewGroup.LayoutParams abp=ab.getLayoutParams(),pp=progress.getLayoutParams();
  root.removeView(ab);root.removeView(urlTools);root.removeView(progress);
  if(getPreferences(0).getBoolean("addr_top",false)){root.addView(ab,0,abp);root.addView(progress,1,pp);root.addView(urlTools,2);}
  else{int i=root.indexOfChild(updateBanner)+1;root.addView(progress,i,pp);root.addView(urlTools,i+1);root.addView(ab,i+2,abp);}
  if(homeInstruction!=null)homeInstruction.setText(instructionText());
  keepFabClear();
 }
 void clearBrowsingData(){new AlertDialog.Builder(this).setTitle("Clear browsing data?").setMessage("Clear normal WebView cookies, site storage, cache and tab history, plus Orion recent URL history. GeckoView data may require separate clearing. This may sign you out. Bookmarks are retained.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,i)->{WebStorage.getInstance().deleteAllData();getPreferences(0).edit().remove("recent_history").apply();clearSavedSession();for(WebView w:tabs){w.clearCache(true);w.clearHistory();w.clearFormData();}CookieManager cookies=CookieManager.getInstance();cookies.removeAllCookies(removed->{cookies.flush();if(!isFinishing()&&!isDestroyed())Toast.makeText(this,"Normal WebView cookies, site data and Orion recent history cleared",Toast.LENGTH_LONG).show();});}).show();}
 long lastUserTouch;
 @Override public void onConfigurationChanged(android.content.res.Configuration c){super.onConfigurationChanged(c);refreshTabletTabs();if(aiFab!=null)aiFab.post(()->{View p=(View)aiFab.getParent();if(p==null)return;aiFab.setX(Math.max(0,Math.min(aiFab.getX(),p.getWidth()-aiFab.getWidth())));aiFab.setY(Math.max(0,Math.min(aiFab.getY(),p.getHeight()-aiFab.getHeight())));keepFabClear();});}
 @Override public void onBackPressed(){if(fullView!=null){exitWebFullscreen();return;}if(aiPageShowing()){closeAiPage();if(aiAddr)aiExitMode();return;}if(geckoFull&&geckoSession!=null){geckoSession.exitFullScreen();return;}if(address.hasFocus()){address.clearFocus();return;}if(geckoActive){if(geckoCanGoBack)geckoGoBack();else closeGecko();return;}if(selected>=0&&current().canGoBack()){current().goBack();return;}super.onBackPressed();}
 @Override protected void onPause(){resumedNow=false;flushSession();if(sync!=null&&sync.enabled()&&!geckoIncognito)sync.syncNow(true);if(!geckoActive&&selected>=0&&selected<tabs.size()&&!getPreferences(0).getBoolean("bg_play",true))tabs.get(selected).onPause();super.onPause();}
 @Override protected void onStop(){flushSession();aiInForeground=false;if(geckoActive&&geckoIncognito&&getPreferences(0).getBoolean("lock_private",false))needUnlock=true;super.onStop();}
 @Override protected void onDestroy(){if(isFinishing()&&getPreferences(0).getBoolean("clear_on_exit",false))clearNormalDataNow();if(assistant!=null)assistant.stop();UpdateChecker.listener=null;flushSession();sessionClosed=true;sessionHandler.removeCallbacks(sessionWriter);homeHandler.removeCallbacks(openHomeAfterTap);if(geckoActive)closeGecko();hideHome();content.removeAllViews();homeTabs.clear();if(getPreferences(0).getBoolean("zero_cache",false))clearResourceCaches(false);for(WebView w:tabs)w.destroy();super.onDestroy();}
}
