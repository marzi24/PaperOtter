package de.papernest.drive;

import java.util.ArrayList;
import java.util.List;

/**
 * Entscheidet, wohin ein Dokument vorgeschlagen wird und welchen Typ es bekommt. Reihenfolge, das
 * Genauere zuerst:
 *
 * <ol>
 *   <li>eigene Regel mit genauen Bedingungen
 *   <li>gelernt: dieser Absender und diese Dokumentart
 *   <li>im Standardregelwerk von Hand gewaehlter Ordner fuer diese Dokumentart
 *   <li>eigene Regel nur auf den Absender
 *   <li>gelernt: dieser Absender
 *   <li>Ordner, der heisst wie der Absender
 *   <li>gelernt: diese Dokumentart bei einem anderen Absender
 *   <li>Standardregelwerk: Themenbereich und passender Unterordner
 * </ol>
 *
 * <p>4 und 5 gelten nicht, wenn ihr Ordner erkennbar fuer eine andere Dokumentart da ist.
 */
public final class Filing {

  /** Vorschlag. Leere/null-Felder: nichts aendern. */
  public static final class Decision {
    public ArchiveConfig.Item folder;
    public String typeId = "";
    public String profileId = "";
    public String reason = "";
    public FilingRules.Rule rule;
    /** Gelerntes Betreff-Muster oder "". */
    public String subjectTemplate = "";
  }

  private Filing() {}

  /**
   * Ablage vorschlagen. Liegt unter dem gefundenen Ordner noch einer fuer die Person oder das Auto
   * im Dokument, wird der genommen.
   */
  public static Decision decide(
      ArchiveConfig config,
      SenderRules learned,
      List<ArchiveConfig.Item> selectable,
      Classifier.Result result,
      String sender,
      String shortSender,
      String subject,
      String text,
      String typeName) {
    Decision d = choose(config, learned, selectable, result, sender, shortSender, subject, text, typeName);
    // "Lohnabrechnungen › 2026" gelernt: gemeint ist der Ordner darueber, das Jahr kommt von selbst
    if (d.rule == null) d.folder = aboveYear(config, selectable, d.folder);
    // Eigene Regeln und Gelerntes gelten genau so, wie sie sind
    if (d.folder == null || d.rule != null || d.reason.startsWith("wie bisher")) return d;
    String clean = ReadFix.text(text);
    if (result != null && result.kind != null && result.kind.topic == VEHICLE) {
      List<ArchiveConfig.Item> chain = config.chain(d.folder);
      ArchiveConfig.Item car = Details.vehicleFolder(config, selectable, chain.isEmpty() ? null : chain.get(0), clean);
      if (car != null) {
        ArchiveConfig.Item fit = FolderGuess.below(result.kind, selectable, car, config);
        d.folder = fit != null ? fit : car;
        return d;
      }
    }
    ArchiveConfig.Item person = Details.personFolder(config, selectable, d.folder, clean);
    if (person != null) d.folder = person;
    return d;
  }

  private static ArchiveConfig.Item aboveYear(
      ArchiveConfig config, List<ArchiveConfig.Item> selectable, ArchiveConfig.Item folder) {
    if (folder == null || !folder.name.matches("(?:19|20)\\d{2}")) return folder;
    ArchiveConfig.Item parent = ArchiveConfig.byId(selectable, folder.parent);
    return parent != null && !ArchiveConfig.yearFolder(config, parent, folder.name, null).isEmpty() ? parent : folder;
  }

  /** Themenbereich "03 Mobilität". */
  private static final int VEHICLE = 3;

  private static Decision choose(
      ArchiveConfig config,
      SenderRules learned,
      List<ArchiveConfig.Item> selectable,
      Classifier.Result result,
      String sender,
      String shortSender,
      String subject,
      String text,
      String typeName) {
    Decision d = new Decision();
    Rulebook.Kind kind = result == null ? null : result.kind;
    String kindName = kind == null ? "" : kind.name;
    FilingRules.Input in = new FilingRules.Input(sender, text, typeName, subject);
    in.kind = kindName;

    SenderRules.Rule exact = kind == null ? null : learned.findKind(shortSender, kindName);
    if (exact == null && kind != null) exact = learned.findKind(sender, kindName);
    if (exact != null) d.subjectTemplate = exact.subject;
    SenderRules.Rule byKind = kind == null ? null : learned.findKind(SenderRules.ANY, kindName);
    if (byKind != null && d.subjectTemplate.isEmpty()) d.subjectTemplate = byKind.subject;

    FilingRules.Rule rule = FilingRules.match(config, in, true);
    if (rule != null) return byRule(d, config, selectable, rule, true, result);
    if (exact != null && use(d, config, selectable, exact, true, result)) {
      d.reason = "wie bisher bei „" + exact.name + "“ · " + kindName;
      return d;
    }
    if (byKind != null && byKind.fixed && use(d, config, selectable, byKind, true, result)) {
      d.reason = "Standardregelwerk (angepasst): " + kindName;
      return d;
    }
    rule = FilingRules.match(config, in, false);
    if (rule != null && fits(config, kind, rule.categoryId)) {
      return byRule(d, config, selectable, rule, false, result);
    }
    SenderRules.Rule bySender = learned.find(sender);
    if (bySender == null) bySender = learned.find(shortSender);
    if (bySender != null
        && fits(config, kind, bySender.categoryId)
        && use(d, config, selectable, bySender, false, result)) {
      d.reason = "wie bisher bei „" + bySender.name + "“ (" + bySender.count + "× abgelegt)";
      return d;
    }
    ArchiveConfig.Item named = FolderGuess.senderFolder(config, selectable, shortSender);
    if (named != null) {
      d.folder = named;
      d.reason = "Ordner heißt wie der Absender";
      return d;
    }
    if (byKind != null && use(d, config, selectable, byKind, true, result)) {
      d.reason = "wie bisher: " + kindName;
      return d;
    }
    String category = result == null ? Classifier.CATEGORIES[0] : result.category;
    FolderGuess.Guess g = FolderGuess.guess(config, selectable, category, subject, kind);
    if (g != null) {
      d.folder = g.folder;
      d.reason = kind != null && !g.reason.isEmpty() ? "Standardregelwerk: " + kindName : g.reason;
    }
    return d;
  }

  private static Decision byRule(
      Decision d,
      ArchiveConfig config,
      List<ArchiveConfig.Item> selectable,
      FilingRules.Rule rule,
      boolean exact,
      Classifier.Result result) {
    d.rule = rule;
    d.folder = ArchiveConfig.byId(selectable, rule.categoryId);
    d.profileId = rule.profileId;
    ArchiveConfig.Item type = ArchiveConfig.byId(config.types, rule.typeId);
    // Regel nur auf den Absender: ein eindeutig erkannter Typ geht vor. Sonst wuerde jedes
    // Dokument einer Versicherung zur Rechnung, nur weil das erste eine war.
    if (type != null && (exact || result == null || result.acceptsLearnedType(type.name))) {
      d.typeId = type.id;
    }
    d.reason = "Regel „" + (rule.name.isEmpty() ? FilingRules.suggestName(rule) : rule.name) + "“";
    return d;
  }

  private static boolean use(
      Decision d,
      ArchiveConfig config,
      List<ArchiveConfig.Item> selectable,
      SenderRules.Rule r,
      boolean exact,
      Classifier.Result result) {
    ArchiveConfig.Item folder = ArchiveConfig.byId(selectable, r.categoryId);
    if (folder == null) return false; // Ordner gibt es nicht mehr
    d.folder = folder;
    d.profileId = r.profileId;
    ArchiveConfig.Item type = ArchiveConfig.byId(config.types, r.typeId);
    if (type == null || result == null) return true;
    // Fuer genau diese Dokumentart gelernt: gilt, ausser dieses Schreiben ist ausnahmsweise etwas
    // anderes (Beitragsrechnung statt Versicherungsschein)
    boolean accept =
        exact
            ? result.kind == null || result.docType.equals(result.kind.type)
            : result.acceptsLearnedType(type.name);
    if (accept) d.typeId = type.id;
    return true;
  }

  private static boolean fits(ArchiveConfig config, Rulebook.Kind kind, String folderId) {
    if (kind == null) return true;
    ArchiveConfig.Item it = config.category(folderId);
    return it == null || !Rulebook.folderIsForOther(kind, it.name);
  }

  /** Fuer die Uebersicht: Zielordner einer Dokumentart ohne bestimmten Absender. */
  public static ArchiveConfig.Item target(
      ArchiveConfig config, SenderRules learned, Rulebook.Kind kind) {
    List<ArchiveConfig.Item> selectable = new ArrayList<>(config.selectableCategories(null));
    SenderRules.Rule r = learned.findKind(SenderRules.ANY, kind.name);
    ArchiveConfig.Item it = r == null ? null : ArchiveConfig.byId(selectable, r.categoryId);
    if (it != null) return it;
    if (kind.topic < 0) return null;
    FolderGuess.Guess g =
        FolderGuess.guess(config, selectable, Classifier.CATEGORIES[kind.topic], "", kind);
    return g == null ? null : g.folder;
  }
}
