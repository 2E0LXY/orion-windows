package uk.community.orion.sync;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** DriveStore over the Drive v3 REST API, limited to the hidden appDataFolder (scope drive.appdata). */
public final class GoogleDriveStore implements DriveStore {
 public interface Token { String get() throws IOException; default void invalidate(String bad) {} }
 private interface Op<T> { T run() throws IOException; }
 private <T> T retry(Op<T> op) throws IOException { try { return op.run(); } catch (AuthExpired e) { token.invalidate(lastToken); return op.run(); } }
 private volatile String lastToken;
 public static final class AuthExpired extends IOException { AuthExpired(){super("Google sign-in expired");} }
 private static final String API="https://www.googleapis.com/drive/v3/files",UPLOAD="https://www.googleapis.com/upload/drive/v3/files";
 private final Token token;
 public GoogleDriveStore(Token token){this.token=token;}

 private HttpURLConnection open(String url,String method)throws IOException{
  HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
  c.setRequestMethod("PATCH".equals(method)?"POST":method);
  if("PATCH".equals(method))c.setRequestProperty("X-HTTP-Method-Override","PATCH");
  c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setInstanceFollowRedirects(true);
  String t=token.get();lastToken=t;c.setRequestProperty("Authorization","Bearer "+t);
  return c;
 }
 private static byte[] body(HttpURLConnection c,int limit)throws IOException{
  int code=c.getResponseCode();
  if(code==401)throw new AuthExpired();
  InputStream in=code>=400?c.getErrorStream():c.getInputStream();
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  if(in!=null)try(InputStream s=in){byte[] b=new byte[16384];int n;while((n=s.read(b))!=-1){out.write(b,0,n);if(out.size()>limit)throw new IOException("Drive response too large");}}
  if(code>=400){String msg=out.toString("UTF-8");throw new IOException("Drive "+code+": "+(msg.length()>200?msg.substring(0,200):msg));}
  return out.toByteArray();
 }
 @Override public List<FileInfo> list()throws IOException{return retry(this::listOnce);}
 private List<FileInfo> listOnce()throws IOException{
  List<FileInfo> out=new ArrayList<>();String page=null;
  do{
   String url=API+"?spaces=appDataFolder&pageSize=1000&fields="+URLEncoder.encode("nextPageToken,files(id,name,createdTime)","UTF-8")+(page==null?"":"&pageToken="+URLEncoder.encode(page,"UTF-8"));
   HttpURLConnection c=open(url,"GET");
   try{
    JSONObject o=new JSONObject(new String(body(c,4<<20),StandardCharsets.UTF_8));
    JSONArray files=o.optJSONArray("files");
    if(files!=null)for(int i=0;i<files.length();i++){JSONObject f=files.getJSONObject(i);
     long created=0;try{created=java.time.Instant.parse(f.optString("createdTime","1970-01-01T00:00:00Z")).toEpochMilli();}catch(Exception ignored){}
     out.add(new FileInfo(f.getString("id"),f.getString("name"),created));}
    page=o.optString("nextPageToken",null);if(page!=null&&page.isEmpty())page=null;
   }catch(IOException e){throw e;}catch(Exception e){throw new IOException("Bad Drive list",e);}finally{c.disconnect();}
  }while(page!=null&&out.size()<10000);
  return out;
 }
 @Override public byte[] read(String id)throws IOException{return retry(()->readOnce(id));}
 private byte[] readOnce(String id)throws IOException{
  HttpURLConnection c=open(API+"/"+URLEncoder.encode(id,"UTF-8")+"?alt=media","GET");
  try{return body(c,SyncEngine.MAX_FILE+1);}finally{c.disconnect();}
 }
 @Override public String write(String name,byte[] data,String existingId)throws IOException{return retry(()->writeOnce(name,data,existingId));}
 private String writeOnce(String name,byte[] data,String existingId)throws IOException{
  if(existingId!=null){
   HttpURLConnection c=open(UPLOAD+"/"+URLEncoder.encode(existingId,"UTF-8")+"?uploadType=media&fields=id","PATCH");
   try{c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(data.length);
    try(OutputStream o=c.getOutputStream()){o.write(data);}
    return new JSONObject(new String(body(c,1<<16),StandardCharsets.UTF_8)).getString("id");
   }catch(IOException e){throw e;}catch(Exception e){throw new IOException(e);}finally{c.disconnect();}
  }
  String boundary="orion"+UUID.randomUUID().toString().replace("-","");
  JSONObject meta=new JSONObject();
  try{meta.put("name",name);meta.put("parents",new JSONArray().put("appDataFolder"));}catch(Exception e){throw new IOException(e);}
  ByteArrayOutputStream b=new ByteArrayOutputStream();
  b.write(("--"+boundary+"\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"+meta+"\r\n--"+boundary+"\r\nContent-Type: application/json\r\n\r\n").getBytes(StandardCharsets.UTF_8));
  b.write(data);b.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
  byte[] all=b.toByteArray();
  HttpURLConnection c=open(UPLOAD+"?uploadType=multipart&fields=id","POST");
  try{c.setDoOutput(true);c.setRequestProperty("Content-Type","multipart/related; boundary="+boundary);c.setFixedLengthStreamingMode(all.length);
   try(OutputStream o=c.getOutputStream()){o.write(all);}
   return new JSONObject(new String(body(c,1<<16),StandardCharsets.UTF_8)).getString("id");
  }catch(IOException e){throw e;}catch(Exception e){throw new IOException(e);}finally{c.disconnect();}
 }
 @Override public void delete(String id)throws IOException{retry(()->{deleteOnce(id);return null;});}
 private void deleteOnce(String id)throws IOException{
  HttpURLConnection c=open(API+"/"+URLEncoder.encode(id,"UTF-8"),"DELETE");
  try{int code=c.getResponseCode();if(code==401)throw new AuthExpired();if(code>=400&&code!=404)throw new IOException("Drive delete "+code);}finally{c.disconnect();}
 }
}
