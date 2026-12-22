package de.papernest.drive;

import android.content.Context;

/**
 * Abgleich von Archiv.json und Regeln.json mit einem Speicherziel (Google Drive oder NAS).
 *
 * <p>Jedes Ziel hat eine eigene Kopie in .papernest/Konfiguration. Die App fuehrt eigene
 * Aenderungen mit Aenderungen von anderswo zusammen (3-Wege-Vergleich ueber die UUIDs, siehe
 * {@link ArchiveConfig#merge}), statt sie zu ueberschreiben.
 */
public final class ConfigSync {

  /** Lesen und Schreiben einer Datei im Konfigurationsordner des Ziels. */
  public interface Files {
    /** Inhalt der Datei oder null, wenn es sie nicht gibt. */
    String read(String name) throws Exception;

    /** Datei anlegen oder ersetzen. */
    void write(String name, String content) throws Exception;
  }

  /** Im Ziel liegt ein anderes Archiv als das gekoppelte. */
  public static final class MismatchException extends Exception {
    MismatchException(String msg) {
      super(msg);
    }
  }

  private ConfigSync() {}

  static String targetName(String target) {
    return Settings.NAS.equals(target) ? "auf dem NAS" : "in Google Drive";
  }

  /**
   * Archiv.json abgleichen. Danach gilt der abgeglichene Stand auch lokal.
   *
   * @return die gueltige Konfiguration
   */
  public static ArchiveConfig syncConfig(Context ctx, Settings s, String target, Files f)
      throws Exception {
    String text = f.read("Archiv.json");
    ArchiveConfig local = s.archive();
    String paired = s.pairedArchiveId(target);
    String where = targetName(target);
    if (text != null) {
      ArchiveConfig remote = ArchiveConfig.parse(text);
      if (!paired.isEmpty() && !paired.equals(remote.id)) {
        throw new MismatchException(
            "Das Archiv " + where + " ist ein anderes als das gekoppelte.");
      }
      if (paired.isEmpty() && !remote.id.equals(local.id) && otherTargetUses(s, target, local.id)) {
        // Beide Ziele aktiv: das andere nutzt schon das lokale Archiv, also nicht einfach wechseln
        throw new MismatchException(
            "Das Archiv "
                + where
                + " ist ein anderes als "
                + targetName(other(target))
                + ". Einstellungen → „Archiv "
                + where
                + " ersetzen“ übernimmt dort deine Kategorien (die alte Archiv.json wird gesichert).");
      }
      ArchiveConfig result = remote;
      if (s.isArchiveDirty(target) && local.id.equals(remote.id)) {
        ArchiveConfig base = s.archiveBase(target);
        if (base == null || !base.id.equals(remote.id)) base = remote;
        ArchiveConfig merged =
            remote.sameAs(base) ? local : ArchiveConfig.merge(base, local, remote);
        try {
          merged.validate();
          result = merged;
          if (!merged.sameAs(remote)) {
            f.write("Archiv.json", merged.toJson());
            AppLog.i(
                ctx,
                remote.sameAs(base)
                    ? "Archiv.json " + where + " aktualisiert"
                    : "Archiv.json " + where + " mit Änderungen von anderswo zusammengeführt");
          }
        } catch (ArchiveConfig.InvalidException e) {
          AppLog.e(ctx, "Zusammenführen ergab ungültiges Archiv, Stand " + where + " übernommen", e);
        }
      }
      s.markArchiveSynced(target, result);
      s.setPairedArchiveId(target, result.id);
      return result;
    }
    // Noch kein Archiv im Ziel: die lokale Konfiguration wird zum Archiv
    if (!paired.isEmpty() && !paired.equals(local.id)) {
      throw new MismatchException("Das Archiv " + where + " ist ein anderes als das gekoppelte.");
    }
    f.write("Archiv.json", local.toJson());
    s.markArchiveSynced(target, local);
    s.setPairedArchiveId(target, local.id);
    AppLog.i(ctx, "Archiv.json " + where + " angelegt, Archiv " + local.id);
    return local;
  }

  /**
   * Archiv.json im Ziel durch die lokale ersetzen (z. B. altes NAS-Archiv, wenn Drive und NAS
   * genutzt werden). Die alte Datei bleibt als Archiv.json.alt-&lt;Datum&gt; erhalten.
   */
  public static void replaceRemote(Context ctx, Settings s, String target, Files f)
      throws Exception {
    String old = f.read("Archiv.json");
    if (old != null) {
      String stamp = java.time.LocalDate.now().toString();
      f.write("Archiv.json.alt-" + stamp, old);
    }
    ArchiveConfig local = s.archive();
    f.write("Archiv.json", local.toJson());
    s.markArchiveSynced(target, local);
    s.setPairedArchiveId(target, local.id);
    AppLog.i(ctx, "Archiv.json " + targetName(target) + " ersetzt durch Archiv " + local.id);
  }

  /** Regeln.json (lernende Zuordnung) abgleichen: je Absender gilt die neuere Zuordnung. */
  public static void syncRules(Settings s, Files f) throws Exception {
    String text = f.read("Regeln.json");
    SenderRules local = s.rules();
    SenderRules remote = text != null ? SenderRules.parse(text) : new SenderRules();
    SenderRules merged = SenderRules.merge(remote, local);
    if (text == null) {
      if (merged.size() > 0 || !merged.allKinds().isEmpty()) f.write("Regeln.json", merged.toJson());
    } else if (!merged.sameAs(remote)) {
      f.write("Regeln.json", merged.toJson());
    }
    s.saveRules(merged, false);
  }

  private static String other(String target) {
    return Settings.NAS.equals(target) ? Settings.DRIVE : Settings.NAS;
  }

  private static boolean otherTargetUses(Settings s, String target, String archiveId) {
    String o = other(target);
    boolean active = Settings.NAS.equals(o) ? s.useNas() : s.useDrive();
    return active && archiveId.equals(s.pairedArchiveId(o));
  }
}
