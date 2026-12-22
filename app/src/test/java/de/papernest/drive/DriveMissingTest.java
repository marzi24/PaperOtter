package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/** Dateien, die in Drive geloescht wurden oder im Papierkorb liegen, und doppelte Uploads. */
public class DriveMissingTest {

  private static DocRecord done(String missing) {
    DocRecord d = new DocRecord();
    d.id = "x";
    d.fileName = "2026-12-01 Musterbank Vertrag Kreditkarte.pdf";
    d.status = DocRecord.DONE;
    d.driveFileId = "abc";
    d.driveMissing = missing;
    return d;
  }

  @Test
  public void statusZeigtPapierkorbUndGeloescht() {
    assertEquals("In Google Drive", done("").statusLabel());
    assertEquals("⚠ Im Drive-Papierkorb", done(DriveApi.STATE_TRASHED).statusLabel());
    assertEquals("⚠ In Google Drive gelöscht", done(DriveApi.STATE_GONE).statusLabel());
    assertFalse(done("").isMissingInDrive());
    assertTrue(done(DriveApi.STATE_GONE).isMissingInDrive());
  }

  @Test
  public void nichtAbgelegtGiltNieAlsVerschwunden() {
    DocRecord d = done(DriveApi.STATE_GONE);
    d.status = DocRecord.WAITING;
    assertFalse(d.isMissingInDrive());
  }

  @Test
  public void neueFelderBleibenBeimSpeichernErhalten() throws Exception {
    DocRecord d = done(DriveApi.STATE_TRASHED);
    d.allowDuplicate = true;
    d.duplicateOf = "dup1";
    DocRecord back = DocRecord.fromJson(d.toJson());
    assertEquals(DriveApi.STATE_TRASHED, back.driveMissing);
    assertTrue(back.allowDuplicate);
    assertEquals("dup1", back.duplicateOf);
    // alte Eintraege ohne die Felder
    DocRecord old = DocRecord.fromJson(new org.json.JSONObject("{\"id\":\"y\",\"status\":\"DONE\"}"));
    assertEquals("", old.driveMissing);
    assertFalse(old.allowDuplicate);
    assertEquals("", old.duplicateOf);
  }

  @Test
  public void doppelteDateiZeigtHinweisStattFehler() {
    DocRecord d = done("");
    d.status = DocRecord.ERROR;
    d.message = "Gleiche Datei liegt schon in Drive: „a.pdf“";
    d.duplicateOf = "dup1";
    assertEquals("⚠ Gleiche Datei liegt schon in Drive: „a.pdf“", d.statusLabel());
  }

  @Test
  public void md5WieGoogleDrive() throws Exception {
    File f = File.createTempFile("papernest", ".pdf");
    Files.write(f.toPath(), "PaperOtter".getBytes(StandardCharsets.UTF_8));
    // echo -n PaperOtter | md5sum
    assertEquals("f9931c33153c286b4f72833e9f4a4808", DriveArchive.md5(f));
    f.delete();
    assertEquals("", DriveArchive.md5(new File("/gibt/es/nicht.pdf")));
  }
}
