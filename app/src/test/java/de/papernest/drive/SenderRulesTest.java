package de.papernest.drive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class SenderRulesTest {

  @Test
  public void normalisieren() {
    assertEquals("stadtwerke muehlenstadt", SenderRules.normalize("Stadtwerke Mühlenstadt GmbH"));
    assertEquals("stadtwerke muehlenstadt", SenderRules.normalize("STADTWERKE MUEHLENSTADT"));
    assertEquals("ikea deutschland", SenderRules.normalize("IKEA Deutschland GmbH & Co. KG"));
    assertEquals("tsv musterdorf", SenderRules.normalize("TSV Musterdorf e.V."));
  }

  @Test
  public void lernenUndFinden() {
    SenderRules r = new SenderRules();
    r.learn("Stadtwerke Mühlenstadt GmbH", "p1", "c2", "t1", "2026-12-13T10:00:00Z");
    assertNotNull(r.find("Stadtwerke Mühlenstadt"));
    assertNotNull(r.find("Stadtwerke Mühlenstadt Netze")); // beginnt mit gelerntem Absender
    assertNull(r.find("Stadtwerke Musterstadt"));
    r.learn("Stadtwerke Mühlenstadt", "p1", "c3", "t1", "2026-12-14T10:00:00Z");
    assertEquals("c3", r.find("Stadtwerke Mühlenstadt GmbH").categoryId);
    assertEquals(2, r.find("Stadtwerke Mühlenstadt GmbH").count);
  }

  @Test
  public void zusammenfuehrenNeuereGewinnt() {
    SenderRules a = new SenderRules();
    a.learn("Allianz", "p1", "c5", "t2", "2026-12-01T10:00:00Z");
    SenderRules b = new SenderRules();
    b.learn("Allianz", "p2", "c5", "t2", "2026-12-10T10:00:00Z");
    b.learn("AOK", "p1", "c6", "t2", "2026-12-10T10:00:00Z");
    SenderRules m = SenderRules.merge(a, b);
    assertEquals(2, m.size());
    assertEquals("p2", m.find("Allianz").profileId);
    SenderRules back = SenderRules.parse(m.toJson());
    assertEquals(2, back.size());
    assertEquals("c6", back.find("AOK").categoryId);
  }
}
