package uk.community.orion;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageInfo;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;

/** In-app updater: looks up the latest published test build, verifies its SHA-256, and hands it to Android's PackageInstaller. */
final class UpdateChecker {
 // The release tag is fixed at build time (ORION_UPDATE_TAG) so each build channel updates from its own release.
 static final String RELEASE_API="https://api.github.com/repos/2E0LXY/orion-windows/releases/tags/"+BuildConfig.UPDATE_TAG;
 interface Listener{void onStatus(String text,boolean finished);}
 interface Result{void done(Info info,String error);}
 static final class Info{
  final int versionCode;final String apkUrl,shaUrl;
  Info(int v,String a,String s){versionCode=v;apkUrl=a;shaUrl=s;}
 }
 static final AtomicBoolean busy=new AtomicBoolean();
 static volatile Info available;
 static volatile String statusText;
 static volatile Listener listener;
 static volatile Intent pendingConfirm;

 static void status(String text,boolean finished){statusText=text;Listener l=listener;if(l!=null)l.onStatus(text,finished);}

 // Only HTTPS to GitHub hosts; every redirect hop is re-checked.
 static boolean trusted(String url){
  try{
   URL u=new URL(url);String h=u.getHost().toLowerCase(Locale.ROOT);
   return "https".equals(u.getProtocol())&&(h.equals("github.com")||h.endsWith(".github.com")||h.equals("githubusercontent.com")||h.endsWith(".githubusercontent.com"));
  }catch(MalformedURLException e){return false;}
 }
 static HttpURLConnection open(String start)throws IOException{
  String url=start;
  for(int hop=0;hop<5;hop++){
   if(!trusted(url))throw new IOException("Untrusted download address");
   HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);
   c.setRequestProperty("User-Agent","Orion-Android-updater");c.setRequestProperty("Accept","*/*");
   int code=c.getResponseCode();
   if(code>=300&&code<400){String next=c.getHeaderField("Location");c.disconnect();if(next==null)throw new IOException("Bad redirect");url=new URL(new URL(url),next).toString();continue;}
   if(code!=200){c.disconnect();throw new IOException("HTTP "+code);}
   return c;
  }
  throw new IOException("Too many redirects");
 }

 // Four parallel ranged connections to the final (already redirect-checked) host; null = not supported, caller falls back to one stream.
 static volatile ParallelDownload.State shown;
 static File segmented(Context app,String start)throws Exception{
  HttpURLConnection h=open(start);String fin=h.getURL().toString();h.disconnect();
  if(!trusted(fin))throw new IOException("Untrusted download address");
  HttpURLConnection p=(HttpURLConnection)new URL(fin).openConnection();
  p.setInstanceFollowRedirects(false);p.setConnectTimeout(15000);p.setReadTimeout(30000);
  p.setRequestProperty("Range","bytes=0-0");p.setRequestProperty("Accept-Encoding","identity");p.setRequestProperty("User-Agent","Orion-Android-updater");
  final long total;
  try{
   if(p.getResponseCode()!=206)return null;
   String cr=p.getHeaderField("Content-Range");
   if(cr==null||!cr.matches("bytes 0-0/[0-9]+"))return null;
   total=Long.parseLong(cr.substring(cr.indexOf('/')+1));
  }finally{p.disconnect();}
  if(total<262144||total>268435456L)return null;
  final ParallelDownload.State st=shown;if(st!=null){st.total=total;st.status="Downloading update (4 connections)";}
  final long began=android.os.SystemClock.elapsedRealtime();
  final File file=File.createTempFile("orion-update-",".part",app.getCacheDir());
  try(RandomAccessFile r=new RandomAccessFile(file,"rw")){r.setLength(total);}
  final int N=4;final java.util.concurrent.atomic.AtomicLong got=new java.util.concurrent.atomic.AtomicLong();
  java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(N);
  try{
   java.util.ArrayList<java.util.concurrent.Future<Void>> jobs=new java.util.ArrayList<>();
   for(int i=0;i<N;i++){
    final int seg=i;    final long from=total*i/N,to=total*(i+1)/N-1;
    jobs.add(pool.submit(()->{
     HttpURLConnection c=(HttpURLConnection)new URL(fin).openConnection();
     c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);
     c.setRequestProperty("Range","bytes="+from+"-"+to);c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("User-Agent","Orion-Android-updater");
     try{
      if(c.getResponseCode()!=206)throw new IOException("Range refused");
      try(InputStream in=c.getInputStream();RandomAccessFile r=new RandomAccessFile(file,"rw")){
       r.seek(from);long left=to-from+1;byte[] buf=new byte[65536];
       while(left>0){if(st!=null&&st.cancelled.get())throw new IOException("Cancelled");int n=in.read(buf,0,(int)Math.min(left,buf.length));if(n<0)throw new IOException("Short range");r.write(buf,0,n);left-=n;if(st!=null){st.done.addAndGet(n);st.segmentBytes.addAndGet(seg,n);st.bytesPerSecond=st.done.get()*1000.0/Math.max(1,android.os.SystemClock.elapsedRealtime()-began);}
        long g=got.addAndGet(n);status("Downloading update (4 connections) · "+(int)(g*100/total)+"%",false);}
      }
     }finally{c.disconnect();}
     return null;
    }));
   }
   for(java.util.concurrent.Future<Void> j:jobs)j.get();
   if(got.get()!=total)throw new IOException("Incomplete download");
   return file;
  }catch(Exception e){file.delete();throw e;}
  finally{pool.shutdownNow();}
 }
 static String readText(String url,int limit)throws IOException{
  HttpURLConnection c=open(url);
  try(InputStream in=c.getInputStream()){
   ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
   while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>limit)throw new IOException("Response too large");}
   return out.toString("UTF-8");
  }finally{c.disconnect();}
 }
 @SuppressWarnings("deprecation")
 static int installedCode(Context c)throws Exception{
  PackageInfo p=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
  return (int)(Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode);
 }
 static void check(Context ctx,Result result){
  final Context app=ctx.getApplicationContext();
  new Thread(()->{
   try{
    org.json.JSONObject release=new org.json.JSONObject(readText(RELEASE_API,262144));
    Matcher m=Pattern.compile("versionCode (\\d+)").matcher(release.optString("body",""));
    if(!m.find()){result.done(null,"Release has no version marker");return;}
    int latest=Integer.parseInt(m.group(1));
    String apk=null,sha=null;
    org.json.JSONArray assets=release.optJSONArray("assets");
    for(int i=0;assets!=null&&i<assets.length();i++){
     org.json.JSONObject asset=assets.getJSONObject(i);String name=asset.optString("name"),url=asset.optString("browser_download_url");
     if(name.equals("Orion-Browser-Android-test.apk"))apk=url;else if(name.equals("Orion-Browser-Android-test.apk.sha256"))sha=url;
    }
    if(apk==null||sha==null||!trusted(apk)||!trusted(sha)){result.done(null,"Release assets missing");return;}
    if(latest<=installedCode(app)){available=null;result.done(null,null);return;}
    Info info=new Info(latest,apk,sha);available=info;result.done(info,null);
   }catch(Exception e){result.done(null,e.getClass().getSimpleName()+(e.getMessage()==null?"":": "+e.getMessage()));}
  },"orion-update-check").start();
 }
 static String hex(byte[] bytes){StringBuilder b=new StringBuilder();for(byte x:bytes)b.append(String.format(Locale.ROOT,"%02x",x));return b.toString();}
 static void install(Context ctx,Info info){
  if(!busy.compareAndSet(false,true))return;
  final Context app=ctx.getApplicationContext();
  if(!ParallelDownload.busy.get()){shown=new ParallelDownload.State("OrionX update · build "+info.versionCode,info.apkUrl);ParallelDownload.state=shown;}else shown=null;
  DownloadService.begin(app);
  new Thread(()->{try{installBody(app,info);}finally{DownloadService.end(app);}},"orion-update-install").start();
 }
 static void installBody(Context app,Info info){
  {
   PackageInstaller installer=app.getPackageManager().getPackageInstaller();PackageInstaller.Session session=null;
   try{
    String expected=readText(info.shaUrl,4096).trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
    if(!expected.matches("[0-9a-f]{64}"))throw new IOException("Checksum file invalid");
    PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
    params.setAppPackageName(app.getPackageName());
    if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
    int id=installer.createSession(params);session=installer.openSession(id);
    MessageDigest digest=MessageDigest.getInstance("SHA-256");
    File part=null;
    try{part=segmented(app,info.apkUrl);}catch(Exception ex){part=null;ParallelDownload.State st=shown;if(st!=null&&st.cancelled.get())throw new IOException("Cancelled");}
    if(part!=null){
     try(InputStream in=new FileInputStream(part);OutputStream out=session.openWrite("orion-update.apk",0,-1)){
      byte[] buf=new byte[65536];int n;
      while((n=in.read(buf))!=-1){out.write(buf,0,n);digest.update(buf,0,n);}
      session.fsync(out);
     }finally{part.delete();}
    }else{
     status("Downloading update (single connection)",false);
         HttpURLConnection c=open(info.apkUrl);long total=c.getContentLengthLong(),done=0;int lastPercent=-1;
         try(InputStream in=c.getInputStream();OutputStream out=session.openWrite("orion-update.apk",0,-1)){
          byte[] buf=new byte[65536];int n;
          while((n=in.read(buf))!=-1){
           {ParallelDownload.State st=shown;if(st!=null&&st.cancelled.get())throw new IOException("Cancelled");}
           out.write(buf,0,n);digest.update(buf,0,n);done+=n;
           int percent=total>0?(int)Math.min(100,done*100/total):-1;
           if(percent!=lastPercent){lastPercent=percent;status("Downloading update"+(percent>=0?" · "+percent+"%":""),false);}
          }
          session.fsync(out);
         }finally{c.disconnect();}
     
    }
    {ParallelDownload.State st=shown;if(st!=null)st.status="Verifying checksum";}
    if(!hex(digest.digest()).equals(expected))throw new IOException("Checksum mismatch, download discarded");
    Intent callback=new Intent(app,UpdateReceiver.class);callback.setPackage(app.getPackageName());
    int flags=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0);
    PendingIntent pending=PendingIntent.getBroadcast(app,id,callback,flags);
    status("Verified · confirm the install when Android asks",false);
    {ParallelDownload.State st=shown;if(st!=null){st.status="Verified · installing";st.success=true;st.finished=true;}}
    session.commit(pending.getIntentSender());session.close();session=null;
    // busy stays set until UpdateReceiver gets a terminal status (success, failure or abort).
   }catch(Exception e){
    if(session!=null){try{session.abandon();}catch(Exception ignored){}}
    busy.set(false);
    status("Update failed: "+e.getMessage()+" · tap to retry",true);
    {ParallelDownload.State st=shown;if(st!=null){st.status=st.cancelled.get()?"Cancelled":"Update failed: "+e.getMessage();st.error=String.valueOf(e.getMessage());st.cancelled.set(true);st.finished=true;}}
   }
   }
 }
}
