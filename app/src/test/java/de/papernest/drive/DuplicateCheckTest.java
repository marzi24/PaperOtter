package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class DuplicateCheckTest {

  private static DuplicateCheck.Doc doc(String id, String date, String sender, String subject, String amount, String inv) {
    DuplicateCheck.Doc d = new DuplicateCheck.Doc();
    d.id = id;
    d.date = date;
    d.sender = sender;
    d.subject = subject;
    d.amount = amount;
    d.invoiceNo = inv;
    d.title = id;
    return d;
  }

  @Test
  public void gleicherBetragAmGleichenTag() {
    DuplicateCheck.Doc neu = doc("", "2026-12-01", "Stadtwerke Mühlenstadt", "Strom", "123,45 €", "");
    List<DuplicateCheck.Doc> all =
        Arrays.asList(
            doc("a", "2026-12-01", "Stadtwerke Muehlenstadt GmbH", "Stromrechnung", "123.45", ""),
            doc("b", "2026-12-01", "Telekom", "Rechnung", "123,45", ""),
            doc("c", "2026-11-01", "Stadtwerke Mühlenstadt", "Strom", "123,45 €", ""));
    List<DuplicateCheck.Doc> hit = DuplicateCheck.find(neu, all);
    assertEquals(1, hit.size());
    assertEquals("a", hit.get(0).id);
  }

  @Test
  public void gleicheRechnungsnummerAuchMitAnderemDatum() {
    DuplicateCheck.Doc neu = doc("", "2026-12-05", "Telekom", "", "", "RE-2026-4711");
    assertTrue(
        DuplicateCheck.same(neu, doc("x", "2026-12-01", "Telekom Deutschland", "Rechnung", "", "re 2026 4711")));
  }

  @Test
  public void verschiedeneDokumenteNicht() {
    DuplicateCheck.Doc neu = doc("", "2026-12-01", "AOK", "Beitrag", "", "");
    assertFalse(DuplicateCheck.same(neu, doc("x", "2026-12-01", "AOK", "Bescheid", "", "")));
    assertFalse(DuplicateCheck.same(neu, doc("y", "2026-12-02", "AOK", "Beitrag", "", "")));
    // gleicher Datensatz (beim Bearbeiten) zaehlt nicht
    DuplicateCheck.Doc self = doc("z", "2026-12-01", "AOK", "Beitrag", "", "");
    assertTrue(DuplicateCheck.find(self, Arrays.asList(self)).isEmpty());
  }

  @Test
  public void archivSucheFindetTextUndStand() {
    String json =
        "{\"id\":\"1\",\"date\":\"2026-12-01\",\"sender\":\"Finanzamt\",\"file\":\"a.pdf\","
            + "\"state\":\"offen\",\"due\":\"2027-01-02\",\"tax\":true,"
            + "\"text\":\"Bescheid über Einkommensteuer, Grundfreibetrag\"}";
    ArchiveIndex.Entry e = ArchiveIndex.parse("m1", json);
    ArchiveIndex.Filter f = new ArchiveIndex.Filter();
    f.text = "grundfreibetrag";
    assertTrue(ArchiveIndex.matches(e, f));
    f.text = "";
    f.status = "offen";
    assertTrue(ArchiveIndex.matches(e, f));
    f.status = "steuer";
    assertTrue(ArchiveIndex.matches(e, f));
    assertEquals("", e.extras); // Frist/Stand/Text sind keine Zusatzfelder
  }
}
