package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.json.JSONObject;
import org.junit.Test;

public class MetadataMergeTest {

  @Test
  public void bearbeitenBehaeltUnbekannteFelderUndErstablage() throws Exception {
    JSONObject old =
        new JSONObject()
            .put("id", "a1")
            .put("category", "05 Versicherungen")
            .put("text", "Erkannter Text")
            .put("Anmerkung", "alt")
            .put("reference", "KV-1")
            .put("saved", "2026-12-01T10:00:00Z");
    JSONObject fresh =
        new JSONObject()
            .put("id", "a1")
            .put("category", "03 Auto")
            .put("saved", "2026-12-17T22:00:00Z");
    DriveArchive.mergeMetadata(old, fresh);
    assertEquals("03 Auto", fresh.getString("category")); // neue Angabe gewinnt
    assertEquals("Erkannter Text", fresh.getString("text")); // fehlt neu: bleibt
    assertEquals("alt", fresh.getString("Anmerkung"));
    assertFalse(fresh.has("reference")); // bewusst geleert
    assertEquals("2026-12-01T10:00:00Z", fresh.getString("saved")); // Erstablage bleibt
  }
}
