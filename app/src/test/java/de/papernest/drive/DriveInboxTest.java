package de.papernest.drive;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DriveInboxTest {

  @Test
  public void eingangsordnerErkennen() {
    assertTrue(DriveInbox.isInboxName("00 Eingang"));
    assertTrue(DriveInbox.isInboxName("Eingang"));
    assertTrue(DriveInbox.isInboxName("01_Posteingang"));
    assertTrue(DriveInbox.isInboxName("INBOX"));
    assertFalse(DriveInbox.isInboxName("01 Persönliches"));
    assertFalse(DriveInbox.isInboxName("Eingangsrechnungen"));
    assertFalse(DriveInbox.isInboxName(null));
  }
}
