package uk.community.orion.bookmarks;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

/** Id helpers shared by bookmark storage and sync. No Android types. */
public final class Hashing {
 private Hashing(){}
 private static final SecureRandom RANDOM=new SecureRandom();
 /** First 24 hex characters of SHA-256(s): the record id scheme documented in SYNC-FORMAT.md. */
 public static String id24(String s){
  try{
   byte[] d=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
   StringBuilder b=new StringBuilder();for(int i=0;i<12;i++)b.append(String.format(Locale.ROOT,"%02x",d[i]));return b.toString();
  }catch(Exception e){return Integer.toHexString(s.hashCode());}
 }
 /** 24 random hex characters, the same shape as id24 so every record id looks alike. */
 public static String randomId(){
  byte[] d=new byte[12];RANDOM.nextBytes(d);StringBuilder b=new StringBuilder();
  for(byte x:d)b.append(String.format(Locale.ROOT,"%02x",x));return b.toString();
 }
}
