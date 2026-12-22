package de.papernest.drive;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Verschluesselt kleine Geheimnisse (NAS-Passwort) mit einem Schluessel, der im Android-Keystore
 * liegt und das Geraet nicht verlassen kann. Gespeichert wird nur "v1:" + Base64(IV + Daten).
 */
final class Secret {

  private static final String ALIAS = "papernest-secret";
  private static final String PREFIX = "v1:";

  private Secret() {}

  private static SecretKey key() throws Exception {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    if (ks.containsAlias(ALIAS)) {
      return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
    }
    KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
    kg.init(
        new KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build());
    return kg.generateKey();
  }

  static String encrypt(String plain) {
    if (plain == null || plain.isEmpty()) return "";
    try {
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.ENCRYPT_MODE, key());
      byte[] iv = c.getIV();
      byte[] data = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
      byte[] all = new byte[iv.length + data.length];
      System.arraycopy(iv, 0, all, 0, iv.length);
      System.arraycopy(data, 0, all, iv.length, data.length);
      return PREFIX + Base64.encodeToString(all, Base64.NO_WRAP);
    } catch (Exception e) {
      throw new IllegalStateException("Passwort konnte nicht verschlüsselt werden", e);
    }
  }

  static String decrypt(String stored) {
    if (stored == null || !stored.startsWith(PREFIX)) return "";
    try {
      byte[] all = Base64.decode(stored.substring(PREFIX.length()), Base64.NO_WRAP);
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
      return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
    } catch (Exception e) {
      return ""; // Schluessel weg (z. B. nach Wiederherstellung): Passwort neu eingeben
    }
  }
}
