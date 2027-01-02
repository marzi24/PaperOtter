package de.papernest.drive;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Feinschliff nach der Erkennung: Was macht dieses Schreiben fuer den Nutzer unterscheidbar? Beim
 * Zeugnis Schulart und Klasse, beim Fahrzeugbrief das Auto, bei Rechnung und Kassenbon das, wofuer
 * bezahlt wurde, bei der Versicherung die Kuendigung.
 */
final class Details {

  private Details() {}

  private static final Pattern SCHOOL =
      Pattern.compile(
          "(?iu)(?<![\\p{L}-])(berufsschule|berufskolleg|berufsfachschule|grundschule|hauptschule|werkrealschule|realschule|gemeinschaftsschule"
              + "|gesamtschule|gymnasium|gymnasiums|fachoberschule|fachschule|technikerschule|meisterschule|hochschule|universität)(?!\\p{L})");
  private static final Pattern GRADE =
      Pattern.compile("(?iu)(?<!\\p{L})(klassenstufe|klasse|jahrgangsstufe)\\s*:?\\s*(\\d{1,2})(?!\\d)");

  private static final Pattern CANCELLED =
      Pattern.compile(
          "(?iu)bestätigen\\s+(?:wir\\s+)?(?:ihnen\\s+)?(?:hiermit\\s+)?(?:die|ihre|den eingang ihrer)\\s+kündigung|kündigungsbestätigung"
              + "|bestätigung\\s+(?:ihrer|der)\\s+kündigung|vertragsaufhebung|(?:wurde|wird|ist)\\s+(?:fristgerecht\\s+)?gekündigt\\s+zum");

  /** Automarken, in der Schreibweise fuer den Dateinamen. */
  private static final String[] CARS = {
    "Abarth", "Alfa Romeo", "Audi", "BMW", "BYD", "Citroën", "Cupra", "Dacia", "Fiat", "Ford", "Honda", "Hyundai", "Jaguar",
    "Jeep", "Kia", "Land Rover", "Lexus", "Mazda", "Mercedes-Benz", "Mini", "Mitsubishi", "Nissan", "Opel", "Peugeot", "Polestar",
    "Porsche", "Renault", "Seat", "Skoda", "Smart", "Subaru", "Suzuki", "Tesla", "Toyota", "Volkswagen", "Volvo", "VW"
  };

  static void refine(Classifier.Result r, String text, List<String> lines, ArchiveConfig config) {
    String kind = r.kind == null ? "" : r.kind.name;
    if (kind.equals("Zeugnis Schule und Studium")) {
      school(r, lines);
    } else if (kind.equals("Fahrzeugpapiere")) {
      vehiclePapers(r, text, lines);
    } else if (r.kind != null && r.docType.equals(Classifier.T_CONTRACT) && CANCELLED.matcher(text).find()) {
      r.subject = "Kündigung " + r.kind.name;
    }
    if (r.docType.equals(Classifier.T_RECEIPT) || r.docType.equals(Classifier.T_INVOICE)) paid(r, text, lines);
  }

  // ------------------------------------------------------------------ Zeugnis

  private static void school(Classifier.Result r, List<String> lines) {
    if (!r.subject.isEmpty() && !r.subject.toLowerCase(Locale.GERMAN).startsWith("zeugnis")) return; // "Abschlusszeugnis"
    String type = "";
    String grade = "";
    for (int i = 0; i < Math.min(lines.size(), 25); i++) {
      String l = lines.get(i);
      Matcher m = SCHOOL.matcher(l);
      if (type.isEmpty() && m.find()) type = capital(m.group(1).replaceFirst("(?iu)gymnasiums$", "Gymnasium"));
      m = GRADE.matcher(l);
      if (grade.isEmpty() && m.find()) grade = capital(m.group(1)) + " " + m.group(2);
    }
    r.subject = ("Zeugnis " + type + " " + grade).trim().replaceAll(" +", " ");
  }

  // ------------------------------------------------------------------ Fahrzeug

  private static void vehiclePapers(Classifier.Result r, String text, List<String> lines) {
    String car = car(lines);
    String t = text.toLowerCase(Locale.GERMAN);
    String what = r.subject;
    if (t.matches("(?s).*(?:f ?ahrzeugbrief|zulassungsbescheinigung teil ii(?!i)).*")) what = "Fahrzeugbrief";
    else if (t.matches("(?s).*(?:f ?ahrzeugschein|zulassungsbescheinigung teil i(?!i)).*")) what = "Fahrzeugschein";
    if (!car.isEmpty() && !what.toLowerCase(Locale.GERMAN).contains(car.toLowerCase(Locale.GERMAN))) what = (what + " " + car).trim();
    r.subject = what;
    // Hersteller ist nicht der Absender
    Rulebook.Known k = Rulebook.known(r.sender);
    if (k != null) {
      for (String c : CARS) if (k.name.toLowerCase(Locale.GERMAN).contains(c.toLowerCase(Locale.GERMAN))) r.sender = "";
    }
  }

  /** "CUPRA LEON SP E-HYBRID180" -> "Cupra Leon"; "" wenn keine Marke dasteht. */
  static String car(List<String> lines) {
    String brandOnly = "";
    for (String l : lines) {
      for (String c : CARS) {
        Matcher m = Pattern.compile("(?iu)^(?:[^\\p{L}]*\\p{L}?\\.?\\d?[^\\p{L}]*\\s)?" + Pattern.quote(c) + "(?![\\p{L}])\\s*([\\p{L}\\d][\\p{L}\\d-]*)?").matcher(l);
        if (!m.find()) continue;
        String model = m.group(1) == null ? "" : m.group(1);
        if (model.length() < 2 || model.matches("(?iu)ag|gmbh|bank|deutschland|vin|e")) {
          if (brandOnly.isEmpty()) brandOnly = c;
          continue;
        }
        String nice = model.matches(".*\\d.*") || model.length() <= 2 ? model : model.substring(0, 1).toUpperCase(Locale.GERMAN) + model.substring(1).toLowerCase(Locale.GERMAN);
        return c + " " + nice;
      }
    }
    return brandOnly;
  }

  /**
   * Ordner eines eigenen Autos im Auto-Bereich: alle wichtigen Woerter des Ordnernamens ("Cupra
   * Leon ST") kommen im Text vor; ein kurzes Kuerzel wie "ST" darf fehlen.
   */
  static ArchiveConfig.Item vehicleFolder(ArchiveConfig c, List<ArchiveConfig.Item> selectable, ArchiveConfig.Item root, String text) {
    if (root == null) return null;
    String t = " " + FilingRules.fold(text).replaceAll("[^a-z0-9]+", " ") + " ";
    ArchiveConfig.Item best = null;
    int bestScore = 0;
    for (ArchiveConfig.Item it : selectable) {
      if (!root.id.equals(it.parent)) continue;
      int hits = 0;
      boolean all = true;
      for (String w : FilingRules.fold(it.name).split("[^a-z0-9]+")) {
        if (w.length() < 2) continue;
        if (t.contains(" " + w + " ")) hits += w.length();
        else if (w.length() > 2) all = false;
      }
      if (all && hits >= 4 && hits > bestScore) {
        best = it;
        bestScore = hits;
      }
    }
    return best;
  }

  /**
   * Unterordner fuer eine Person ("Steuererklärung › Alex"), wenn genau einer der Namen im Text
   * vor einem Nachnamen steht oder nur eine Person vorkommt.
   */
  static ArchiveConfig.Item personFolder(ArchiveConfig c, List<ArchiveConfig.Item> selectable, ArchiveConfig.Item folder, String text) {
    if (folder == null) return null;
    ArchiveConfig.Item hit = null;
    for (ArchiveConfig.Item it : selectable) {
      if (!folder.id.equals(it.parent)) continue;
      String n = it.name.trim();
      if (!n.matches("\\p{Lu}\\p{Ll}{2,14}") || Rulebook.known(n) != null) continue;
      if (!Pattern.compile("(?u)(?<![\\p{L}-])" + Pattern.quote(n) + "\\s+\\p{Lu}\\p{Ll}").matcher(text).find()) continue;
      if (hit != null) return null; // beide kommen vor: nicht raten
      hit = it;
    }
    return hit;
  }

  // ------------------------------------------------------------------ Bezahltes

  private static final Pattern PLAIN =
      Pattern.compile("(?iu)(?:rechnung|kassenbon|quittung|beleg|kassenbeleg|bon|verkauf|rechnung/quittung|privatrechnung|honorarrechnung)?");

  private static void paid(Classifier.Result r, String text, List<String> lines) {
    boolean receipt = r.docType.equals(Classifier.T_RECEIPT);
    Items.Found items = Items.find(lines, receipt);
    r.items.addAll(items.names);
    String kind = r.kind == null ? "" : r.kind.name;
    String base = "";
    if (kind.equals("Arztrechnung")) {
      boolean dentist = text.toLowerCase(Locale.GERMAN).contains("zahn");
      base = dentist ? "Zahnarztrechnung" : "Arztrechnung";
      String treatment = treatment(text);
      if (!treatment.isEmpty()) {
        r.subject = base + " " + treatment;
        if (!r.items.contains(treatment)) r.items.add(0, treatment);
        r.subjectWeak = false;
        return;
      }
      if (PLAIN.matcher(r.subject.trim()).matches()) r.subject = base;
      return;
    }
    String now = r.subject.trim();
    if (!PLAIN.matcher(now).matches() && !(receipt && r.kind != null && !r.kind.periodic())) return;
    if (receipt) base = hasHeading(lines, "quittung") ? "Quittung" : "Kassenbon";
    else base = "Rechnung";
    String what = items.summary;
    // Quittung fuer ein Papier: die Dokumentart sagt schon, worum es geht
    if (what.isEmpty() && r.kind != null && !r.kind.generic && !PLAIN.matcher(now).matches()) what = now;
    r.subject = (base + " " + what).trim();
    r.subjectWeak = what.isEmpty();
  }

  private static boolean hasHeading(List<String> lines, String word) {
    for (int i = 0; i < Math.min(lines.size(), 40); i++) {
      if (lines.get(i).toLowerCase(Locale.GERMAN).matches("[^\\p{L}]*" + word + "(?!\\p{L}).{0,20}")) return true;
    }
    return false;
  }

  private static final Pattern TREATMENT =
      Pattern.compile(
          "(?iu)(?<!\\p{L})(?:professionelle\\s+)?(zahnreinigung|prophylaxe|wurzelbehandlung|füllung(?:en)?|zahnersatz|implantat|krone|brücke|zahnspange|aufbissschiene"
              + "|impfung|vorsorgeuntersuchung|ultraschall|röntgen|physiotherapie|osteopathie|akupunktur|laboruntersuchung|reiseimpfung|attest)(?!\\p{L})");

  /** Behandlung aus der Leistungszeile, nicht aus der Begruendung ("wegen … Zahnersatz"). */
  private static String treatment(String text) {
    Matcher m = TREATMENT.matcher(text);
    return m.find() ? capital(m.group(1)) : "";
  }

  // ------------------------------------------------------------------ Absender

  private static final Pattern PRACTICE =
      Pattern.compile("(?iu)^(?:.*?(?<!\\p{L}))?((?:tierarzt|tierärztliche |zahnarzt|arzt|gemeinschafts|haus-?arzt|kinderarzt|frauenarzt|physiotherapie)?-?(?:gemeinschafts)?praxis)(?!\\p{L})\\s*(.*)$");
  private static final Pattern TITLES =
      Pattern.compile("(?iu)(?<!\\p{L})(?:prof|dr|med|dent|vet|rer|nat|msc|m\\.sc|dipl|fr|hr|frau|herr|inh|ing)\\.?(?=[\\s.,]|$)");

  /**
   * "Zahnärztliche Gemeinschaftspraxis Dr. Maria Linde &amp; Max Reuter" -&gt; "Praxis Linde
   * Reuter". "" wenn es keine Praxis ist oder keine Namen dabeistehen.
   */
  static String practice(String line) {
    Matcher m = PRACTICE.matcher(line.trim());
    if (!m.matches()) return "";
    String rest = m.group(2).split(",|\\d|•|·|\\|")[0];
    if (rest.trim().isEmpty() || !rest.matches("(?iu).*(?:dr\\.|&|und ).*|\\p{Lu}\\p{Ll}+ \\p{Lu}\\p{Ll}+\\s*")) return "";
    List<String> names = new ArrayList<>();
    for (String part : rest.split("(?iu)\\s*(?:&|\\+|/|(?<!\\p{L})und(?!\\p{L}))\\s*")) {
      String[] w = TITLES.matcher(part).replaceAll(" ").replaceAll("[.\\s]+", " ").trim().split(" ");
      String last = w[w.length - 1];
      if (last.length() < 3 || !Character.isUpperCase(last.codePointAt(0))) continue;
      if (!names.contains(last)) names.add(last);
    }
    if (names.isEmpty() || names.size() > 4) return "";
    String what = m.group(1).toLowerCase(Locale.GERMAN).startsWith("tier") ? "Tierarztpraxis " : "Praxis ";
    return what + String.join(" ", names);
  }

  /** Steht im Text "… – eine Marke der NAME", ist NAME nur die Mutterfirma. */
  static boolean isParent(String company, String text) {
    return Pattern.compile("(?iu)(?:marke|geschäftsbereich|zweigniederlassung|tochter(?:gesellschaft|unternehmen)?|unternehmen)\\s+de[rs]\\s+" + Pattern.quote(company))
        .matcher(text)
        .find();
  }

  private static String capital(String s) {
    String l = s.toLowerCase(Locale.GERMAN);
    return l.substring(0, 1).toUpperCase(Locale.GERMAN) + l.substring(1);
  }
}
