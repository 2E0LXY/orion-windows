package uk.community.orion.dm;

import android.security.keystore.*;
import java.security.KeyStore;
import java.util.Base64;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** AES-GCM sealing of cookies and credentials with an Android Keystore key that never leaves the device. */
public final class Secrets implements Store.Codec {
 private static final String ALIAS = "orion_dm_secrets", PREFIX = "enc1:";

 private static SecretKey key() throws Exception {
  KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
  if (!ks.containsAlias(ALIAS)) {
   KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
   kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
   kg.generateKey();
  }
  return (SecretKey) ks.getKey(ALIAS, null);
 }

 @Override public String seal(String plain) {
  if (plain == null || plain.isEmpty()) return "";
  try {
   Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key());
   byte[] ct = c.doFinal(plain.getBytes(java.nio.charset.StandardCharsets.UTF_8));
   return PREFIX + Base64.getEncoder().encodeToString(c.getIV()) + ":" + Base64.getEncoder().encodeToString(ct);
  } catch (Exception e) { return ""; }   // never fall back to storing plaintext secrets
 }

 @Override public String open(String stored) {
  if (stored == null || stored.isEmpty()) return "";
  if (!stored.startsWith(PREFIX)) return "";
  try {
   String[] p = stored.substring(PREFIX.length()).split(":");
   Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
   c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.getDecoder().decode(p[0])));
   return new String(c.doFinal(Base64.getDecoder().decode(p[1])), java.nio.charset.StandardCharsets.UTF_8);
  } catch (Exception e) { return ""; }
 }
}
