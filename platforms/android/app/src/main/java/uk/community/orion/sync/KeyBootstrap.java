package uk.community.orion.sync;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.security.GeneralSecurityException;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.json.JSONObject;

/** Finds or creates the account data key in the user's own Drive. Concurrent first-run devices converge on the oldest key file. */
public final class KeyBootstrap {
 static final String NAME="orion-key.json";
 private KeyBootstrap(){}
 static DriveStore.FileInfo oldest(DriveStore s)throws IOException{
  DriveStore.FileInfo best=null;
  for(DriveStore.FileInfo f:s.list()){
   if(!NAME.equals(f.name))continue;
   if(best==null||f.created<best.created||(f.created==best.created&&f.id.compareTo(best.id)<0))best=f;
  }
  return best;
 }
 public static byte[] ensureKey(DriveStore s)throws IOException{
  DriveStore.FileInfo found=oldest(s);
  if(found==null){
   JSONObject o=new JSONObject();
   try{o.put("v",1);o.put("key",Base64.getEncoder().encodeToString(SyncCrypto.newKey()));}catch(Exception e){throw new IOException(e);}
   String mine=s.write(NAME,o.toString().getBytes(StandardCharsets.UTF_8),null);
   found=oldest(s);
   if(found==null)throw new IOException("key file vanished");
   if(!found.id.equals(mine))s.delete(mine); // another device won the race; adopt its key, drop ours (never used)
  }
  try{
   JSONObject o=new JSONObject(new String(s.read(found.id),StandardCharsets.UTF_8));
   byte[] key=Base64.getDecoder().decode(o.getString("key"));
   if(o.getInt("v")!=1||key.length!=32)throw new IOException("unsupported key file");
   return key;
  }catch(IOException e){throw e;}catch(Exception e){throw new IOException("invalid key file",e);}
 }

 public static final int ITERATIONS=310000;
 /** Thrown when the passphrase does not unlock the account key. */
 public static final class WrongPassphrase extends IOException{WrongPassphrase(){super("Wrong sync passphrase");}}
 static byte[] kek(char[] passphrase,byte[] salt,int iter)throws GeneralSecurityException{
  PBEKeySpec spec=new PBEKeySpec(passphrase,salt,iter,256);
  try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}finally{spec.clearPassword();}
 }
 /**
  * Passphrase-protected account key (v2). The data key never reaches Drive in the clear:
  * orion-key.json holds {v:2,salt,iter,wrapped} where wrapped = AES-GCM(PBKDF2(passphrase), aad "orion-key", key).
  * Concurrent first runs converge on the oldest file. A legacy v1 file is upgraded in place.
  */
 public static byte[] ensureKey(DriveStore s,char[] passphrase)throws IOException{
  if(passphrase==null||passphrase.length<8)throw new IOException("Sync passphrase must be at least 8 characters");
  DriveStore.FileInfo found=oldest(s);
  try{
   if(found==null){
    byte[] key=SyncCrypto.newKey(),salt=SyncCrypto.newKey();
    String mine=s.write(NAME,wrap(key,salt,ITERATIONS,passphrase),null);
    found=oldest(s);
    if(found==null)throw new IOException("key file vanished");
    if(found.id.equals(mine))return key;
    s.delete(mine);
   }
   JSONObject o=new JSONObject(new String(s.read(found.id),StandardCharsets.UTF_8));
   int v=o.getInt("v");
   if(v==1){byte[] key=Base64.getDecoder().decode(o.getString("key"));if(key.length!=32)throw new IOException("invalid key file");s.write(NAME,wrap(key,SyncCrypto.newKey(),ITERATIONS,passphrase),found.id);return key;}
   if(v!=2)throw new IOException("unsupported key file");
   int iter=o.getInt("iter");if(iter<100000||iter>5000000)throw new IOException("invalid key file");
   byte[] salt=Base64.getDecoder().decode(o.getString("salt"));
   try{byte[] key=SyncCrypto.open(kek(passphrase,salt,iter),"orion-key",o.getString("wrapped"));if(key.length!=32)throw new IOException("invalid key file");return key;}
   catch(GeneralSecurityException e){throw new WrongPassphrase();}
  }catch(IOException e){throw e;}catch(Exception e){throw new IOException("invalid key file",e);}
 }
 static byte[] wrap(byte[] key,byte[] salt,int iter,char[] passphrase)throws Exception{
  JSONObject o=new JSONObject();o.put("v",2);o.put("iter",iter);o.put("salt",Base64.getEncoder().encodeToString(salt));
  o.put("wrapped",SyncCrypto.seal(kek(passphrase,salt,iter),"orion-key",key));
  return o.toString().getBytes(StandardCharsets.UTF_8);
 }
}
