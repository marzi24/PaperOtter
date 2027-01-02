package de.papernest.drive;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Alle Einstellungen der App an einer Stelle. */
public final class Settings {

  public static final String HOUSEHOLD = "Haushalt";

  public static final String[] QUALITY_LABELS = {"Kompakt", "Ausgewogen", "Hoch"};
  /** Laengste Bildseite in Pixeln je Qualitaetsstufe (A4: ca. 150 / 200 / 300 dpi). */
  public static final int[] QUALITY_MAX_SIDE = {1754, 2339, 3508};
  /** JPEG-Qualitaet je Stufe. */
  public static final int[] QUALITY_JPEG = {60, 75, 85};

  /** Bildfilter (Reihenfolge = {@link ImageFilters}-Nummern; 0 und 1 wie bisher). */
  public static final String[] COLOR_LABELS = {
    "Farbe", "Graustufen", "Schwarzweiß (Dokument)", "Schatten entfernen (Farbe)", "Farbe kräftig"
  };

  private final SharedPreferences p;

  public Settings(Context ctx) {
    p = ctx.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
  }

  // ---------- Archiv (Profile, Kategorien, Dokumenttypen) ----------

  /**
   * Aktuelle Archiv-Konfiguration. Gibt es noch keine (App neu, Drive nicht verbunden), wird eine
   * wie im Original angelegt und lokal gespeichert. Beim Verbinden mit Drive wird eine dort
   * vorhandene Archiv.json uebernommen.
   */
  public synchronized ArchiveConfig archive() {
    String json = p.getString("archiveJson", "");
    if (!json.isEmpty()) {
      try {
        return ArchiveConfig.parse(json);
      } catch (ArchiveConfig.InvalidException ignored) {
        // kaputt: neu anlegen
      }
    }
    ArchiveConfig c = ArchiveConfig.fresh("Profil 1", "Profil 2");
    saveArchive(c);
    return c;
  }

  public synchronized void saveArchive(ArchiveConfig c) {
    p.edit().putString("archiveJson", c.toJson()).apply();
  }

  // Ziele fuer den Abgleich der Archiv.json: jedes hat eigene Basis, Aenderungs-Markierung und
  // Kopplung. "drive" nutzt die alten Schluessel (ohne Endung), damit nichts verloren geht.
  public static final String DRIVE = "drive";
  public static final String NAS = "nas";

  private static String key(String base, String target) {
    return DRIVE.equals(target) ? base : base + "." + target;
  }

  /** Eigene Aenderung (Editor, Profil umbenannt): wird beim naechsten Abgleich an alle Ziele geschrieben. */
  public synchronized void saveArchiveEdited(ArchiveConfig c) {
    p.edit()
        .putString("archiveJson", c.toJson())
        .putBoolean(key("archiveDirty", DRIVE), true)
        .putBoolean(key("archiveDirty", NAS), true)
        .apply();
  }

  /**
   * Stand nach einem Abgleich mit einem Ziel: lokal = Ziel = Basis fuer das naechste
   * Zusammenfuehren. Hat sich der lokale Stand dadurch geaendert, muss das andere Ziel ihn auch
   * bekommen (sonst wuerde er dort beim naechsten Abgleich wieder ueberschrieben).
   */
  public synchronized void markArchiveSynced(String target, ArchiveConfig c) {
    String json = c.toJson();
    SharedPreferences.Editor e = p.edit();
    ArchiveConfig before = null;
    try {
      String old = p.getString("archiveJson", "");
      if (!old.isEmpty()) before = ArchiveConfig.parse(old);
    } catch (ArchiveConfig.InvalidException ignored) {
      // dann gilt es als geaendert
    }
    if (before == null || !before.sameAs(c)) {
      String other = DRIVE.equals(target) ? NAS : DRIVE;
      e.putBoolean(key("archiveDirty", other), true);
    }
    e.putString("archiveJson", json)
        .putString(key("archiveBaseJson", target), json)
        .putBoolean(key("archiveDirty", target), false)
        .apply();
  }

  public synchronized void markArchiveSynced(ArchiveConfig c) {
    markArchiveSynced(DRIVE, c);
  }

  public synchronized boolean isArchiveDirty(String target) {
    return p.getBoolean(key("archiveDirty", target), false);
  }

  public synchronized boolean isArchiveDirty() {
    return isArchiveDirty(DRIVE);
  }

  /** Letzter gemeinsamer Stand mit dem Ziel (null = noch keiner). */
  public synchronized ArchiveConfig archiveBase(String target) {
    String json = p.getString(key("archiveBaseJson", target), "");
    if (json.isEmpty()) return null;
    try {
      return ArchiveConfig.parse(json);
    } catch (ArchiveConfig.InvalidException e) {
      return null;
    }
  }

  public synchronized ArchiveConfig archiveBase() {
    return archiveBase(DRIVE);
  }

  // ---------- "Immer so ablegen?" nach dem Speichern ----------

  /** Nach dem Speichern anbieten, eine Ablage-Regel anzulegen. */
  public boolean askRules() {
    return p.getBoolean("askRules", true);
  }

  public void setAskRules(boolean b) {
    p.edit().putBoolean("askRules", b).apply();
  }

  /** Fuer diesen Absender (normalisiert) wurde "Nein" gesagt: nicht mehr fragen. */
  public boolean isRuleDeclined(String senderKey) {
    return p.getStringSet("ruleDeclined", java.util.Collections.emptySet()).contains(senderKey);
  }

  public void declineRule(String senderKey) {
    if (senderKey == null || senderKey.isEmpty()) return;
    java.util.Set<String> set =
        new java.util.HashSet<>(p.getStringSet("ruleDeclined", java.util.Collections.emptySet()));
    set.add(senderKey);
    p.edit().putStringSet("ruleDeclined", set).apply();
  }

  public void clearDeclinedRules() {
    p.edit().remove("ruleDeclined").apply();
  }

  // ---------- Lernende Zuordnung (Regeln.json) ----------
  public synchronized SenderRules rules() {
    return SenderRules.parse(p.getString("rulesJson", ""));
  }

  public synchronized void saveRules(SenderRules r, boolean dirty) {
    p.edit().putString("rulesJson", r.toJson()).putBoolean("rulesDirty", dirty).apply();
  }

  public synchronized boolean areRulesDirty() {
    return p.getBoolean("rulesDirty", false);
  }

  /** UUID des mit dieser App gekoppelten Archivs im Ziel (leer = noch nicht gekoppelt). */
  public String pairedArchiveId(String target) {
    return p.getString(key("pairedArchiveId", target), "");
  }

  public void setPairedArchiveId(String target, String id) {
    p.edit().putString(key("pairedArchiveId", target), id).apply();
  }

  public String pairedArchiveId() {
    return pairedArchiveId(DRIVE);
  }

  public void setPairedArchiveId(String id) {
    setPairedArchiveId(DRIVE, id);
  }

  /** Profile in der Reihenfolge der Archiv.json. */
  public String[] profiles() {
    return archive().profileNames();
  }

  public String lastProfileId() {
    return p.getString("lastProfileId", "");
  }

  public void setLastProfileId(String id) {
    p.edit().putString("lastProfileId", id).apply();
  }

  // ---------- Scan ----------
  public int quality() {
    return p.getInt("quality", 1);
  }

  public void setQuality(int q) {
    p.edit().putInt("quality", q).apply();
  }

  public int colorMode() {
    return p.getInt("colorMode", 0);
  }

  public void setColorMode(int c) {
    p.edit().putInt("colorMode", c).apply();
  }

  /** Automatisch ausloesen: nie, jedes Blatt als Seite, jedes Blatt als eigenes Dokument. */
  public static final int AUTO_OFF = 0;

  public static final int AUTO_PAGES = 1;
  public static final int AUTO_DOCS = 2;
  public static final String[] AUTO_LABELS = {
    "Aus", "An – jedes Blatt ist eine Seite", "An – jedes Blatt ist ein eigenes Dokument"
  };

  public int autoCapture() {
    return Math.max(AUTO_OFF, Math.min(AUTO_DOCS, p.getInt("autoCapture", AUTO_OFF)));
  }

  public void setAutoCapture(int mode) {
    p.edit().putInt("autoCapture", mode).apply();
  }

  public static final int[] REMINDER_DAYS = {1, 3, 7};
  public static final String[] REMINDER_LABELS = {"1 Tag vorher", "3 Tage vorher", "1 Woche vorher"};

  /** So viele Tage vor einer Frist erinnern (zusaetzlich am Tag selbst). */
  public int reminderDays() {
    return p.getInt("reminderDays", 3);
  }

  public void setReminderDays(int d) {
    p.edit().putInt("reminderDays", d).apply();
  }

  public static final String[] OCR_LABELS = {"Schnell", "Genau (langsamer, bessere Erkennung)"};

  /** Texterkennung mit den genauen Sprachdaten (tessdata_best). */
  public boolean ocrAccurate() {
    return p.getBoolean("ocrAccurate", false);
  }

  public void setOcrAccurate(boolean b) {
    p.edit().putBoolean("ocrAccurate", b).apply();
  }

  public boolean ocrEnabled() {
    return p.getBoolean("ocr", true);
  }

  public void setOcrEnabled(boolean b) {
    p.edit().putBoolean("ocr", b).apply();
  }

  // ---------- Sicherheit und Aufraeumen ----------
  public boolean appLock() {
    return p.getBoolean("appLock", false);
  }

  public void setAppLock(boolean b) {
    p.edit().putBoolean("appLock", b).apply();
  }

  /** Lokale PDFs so viele Tage nach dem Upload loeschen (0 = nie). */
  public int cleanupDays() {
    return p.getInt("cleanupDays", 0);
  }

  public void setCleanupDays(int d) {
    p.edit().putInt("cleanupDays", d).apply();
  }

  // ---------- Uebertragung ----------
  public boolean keepLocal() {
    return p.getBoolean("keepLocal", true);
  }

  public void setKeepLocal(boolean b) {
    p.edit().putBoolean("keepLocal", b).apply();
  }

  public boolean wifiOnly() {
    return p.getBoolean("wifiOnly", false);
  }

  public void setWifiOnly(boolean b) {
    p.edit().putBoolean("wifiOnly", b).apply();
  }

  /** Ordner je Profil anlegen (wie auf dem NAS). Aus: Kategorien direkt im Zielordner. */
  public boolean profileFolders() {
    return p.getBoolean("profileFolders", true);
  }

  public void setProfileFolders(boolean b) {
    p.edit().putBoolean("profileFolders", b).apply();
  }

  public boolean yearFolders() {
    return p.getBoolean("yearFolders", false);
  }

  public void setYearFolders(boolean b) {
    p.edit().putBoolean("yearFolders", b).apply();
  }

  public boolean autoUpload() {
    return p.getBoolean("autoUpload", true);
  }

  public void setAutoUpload(boolean b) {
    p.edit().putBoolean("autoUpload", b).apply();
  }

  // ---------- Speicherort ----------
  public static final int STORE_DRIVE = 0;
  public static final int STORE_NAS = 1;
  public static final int STORE_BOTH = 2;
  public static final String[] STORE_LABELS = {"Google Drive", "NAS (SMB)", "Google Drive und NAS"};

  public int storageMode() {
    return p.getInt("storageMode", STORE_DRIVE);
  }

  public void setStorageMode(int m) {
    p.edit().putInt("storageMode", m).apply();
  }

  public boolean useDrive() {
    return storageMode() != STORE_NAS;
  }

  public boolean useNas() {
    return storageMode() != STORE_DRIVE;
  }

  /** Kurzname der aktiven Ziele fuer Texte, z. B. "Google Drive und NAS". */
  public String targetName() {
    return STORE_LABELS[Math.max(0, Math.min(2, storageMode()))].replace(" (SMB)", "");
  }

  // ---------- NAS (SMB) ----------
  public String nasHost() {
    return p.getString("nasHost", "");
  }

  /** Freigabe mit optionalem Unterordner, z. B. "Dokumente" oder "home/Scans". */
  public String nasShare() {
    return p.getString("nasShare", "");
  }

  public String nasUser() {
    return p.getString("nasUser", "");
  }

  /** Passwort, verschluesselt mit einem Schluessel aus dem Android-Keystore. */
  public String nasPassword() {
    return Secret.decrypt(p.getString("nasPassword", ""));
  }

  public boolean nasConfigured() {
    return !nasHost().isEmpty() && !nasShare().isEmpty();
  }

  public void setNas(String host, String share, String user, String password) {
    boolean changed = !host.equals(nasHost()) || !share.equals(nasShare());
    SharedPreferences.Editor e =
        p.edit()
            .putString("nasHost", host)
            .putString("nasShare", share)
            .putString("nasUser", user)
            .putString("nasPassword", Secret.encrypt(password));
    if (changed) e.remove(key("pairedArchiveId", NAS)).remove(key("archiveBaseJson", NAS));
    e.apply();
  }

  /** Zeitlimit fuer NAS-Antworten in Sekunden. */
  public int nasTimeout() {
    return p.getInt("nasTimeout", 15);
  }

  /** Zuletzt verwendeter Ordnername je UUID auf dem NAS (zum Nachziehen von Umbenennungen). */
  public String nasFolderName(String uuid) {
    return Store.parseObject(p.getString("nasFolderNames", "")).optString(uuid, "");
  }

  public void setNasFolderName(String uuid, String name) {
    JSONObject o = Store.parseObject(p.getString("nasFolderNames", ""));
    try {
      o.put(uuid, name);
    } catch (Exception ignored) {
      // nicht kritisch
    }
    p.edit().putString("nasFolderNames", o.toString()).apply();
  }

  /** Letzter NAS-Fehler (leer = keiner). */
  public String lastNasError() {
    return p.getString("lastNasError", "");
  }

  public void setLastNasError(String msg) {
    p.edit().putString("lastNasError", msg == null ? "" : msg).apply();
  }

  // ---------- Google Drive ----------
  /** Letzter Anmeldefehler (leer = keiner), damit er sichtbar bleibt. */
  public String lastAuthError() {
    return p.getString("lastAuthError", "");
  }

  public void setLastAuthError(String msg) {
    p.edit().putString("lastAuthError", msg == null ? "" : msg).apply();
  }

  public boolean driveConnected() {
    return p.getBoolean("driveConnected", false);
  }

  public String driveEmail() {
    return p.getString("driveEmail", "");
  }

  public void setDriveAccount(boolean connected, String email) {
    p.edit().putBoolean("driveConnected", connected).putString("driveEmail", email).apply();
    if (!connected) clearFolderCache();
  }

  /** Zielordner in Drive. Leer = Ordner "PaperOtter" im Hauptverzeichnis (wird angelegt). */
  public String rootFolderId() {
    return p.getString("rootFolderId", "");
  }

  public String rootFolderName() {
    return p.getString("rootFolderName", "Meine Ablage / PaperOtter");
  }

  public void setRootFolder(String id, String name) {
    p.edit().putString("rootFolderId", id).putString("rootFolderName", name).apply();
    clearFolderCache();
  }

  public String cachedFolderId(String path) {
    return Store.parseObject(p.getString("folderCache", "")).optString(path, "");
  }

  public void cacheFolderId(String path, String id) {
    JSONObject o = Store.parseObject(p.getString("folderCache", ""));
    try {
      o.put(path, id);
    } catch (Exception ignored) {
      // nicht kritisch
    }
    p.edit().putString("folderCache", o.toString()).apply();
  }

  public void clearFolderCache() {
    p.edit().remove("folderCache").apply();
  }

  // ---------- Gemerkte Betreffs ----------
  public List<String> rememberedSubjects() {
    List<String> out = new ArrayList<>();
    try {
      JSONArray a = new JSONArray(p.getString("subjects", "[]"));
      for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
    } catch (Exception ignored) {
      // leer
    }
    return out;
  }

  public void rememberSubject(String s) {
    String t = s == null ? "" : s.trim();
    if (t.isEmpty()) return;
    List<String> list = rememberedSubjects();
    list.remove(t);
    list.add(0, t);
    while (list.size() > 100) list.remove(list.size() - 1);
    p.edit().putString("subjects", new JSONArray(list).toString()).apply();
  }

  public void clearSubjects() {
    p.edit().remove("subjects").apply();
  }

  /** Gelernte Daten, die nie Dokumentdatum sind (z. B. ein Geburtsdatum, das oft im Text steht). */
  public java.util.Set<java.time.LocalDate> ignoredDates() {
    java.util.Set<java.time.LocalDate> out = new java.util.LinkedHashSet<>();
    try {
      JSONArray a = new JSONArray(p.getString("ignoredDates", "[]"));
      for (int i = 0; i < a.length(); i++) out.add(java.time.LocalDate.parse(a.getString(i)));
    } catch (Exception ignored) {
      // leer
    }
    return out;
  }

  public void addIgnoredDate(java.time.LocalDate d) {
    if (d == null) return;
    List<String> list = new ArrayList<>();
    for (java.time.LocalDate x : ignoredDates()) list.add(x.toString());
    list.remove(d.toString());
    list.add(0, d.toString());
    while (list.size() > 20) list.remove(list.size() - 1);
    p.edit().putString("ignoredDates", new JSONArray(list).toString()).apply();
  }

  public void clearIgnoredDates() {
    p.edit().remove("ignoredDates").apply();
  }
}
