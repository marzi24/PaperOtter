package de.papernest.drive;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Welche Angaben hat die App nur geraten? Der Pruefen-Bildschirm markiert diese Felder, damit man
 * nicht jedes einzeln nachsehen muss. Ohne Markierung heisst nicht "sicher richtig", sondern: Im
 * Text stand etwas Eindeutiges.
 */
public final class Doubts {

  public static final String FOLDER = "Ordner";
  public static final String DATE = "Datum";
  public static final String SENDER = "Absender";
  public static final String SUBJECT = "Betreff";
  public static final String AMOUNT = "Betrag";

  private Doubts() {}

  /**
   * @param r Ergebnis der Erkennung
   * @param sender Absender, wie er im Feld steht
   * @param senderKnown Absender ist schon einmal abgelegt worden oder im Regelwerk bekannt
   * @param subject Betreff, wie er im Feld steht
   * @param subjectFound Betreff kommt aus dem Dateinamen oder ist gelernt
   * @param folderFound es gibt einen Vorschlag fuer den Ordner
   * @return Feld und kurze Begruendung, in der Reihenfolge des Bildschirms
   */
  public static Map<String, String> find(
      Classifier.Result r,
      String sender,
      boolean senderKnown,
      String subject,
      boolean subjectFound,
      boolean folderFound) {
    Map<String, String> out = new LinkedHashMap<>();
    if (!folderFound) out.put(FOLDER, "nichts Passendes gefunden");
    if (r.date == null) out.put(DATE, "nicht gefunden, heute eingetragen");
    else if (!r.dateSure) out.put(DATE, "mehrere im Text");
    if (sender.trim().isEmpty()) {
      if (!NameScheme.withoutSender(subject)) out.put(SENDER, "nicht gefunden");
    } else if (!senderKnown && !NameScheme.withoutSender(subject)) {
      out.put(SENDER, "neu, bitte prüfen");
    }
    boolean vague = r.kind == null || r.kind.generic;
    if (subject.trim().isEmpty()) out.put(SUBJECT, "nicht gefunden");
    else if (subjectFound) {
      // passt
    } else if (r.items.size() > 1) out.put(SUBJECT, "mehrere Artikel");
    else if (r.subjectWeak && vague) out.put(SUBJECT, "nur die Dokumentart");
    boolean pay = r.docType.equals(Classifier.T_INVOICE) || r.docType.equals(Classifier.T_RECEIPT);
    if (pay && r.amount.isEmpty()) out.put(AMOUNT, "nicht gefunden");
    return out;
  }
}
