package de.papernest.drive;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Liest aus dem erkannten Text Vorschlaege fuer Datum, Absender, Betreff, Betrag, Kategorie,
 * Dokumenttyp und Profil. Reine Java-Logik ohne Android, damit sie sich leicht testen laesst.
 *
 * <p>Seit 1.22 entscheidet nicht mehr das erste gefundene Stichwort, sondern eine Punktewertung:
 * Eine Ueberschrift ("Versicherungsschein zur …") zaehlt viel, ein Wort irgendwo im Fliesstext
 * ("erhalten Sie eine gesonderte Rechnung") zaehlt nichts.
 */
public final class Classifier {

  public static final String[] CATEGORIES = {
    "00 Eingang",
    "01 Persönliches",
    "02 Wohnen",
    "03 Mobilität",
    "04 Banken und Geldanlagen",
    "05 Versicherungen",
    "06 Gesundheit",
    "07 Beruf",
    "08 Bildung",
    "09 Einkäufe",
    "10 Behörden und Steuern",
    "11 Sonstiges"
  };

  public static final String[] DOC_TYPES = {
    "Rechnung",
    "Brief",
    "Kassenbon",
    "Vertrag",
    "Bescheinigung",
    "Ausdruck",
    "Allgemeines Dokument",
    "Notizen",
    "Manuskript",
    "Zusammenfassung",
    "Übungen",
    "Lösungen",
    "Vorlesungsunterlagen",
    "Klausur",
    "Lernunterlagen"
  };

  /** Ergebnis der Auswertung. Leere Felder = nichts erkannt. */
  public static final class Result {
    public LocalDate date;
    /** Das Datum steht hinter "Datum" o. ae. oder ist das einzige im Text. */
    public boolean dateSure;
    public String sender = "";
    public String subject = "";
    public String amount = "";
    public String category = CATEGORIES[0];
    public String docType = "Allgemeines Dokument";
    public String invoiceNumber = "";
    public String customerNumber = "";
    /** Vertrags-, Versicherungsschein-, Antrags-, Angebotsnummer, Aktenzeichen … */
    public String reference = "";
    /** Typ eindeutig am Inhalt erkannt: geht vor Gelerntem. */
    public boolean typeSure;
    /** Dokumentart aus dem Standardregelwerk oder null. */
    public Rulebook.Kind kind;
    /** Zeitraum, um den es geht (letzter Tag), fuer den Betreff; sonst das Datum. */
    public LocalDate period;

    /** Im Text spricht etwas fuer Rechnung oder Kassenbon. */
    public boolean payable;

    /**
     * Darf ein gelernter Typ den erkannten ersetzen? Nicht, wenn der Inhalt eindeutig ist, und
     * "Rechnung"/"Kassenbon" nur, wenn der Text wenigstens danach aussieht. Sonst wuerde ein
     * einmal falsch gespeicherter Typ bei jedem weiteren Dokument des Absenders wiederkommen.
     */
    public boolean acceptsLearnedType(String typeName) {
      if (typeSure) return false;
      return payable || !(T_INVOICE.equals(typeName) || T_RECEIPT.equals(typeName));
    }

    /** Betreff nur aus dem Typ abgeleitet: ein aussagekraeftiger Dateiname ist besser. */
    public boolean subjectWeak;
    public LocalDate dueDate;
    /** Gelesene Posten (teuerster zuerst), zum Antippen beim Pruefen; leer, wenn es keine gibt. */
    public List<String> items = new ArrayList<>();
    /** Alle plausiblen Daten im Text (ohne Geburtsdaten), in Lesereihenfolge, hoechstens 6. */
    public List<LocalDate> dates = new ArrayList<>();
    /** Lastschrift erkannt: Frist ist nur zur Info, nichts zu ueberweisen. */
    public boolean directDebit;
    /** Index des erkannten Profils (0 = erstes, 1 = zweites, 2 = Haushalt) oder -1. */
    public int profileIndex = -1;
  }

  static final String T_INVOICE = "Rechnung";
  static final String T_LETTER = "Brief";
  static final String T_RECEIPT = "Kassenbon";
  static final String T_CONTRACT = "Vertrag";
  static final String T_CERT = "Bescheinigung";
  static final String T_GENERAL = "Allgemeines Dokument";
  /** Nur, wenn es diesen Typ im Ablage-Profil gibt, sonst {@link #T_GENERAL}. */
  static final String T_OFFER = "Angebot";
  static final String T_PAY = "Lohnabrechnung";

  // Stichwoerter je Kategorie (Index in CATEGORIES). Reihenfolge = Vorrang bei Gleichstand.
  private static final Object[][] CATEGORY_RULES = {
    {7, "arbeitgeber|arbeitsvertrag|gehaltsabrechnung|lohnabrechnung|arbeitszeugnis|entgeltabrechnung"},
    {10, "finanzamt|steuerbescheid|einkommensteuer|stadtverwaltung|bürgeramt|landratsamt|bundesagentur|jobcenter|amtsgericht|behörde|steuererklärung"},
    {6, "krankenkasse|krankenversicherung|arztpraxis|gesundheit|zahnarzt|klinikum|apotheke|aok|barmer|patient"},
    {5, "versicherung|allianz|haftpflicht|versicherungspolice|schadenfall|insurance"},
    {4, "sparkasse|(?<!\\p{L}|daten)bank(?!\\p{L})|\\p{L}{3,}(?<!daten)bank(?!\\p{L})|volksbank|kontoauszug|girokonto|depot|kreditkarte|kontonummer|kreditvertrag"},
    {3, "adac|bmw|tüv|fahrzeug|kfz|deutsche bahn|autohaus"},
    {2, "stadtwerke|vodafone|telekom|miete|mietvertrag|nebenkosten|betriebskosten|hausverwaltung|energie|strom|gasversorgung|wasserverbrauch|internetanschluss|stromabrechnung"},
    {9, "ikea|bestellung|bestellnummer|lieferung|kassenbon|versand|amazon|online-shop"},
    {8, "universität|hochschule|schule|studium|studierende|immatrikulation|übungsblatt|university"},
  };

  /** Ueberschriften am Zeilenanfang: {Typ, Muster}. Reihenfolge = Vorrang bei Gleichstand. */
  private static final Object[][] HEADINGS = {
    {T_GENERAL, "allgemeine (?:geschäfts|versicherungs|vertrags|miet)?-?bedingungen|agb|datenschutz(?:erklärung|hinweise|information(?:en)?)"
        + "|widerrufsbelehrung|hausordnung|merkblatt|konto-?auszug|depot-?auszug|informationsblatt|produktinformationsblatt|bedienungsanleitung"},
    {T_OFFER, "angebot|kostenvoranschlag|offerte|preis(?:information|liste|übersicht|angebot)|auftragsbestätigung"},
    {T_CONTRACT, "[\\p{L}-]*vertrag|versicherungsschein|versicherungspolice|nachtrag|police"
        + "|antrag (?:auf|für|zum|zur)|vereinbarung|vollmacht|kündigungsbestätigung"},
    {T_PAY, "(?:lohn|gehalts|entgelt|verdienst)-?(?:/gehalts)?abrechnung|bezügemitteilung|abrechnung der brutto"},
    {T_RECEIPT, "kassenbon|kassenbeleg|kundenbeleg|quittung"},
    {T_INVOICE, "[\\p{L}-]*rechnung|invoice|mahnung|zahlungserinnerung|[\\p{L}-]*abrechnung|gebührenbescheid|beitragsbescheid"},
    {T_CERT, "[\\p{L}-]*bescheinigung|[\\p{L}-]*bescheid|[\\p{L}-]*zeugnis|zertifikat|certificate|[\\p{L}-]*nachweis"
        + "|[\\p{L}-]*urkunde|[\\p{L}-]*bestätigung"},
    {"Klausur", "[\\p{L}-]*klausur"},
    {"Lösungen", "lösungen|musterlösung(?:en)?|lösungsvorschl(?:ag|äge)"},
    {"Übungen", "übungsblatt|übungsaufgaben?|übung \\d+"},
    {"Vorlesungsunterlagen", "vorlesung[\\p{L}]*|foliensatz|skript"},
  };

  private static final Pattern[] HEADING_PATTERNS = new Pattern[HEADINGS.length];

  static {
    for (int i = 0; i < HEADINGS.length; i++) {
      HEADING_PATTERNS[i] =
          Pattern.compile(
              "(?iu)^[^\\p{L}\\p{N}]*(?:(?:ihre?|unsere?|original|kopie|duplikat|neue[rs]?)\\s*[:-]?\\s+)?(?:"
                  + HEADINGS[i][1]
                  + ")(?![\\p{L}]|-\\p{L}|s?-?(?:nr|nummer)).*");
    }
  }

  /** Saetze sind keine Ueberschriften. */
  private static final Pattern SENTENCE =
      Pattern.compile(
          "(?iu)(?<!\\p{L})(?:wird|werden|wurde|ist|sind|hat|haben|erhalten|erhältst|können|kann|müssen|muss|bitte"
              + "|gestellt|erfolgt|gelten|gilt|beträgt|sowie|dass|wenn)(?!\\p{L})|\\.{4,}");

  /** Weitere Hinweise im ganzen Text: {Typ, Punkte, Muster}; jedes Muster zaehlt einmal. */
  private static final Object[][] TYPE_HINTS = {
    {T_INVOICE, 3, "(?<!\\p{L})(?:rechnungsbetrag|rechnungsdatum|invoice date)(?!\\p{L})"},
    {T_INVOICE, 2, "(?<!\\p{L})(?:rechnungs-?\\s?(?:nummer|nr)|rechnung nr|invoice (?:no|number))"},
    {T_INVOICE, 2, "(?<!\\p{L})(?:zahlbar (?:bis|innerhalb|sofort|ohne)|zahlungsziel|zu zahlen(?:der betrag)?|zahlbetrag|bitte überweisen|überweisen sie)"},
    {T_INVOICE, 1, "(?<!\\p{L})(?:lieferdatum|leistungsdatum|leistungszeitraum|liefer-/leistungsdatum|umsatzsteuer|mwst|ust\\.?-?id)"},
    {T_RECEIPT, 5, "(?<!\\p{L})(?:kassenbon|bon-?nr|bonnummer|rückgeld|gegeben bar|tse-|kassierer)"},
    {T_RECEIPT, 3, "(?<!\\p{L})(?:ec-cash|girocard|kartenzahlung|summe eur|terminal-?id)"},
    {T_OFFER, 4, "(?<!\\p{L})(?:angebotsdatu|angebots-?\\s?(?:nummer|nr)|unverbindliche[srn]? angebot|unverbindliche planungsbasis)"},
    {T_OFFER, 2, "(?<!\\p{L})(?:bieten wir (?:ihnen|euch|dir)|angebotssumme|angebotsannahme|gültig bis)"},
    {T_CONTRACT, 3, "(?<!\\p{L})(?:versicherungsschein(?:nummer|-nr)|vertragsgegenstand|vertragspartner:|zwischen .{3,80} und .{3,80} wird folgend)"},
    {T_CONTRACT, 2, "(?<!\\p{L})(?:vertragslaufzeit|vertragsdauer|versicherungsbeginn|vertragsbeginn|vertragsabschluss|mindestlaufzeit)"},
    {T_CERT, 4, "(?<!\\p{L})(?:hiermit (?:bescheinigen|bestätigen) wir|bescheinigen wir|zur vorlage bei)"},
    {T_LETTER, 3, "(?m)^\\s*(?:sehr geehrte|liebe[rs]?\\s|hallo\\s|guten tag|dear\\s)"},
    {T_LETTER, 2, "(?<!\\p{L})(?:mit freundlichen grüßen|mit freundlichem gruß|freundliche grüße|viele grüße|beste grüße)"},
  };

  private static final Pattern[] HINT_PATTERNS = new Pattern[TYPE_HINTS.length];

  static {
    for (int i = 0; i < TYPE_HINTS.length; i++) {
      HINT_PATTERNS[i] = Pattern.compile("(?iu)" + TYPE_HINTS[i][2]);
    }
  }

  private static final String MONTHS =
      "jan(?:uar|uary)?|feb(?:ruar|ruary)?|märz|maerz|mar(?:ch)?|apr(?:il)?|mai|may|jun[ie]?|jul[iy]?"
          + "|aug(?:ust)?|sept?(?:ember)?|okt(?:ober)?|oct(?:ober)?|nov(?:ember)?|dez(?:ember)?|dec(?:ember)?";

  private static final Pattern DATE_NUMERIC =
      Pattern.compile("(?<![0-9])([0-3]?[0-9])[./-]([01]?[0-9])(?:[./-]|[., ] ?(?=(?:19|20)[0-9]{2}))((?:19|20)?[0-9]{2})(?![0-9])");
  private static final Pattern DATE_ISO =
      Pattern.compile("(?<![0-9])((?:19|20)[0-9]{2})-([01][0-9])-([0-3][0-9])(?![0-9])");
  private static final Pattern DATE_WORDS =
      Pattern.compile(
          "(?iu)(?<![0-9])([0-3]?[0-9])\\.?\\s*(" + MONTHS + ")\\.?\\s+((?:19|20)[0-9]{2})(?![0-9])");
  private static final Pattern DATE_LABEL =
      Pattern.compile(
          "(?iu)((?<!\\p{L})(?:datum|date|rechnungsdatum|ausstellungsdatum|briefdatum)|, den)\\s*[:.\\-]?\\s*$");
  /** "Datum" als eigenes Wort ("Geburtsdatum", "Leistungsdatum" zaehlen nicht). */
  private static final Pattern DATE_WORD =
      Pattern.compile(
          "(?iu)(?<!\\p{L})(?:datum|date|rechnungsdatum|ausstellungsdatum|briefdatum|übermittelt am|ausgestellt am)(?!\\p{L})|, den");
  /** Steht direkt vor einem Datum: Geburtsdatum o. ae., also kein Dokumentdatum. */
  private static final Pattern BIRTH_BEFORE =
      Pattern.compile(
          "(?iu)(?:geb\\.|geboren|geburts[\\p{L}/ -]*|geb\\.?-?datum|\\*)\\s*(?:am|den)?\\s*[:.\\-]?\\s*$");

  private static final String NUM = "(\\d{1,3}(?:[. ]\\d{3})+,\\d{2}|\\d+,\\d{2})(?!\\d|\\s?%)";
  /** Beschriftungen fuer den Endbetrag, die sicherste zuerst. */
  private static final Pattern[] AMOUNT_LABELS = {
    Pattern.compile("(?iu)(?<!\\p{L})(?:zu zahlen(?:der betrag)?|auszahlungsbetrag|zahlbetrag|rechnungsbetrag|endbetrag|gesamtbetrag|gesamtsumme|bruttobetrag|rechnungssumme|nachzahlung|forderungsbetrag|[üu]berweisungsbetrag|gesamtkosten|endsumme)[^0-9]{0,30}?" + NUM),
    Pattern.compile("(?iu)(?<!\\p{L})(?:summe|gesamt|total|brutto)(?!\\p{L})(?! netto)[^0-9%]{0,20}?" + NUM),
  };
  private static final Pattern PREMIUM =
      Pattern.compile("(?iu)(?:jahres|monats|quartals)(?:beitrag|prämie)[^0-9\\n]{0,70}?" + NUM);
  private static final Pattern AMOUNT_EUR = Pattern.compile("(?i)(?:€|eur)\\s*" + NUM + "|" + NUM + "\\s*(?:€|eur)");
  /** Auf dem Bon steht die Summe mehrfach: "Summe", "Bezahlt", "Kartenzahlung". */
  private static final Pattern RECEIPT_SUM =
      Pattern.compile("(?iu)(?<!\\p{L})(?:summe|gesamt|total|brutto|zu zahlen|bezahlt\\p{L}?|unbar|betrag|kartenzahlung|gegeben)(?![\\p{L}])[^0-9%\\n]{0,20}?" + NUM);

  private static final Pattern SENDER_LABEL =
      Pattern.compile("(?iu)^\\s*(?:absender|from|sender|von)\\s*:\\s*(\\p{L}.+)$");
  /** Absender ohne Rechtsform: Behoerden, bekannte Einrichtungen. */
  static final Pattern ORG =
      Pattern.compile(
          "(?iu)(?:.*(?<!\\p{L}))?(finanzamt|stadtverwaltung|landratsamt|stadtwerke|bürgeramt|standesamt"
              + "|universität|hochschule|sparkasse|krankenkasse|versicherung|jobcenter|agentur für arbeit|adac"
              + "|ikea|allianz|vodafone|deutsche bank|bmw|tüv|telekom|volksbank|aok|barmer|rentenversicherung)(?!\\p{L}).*"
              + "|(?iu)(?:[\\p{L}.& -]*(?:praxis|klinik|klinikum|krankenhaus|apotheke|kanzlei|schule|gymnasium|autohaus)(?!\\p{L})"
              + "|(?:prof\\. )?dr\\. |notar|steuerberat|rechtsanw).*");
  static final Pattern CITY_ORG =
      Pattern.compile("(?u)^((?:Stadt|Gemeinde|Landkreis|Große Kreisstadt) \\p{Lu}[\\p{L}-]+(?: am \\p{Lu}\\p{L}+)?)(?=$|[ ,·•|]).*");
  /** Rechtsform; davor steht der Firmenname. */
  private static final Pattern LEGAL =
      Pattern.compile(
          "(?u)(?<=[\\p{L}\\p{N}.)] )(g?(?i:gmbh)(?:\\s*&\\s*(?i:co)\\.?\\s*(?:KGaA|KG|OHG))?|mbH|AG|SE|KGaA|KG|OHG|GbR|UG|e\\.\\s?V\\."
              + "|eG|VVaG|Ltd\\.?|Inc\\.?|LLC|B\\.V\\.)(?!\\p{L}|-\\p{L})(?:\\s*&\\s*(?i:co)\\.?\\s*(?:KGaA|KG|OHG))?");
  private static final Pattern NO_COMPANY =
      Pattern.compile("(?iu).*(?:anteil|kosten|brutto|netto|zuschuss|(?<!\\p{L})zus\\.|(?<!\\p{L})sv-).*");
  private static final Pattern NAME_STOP =
      Pattern.compile(
          "(?iu)der|die|das|des|dem|den|ein|eine|einer|bei|beim|von|vom|an|am|mit|für|im|in|zur|zum|durch|und|oder|sowie|als|ist"
              + "|firma|fa\\.?|kunde[n]?|vertragspartner|betreiberin|copyright|©|by|the|of");
  /** In solchen Zeilen steht nicht der Absender, sondern Bank, Gericht oder Vermittler. */
  static final Pattern NOT_SENDER_LINE =
      Pattern.compile(
          "(?iu).*(?:iban|(?<!\\p{L})bic(?!\\p{L})|bankverbindung|registergericht|handelsregister|vertriebspartner|versandpartner|vermittler|kreditinstitut|einzugsstelle|betr\\.?-?\\s?nr|amtsgericht .*hr[ab]).*");
  static final Pattern ADDRESSY =
      Pattern.compile(
          "(?iu).*(straße|strasse|str\\.|@|www\\.|\\d{5}|rechnungsnummer|kundennummer|telefon|tel\\.|fax|iban|bic).*");
  static final Pattern RECIPIENT =
      Pattern.compile("(?iu)^(an|herrn?|frau|familie|empfänger|to)( .*|$)");
  static final Pattern SALUTATION =
      Pattern.compile("(?iu)^(sehr geehrte|liebe[rs]?\\b|hallo\\b|guten tag|dear\\b).*");
  static final Pattern SUBJECT_LABEL =
      Pattern.compile("(?iu)^\\s*(?:betreff|betr\\.|betrifft|re|subject)\\s*[:.]\\s*(.+)$");
  private static final Pattern SENDER_SPLIT =
      Pattern.compile(" *[·•|▪*\"„“] *|, | - |(?i) postfach | (?=\\d{5} \\p{Lu})");

  /** Nummer hinter einer Beschriftung: "RE-2026-00123", "R 123 456 789 0", "P 12 345 678-9". */
  private static final String NO =
      "\\s*[:#.]?\\s*((?=[\\p{L}/-]{0,5} ?\\d|\\S*\\d)[\\p{L}]{0,5}(?:[ /-]?[\\p{Lu}\\d](?:[\\p{Lu}\\d/.-]*[\\p{Lu}\\d])?)(?: \\d[\\d/-]*(?=\\s|$)(?!\\s*(?:€|EUR|Uhr)))*)";
  private static final String INVOICE_LABEL =
      "(?:rechnungs-?\\s?(?:nummer|nr\\.?)|rechnung(?:s)? nr\\.?|rechnung-nr\\.?|beleg-?(?:nummer|nr\\.?)|invoice (?:no\\.?|number))";
  private static final String CUSTOMER_LABEL =
      "(?:kunden-?\\s?(?:nummer|nr\\.?)|kd\\.?-?\\s?nr\\.?|mitglieds-?\\s?(?:nummer|nr\\.?)|customer (?:no\\.?|number))";
  /** Beschriftungen fuer das Feld "Referenz", die aussagekraeftigste zuerst. */
  private static final String[] REFERENCE_LABELS = {
    "(?:versicherungsschein-?\\s?(?:nummer|nr\\.?)|versicherungs-?(?:nummer|nr\\.?)|policen-?(?:nummer|nr\\.?))",
    "(?:vertragskonto(?:nummer)?|vertrags-?\\s?(?:nummer|nr\\.?))",
    "(?:aktenzeichen|geschäftszeichen|az\\.:|steuernummer/aktenzeichen)",
    "(?:antrags-?\\s?(?:nummer|nr\\.?)|angebots-?\\s?(?:nummer|nr\\.?)|auftrags-?\\s?(?:nummer|nr\\.?)|vorgangs-?(?:nummer|nr\\.?))",
    CUSTOMER_LABEL,
  };
  private static final Pattern DUE =
      Pattern.compile(
          "(?iu)(?<!\\p{L})(?:fällig(?:keit|keitsdatum)?(?: am| zum| bis)?|zahlbar (?:bis|am|zum)|zahlungsziel|zahlungsfrist"
              + "|frist(?:ende|ablauf)|frist:|spätestens(?: am| bis(?: zum)?| zum)?|bis spätestens|bitte bis(?: zum)?"
              + "|überweisen sie (?:den betrag )?bis(?: zum)?|einspruch bis|antwort bis|due date|payable by)"
              + "[^0-9\\n]{0,25}");
  /** "zahlbar innerhalb von 14 Tagen" o. ae. (relativ zum Dokumentdatum). */
  private static final Pattern DUE_DAYS =
      Pattern.compile("(?iu)(?:innerhalb(?: von)?|binnen|within)\\s+(\\d{1,3})\\s+(?:tagen|tage|days)");
  /** "ist am 25.05.2026 fällig". */
  private static final Pattern DUE_AFTER =
      Pattern.compile("(?iu)(?:am|zum|bis zum|bis)\\s+([^\\n]{6,20}?)\\s+(?:zur zahlung )?(?:fällig|zu zahlen|zu überweisen)(?!\\p{L})");
  private static final Pattern PAYISH =
      Pattern.compile("(?iu)überweis|zahl|begleich|fällig|rechnungsbetrag|widerspruch|einspruch|antwort|rückmeld|einreich");
  /** "Stand: Dezember 2025", "Stand Dez 2026", "Stand 12/2025". */
  private static final Pattern STAND =
      Pattern.compile("(?iu)(?<!\\p{L})stand\\s*:?\\s*(?:(" + MONTHS + ")\\.?|([01]?\\d)\\s?[/.])\\s*((?:19|20)\\d{2}|(?<=/)\\d{2})(?!\\d|[./]\\d)");
  private static final Pattern MONTH_YEAR =
      Pattern.compile("(?iu)(?<!\\p{L})(" + MONTHS + ")\\.?\\s+((?:19|20)\\d{2})(?!\\d)");
  /** "Musterstadt, 10.12.2026" oder "Musterstadt, den …". */
  private static final Pattern PLACE_DATE =
      Pattern.compile("(?u)^\\p{Lu}[\\p{L}/ .-]{2,30},\\s*(?:den\\s+|am\\s+)?(?=\\d)");
  /** Hinweise auf Lastschrift: dann muss man nichts ueberweisen. */
  private static final Pattern DIRECT_DEBIT =
      Pattern.compile(
          "(?iu)(lastschrift|wird (?:der betrag |dieser betrag )?(?:von ihrem konto )?(?:abgebucht|eingezogen)|abbuchung erfolgt|sepa-mandat|mandatsreferenz)");

  private Classifier() {}

  /**
   * Wertet den Text aus.
   *
   * @param text erkannter Text, Zeilen mit \n getrennt
   * @param today heutiges Datum (Daten in der Zukunft werden ignoriert, ausser Faelligkeiten)
   * @param profileNames Namen der Profile in der Reihenfolge der Profil-Indizes
   */
  public static Result analyze(String text, LocalDate today, String[] profileNames) {
    return analyze(text, today, profileNames, null);
  }

  /** Wie oben, mit gelernten Daten, die nie Dokumentdatum sind (z. B. Geburtsdaten). */
  public static Result analyze(
      String text, LocalDate today, String[] profileNames, java.util.Set<LocalDate> ignoreDates) {
    return analyze(text, today, profileNames, ignoreDates, null);
  }

  /** Wie oben, zusaetzlich mit den bekannten Absendern (Kurznamen, Merkmale) aus der Archiv.json. */
  public static Result analyze(
      String text,
      LocalDate today,
      String[] profileNames,
      java.util.Set<LocalDate> ignoreDates,
      ArchiveConfig config) {
    return analyze(text, today, profileNames, ignoreDates, config, null);
  }

  /** Wie oben. offKinds: im Standardregelwerk ausgeschaltete Dokumentarten. */
  public static Result analyze(
      String text,
      LocalDate today,
      String[] profileNames,
      java.util.Set<LocalDate> ignoreDates,
      ArchiveConfig config,
      java.util.Set<String> offKinds) {
    return analyze(text, today, profileNames, ignoreDates, config, offKinds, false);
  }

  /** Wie oben. slip: Die Seite ist ein schmaler, langer Streifen, also fast sicher ein Kassenbon. */
  public static Result analyze(
      String rawText,
      LocalDate today,
      String[] profileNames,
      java.util.Set<LocalDate> ignoreDates,
      ArchiveConfig config,
      java.util.Set<String> offKinds,
      boolean slip) {
    Result r = new Result();
    String text = ReadFix.text(rawText);
    String lower = text.toLowerCase(Locale.GERMAN);
    List<String> lines = joinHeadings(cleanLines(text));

    TypeGuess type = guessType(text, lines);
    if (slip && !type.sure && !type.name.equals(T_RECEIPT)) {
      type = new TypeGuess();
      type.name = T_RECEIPT;
      type.sure = true;
      type.payable = true;
    }
    r.docType = type.name;
    r.typeSure = type.sure;
    r.payable = type.payable || text.trim().isEmpty();
    r.sender = detectSender(lines, text, config);
    String subject = detectSubject(lines, "");
    Rulebook.Known known = Rulebook.known(r.sender);
    Rulebook.Match match = Rulebook.detect(lines, subject, known == null ? -1 : known.topic, offKinds);
    // Nur an Woertern im Text erkannt, aber die Ueberschrift sagt etwas anderes
    if (match != null && match.line.isEmpty() && type.sure && !match.kind.type.equals(type.name)) match = null;
    if (match != null) {
      r.kind = match.kind;
      // "Kfz-Versicherung: Beitragsrechnung 2026" ist kein Vertrag
      boolean bill = match.kind.type.equals(T_CONTRACT) && BILL_LINE.matcher(match.line).find();
      // Eine Quittung bleibt eine Quittung, auch wenn sie fuer einen Ausweis o. ae. ist
      boolean paid = type.name.equals(T_RECEIPT) && type.sure && !match.kind.type.equals(T_INVOICE);
      if ((match.sure || !type.sure) && !paid) {
        r.docType = bill ? T_INVOICE : match.kind.type;
        r.typeSure = match.sure;
      }
      r.payable |= r.docType.equals(T_INVOICE) || r.docType.equals(T_RECEIPT);
      if (type.heading.isEmpty()) type.heading = match.line;
    }
    if (r.docType.equals(T_PAY) || r.kind != null && r.kind.topic == WORK) {
      // Auf Schreiben vom Arbeitgeber steht immer auch die Krankenkasse
      List<String> own = new ArrayList<>();
      for (String l : lines) if (!INSURER.matcher(l).find()) own.add(l);
      if (own.size() < lines.size()) r.sender = detectSender(own, text, config);
    }
    r.date = detectDate(lines, today, ignoreDates);
    LocalDate read = r.date;
    LocalDate labelled = labelledDate(lines, today == null ? null : today.plusDays(1), ignoreDates);
    r.dates = allDates(lines, today, ignoreDates, 6);
    if (r.date != null && !r.dates.contains(r.date)) r.dates.add(0, r.date);
    r.amount = detectAmount(text, r.docType);
    if (r.sender.isEmpty() && r.docType.equals(T_RECEIPT)) r.sender = shopName(lines);
    if (r.date == null && (r.kind != null && r.kind.monthly || r.docType.equals(T_PAY))) {
      r.date = monthIn(match != null && !match.line.isEmpty() ? match.line : type.heading);
      if (r.date != null && today != null && r.date.isAfter(today)) r.date = today;
    }
    r.subject = subject.isEmpty() ? titleOf(match != null && match.sure ? match.line : type.heading) : subject;
    r.period = r.date;
    if (r.kind != null) {
      r.period = Rulebook.period(r.kind, match.line, lines, r.date);
      if (r.kind.periodic()) r.subject = Rulebook.subject(r.kind, r.period);
      if (r.subject.isEmpty()) {
        r.subject = Rulebook.subject(r.kind, r.period);
        r.subjectWeak = true;
      }
    }
    Details.refine(r, text, lines, config);
    // Genauer bestimmt (Monat, "Stand 10/23"), beschriftet oder das einzige
    r.dateSure = r.date != null && (!r.date.equals(read) || r.date.equals(labelled) || r.dates.size() <= 1);
    if (r.kind != null && r.kind.topic > 0) {
      r.category = CATEGORIES[r.kind.topic];
    } else if (known != null) {
      r.category = CATEGORIES[known.topic];
    } else {
      String title = r.sender + "\n" + r.subject + "\n" + type.heading;
      r.category = CATEGORIES[detectCategory(categoryText(lines), title)];
    }
    if (r.subject.isEmpty() && (r.docType.equals(T_OFFER) || r.docType.equals(T_INVOICE) || r.docType.equals(T_RECEIPT))) {
      r.subject = r.docType;
      r.subjectWeak = true;
    }
    r.invoiceNumber = number(INVOICE_LABEL, text, lines);
    r.customerNumber = number(CUSTOMER_LABEL, text, lines);
    for (String label : REFERENCE_LABELS) {
      if (r.reference.isEmpty()) r.reference = number(label, text, lines);
    }
    r.directDebit = DIRECT_DEBIT.matcher(text).find();
    // Bedingungen, Vertraege und Angebote nennen viele Fristen, die keine Aufgabe sind
    boolean noDeadline =
        type.name.equals(T_GENERAL) && type.sure || type.name.equals(T_CONTRACT) || type.name.equals(T_OFFER);
    r.dueDate = detectDue(text, r.date, !noDeadline);
    r.profileIndex = detectProfile(lower, profileNames);

    // Mehrere Rechnungsmerkmale, aber Kategorie unklar: Einkauf ist die beste Vermutung
    if (r.category.equals(CATEGORIES[0]) && r.docType.equals(T_RECEIPT)) {
      r.category = CATEGORIES[9];
    }
    return r;
  }

  /** Kassenbon: Der Laden steht in der ersten Zeile mit richtigem Text. */
  private static String shopName(List<String> lines) {
    for (int i = 0; i < Math.min(lines.size(), 4); i++) {
      String l = lines.get(i);
      int letters = l.replaceAll("[^\\p{L}]", "").length();
      if (letters < 3 || ADDRESSY.matcher(l).matches() || l.matches("(?iu).*(?:kassenbon|beleg|quittung).*")) continue;
      return tidySender(nice(l));
    }
    return "";
  }

  /** Themenbereich "07 Beruf". */
  private static final int WORK = 7;
  private static final Pattern INSURER =
      Pattern.compile("(?iu)krankenkasse|(?<!\\p{L})(?:aok|bkk|ikk|dak|barmer|hkk|knappschaft)(?!\\p{L})");
  private static final Pattern BILL_LINE = Pattern.compile("(?iu)rechnung(?!s)");

  /** Saetze sind keine Ueberschriften. */
  static boolean isSentence(String line) {
    return SENTENCE.matcher(line).find() || line.endsWith(",") || line.endsWith("-")
        || line.endsWith(".") && line.length() > 40;
  }

  /** Letzter Tag des Monats in "Entgeltabrechnung für November 2026" oder null. */
  static LocalDate monthIn(String heading) {
    Matcher m = MONTH_YEAR.matcher(heading);
    if (!m.find()) return null;
    LocalDate d = safeDate(toInt(m.group(2)), monthOf(m.group(1)), 1);
    if (d == null) return null;
    return d.withDayOfMonth(d.lengthOfMonth());
  }

  /** Text fuer die Kategorie: ohne Fusszeilen (Bank, Gericht) und ohne wiederholte Zeilen. */
  private static String categoryText(List<String> lines) {
    StringBuilder sb = new StringBuilder();
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (String l : lines) {
      if (NOT_SENDER_LINE.matcher(l).matches() || !seen.add(l)) continue;
      sb.append(l.toLowerCase(Locale.GERMAN)).append('\n');
    }
    return sb.toString();
  }

  /** Ueberschrift ueber zwei Zeilen: "Zeugnis der" + "Gewerblichen Berufsschule". */
  static List<String> joinHeadings(List<String> lines) {
    List<String> out = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      String l = lines.get(i);
      if (i + 1 < lines.size()
          && l.length() < 40
          && OPEN_END.matcher(l).matches()
          && lines.get(i + 1).length() < 50
          && Character.isUpperCase(lines.get(i + 1).codePointAt(0))) {
        out.add(l + " " + lines.get(++i));
      } else {
        out.add(l);
      }
    }
    return out;
  }

  private static final Pattern OPEN_END = Pattern.compile("(?u)^\\p{Lu}[\\p{L}-]{5,}(?: [\\p{L}-]+)? (?:der|des|über|zur|zum|für)$");

  static List<String> cleanLines(String text) {
    List<String> out = new ArrayList<>();
    for (String l : text.split("\\r?\\n")) {
      String t = l.trim().replaceAll("\\s+", " ");
      if (!t.isEmpty()) out.add(t);
    }
    return out;
  }

  /**
   * Themenbereich. Absender und Betreff zaehlen am meisten. Im Fliesstext reicht ein einzelnes
   * Wort nicht: In einem langen Mietvertrag kommt immer irgendwo "Haftpflichtversicherung" vor.
   */
  static int detectCategory(String lower, String title) {
    String head = title.toLowerCase(Locale.GERMAN);
    int needed = lower.length() > 3000 ? 5 : 2;
    int best = 0;
    int bestScore = 0;
    for (Object[] rule : CATEGORY_RULES) {
      Matcher m = Pattern.compile("(?iu)(" + rule[1] + ")").matcher(lower);
      // Ein einzelnes Wort zaehlt hoechstens dreimal, verschiedene Woerter zaehlen mehr
      java.util.Map<String, Integer> seen = new java.util.HashMap<>();
      int score = 0;
      while (m.find()) {
        int n = seen.getOrDefault(m.group(1), 0);
        if (n < 3) score += n == 0 ? 2 : 1;
        seen.put(m.group(1), n + 1);
      }
      Matcher t = Pattern.compile("(?iu)(" + rule[1] + ")").matcher(head);
      while (t.find()) score += 6;
      if (score > bestScore && score >= needed) {
        bestScore = score;
        best = (Integer) rule[0];
      }
    }
    return best;
  }

  /** Ergebnis der Typ-Wertung. */
  static final class TypeGuess {
    String name = T_GENERAL;
    boolean sure;
    boolean payable;
    /** Ueberschrift, an der der Typ erkannt wurde, oder "". */
    String heading = "";
  }

  /** Die Zeile ist eine Ueberschrift, die die Dokumentart nennt ("Gehaltsabrechnung Mai"). */
  static boolean headline(String line) {
    for (Pattern p : HEADING_PATTERNS) if (p.matcher(line).matches()) return true;
    return false;
  }

  static TypeGuess guessType(String text, List<String> lines) {
    java.util.Map<String, Integer> score = new java.util.LinkedHashMap<>();
    java.util.Map<String, String> head = new java.util.HashMap<>();
    int limit = Math.min(lines.size(), 120);
    for (int i = 0; i < limit; i++) {
      String l = lines.get(i);
      if (l.length() > 100 || SENTENCE.matcher(l).find()) continue;
      if (l.endsWith(".") || l.endsWith(",") || l.endsWith("-")) continue;
      int c = l.codePointAt(0);
      if (Character.isLowerCase(c)) continue;
      for (int h = 0; h < HEADINGS.length; h++) {
        if (!HEADING_PATTERNS[h].matcher(l).matches()) continue;
        String type = (String) HEADINGS[h][0];
        if (!head.containsKey(type)) {
          head.put(type, l);
          // Weit vorn = Titel des Dokuments; spaeter ist es eher eine Zwischenueberschrift
          score.merge(type, i < 45 ? 6 : 2, Integer::sum);
          if (score.size() == 1 && i < 45) score.merge(type, 2, Integer::sum);
        }
        break;
      }
    }
    for (int i = 0; i < TYPE_HINTS.length; i++) {
      if (HINT_PATTERNS[i].matcher(text).find()) {
        score.merge((String) TYPE_HINTS[i][0], (Integer) TYPE_HINTS[i][1], Integer::sum);
      }
    }
    TypeGuess g = new TypeGuess();
    g.payable = score.getOrDefault(T_INVOICE, 0) >= 3 || score.getOrDefault(T_RECEIPT, 0) >= 3;
    int best = 0;
    int second = 0;
    for (java.util.Map.Entry<String, Integer> e : score.entrySet()) {
      int v = e.getValue();
      if (v > best) {
        second = best;
        best = v;
        g.name = e.getKey();
      } else if (v > second) {
        second = v;
      }
    }
    if (best < 3) {
      g.name = T_GENERAL;
      return g;
    }
    g.sure = best >= 6 && best - second >= 2;
    g.heading = head.getOrDefault(g.name, "");
    return g;
  }

  /** Erstes gueltiges Datum in einem Textstueck oder null. */
  static LocalDate parseFirstDate(String s, LocalDate notAfter) {
    List<LocalDate> all = parseDates(s, notAfter, null, false);
    return all.isEmpty() ? null : all.get(0);
  }

  /**
   * Alle gueltigen Daten in einem Textstueck, in Lesereihenfolge.
   *
   * @param ignore Daten, die nie Dokumentdatum sind (gelernt), oder null
   * @param skipBirth Daten hinter "geb.", "Geburtsdatum" usw. ueberspringen
   */
  static List<LocalDate> parseDates(
      String s, LocalDate notAfter, java.util.Set<LocalDate> ignore, boolean skipBirth) {
    List<LocalDate> out = new ArrayList<>();
    List<int[]> found = new ArrayList<>(); // {position, y, m, d}
    Matcher m = DATE_ISO.matcher(s);
    while (m.find()) {
      found.add(new int[] {m.start(), toInt(m.group(1)), toInt(m.group(2)), toInt(m.group(3))});
    }
    m = DATE_NUMERIC.matcher(s);
    while (m.find()) {
      int y = toInt(m.group(3));
      if (m.group(3).length() == 2) y += 2000;
      found.add(new int[] {m.start(), y, toInt(m.group(2)), toInt(m.group(1))});
    }
    m = DATE_WORDS.matcher(s);
    while (m.find()) {
      found.add(new int[] {m.start(), toInt(m.group(3)), monthOf(m.group(2)), toInt(m.group(1))});
    }
    found.sort((a, b) -> Integer.compare(a[0], b[0]));
    for (int[] f : found) {
      LocalDate d = safeDate(f[1], f[2], f[3]);
      if (d == null) continue;
      if (d.getYear() < 1990) continue;
      if (notAfter != null && d.isAfter(notAfter)) continue;
      if (ignore != null && ignore.contains(d)) continue;
      if (skipBirth && BIRTH_BEFORE.matcher(s.substring(Math.max(0, f[0] - 30), f[0])).find()) continue;
      out.add(d);
    }
    return out;
  }

  static LocalDate detectDate(List<String> lines, LocalDate today) {
    return detectDate(lines, today, null);
  }

  /**
   * Dokumentdatum: 1. hinter "Datum", ", den" usw. (auch Folgezeile), 2. sonst das erste Datum der
   * letzten 13 Monate, 3. sonst das erste plausible. Geburtsdaten und gelernte Daten zaehlen nie.
   */
  static LocalDate detectDate(List<String> lines, LocalDate today, java.util.Set<LocalDate> ignore) {
    LocalDate limit = today == null ? null : today.plusDays(1);
    LocalDate labelled = labelledDate(lines, limit, ignore);
    if (labelled != null) return labelled;
    List<LocalDate> all = allDates(lines, today, ignore, 50);
    if (today != null) {
      for (LocalDate d : all) if (!d.isBefore(today.minusMonths(13))) return d;
    }
    // "Stand Dezember 2025" ist besser als ein altes Datum aus dem Fliesstext
    for (String l : lines) {
      Matcher m = STAND.matcher(l);
      if (!m.find()) continue;
      int month = m.group(1) != null ? monthOf(m.group(1)) : toInt(m.group(2));
      int year = toInt(m.group(3));
      LocalDate d = safeDate(year < 100 ? 2000 + year : year, month, 1);
      if (d != null && (limit == null || !d.isAfter(limit))) return d;
    }
    return all.isEmpty() ? null : all.get(0);
  }

  /** Datum hinter "Datum", in der Spalte "Datum:" oder hinter dem Ort; null = keins. */
  private static LocalDate labelledDate(
      List<String> lines, LocalDate limit, java.util.Set<LocalDate> ignore) {
    for (int i = 0; i < lines.size(); i++) {
      String l = lines.get(i);
      Matcher m = DATE_WORD.matcher(l);
      if (m.find()) {
        List<LocalDate> d = parseDates(l.substring(m.end()), limit, ignore, true);
        if (d.isEmpty() && DATE_LABEL.matcher(l).find() && i + 1 < lines.size()) {
          d = parseDates(lines.get(i + 1), limit, ignore, true);
        }
        if (!d.isEmpty()) return d.get(0);
      }
    }
    String column = columnValue(lines, "(?:datum|rechnungsdatum|angebotsdatum|belegdatum)");
    if (!column.isEmpty()) {
      List<LocalDate> d = parseDates(column, limit, ignore, true);
      if (!d.isEmpty()) return d.get(0);
    }
    for (String l : lines) {
      Matcher m = PLACE_DATE.matcher(l);
      if (!m.find()) continue;
      List<LocalDate> d = parseDates(l.substring(m.end()), limit, ignore, true);
      if (!d.isEmpty() && l.length() < m.end() + 25) return d.get(0);
    }
    return null;
  }

  /** Alle plausiblen Daten (ohne Geburtsdaten und gelernte), Lesereihenfolge, ohne Doppelte. */
  static List<LocalDate> allDates(
      List<String> lines, LocalDate today, java.util.Set<LocalDate> ignore, int max) {
    LocalDate limit = today == null ? null : today.plusDays(1);
    List<LocalDate> out = new ArrayList<>();
    for (String l : lines) {
      for (LocalDate d : parseDates(l, limit, ignore, true)) {
        if (!out.contains(d)) out.add(d);
        if (out.size() >= max) return out;
      }
    }
    return out;
  }

  static LocalDate detectDue(String text) {
    return detectDue(text, null, true);
  }

  /**
   * Frist im Text: Datum hinter "zahlbar bis", "fällig am", "spätestens" usw. oder "innerhalb von
   * N Tagen" (ab Dokumentdatum). Daten vor dem Dokumentdatum werden uebergangen.
   *
   * @param all false: nur eine ausdrueckliche Faelligkeit ("ist am … fällig") gelten lassen
   */
  static LocalDate detectDue(String text, LocalDate docDate, boolean all) {
    Matcher a = DUE_AFTER.matcher(text);
    while (a.find()) {
      LocalDate d = parseFirstDate(a.group(1), null);
      if (d != null && (docDate == null || !d.isBefore(docDate))) return d;
    }
    if (!all) return null;
    Matcher m = DUE.matcher(text);
    while (m.find()) {
      int end = Math.min(text.length(), m.end() + 30);
      LocalDate d = parseFirstDate(text.substring(m.end(), end), null);
      if (d != null && (docDate == null || !d.isBefore(docDate))) return d;
    }
    if (docDate != null) {
      Matcher r = DUE_DAYS.matcher(text);
      while (r.find()) {
        String near = text.substring(Math.max(0, r.start() - 90), Math.min(text.length(), r.end() + 90));
        if (!PAYISH.matcher(near).find() || near.toLowerCase(Locale.GERMAN).contains("widerruf")) continue;
        int days = toInt(r.group(1));
        if (days > 0 && days <= 120) return docDate.plusDays(days);
      }
    }
    return null;
  }

  /** Endbetrag. Der groesste Betrag im Text zaehlt nur bei Rechnung und Kassenbon. */
  static String detectAmount(String text, String docType) {
    if (docType.equals(T_RECEIPT)) {
      // Haeufigster Betrag: ein einzelner Lesefehler ("372,80") faellt so nicht auf
      Matcher m = RECEIPT_SUM.matcher(text);
      String best = "";
      int bestCount = 1;
      while (m.find()) {
        int n = count(text, m.group(1));
        if (n > bestCount && parseAmount(m.group(1)) > 0) {
          best = m.group(1);
          bestCount = n;
        }
      }
      if (!best.isEmpty()) return normalizeAmount(best);
    }
    for (int i = 0; i < AMOUNT_LABELS.length; i++) {
      Matcher m = AMOUNT_LABELS[i].matcher(text);
      String last = null;
      while (m.find()) last = m.group(1);
      if (last != null) return normalizeAmount(last);
    }
    String premium = largest(PREMIUM, text);
    if (!premium.isEmpty()) return premium;
    boolean pay = docType.equals(T_INVOICE) || docType.equals(T_RECEIPT);
    return pay ? largest(AMOUNT_EUR, text) : "";
  }

  private static int count(String text, String part) {
    int n = 0;
    for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) n++;
    return n;
  }

  private static String largest(Pattern p, String text) {
    Matcher m = p.matcher(text);
    double best = -1;
    String bestText = "";
    while (m.find()) {
      String hit = m.group(1) != null ? m.group(1) : m.group(2);
      double v = parseAmount(hit);
      if (v > best) {
        best = v;
        bestText = hit;
      }
    }
    return bestText.isEmpty() ? "" : normalizeAmount(bestText);
  }

  static String normalizeAmount(String s) {
    double v = parseAmount(s);
    if (v < 0) return "";
    return String.format(Locale.GERMANY, "%,.2f €", v);
  }

  static double parseAmount(String s) {
    try {
      return Double.parseDouble(s.replace(".", "").replace(" ", "").replace(",", "."));
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  /** Ein moeglicher Absender mit Punkten. */
  private static final class Candidate {
    String name;
    int count;
    int score;
  }

  static String detectSender(List<String> lines) {
    return detectSender(lines, String.join("\n", lines), null);
  }

  /**
   * Absender per Punktewertung: Firmenname mit Rechtsform, Behoerde oder bekannte Einrichtung. Es
   * zaehlt, wie weit oben und wie oft der Name steht und ob er schon bekannt ist. Gelernte
   * Merkmale (USt-IdNr., Internet-Adresse) gehen vor.
   */
  static String detectSender(List<String> lines, String text, ArchiveConfig config) {
    for (int i = 0; i < Math.min(lines.size(), 30); i++) {
      Matcher m = SENDER_LABEL.matcher(lines.get(i));
      if (m.find()) return tidySender(m.group(1));
    }
    if (config != null) {
      ArchiveConfig.Item marked = SenderNames.findByMarks(config, text);
      if (marked != null) return marked.name;
    }
    java.util.Map<String, Candidate> found = new java.util.LinkedHashMap<>();
    for (int i = 0; i < lines.size(); i++) {
      String l = lines.get(i);
      boolean weak = NOT_SENDER_LINE.matcher(l).matches();
      int place = i < 5 ? 4 : i < 25 ? 2 : 0;
      for (String name : companies(l)) addCandidate(found, name, weak ? -4 : place + 1);
      if (i < 25 && !weak && l.length() <= 30) {
        // Logo: Der Name steht allein in einer Zeile
        Rulebook.Known logo = Rulebook.exactly(l);
        if (logo != null) addCandidate(found, logo.name, place + 3);
      }
      if (i < 25 && !weak && l.length() < 90) {
        Matcher city = CITY_ORG.matcher(l);
        if (city.matches()) addCandidate(found, city.group(1), place);
        else if (companies(l).isEmpty()
            && ORG.matcher(l).matches()
            && !l.matches("(?i).*(?:www\\.|@|https?:).*")
            && !SENTENCE.matcher(l).find()
            && !RECIPIENT.matcher(l).matches()
            && (i == 0 || !RECIPIENT.matcher(lines.get(i - 1)).matches())) {
          addCandidate(found, tidySender(l), place);
        }
      }
    }
    Candidate best = null;
    int bestScore = Integer.MIN_VALUE;
    for (java.util.Map.Entry<String, Candidate> e : found.entrySet()) {
      Candidate c = e.getValue();
      int score = c.score + Math.min(c.count, 6);
      // "Vertragspartner Musterfirma GmbH" und "Musterfirma GmbH": die haeufigere Form gewinnt
      for (java.util.Map.Entry<String, Candidate> o : found.entrySet()) {
        if (o != e && o.getKey().endsWith(" " + e.getKey())) score += Math.min(o.getValue().count, 3);
      }
      if (Details.isParent(c.name, text)) score -= 20; // "comdirect – eine Marke der Commerzbank AG"
      if (config != null && SenderNames.find(config, c.name) != null) score += 3;
      else if (Rulebook.known(c.name) != null) score += 2;
      if (score > bestScore) {
        bestScore = score;
        best = c;
      }
    }
    // Nichts Brauchbares: kommt ein bekannter Kurzname im Text vor?
    if ((best == null || bestScore <= 1) && config != null) {
      String known = SenderNames.mentioned(config, text);
      if (!known.isEmpty()) return known;
    }
    if (best == null || bestScore < 0) {
      Rulebook.Known known = Rulebook.byDomain(text);
      for (int i = 0; known == null && i < Math.min(lines.size(), 25); i++) {
        String l = lines.get(i);
        if (l.length() <= 50 && !NOT_SENDER_LINE.matcher(l).matches() && !isSentence(l)) known = Rulebook.known(l);
      }
      if (known == null) known = Rulebook.mentioned(lines);
      return known == null ? "" : known.name;
    }
    return best.name;
  }

  private static void addCandidate(java.util.Map<String, Candidate> found, String name, int score) {
    String key = SenderRules.normalize(name);
    if (key.length() < 2) return;
    Candidate c = found.get(key);
    if (c == null) {
      c = new Candidate();
      c.name = name;
      c.score = score;
      found.put(key, c);
    }
    c.count++;
    c.score = Math.max(c.score, score);
  }

  /** Firmennamen mit Rechtsform in einer Zeile, z. B. "Musterbank GmbH & Co KG". */
  static List<String> companies(String line) {
    List<String> out = new ArrayList<>();
    Matcher m = LEGAL.matcher(line);
    int from = 0;
    while (m.find()) {
      String before = line.substring(from, m.start()).trim();
      from = m.end();
      String[] words = before.split(" ");
      int start = words.length;
      for (int i = words.length - 1; i >= 0 && words.length - i <= 6; i--) {
        String w = words[i];
        boolean last = i == words.length - 1;
        if (w.isEmpty()) break;
        if (!last && w.matches(".*[:,;·•|)\"“„]$")) break;
        boolean joiner = w.equals("&") || w.equals("+") || w.equals("und");
        if (joiner) {
          // "Karten und Konten GmbH": nur, wenn davor noch ein grossgeschriebenes Wort steht
          if (last || i == 0 || !Character.isUpperCase(words[i - 1].codePointAt(0))) break;
          if (NAME_STOP.matcher(words[i - 1]).matches()) break;
          continue;
        }
        boolean capital = !Character.isLowerCase(w.codePointAt(0));
        // "Zum Anker GmbH" am Zeilenanfang gehoert zum Namen, "Vertrag der Musterfirma GmbH" nicht
        boolean stop = NAME_STOP.matcher(w).matches() && !(i == 0 && capital && from == m.end() && !allCaps(w) && w.length() > 2 && words.length <= 4);
        if (stop || (!capital && !last)) break;
        start = i;
      }
      if (start >= words.length) continue;
      String name = String.join(" ", Arrays.asList(words).subList(start, words.length));
      name = name.replaceAll("^[^\\p{L}\\p{N}]+", "");
      if (name.length() < 2 || name.matches("[\\d ./-]+")) continue;
      // Lohnabrechnung: "SV-AG-Anteil Gesamtkosten Zus. AG" = Arbeitgeber, keine Aktiengesellschaft
      if (NO_COMPANY.matcher(name).matches()) continue;
      String legal = m.group().trim();
      out.add(nice(name) + " " + legal.replaceAll("(?i)gmbh", "GmbH"));
    }
    return out;
  }

  private static boolean allCaps(String s) {
    return s.equals(s.toUpperCase(Locale.GERMAN)) && !s.equals(s.toLowerCase(Locale.GERMAN));
  }

  /** GROSSBUCHSTABEN lesbar machen, kurze Woerter (IKEA, XYZ) bleiben. */
  static String nice(String s) {
    if (!allCaps(s)) return s;
    StringBuilder sb = new StringBuilder();
    for (String w : s.split(" ")) {
      if (sb.length() > 0) sb.append(' ');
      sb.append(w.length() <= 4 ? w : w.charAt(0) + w.substring(1).toLowerCase(Locale.GERMAN));
    }
    return sb.toString();
  }

  private static final Pattern OFFICE =
      Pattern.compile("(?u)^((?:Finanzamt|Landratsamt|Amtsgericht|Jobcenter) (?:(?:Bad|Sankt|St\\.) )?\\p{Lu}[\\p{L}-]+(?:[ -](?:\\p{Lu}\\p{Ll}{3,}|am \\p{Lu}\\p{L}+|I{1,3})(?=$))?)(?![\\p{L}]).*");

  static String tidySender(String s) {
    String first = SENDER_SPLIT.split(s, 2)[0].trim();
    // Rechtsformen bleiben, ueberzaehlige Satzzeichen weg
    first = first.replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}.)]+$", "");
    List<String> companies = companies(first);
    if (first.length() > 40 && !companies.isEmpty()) first = companies.get(0);
    Matcher office = OFFICE.matcher(first);
    if (office.matches()) return office.group(1); // ohne das, was die Erkennung noch angehaengt hat
    String practice = Details.practice(first);
    if (!practice.isEmpty()) return practice;
    if (first.length() > 40) {
      int cut = first.lastIndexOf(' ', 40);
      first = first.substring(0, cut > 15 ? cut : 40).trim();
      first = first.replaceAll("(?iu)(?:\\s+(?:dr\\.?|prof\\.?|med\\.?|&|und|der|die|das|für|von|am|im|in|-))+$", "");
    }
    return first;
  }

  static String detectSubject(List<String> lines) {
    return detectSubject(lines, "");
  }

  /** Betreff: Beschriftung, Zeile ueber der Anrede, sonst die Ueberschrift des Dokuments. */
  static String detectSubject(List<String> lines, String heading) {
    for (int i = 0; i < Math.min(lines.size(), 60); i++) {
      Matcher m = SUBJECT_LABEL.matcher(lines.get(i));
      if (m.find()) return tidySubject(m.group(1));
    }
    // Briefe: Betreffzeile steht direkt ueber der Anrede
    for (int i = 0; i < lines.size(); i++) {
      if (SALUTATION.matcher(lines.get(i)).matches()) {
        for (int j = i - 1; j >= Math.max(0, i - 3); j--) {
          String c = lines.get(j);
          if (c.length() < 4) continue;
          if (ADDRESSY.matcher(c).matches() || RECIPIENT.matcher(c).matches()) continue;
          if (c.endsWith(":") || c.matches("[^:]{2,30}:.*\\d.*") || c.matches("(?i)seite \\d.*")) continue;
          if (parseFirstDate(c, null) != null && c.length() < 30) continue;
          return titleOf(c);
        }
        break;
      }
    }
    return titleOf(heading);
  }

  /** Ueberschrift als kurzer Betreff: ohne "Stand …", Nummern, Datum; AGB abgekuerzt. */
  static String titleOf(String line) {
    if (line == null) return "";
    String t = line.trim().replaceAll("\\s+", " ");
    if (t.matches("(?iu)^allgemeine (?:geschäfts)-?bedingungen.*")) return "AGB";
    t = t.replaceAll("(?iu)[\\s_(|·–-]*(?<!\\p{L})stand\\s*:?\\s*[\\p{L}\\d].*$", "");
    t = t.replaceAll("(?iu)\\s+(?:vom|per|datum)\\s*:?\\s*\\d.*$", "");
    t = t.replaceAll("(?iu)[\\s,:-]*(?:nr\\.?|nummer|no\\.?)\\s*:?\\s*\\S*\\d.*$", "");
    // Kennung am Ende ("Angebot AG1234"), aber Jahreszahlen bleiben ("Stromabrechnung 2026")
    t = t.replaceAll("\\s+(?!(?:19|20)\\d{2}$)[\\p{Lu}/-]{0,6}[\\d][\\p{Lu}\\d/.-]{2,}$", "");
    t = t.replaceAll("(?iu)\\s+seite \\d.*$", "");
    t = t.replaceAll("^[^\\p{L}\\p{N}]+|[\\s:;,_|·–-]+$", "");
    // "Ihre Mobilfunk-Rechnung" -> "Mobilfunk-Rechnung"
    t = t.replaceFirst("(?iu)^(?:ihre?|unsere?)\\s+(?=[\\p{L}-]*(?:rechnung|abrechnung|vertrag|angebot|bescheid|bescheinigung)(?!\\p{L}))", "");
    return tidySubject(nice(t));
  }

  /**
   * Betreff aus dem Namen einer importierten Datei, z. B. "Infomappe_Festsaal (1).pdf" →
   * "Infomappe Festsaal". Nichtssagende Namen ("Scan_0001", "document") geben "".
   */
  public static String titleFromFileName(String name, String sender) {
    if (name == null) return "";
    String t = name.replaceFirst("(?i)\\.pdf$", "").replaceAll("[_+]+|%20", " ");
    t = t.replaceAll("\\(\\d+\\)", " ");
    t = t.replaceAll("(?<!\\d)(?:\\d{4}-\\d{2}-\\d{2}|\\d{1,2}\\.\\d{1,2}\\.\\d{2,4}|(?:19|20)\\d{6})(?!\\d)", " ");
    if (sender != null && sender.trim().length() >= 3) {
      t = t.replaceAll("(?iu)(?<!\\p{L})" + Pattern.quote(sender.trim()) + "(?!\\p{L})", " ");
    }
    t = t.replaceAll("\\s+", " ").replaceAll("^[\\s,.;-]+|[\\s,.;-]+$", "");
    if (t.matches("(?iu)(?:adobe |cam)?scan(?:ner)?.*|img.*|image.*|document.*|dokument.*|doc\\s?\\d*|file.*|download.*|print.*|import.*|aufnahme.*|unbenannt.*|untitled.*|whatsapp.*|pdf.*|anhang.*|attachment.*")) {
      return "";
    }
    int letters = 0;
    for (int i = 0; i < t.length(); i++) if (Character.isLetter(t.charAt(i))) letters++;
    return letters >= 4 && letters * 10 >= t.replace(" ", "").length() * 6 ? tidySubject(t) : "";
  }

  static String tidySubject(String s) {
    String t = s.trim().replaceAll("\\s+", " ");
    if (t.length() > 60) {
      int cut = t.lastIndexOf(' ', 60);
      t = t.substring(0, cut > 30 ? cut : 60).trim();
    }
    return t;
  }

  /** Nummer hinter einer Beschriftung, auch wenn Beschriftungen und Werte in Spalten stehen. */
  static String number(String label, String text, List<String> lines) {
    Matcher m = Pattern.compile("(?iu)(?<!\\p{L})" + label + "(?-i)" + NO).matcher(text);
    while (m.find()) {
      String v = m.group(1).trim();
      if (m.group().indexOf('\n') >= 0 && m.group().trim().split("\\n")[0].trim().endsWith(":")
          && !columnValue(lines, label).isEmpty()) {
        break; // Spaltensatz: Wert steht weiter unten
      }
      if (parseFirstDate(v, null) == null && v.matches(".*\\d.*")) return v;
    }
    String c = columnValue(lines, label);
    return c.matches(".*\\d.*") && c.length() <= 30 && parseFirstDate(c, null) == null ? c : "";
  }

  /**
   * Spaltensatz: erst alle Beschriftungen ("Kundennr.:", "Datum:"), danach in gleicher Reihenfolge
   * die Werte. Gibt den Wert zur Beschriftung zurueck oder "".
   */
  static String columnValue(List<String> lines, String label) {
    Pattern p = Pattern.compile("(?iu)^" + label + "\\s*:?$");
    for (int i = 0; i < lines.size(); i++) {
      if (!p.matcher(lines.get(i)).matches() || !lines.get(i).endsWith(":")) continue;
      int a = i;
      while (a > 0 && lines.get(a - 1).endsWith(":") && lines.get(a - 1).length() < 35) a--;
      int b = i;
      while (b + 1 < lines.size() && lines.get(b + 1).endsWith(":") && lines.get(b + 1).length() < 35) b++;
      int n = b - a + 1;
      int v = b + 1 + (i - a);
      if (n >= 2 && v < lines.size()) return lines.get(v);
    }
    return "";
  }

  static int detectProfile(String lower, String[] profileNames) {
    if (profileNames == null) return -1;
    int found = -1;
    for (int i = 0; i < profileNames.length && i < 2; i++) {
      String n = profileNames[i] == null ? "" : profileNames[i].trim().toLowerCase(Locale.GERMAN);
      if (n.length() < 2) continue;
      boolean hit = false;
      for (String part : n.split("\\s+")) {
        if (part.length() >= 3
            && Pattern.compile("(?iu)\\b" + Pattern.quote(part) + "\\b").matcher(lower).find()) {
          hit = true;
          break;
        }
      }
      if (hit) {
        if (found >= 0) return 2; // beide Namen kommen vor: Haushalt
        found = i;
      }
    }
    return found;
  }

  private static int toInt(String s) {
    try {
      return Integer.parseInt(s);
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  private static LocalDate safeDate(int y, int m, int d) {
    try {
      return LocalDate.of(y, m, d);
    } catch (Exception e) {
      return null;
    }
  }

  static int monthOf(String word) {
    String w = word.toLowerCase(Locale.GERMAN);
    String[][] keys = {
      {"jan"}, {"feb"}, {"mär", "mae", "mar"}, {"apr"}, {"mai", "may"}, {"jun"},
      {"jul"}, {"aug"}, {"sep"}, {"okt", "oct"}, {"nov"}, {"dez", "dec"}
    };
    for (int i = 0; i < keys.length; i++) {
      for (String k : keys[i]) if (w.startsWith(k)) return i + 1;
    }
    return -1;
  }

  /**
   * Dateiname wie im Original: "Datum Absender Betreff.pdf", z. B.
   * "2026-12-03 Stadtwerke Stromabrechnung.pdf". Verbotene Zeichen werden entfernt.
   */
  public static String fileName(LocalDate date, String sender, String subject) {
    String d = date != null ? date.toString() : LocalDate.now().toString();
    String name =
        ArchiveConfig.clean(d + " " + (sender == null ? "" : sender) + " " + (subject == null ? "" : subject));
    return (name.isEmpty() ? d : name) + ".pdf";
  }

  /** Von Hand eingegebener Dateiname: bereinigen und ".pdf" sicherstellen. */
  public static String manualFileName(String input) {
    String n = ArchiveConfig.clean(input == null ? "" : input.replaceFirst("(?i)\\.pdf$", ""));
    return n.isEmpty() ? "" : n + ".pdf";
  }

  public static int indexOf(String[] values, String value) {
    int i = Arrays.asList(values).indexOf(value);
    return Math.max(i, 0);
  }
}
