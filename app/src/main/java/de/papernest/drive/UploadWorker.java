package de.papernest.drive;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Legt wartende Dokumente in Google Drive und/oder auf dem NAS ab (je nach Speicherort). Laeuft im Hintergrund ueber WorkManager:
 * startet, sobald Internet da ist (mobil oder WLAN, je nach Einstellung), und versucht es bei
 * Netzproblemen spaeter automatisch erneut.
 */
public class UploadWorker extends Worker {

  public static final String UNIQUE_NAME = "papernest-upload";

  public UploadWorker(@NonNull Context context, @NonNull WorkerParameters params) {
    super(context, params);
  }

  /** Upload anstossen. Laeuft schon einer oder wartet einer, bleibt es dabei. */
  public static void enqueue(Context ctx) {
    WorkManager.getInstance(ctx)
        .enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.KEEP, buildRequest(ctx));
  }

  /**
   * Sofort neu starten (z. B. Knopf "Jetzt übertragen"), auch wenn ein wartender Versuch mit
   * Verzoegerung geplant ist. Ein laufender Upload wird nicht abgebrochen. Nicht im UI-Thread.
   *
   * @return false, wenn gerade schon uebertragen wird
   */
  public static boolean startNow(Context ctx) {
    try {
      List<WorkInfo> infos = WorkManager.getInstance(ctx).getWorkInfosForUniqueWork(UNIQUE_NAME).get();
      for (WorkInfo wi : infos) {
        if (wi.getState() == WorkInfo.State.RUNNING) return false;
      }
    } catch (Exception ignored) {
      // dann einfach neu planen
    }
    WorkManager.getInstance(ctx)
        .enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, buildRequest(ctx));
    return true;
  }

  private static OneTimeWorkRequest buildRequest(Context ctx) {
    Settings s = new Settings(ctx);
    Constraints c =
        new Constraints.Builder()
            .setRequiredNetworkType(s.wifiOnly() ? NetworkType.UNMETERED : NetworkType.CONNECTED)
            .build();
    return new OneTimeWorkRequest.Builder(UploadWorker.class)
        .setConstraints(c)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .build();
  }

  public static void cancel(Context ctx) {
    WorkManager.getInstance(ctx).cancelUniqueWork(UNIQUE_NAME);
    Store.resetStuckUploads(ctx);
  }

  // Zustand eines Durchlaufs
  private DriveArchive drive;
  private String driveWait;
  private String token;
  private boolean tokenRefreshed;
  private NasArchive nasArchive;
  private String nasWait;
  private boolean retryLater;

  @NonNull
  @Override
  public Result doWork() {
    Context ctx = getApplicationContext();
    Settings s = new Settings(ctx);
    // Es laeuft immer nur ein Upload: alte "wird übertragen"-Markierungen sind veraltet
    Store.resetStuckUploads(ctx);

    List<DocRecord> todo = new ArrayList<>();
    List<DocRecord> metaTodo = new ArrayList<>();
    List<DocRecord> sourceTodo = new ArrayList<>();
    boolean driveOn = s.useDrive();
    boolean nasOn = s.useNas();
    for (DocRecord d : Store.all(ctx)) {
      // Steht auf "wartet", liegt aber schon ueberall, wo es hin soll (z. B. nach einem
      // Abbruch kurz vor dem Abschluss): einfach als erledigt markieren. Sonst bliebe es
      // ewig auf "wartet", weil es nichts mehr hochzuladen gibt. Mit Google Drive wird erst
      // unten geprueft, ob die Datei dort wirklich noch liegt (nicht im Papierkorb/geloescht).
      if (!driveOn
          && !d.isUploaded()
          && !DocRecord.HOLD.equals(d.status)
          && (!d.driveFileId.isEmpty() || !d.nasPath.isEmpty())
          && (!driveOn || !d.driveFileId.isEmpty())
          && (!nasOn || !d.nasPath.isEmpty())) {
        AppLog.i(ctx, "Liegt schon in der Ablage, Status korrigiert: " + d.fileName);
        finish(ctx, s, d);
      }
      if (!d.isUploaded()) todo.add(d);
      else if (d.metaDirty) metaTodo.add(d);
      if (d.isUploaded() && !d.sourceDriveId.isEmpty()) sourceTodo.add(d);
    }
    if (todo.isEmpty() && metaTodo.isEmpty() && sourceTodo.isEmpty()) return Result.success();
    // aelteste zuerst
    todo.sort((a, b) -> Long.compare(a.created, b.created));

    boolean useDrive = s.useDrive();
    boolean useNas = s.useNas();
    boolean needDrive = false;
    boolean needNas = false;
    for (DocRecord d : todo) {
      // auch mit Drive-ID: dann wird geprueft, ob die Datei noch da ist
      if (useDrive) needDrive = true;
      if (useNas && d.nasPath.isEmpty()) needNas = true;
    }
    for (DocRecord d : metaTodo) {
      if (useDrive && !d.driveFileId.isEmpty()) needDrive = true;
      if (useNas && !d.nasPath.isEmpty()) needNas = true;
    }
    if (useDrive && !sourceTodo.isEmpty()) needDrive = true;
    if (needDrive) openDrive(ctx, s, todo.size());
    if (needNas) openNas(ctx, s);
    if (drive == null && nasArchive == null) {
      String msg = join(driveWait, nasWait);
      markAll(ctx, todo, DocRecord.WAITING, msg);
      return retryLater ? Result.retry() : Result.success();
    }

    int failed = 0;
    String lastFailed = "";
    try {
      for (DocRecord t : todo) {
        if (isStopped()) {
          Store.resetStuckUploads(ctx);
          return Result.retry();
        }
        DocRecord d = Store.get(ctx, t.id);
        if (d == null || d.isUploaded()) continue; // inzwischen geloescht oder fertig
        if (DocRecord.HOLD.equals(d.status)) continue; // wird gerade zusammengefuegt/getrennt
        // Gleiche Datei liegt schon in Drive: wartet auf die Entscheidung in der App
        if (DocRecord.ERROR.equals(d.status) && !d.duplicateOf.isEmpty()) continue;
        File pdf = new File(d.localPath);
        if (useDrive && !d.driveFileId.isEmpty()) {
          // Liegt die schon hochgeladene Datei noch in Drive? Sonst neu ablegen.
          if (drive == null) {
            mark(ctx, d, DocRecord.WAITING, driveWait);
            continue;
          }
          try {
            String st = drive.api().fileState(d.driveFileId);
            if (!DriveApi.STATE_OK.equals(st)) {
              AppLog.i(
                  ctx,
                  "Datei in Drive " + (DriveApi.STATE_TRASHED.equals(st) ? "im Papierkorb" : "gelöscht")
                      + ", wird neu abgelegt: " + d.fileName);
              d.driveFileId = "";
              d.driveMissing = "";
              Store.put(ctx, d);
            } else if (!d.driveMissing.isEmpty()) {
              d.driveMissing = "";
              Store.put(ctx, d);
            }
          } catch (Exception e) {
            AppLog.e(ctx, "Drive-Datei nicht geprüft: " + d.fileName, e);
            mark(ctx, d, DocRecord.WAITING, "Google Drive nicht erreichbar, neuer Versuch folgt");
            retryLater = true;
            continue;
          }
          if (!d.driveFileId.isEmpty() && (!useNas || !d.nasPath.isEmpty())) {
            AppLog.i(ctx, "Liegt schon in der Ablage, Status korrigiert: " + d.fileName);
            finish(ctx, s, d);
            continue;
          }
        }
        boolean wantDrive = useDrive && d.driveFileId.isEmpty();
        boolean wantNas = useNas && d.nasPath.isEmpty();
        if (!wantDrive && !wantNas) {
          finish(ctx, s, d);
          continue;
        }
        if (!pdf.exists()) {
          mark(ctx, d, DocRecord.ERROR, "Lokale PDF fehlt");
          continue;
        }
        mark(ctx, d, DocRecord.UPLOADING, "");
        List<String> waits = new ArrayList<>();
        String error = null;

        if (wantDrive) {
          if (drive == null) {
            waits.add(driveWait);
          } else {
            try {
              uploadDrive(ctx, s, d, pdf);
              d.duplicateOf = "";
              Store.put(ctx, d);
              trashSource(ctx, d);
            } catch (DriveArchive.DuplicateException e) {
              // Gleiche Datei liegt schon dort: nicht doppelt ablegen, Nutzer entscheidet
              AppLog.i(ctx, "Upload angehalten, " + e.getMessage() + ": " + d.fileName);
              d.duplicateOf = e.fileId;
              error = e.getMessage();
            } catch (DriveApi.HttpException e) {
              if (e.code == 404) {
                // Zielordner wurde in Drive geloescht: Ordner neu suchen/anlegen
                s.clearFolderCache();
                waits.add("Drive-Ordner wird neu angelegt");
                retryLater = true;
              } else if (e.code == 401 || e.code == 403 || e.code == 429 || e.code >= 500) {
                waits.add("Google meldet: " + e.getMessage());
                AppLog.e(ctx, "Upload verschoben: " + d.fileName, e);
                retryLater = true;
              } else {
                error = e.getMessage();
                AppLog.e(ctx, "Upload fehlgeschlagen: " + d.fileName, e);
              }
            } catch (java.io.IOException e) {
              // Netz weg o. ae.: fuer den Rest dieses Durchlaufs kein Drive mehr
              AppLog.e(ctx, "Netzwerkfehler beim Drive-Upload", e);
              driveWait = "Keine Verbindung zu Google Drive, neuer Versuch folgt";
              waits.add(driveWait);
              drive = null;
              retryLater = true;
            } catch (Exception e) {
              error = e.getMessage() != null ? e.getMessage() : e.toString();
              AppLog.e(ctx, "Upload fehlgeschlagen: " + d.fileName, e);
            }
          }
        }

        if (wantNas && error == null) {
          if (nasArchive == null) {
            waits.add(nasWait);
          } else {
            try {
              nasArchive.upload(d, pdf);
              Store.put(ctx, d);
            } catch (java.io.IOException e) {
              String msg = Nas.explain(e);
              AppLog.e(ctx, "NAS-Upload verschoben: " + d.fileName, e);
              s.setLastNasError(msg);
              nasWait = "NAS: " + msg;
              waits.add(nasWait);
              nasArchive.close();
              nasArchive = null;
              retryLater = true;
            } catch (Exception e) {
              error = "NAS: " + (e.getMessage() != null ? e.getMessage() : e.toString());
              AppLog.e(ctx, "NAS-Upload fehlgeschlagen: " + d.fileName, e);
            }
          }
        }

        if (error != null) {
          mark(ctx, d, DocRecord.ERROR, error);
          failed++;
          lastFailed = d.fileName;
        } else if ((!useDrive || !d.driveFileId.isEmpty()) && (!useNas || !d.nasPath.isEmpty())) {
          finish(ctx, s, d);
        } else {
          String done = "";
          if (useDrive && useNas) {
            if (!d.driveFileId.isEmpty()) done = "In Drive";
            if (!d.nasPath.isEmpty()) done = "Auf dem NAS";
          }
          mark(ctx, d, DocRecord.WAITING, join(done, join(waits.toArray(new String[0]))));
        }
      }
      // Geaenderte Fristen/Stand/Steuer abgelegter Dokumente in deren Metadaten nachziehen;
      // nach "Angaben bearbeiten" (relocate) auch verschieben und umbenennen
      for (DocRecord t : metaTodo) {
        DocRecord d = Store.get(ctx, t.id);
        if (d == null || !d.metaDirty) continue;
        boolean ok = true;
        if (useDrive && !d.driveFileId.isEmpty()) {
          try {
            if (drive == null) ok = false;
            else if (d.relocate) drive.relocate(d);
            else drive.patchMetadata(d);
          } catch (Exception e) {
            ok = false;
            AppLog.e(ctx, "Metadaten in Drive nicht aktualisiert: " + d.fileName, e);
          }
        }
        if (useNas && !d.nasPath.isEmpty()) {
          try {
            if (nasArchive == null) ok = false;
            else if (d.relocate) nasArchive.relocate(d);
            else nasArchive.patchMetadata(d);
          } catch (Exception e) {
            ok = false;
            AppLog.e(ctx, "Metadaten auf dem NAS nicht aktualisiert: " + d.fileName, e);
          }
        }
        if (ok) {
          d.metaDirty = false;
          d.relocate = false;
          Store.put(ctx, d);
        } else {
          retryLater = true;
        }
      }
      // Originale aus dem Eingang, deren Papierkorb-Schritt beim letzten Mal nicht geklappt hat
      for (DocRecord t : sourceTodo) {
        DocRecord d = Store.get(ctx, t.id);
        if (d != null && !d.sourceDriveId.isEmpty()) trashSource(ctx, d);
      }
    } finally {
      if (nasArchive != null) nasArchive.close();
    }
    if (failed > 0) {
      Notifier.show(
          ctx,
          Notifier.ID_ERROR,
          "Übertragung fehlgeschlagen",
          (failed == 1 ? lastFailed : failed + " Dokumente") + " konnten nicht abgelegt werden. Details in der App.",
          MainActivity.class);
    } else {
      Notifier.cancel(ctx, Notifier.ID_ERROR);
    }
    Cleanup.run(ctx);
    return retryLater ? Result.retry() : Result.success();
  }

  /** Google Drive oeffnen; bei Problemen bleibt drive == null und driveWait sagt warum. */
  private void openDrive(Context ctx, Settings s, int waiting) {
    if (!s.driveConnected()) {
      driveWait = "Google Drive nicht verbunden";
      return;
    }
    try {
      token = DriveAuth.tokenBlocking(ctx);
    } catch (DriveAuth.NeedsSignInException e) {
      driveWait = "Google-Anmeldung erneut nötig (Einstellungen)";
      AppLog.i(ctx, "Drive-Upload pausiert: Anmeldung nötig");
      Notifier.show(
          ctx,
          Notifier.ID_SIGN_IN,
          "Google-Anmeldung nötig",
          waiting + " Dokument(e) warten auf Übertragung. Tippen, um dich neu anzumelden.",
          SettingsActivity.class);
      return;
    } catch (Exception e) {
      AppLog.e(ctx, "Token konnte nicht geholt werden", e);
      driveWait = "Google Drive nicht erreichbar, neuer Versuch folgt";
      retryLater = true;
      return;
    }
    DriveArchive a = new DriveArchive(ctx, s, new DriveApi(token));
    try {
      a.open();
      drive = a;
      Notifier.cancel(ctx, Notifier.ID_SIGN_IN);
      Notifier.cancel(ctx, Notifier.ID_ARCHIVE);
    } catch (ConfigSync.MismatchException | ArchiveConfig.InvalidException e) {
      driveWait = e.getMessage() + " (Einstellungen → Archiv)";
      AppLog.e(ctx, "Archiv-Problem in Drive", e);
      Notifier.show(ctx, Notifier.ID_ARCHIVE, "PaperOtter: Archiv prüfen", e.getMessage(), SettingsActivity.class);
    } catch (IllegalStateException e) {
      driveWait = e.getMessage();
    } catch (Exception e) {
      if (e instanceof DriveApi.HttpException && ((DriveApi.HttpException) e).code == 401) {
        DriveAuth.invalidate(ctx, token);
      }
      AppLog.e(ctx, "Archiv in Drive konnte nicht geöffnet werden", e);
      driveWait = "Google Drive nicht erreichbar, neuer Versuch folgt";
      retryLater = true;
    }
  }

  /** NAS oeffnen; bei Problemen bleibt nasArchive == null und nasWait sagt warum. */
  private void openNas(Context ctx, Settings s) {
    if (!s.nasConfigured()) {
      nasWait = "NAS nicht eingerichtet (Einstellungen)";
      return;
    }
    NasArchive a = null;
    try {
      a = new NasArchive(ctx, s);
      a.open();
      nasArchive = a;
      s.setLastNasError("");
    } catch (ConfigSync.MismatchException | ArchiveConfig.InvalidException e) {
      nasWait = "NAS: " + e.getMessage();
      AppLog.e(ctx, "Archiv-Problem auf dem NAS", e);
      Notifier.show(ctx, Notifier.ID_ARCHIVE, "PaperOtter: Archiv auf dem NAS prüfen", e.getMessage(), SettingsActivity.class);
    } catch (Exception e) {
      String msg = Nas.explain(e);
      AppLog.e(ctx, "NAS nicht erreichbar", e);
      s.setLastNasError(msg);
      nasWait = "NAS: " + msg;
      retryLater = true;
    } finally {
      if (nasArchive == null && a != null) a.close();
    }
  }

  /** Nach Drive hochladen; bei abgelaufenem Token einmal neu anmelden und wiederholen. */
  private void uploadDrive(Context ctx, Settings s, DocRecord d, File pdf) throws Exception {
    try {
      drive.upload(d, pdf);
    } catch (DriveApi.HttpException e) {
      if (e.code != 401 || tokenRefreshed) throw e;
      DriveAuth.invalidate(ctx, token);
      token = DriveAuth.tokenBlocking(ctx);
      tokenRefreshed = true;
      drive = new DriveArchive(ctx, s, new DriveApi(token));
      drive.open();
      drive.upload(d, pdf);
    }
  }

  /**
   * Aufgenommenes Original (Eingang / nicht erfasst) in den Papierkorb von Drive verschieben, sobald
   * das abgelegte Dokument in Drive liegt. Klappt es nicht, wird es beim naechsten Lauf wiederholt.
   */
  private void trashSource(Context ctx, DocRecord d) {
    if (drive == null || d.sourceDriveId.isEmpty() || d.driveFileId.isEmpty()) return;
    if (d.sourceDriveId.equals(d.driveFileId)) {
      d.sourceDriveId = "";
      Store.put(ctx, d);
      return;
    }
    try {
      drive.api().trash(d.sourceDriveId);
      AppLog.i(ctx, "Original in den Drive-Papierkorb: " + d.fileName);
      d.sourceDriveId = "";
      Store.put(ctx, d);
      DriveInbox.invalidate(ctx);
    } catch (Exception e) {
      AppLog.e(ctx, "Original nicht in den Papierkorb verschoben: " + d.fileName, e);
      retryLater = true;
    }
  }

  /** Alle gewuenschten Ziele erledigt. */
  private static void finish(Context ctx, Settings s, DocRecord d) {
    d.status = DocRecord.DONE;
    d.message = "";
    d.uploadedAt = System.currentTimeMillis();
    if (!s.keepLocal()) {
      Store.deleteQuietly(d.localPath);
      d.localDeleted = true;
    }
    Store.put(ctx, d);
    AppLog.i(
        ctx,
        "Abgelegt: "
            + (d.driveFileId.isEmpty() ? "" : "Drive " + d.driveFolderPath + " / " + d.fileName + " ")
            + (d.nasPath.isEmpty() ? "" : "NAS " + d.nasPath));
  }

  private static String join(String... parts) {
    StringBuilder sb = new StringBuilder();
    for (String p : parts) {
      if (p == null || p.isEmpty()) continue;
      if (sb.indexOf(p) >= 0) continue;
      if (sb.length() > 0) sb.append(" · ");
      sb.append(p);
    }
    return sb.toString();
  }

  private static void mark(Context ctx, DocRecord d, String status, String msg) {
    d.status = status;
    d.message = msg == null ? "" : msg;
    Store.put(ctx, d);
  }

  private static void markAll(Context ctx, List<DocRecord> list, String status, String msg) {
    for (DocRecord d : list) {
      DocRecord fresh = Store.get(ctx, d.id);
      if (fresh != null && !fresh.isUploaded()) mark(ctx, fresh, status, msg);
    }
  }
}
