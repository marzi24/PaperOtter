package de.papernest.drive;

/**
 * Inhalt des Standardregelwerks. Eine Zeile je Dokumentart bzw. Absender, Auswertung in {@link
 * Rulebook}. Neue Zeilen einfach ergaenzen; die Unit-Tests pruefen das Format.
 */
final class RulebookData {

  private RulebookData() {}

  /**
   * Dokumentarten: {@code Name | Typ | Thema | Merker | Ordnerwoerter | Titelwoerter | Textwoerter}
   *
   * <ul>
   *   <li>Thema: P Persoenliches, W Wohnen, A Auto, F Finanzen, V Versicherungen, G Gesundheit,
   *       B Beruf, S Bildung, E Einkaeufe, O Behoerden/Steuern, R Freizeit/Reise, - keines
   *   <li>Merker: J jaehrlich (Betreff "Name 2026"), M monatlich ("Name November 2026"), * allgemein
   *       (Ordner haengt am Absender, nicht an der Art)
   *   <li>Titelwoerter: * am Anfang = beliebiger Wortteil davor
   *   <li>Textwoerter: + starkes Merkmal, - spricht dagegen
   * </ul>
   */
  static final String KINDS =
      """
      Stromabrechnung|Rechnung|W|J|strom,energie,nebenkosten,stadtwerke|stromabrechnung,stromrechnung,jahresabrechnung strom,abrechnung strom,energieabrechnung,verbrauchsabrechnung strom|zählerstand,kwh,arbeitspreis,grundpreis,stromsteuer,stromverbrauch,-gasverbrauch
      Gasabrechnung|Rechnung|W|J|gas,energie,heizung,nebenkosten,stadtwerke|gasabrechnung,gasrechnung,erdgasabrechnung,jahresabrechnung gas,abrechnung erdgas,verbrauchsabrechnung gas|zählerstand,brennwert,zustandszahl,gasverbrauch,erdgas,kwh
      Wasserabrechnung|Rechnung|W|J|wasser,nebenkosten,stadtwerke|wasserabrechnung,wasserrechnung,wassergebühren,abwassergebühren,wasser- und abwasser*|wasserverbrauch,abwasser,schmutzwasser,niederschlagswasser,wasserzähler
      Fernwärmeabrechnung|Rechnung|W|J|waerme,heizung,energie,nebenkosten|fernwärmeabrechnung,wärmeabrechnung,fernwärmerechnung|mwh,fernwärme,anschlusswert
      Heizkostenabrechnung|Rechnung|W|J|heizkosten,heizung,nebenkosten|heizkostenabrechnung,heiz- und warmwasser*,einzelabrechnung heizkosten,heiz-,warmwasser-*|heizkostenverteiler,warmwasserkosten,verbrauchseinheiten,grundkosten,verbrauchskosten
      Nebenkostenabrechnung|Rechnung|W|J|nebenkosten,betriebskosten|nebenkostenabrechnung,betriebskostenabrechnung,neben- und betriebskosten*,abrechnung der betriebskosten,abrechnung über betriebskosten,mietnebenkosten*|umlageschlüssel,verteilerschlüssel,vorauszahlungen,hausmeister,grundsteuer,müllabfuhr,wohnfläche
      Abschlagsplan|Brief|W|J|strom,energie,nebenkosten,stadtwerke|abschlagsplan,abschlagsanpassung,neuer abschlag,ihr neuer abschlag,änderung ihres abschlags,abschläge|monatlicher abschlag,abschlagsbetrag,abschlag
      Energieliefervertrag|Vertrag|W||strom,gas,energie,vertr|stromliefervertrag,gasliefervertrag,energieliefervertrag,auftragsbestätigung strom,vertragsbestätigung strom,vertragsbestätigung gas,willkommen bei ihrem stromanbieter|lieferbeginn,arbeitspreis,preisgarantie,kwh,zählernummer
      Strompreisanpassung|Brief|W|J|strom,energie,nebenkosten|preisanpassung strom,preisänderung strom,strompreisanpassung,gaspreisanpassung,preisänderung ihres*,anpassung ihres strompreises|arbeitspreis,sonderkündigungsrecht,kwh,neuer preis
      Mietvertrag|Vertrag|W||mietvertrag,wohnung,miete|mietvertrag,wohnraummietvertrag,wohnungsmietvertrag,mietvertrag für wohnräume,nachtrag zum mietvertrag,untermietvertrag,staffelmietvertrag|mietbeginn,kaltmiete,grundmiete,mietsache,kaution,vermieter,mieter
      Mieterhöhung|Brief|W||miete,wohnung|mieterhöhung,mieterhöhungsverlangen,anpassung der miete,mietanpassung,indexmiete*|ortsübliche vergleichsmiete,mietspiegel,neue miete,zustimmung zur mieterhöhung,verbraucherpreisindex
      Mietkündigung|Brief|W||miete,wohnung|kündigung des mietverhältnisses,kündigung der wohnung,kündigung mietvertrag,bestätigung ihrer kündigung wohnung|wohnungsübergabe,mietverhältnis,kaution
      Wohnungsübergabeprotokoll|Bescheinigung|W||uebergabe,mietvertrag,wohnung|übergabeprotokoll,wohnungsübergabeprotokoll,abnahmeprotokoll wohnung,wohnungsabnahme*|schlüsselübergabe,zählerstände,mängel,wohnungsgeberbestätigung
      Wohnungsgeberbestätigung|Bescheinigung|W||wohnung,mietvertrag,behoerde|wohnungsgeberbestätigung,wohnungsgeberbescheinigung|bundesmeldegesetz,wohnungsgeber,einzug
      Kaution|Bescheinigung|W||kaution,mietvertrag,wohnung|mietkaution,kautionsabrechnung,mietkautionsbürgschaft,kautionsbürgschaft,mietkautionskonto,kautionssparbuch|kaution,vermieter,bürgschaft
      Hausgeldabrechnung|Rechnung|W|J|hausgeld,eigentum,weg,nebenkosten|hausgeldabrechnung,wohngeldabrechnung,wirtschaftsplan,jahresabrechnung weg|eigentümergemeinschaft,instandhaltungsrücklage,erhaltungsrücklage,miteigentumsanteil,wohnungseigentümer
      Eigentümerversammlung|Brief|W|J|eigentum,weg,hausgeld|einladung zur eigentümerversammlung,protokoll der eigentümerversammlung,eigentümerversammlung,wohnungseigentümerversammlung|beschluss,tagesordnung,verwalter,miteigentumsanteile
      Handwerkerrechnung|Rechnung|W||handwerker,renovier,reparatur,haus|*handwerkerrechnung,rechnung reparatur,rechnung sanitär,rechnung elektroinstallation|arbeitslohn,anfahrt,monteurstunde,§ 35a,handwerkerleistung,lohnanteil,lohnkosten
      Schornsteinfeger|Rechnung|W|J|schornstein,heizung,nebenkosten,haus|kehrgebühren,schornsteinfeger*,feuerstättenbescheid,abgasmessung,messbescheinigung heizung|bezirksschornsteinfeger,feuerstätte,kehr- und überprüfungsordnung,abgaswegeüberprüfung
      Telefonrechnung|Rechnung|W|M|internet,telefon,handy,mobilfunk,kommunikation|mobilfunk-rechnung,mobilfunkrechnung,festnetz-rechnung,festnetzrechnung,telefonrechnung,internetrechnung,rechnung mobilfunk,rechnung festnetz,ihre rechnung für mobilfunk*|rufnummer,datenvolumen,flatrate,mobilfunk,festnetz,verbindungen,tarif,buchungskonto
      Mobilfunk- und Internetvertrag|Vertrag|W||internet,telefon,handy,mobilfunk,kommunikation,vertr|vertragszusammenfassung,auftragsbestätigung mobilfunk,auftragsbestätigung internet,mobilfunkvertrag,internetvertrag,auftragsbestätigung dsl,auftragsbestätigung glasfaser|mindestvertragslaufzeit,datenvolumen,download,upload,mbit/s,rufnummernmitnahme,router
      Rundfunkbeitrag|Rechnung|W|J|rundfunk,gez,nebenkosten,behoerde|rundfunkbeitrag,zahlung der rundfunkbeiträge,anmeldung rundfunkbeitrag,festsetzungsbescheid rundfunk*|+beitragsservice,beitragsnummer,ard zdf,rundfunkanstalt
      Müllgebühren|Bescheinigung|W|J|muell,abfall,nebenkosten,gebuehr|abfallgebühren*,müllgebühren*,abfallgebührenbescheid,müllgebührenbescheid|restmüll,biotonne,abfallwirtschaft,leerungen
      Grundbuchauszug|Bescheinigung|W||grundbuch,eigentum,haus|grundbuchauszug,auszug aus dem grundbuch,grundbuch von*,eintragungsnachricht|flurstück,bestandsverzeichnis,grundbuchamt,abteilung iii
      Kaufvertrag Immobilie|Vertrag|W||kaufvertrag,eigentum,immobilie,haus|grundstückskaufvertrag,wohnungskaufvertrag,kaufvertrag über eine eigentumswohnung,bauträgervertrag,bauvertrag,werkvertrag haus*|notar,auflassung,flurstück,grundbuch,kaufpreisfälligkeit
      Baufinanzierung|Vertrag|F||finanzierung,kredit,darlehen,immobilie|immobiliar-verbraucherdarlehen*,baufinanzierung,immobiliendarlehen,hypothekendarlehen,darlehensvertrag immobilien*|grundschuld,sollzinsbindung,beleihung,tilgung,annuität
      Kfz-Versicherung|Vertrag|V||kfz,auto|kfz-versicherung,kraftfahrzeugversicherung,autoversicherung,kraftfahrtversicherung,versicherungsschein kfz*,versicherungsschein kraftfahrt*,versicherungsschein zur kraftfahrt*,versicherungsschein zur kfz*,versicherungsschein zur autoversicherung|schadenfreiheitsklasse,sf-klasse,teilkasko,vollkasko,typklasse,regionalklasse,kennzeichen,fahrleistung
      Haftpflichtversicherung|Vertrag|V||haftpflicht|privathaftpflicht*,haftpflichtversicherung,versicherungsschein haftpflicht*,versicherungsschein zur haftpflicht*,versicherungsschein zur privathaftpflicht*|privathaftpflichtversicherung,personenschäden,sachschäden,vermögensschäden,-kennzeichen
      Hausratversicherung|Vertrag|V||hausrat|hausratversicherung,versicherungsschein hausrat*,versicherungsschein zur hausrat*,hausrat-versicherung|hausrat,einbruchdiebstahl,leitungswasser,elementarschäden,fahrraddiebstahl,unterversicherungsverzicht
      Rechtsschutzversicherung|Vertrag|V||rechtsschutz|rechtsschutzversicherung,versicherungsschein zur rechtsschutz*,versicherungsschein rechtsschutz*,rechtsschutz-versicherung|privat-rechtsschutz,verkehrs-rechtsschutz,berufs-rechtsschutz,deckungszusage
      Wohngebäudeversicherung|Vertrag|V||gebaeude,wohngebaeude,haus|wohngebäudeversicherung,gebäudeversicherung,versicherungsschein wohngebäude*,versicherungsschein zur wohngebäude*|gleitender neuwert,wert 1914,wohngebäude,elementarschäden
      Berufsunfähigkeitsversicherung|Vertrag|V|J|berufsunfaehig,leben,vorsorge|berufsunfähigkeitsversicherung,berufsunfähigkeits-versicherung,versicherungsschein berufsunfähigkeit*,selbständige berufsunfähigkeits*|berufsunfähigkeitsrente,berufsunfähigkeit
      Lebensversicherung|Vertrag|V|J|leben,vorsorge,rente|lebensversicherung,risikolebensversicherung,kapitallebensversicherung,versicherungsschein leben*|todesfall,rückkaufswert,überschussbeteiligung,bezugsberechtig
      Private Rentenversicherung|Vertrag|V|J|rente,vorsorge,leben,riester|riester-rente,riesterrente,rürup-rente,basisrente,private rentenversicherung,fondsgebundene rentenversicherung,wertmitteilung,standmitteilung*,jährliche mitteilung ihrer rentenversicherung|rentenfaktor,garantierte rente,fondsguthaben,überschussbeteiligung,zulage
      Unfallversicherung|Vertrag|V||unfall|unfallversicherung,versicherungsschein unfall*,versicherungsschein zur unfall*|invalidität,gliedertaxe,progression,unfallrente
      Krankenzusatzversicherung|Vertrag|V||krankenzusatz,zahnzusatz,krankenversicherung,kranken|zahnzusatzversicherung,krankenzusatzversicherung,krankentagegeldversicherung,stationäre zusatzversicherung*,pflegezusatzversicherung|zahnersatz,erstattung,zusatzversicherung
      Reiseversicherung|Vertrag|V||reise|reiserücktrittsversicherung,reiseversicherung,auslandskrankenversicherung,auslandsreisekrankenversicherung,reiseschutz*|auslandsreise,rücktransport,reiserücktritt
      Tierversicherung|Vertrag|V||tier,hund,katze|hundehaftpflicht*,tierhalterhaftpflicht*,tierkrankenversicherung,pferdehaftpflicht*,op-versicherung*|hund,katze,pferd,tierarzt
      Geräteversicherung|Vertrag|V||geraete,handy,garantie|handyversicherung,geräteversicherung,garantieverlängerung,geräteschutz*,fahrradversicherung|display,seriennummer,imei,rahmennummer
      Schadenmeldung|Brief|V||schaden|schadenmeldung,schadenanzeige,schadensmeldung,ihr schaden vom*,regulierung ihres schadens,schadenabrechnung|schadennummer,schaden-nr,schadentag,sachverständiger,selbstbeteiligung
      Versicherungsbeitrag|Rechnung|V|J||beitragsrechnung,beitragsanpassung,folgebeitragsrechnung,jahresbeitragsrechnung,beitragsmitteilung|versicherungsscheinnummer,versicherungsteuer,versicherungsnummer,-rundfunkbeitrag,-krankenkasse
      Krankenkasse Mitgliedschaft|Bescheinigung|G||krankenkasse,krankenversicherung|mitgliedsbescheinigung,mitgliedschaftsbescheinigung,versicherungsbescheinigung,bescheinigung über die mitgliedschaft,familienversicherung,fragebogen familienversicherung|krankenkasse,krankenversicherung,pflegeversicherung,versichertennummer
      Krankenkasse Beitrag|Bescheinigung|G|J|krankenkasse,krankenversicherung|beitragsbescheid,zusatzbeitrag*,anpassung des zusatzbeitrags,einstufung ihrer beiträge,beitragseinstufung|krankenkasse,krankenversicherung,pflegeversicherung,zusatzbeitrag,versichertennummer
      Krankenkasse Kostenübernahme|Bescheinigung|G||krankenkasse,krankenversicherung|kostenübernahme,kostenzusage,bewilligung,heil- und kostenplan*,erstattung ihrer kosten|krankenkasse,festzuschuss,versichertennummer,eigenanteil,bonusheft
      Arztrechnung|Rechnung|G||arzt,rechnung|arztrechnung,zahnarztrechnung,privatrechnung,privatliquidation,liquidation,honorarrechnung arzt,rechnung zahnarzt*,rechnung über ärztliche*|+goä,+goz,+bema,+zahnärztliches honorar,+ärztliches honorar,behandelte person,gemeinschaftspraxis,zahnreinigung,diagnose,ziffer,faktor,ärztliche leistung,behandlung
      Heil- und Kostenplan|Angebot|G||zahn,arzt|heil- und kostenplan,kostenvoranschlag zahn*,zahnersatz kostenplan|befund,regelversorgung,zahnersatz,zahnarzt
      Arztbrief|Brief|G||arzt,befund|arztbrief,entlassungsbrief,entlassbrief,entlassungsbericht,ärztlicher bericht,vorläufiger arztbrief,epikrise|diagnosen,anamnese,therapie,patient,befund,medikation
      Befund|Bescheinigung|G||befund,labor,arzt|befundbericht,laborbefund,laborbericht,radiologischer befund,mrt-befund,histologischer befund,befund vom*|referenzbereich,normbereich,probe,beurteilung,befund,patient
      Krankmeldung|Bescheinigung|G||krankmeldung,arzt,arbeit|arbeitsunfähigkeitsbescheinigung,krankmeldung,ärztliche bescheinigung zum bezug von krankengeld*|arbeitsunfähig,voraussichtlich,erstbescheinigung,folgebescheinigung
      Rezept|Bescheinigung|G||rezept,medikament|rezept,verordnung,heilmittelverordnung,privatrezept,brillenverordnung,verordnung von krankenhausbehandlung|dosierung,packung,verordnet,physiotherapie,pzn
      Überweisung Arzt|Bescheinigung|G||arzt|überweisungsschein|facharzt,überweisung an,vertragsarzt
      Impfnachweis|Bescheinigung|G||impf|impfbescheinigung,impfnachweis,impfzertifikat,impfausweis|impfstoff,charge,impfung
      Medikationsplan|Ausdruck|G||medikament|medikationsplan,bundeseinheitlicher medikationsplan|wirkstoff,dosierung,morgens
      Lohnabrechnung|Lohnabrechnung|B|M|lohn,gehalt,entgelt,verdienst|lohnabrechnung,gehaltsabrechnung,entgeltabrechnung,verdienstabrechnung,lohn- und gehaltsabrechnung,lohn-/gehaltsabrechnung,abrechnung der brutto*,bezügemitteilung,entgeltnachweis,lohn- und gehaltsnachweis,lohn/gehalt*|steuerklasse,gesamtbrutto,gesamt-brutto,auszahlungsbetrag,sv-brutto,steuer-brutto,personalnummer,kirchensteuer,netto-verdienst
      Lohnsteuerbescheinigung|Bescheinigung|B|J|lohnsteuer,steuer,lohn|ausdruck der elektronischen lohnsteuerbescheinigung,elektronische lohnsteuerbescheinigung,lohnsteuerbescheinigung|etin,bruttoarbeitslohn,einbehaltene lohnsteuer,großbuchstaben,transferticket
      Meldebescheinigung Sozialversicherung|Bescheinigung|B|M|sozialversicherung,rente,lohn|meldebescheinigung zur sozialversicherung,meldung zur sozialversicherung,meldebescheinigung nach § 25 deüv*,sozialversicherungsmeldung|beitragsgruppe,personengruppe,betriebsnummer,deüv,einzugsstelle
      Arbeitsvertrag|Vertrag|B||arbeitsvertrag,vertr|arbeitsvertrag,anstellungsvertrag,befristeter arbeitsvertrag,ausbildungsvertrag,berufsausbildungsvertrag,dienstvertrag,werkstudentenvertrag,praktikumsvertrag,änderungsvertrag,nachtrag zum arbeitsvertrag|probezeit,wöchentliche arbeitszeit,urlaubsanspruch,arbeitgeber,arbeitnehmer,vergütung,kündigungsfrist
      Betriebsübergang|Brief|B||vertr,arbeit|information über den betriebsübergang*,betriebsübergang,unterrichtung gemäß § 613a*|613a,arbeitsverhältnis,betriebsteil,erwerber
      Gehaltserhöhung|Brief|B||vertr,gehalt,lohn|gehaltserhöhung,entgelterhöhung,anpassung ihres gehalts,anpassung ihrer vergütung,sonderzahlung,bonuszahlung,bonusschreiben|arbeitgeber,jahresgehalt,bruttogehalt,monatsgehalt,vergütung
      Arbeitszeugnis|Bescheinigung|B||zeugnis|arbeitszeugnis,zwischenzeugnis,praktikumszeugnis,ausbildungszeugnis,dienstzeugnis|vollsten zufriedenheit,vollen zufriedenheit,verlässt uns,wünschen ihm,wünschen ihr,vorgesetzten
      Kündigung Arbeitsverhältnis|Brief|B||kuendigung,vertr,arbeit|kündigung des arbeitsverhältnisses,kündigung arbeitsvertrag,kündigung ihres arbeitsverhältnisses,aufhebungsvertrag,abwicklungsvertrag|arbeitsverhältnis,resturlaub,abfindung,agentur für arbeit
      Bewerbung|Brief|B||bewerb|bewerbung als*,bewerbung um*,ihre bewerbung*,lebenslauf,anschreiben,eingangsbestätigung ihrer bewerbung,einladung zum vorstellungsgespräch,vorstellungsgespräch|bewerbungsunterlagen,berufserfahrung,stellenangebot,stellenausschreibung,vorstellungsgespräch
      Arbeitszeitnachweis|Ausdruck|B|M|zeit,stunden,arbeit|zeitnachweis,arbeitszeitnachweis,stundennachweis,stundenzettel,monatsjournal,zeitkonto*|sollzeit,istzeit,gleitzeit,saldo,überstunden
      Reisekostenabrechnung|Rechnung|B|M|reisekosten,spesen|reisekostenabrechnung,spesenabrechnung,dienstreise*|verpflegungspauschale,kilometerpauschale,tagegeld,dienstreise
      Betriebliche Altersvorsorge|Vertrag|B|J|altersvorsorge,rente,vorsorge|betriebliche altersversorgung,betriebliche altersvorsorge,entgeltumwandlung*,direktversicherung,pensionskasse*,versorgungszusage|pensionskasse,versorgungswerk,entgeltumwandlung,metallrente,anwartschaft
      Vermögenswirksame Leistungen|Bescheinigung|F|J|vl,bauspar,depot,arbeit|vermögenswirksame leistungen,vl-bescheinigung,bescheinigung vermögenswirksame leistungen,anlage vl|5. vermbg,vermögenswirksam,arbeitgeber,sparzulage
      Arbeitslosengeld|Bescheinigung|O||arbeit,agentur,behoerde|bewilligungsbescheid arbeitslosengeld,arbeitslosengeld*,bescheid über arbeitslosengeld,arbeitsuchendmeldung,arbeitsbescheinigung,eingliederungsvereinbarung|agentur für arbeit,arbeitslosengeld,leistungssatz,bemessungsentgelt,kundennummer
      Elterngeld|Bescheinigung|O||elterngeld,kind,familie|elterngeldbescheid,elterngeld,antrag auf elterngeld,bescheid über elterngeld,elternzeit|elterngeldstelle,basiselterngeld,elterngeldplus,lebensmonat,bemessungszeitraum
      Kindergeld|Bescheinigung|O||kindergeld,kind,familie|kindergeld,kindergeldbescheid,festsetzung von kindergeld,antrag auf kindergeld|familienkasse,kindergeldnummer,festsetzung
      Mutterschutz|Bescheinigung|G||mutter,geburt,kind|mutterschaftsgeld,bescheinigung über den mutmaßlichen tag der entbindung,mutterschutz*|entbindungstermin,hebamme,mutterschaftsgeld,schutzfrist
      Einkommensteuerbescheid|Bescheinigung|O|J|steuererklaerung,steuerbescheid,einkommensteuer,steuer|bescheid für * über einkommensteuer*,einkommensteuerbescheid,bescheid über einkommensteuer*,steuerbescheid,bescheid für*einkommensteuer*|festgesetzt werden,zu versteuerndes einkommen,solidaritätszuschlag,erstattung,finanzamt,besteuerungsgrundlagen
      Einkommensteuererklärung|Allgemeines Dokument|O|J|steuererklaerung,einkommensteuer,steuer|einkommensteuererklärung,erklärung zur einkommensteuer,elster-übertragungsprotokoll,übertragungsprotokoll,vorabberechnung,voraussichtliche steuerberechnung,mantelbogen,hauptvordruck esta*|anlage n,anlage vorsorgeaufwand,telenummer,transferticket,werbungskosten,elster
      Steuervorauszahlung|Bescheinigung|O|J|steuererklaerung,steuer|vorauszahlungsbescheid,bescheid über vorauszahlungen,vorauszahlungen einkommensteuer*|vorauszahlung,finanzamt,vierteljahr
      Steuer-Identifikationsnummer|Bescheinigung|O||steuer,urkunde,ausweis|mitteilung der identifikationsnummer,zuteilung der identifikationsnummer*,steuerliche identifikationsnummer|bundeszentralamt für steuern,§ 139b,identifikationsnummer
      Grundsteuer|Bescheinigung|O|J|grundsteuer,steuer,haus|grundsteuerbescheid,grundsteuerwertbescheid,grundsteuermessbescheid,bescheid über grundbesitzabgaben,grundsteuer,bescheid über den grundsteuerwert*|hebesatz,grundbesitz,einheitswert,flurstück,messbetrag
      Kfz-Steuer|Bescheinigung|A|J|kfz-steuer,steuer,auto|kraftfahrzeugsteuerbescheid,bescheid über kraftfahrzeugsteuer,kraftfahrzeugsteuer,kfz-steuerbescheid,kfz-steuer|hauptzollamt,amtliches kennzeichen,kraftfahrzeugsteuer,hubraum
      Steuerberater|Rechnung|O|J|steuerberat,steuer|gebührenrechnung steuerberat*,rechnung steuerberat*,mitgliedsbeitrag lohnsteuerhilfe*|steuerberatervergütungsverordnung,stbvv,lohnsteuerhilfeverein
      Spendenbescheinigung|Bescheinigung|O|J|spende,steuer|zuwendungsbestätigung,spendenbescheinigung,bestätigung über geldzuwendungen*,spendenquittung,sammelbestätigung über*|steuerbegünstigte zwecke,zuwendung,§ 10b,gemeinnützig
      Bußgeldbescheid|Bescheinigung|A||bussgeld,strafe,auto,behoerde|bußgeldbescheid,anhörung im bußgeldverfahren,anhörungsbogen,verwarnung mit verwarnungsgeld,schriftliche verwarnung,verwarnungsgeld,zeugenfragebogen,strafzettel|ordnungswidrigkeit,tatzeit,tatort,verwarnungsgeld,überschreitung,punkte
      Personenstandsurkunde|Bescheinigung|P||urkunde,ausweis,standesamt,familie|geburtsurkunde,heiratsurkunde,eheurkunde,sterbeurkunde,abstammungsurkunde,lebenspartnerschaftsurkunde,eheregister*,auszug aus dem geburtenregister,beglaubigter registerausdruck*|standesamt,registernummer,eheschließung,geburtenregister
      Anmeldung Eheschließung|Bescheinigung|P||standesamt,hochzeit,heirat,urkunde|anmeldung der eheschließung,anmeldung eheschließung,anmeldung zur eheschließung,niederschrift über die anmeldung*|eheschließung,standesamt,namensführung,verlobte
      Ausweisdokument|Bescheinigung|P||ausweis,urkunde,pass|personalausweis,reisepass,führerschein,aufenthaltstitel,kinderreisepass,pin-brief*|ausweisnummer,pin-brief,online-ausweis,ausstellende behörde
      Meldebescheinigung|Bescheinigung|O||meldung,behoerde,wohnung,ausweis|meldebescheinigung,anmeldebestätigung,amtliche meldebestätigung*,erweiterte meldebescheinigung,anmeldung bei der meldebehörde|meldebehörde,einwohnermeldeamt,bürgeramt,hauptwohnung,einzugsdatum
      Führungszeugnis|Bescheinigung|O||fuehrungszeugnis,urkunde,behoerde|führungszeugnis,erweitertes führungszeugnis|bundesamt für justiz,bundeszentralregister,keine eintragung
      Vollmacht|Vertrag|P||vollmacht,vorsorge,urkunde|vorsorgevollmacht,vollmacht,generalvollmacht,bankvollmacht|bevollmächtigte,vollmachtgeber,widerruflich
      Patientenverfügung|Vertrag|P||patientenverf,vorsorge,vollmacht,urkunde|patientenverfügung,betreuungsverfügung,organspendeausweis|lebenserhaltende maßnahmen,behandlung,ärztlich
      Testament und Erbe|Allgemeines Dokument|P||erbe,testament,nachlass,urkunde|testament,erbschein,erbvertrag,letzter wille,nachlassverzeichnis,eröffnung des testaments,erbauseinandersetzung*|erblasser,nachlassgericht,erbe,erbengemeinschaft,vermächtnis
      Gerichtsschreiben|Brief|O||gericht,recht,behoerde|mahnbescheid,vollstreckungsbescheid,ladung,beschluss,urteil,klageschrift,förmliche zustellung|amtsgericht,landgericht,aktenzeichen,geschäftsstelle,klägerin,beklagte
      Anwaltsschreiben|Brief|O||anwalt,recht|vergütungsrechnung rechtsanwalt*,kostennote,mandatsvereinbarung,abmahnung|rechtsanwalt,rechtsanwältin,kanzlei,rvg,mandant,namens und in vollmacht
      Notarkosten|Rechnung|O||notar,eigentum,haus|notarkostenrechnung,kostenberechnung notar*,kostenberechnung gemäß §§*|gnotkg,geschäftswert,notar,beurkundung
      BAföG|Bescheinigung|S|J|bafoeg,studium,finanzierung|bafög-bescheid,bescheid über ausbildungsförderung,ausbildungsförderung*,bafög*,feststellungsbescheid darlehen|baföG,förderungsamt,bewilligungszeitraum,ausbildungsförderung,bundesverwaltungsamt
      Immatrikulationsbescheinigung|Bescheinigung|S||immatrikulation,bestaetigung,studium,zeugnis|immatrikulationsbescheinigung,studienbescheinigung,studienverlaufsbescheinigung,schulbescheinigung,exmatrikulationsbescheinigung|matrikelnummer,fachsemester,studiengang,wintersemester,sommersemester
      Notenspiegel|Bescheinigung|S||noten,leistung,zeugnis|notenspiegel,leistungsübersicht,leistungsnachweis,transcript of records,notenbescheinigung,notenübersicht|ects,credit points,modul,durchschnittsnote,matrikelnummer
      Zeugnis Schule und Studium|Bescheinigung|S||zeugnis,urkunde|zeugnis der*schule,zeugnis des*gymnasiums,halbjahresinformation,berufsschulzeugnis,abschlusszeugnis,abiturzeugnis,zeugnis der allgemeinen hochschulreife,jahreszeugnis,halbjahreszeugnis,schulzeugnis,bachelorzeugnis,bachelorurkunde,masterzeugnis,masterurkunde,gesellenbrief,facharbeiterbrief,prüfungszeugnis,diploma supplement,bachelor-urkunde,master-urkunde|gesamtnote,prüfungsausschuss,schuljahr,akademischer grad,ausbildungsberuf
      Studiengebühren|Rechnung|S||studiengebuehr,semesterbeitrag|semesterbeitrag,rückmeldung*,studiengebühren*,studierendenwerksbeitrag,gebührenbescheid studium|matrikelnummer,semester,studierendenwerk,rückmeldung
      Fortbildungszertifikat|Bescheinigung|B||fortbildung,weiterbildung,schulung,zertifikat,zeugnis|teilnahmebescheinigung,teilnahmebestätigung,zertifikat,certificate of*,schulungsnachweis,unterweisungsnachweis,seminarbescheinigung|teilgenommen,seminar,schulung,kursinhalte,lehrgang
      Kita und Schule|Brief|S||kita,kindergarten,schule,kind|elternbrief,kindergartenvertrag,betreuungsvertrag kita*,betreuungsvertrag,kita-gebühren*,kindergartengebühren|erzieher,klassenlehrer,elternabend,kindertagesstätte,elternbeitrag
      Kontoauszug|Allgemeines Dokument|F|M|kontoauszug,konto,bank|kontoauszug,kontoauszüge,auszug nr*,finanzstatus,giro kontoauszug,konto-auszug|alter saldo,neuer saldo,kontostand,buchungstag,wertstellung,dispositionskredit
      Kreditkartenabrechnung|Rechnung|F|M|kreditkarte,karte,bank|kreditkartenabrechnung,umsatzaufstellung,kartenabrechnung,monatsabrechnung kreditkarte,ihre kreditkartenabrechnung|kartennummer,verfügungsrahmen,kartenumsätze,mastercard,visa,belegdatum
      Bankvertrag|Vertrag|F||bank,konto,kreditkarte,vertr|antrag für eine*karte*,antrag für eine*card*,kontoeröffnungsantrag,eröffnungsantrag*,depoteröffnung*,eröffnung eines*kontos,girovertrag,rahmenvereinbarung*,antrag auf eine kreditkarte,kreditkartenantrag,freistellungsauftrag,kontovertrag,antrag*kreditkarte|kreditkarte,girokonto,kontoinhaber,karteninhaber,postident,verfügungsrahmen
      Preisverzeichnis Bank|Allgemeines Dokument|F||bank,konto|preis- und leistungsverzeichnis,entgeltinformation,entgeltaufstellung,informationsbogen für den einleger,änderung der allgemeinen geschäftsbedingungen bank*|einlagensicherung,kontoführung,zahlungskonto
      Kreditvertrag|Vertrag|F||kredit,darlehen,finanzierung|kreditvertrag,darlehensvertrag,ratenkredit*,ratenkreditvertrag,verbraucherdarlehensvertrag,finanzierungsvertrag,tilgungsplan|nettodarlehensbetrag,effektiver jahreszins,sollzinssatz,monatliche rate,tilgung
      Wertpapierabrechnung|Allgemeines Dokument|F||wertpapier,depot,trade,aktie|wertpapierabrechnung*,wertpapier abrechnung*,sparplanausführung,sparplan-ausführung,abrechnung sparplan,orderausführung,ordereröffnung*,dividendengutschrift,ausschüttung*,erträgnisgutschrift,abrechnung ausführung*|isin,wkn,stück,ausführungskurs,kurswert,handelsplatz,orderprovision
      Depotauszug|Allgemeines Dokument|F|J|depot,wertpapier|depotauszug,jahresdepotauszug,depotübersicht,vermögensübersicht,ex-post-kosteninformation,kosteninformation*|isin,stück,kurswert,depotnummer,depotwert
      Jahressteuerbescheinigung|Bescheinigung|F|J|steuer,depot,bank|jahressteuerbescheinigung,steuerbescheinigung,erträgnisaufstellung,verlustbescheinigung,nichtveranlagungs*|kapitalerträge,sparer-pauschbetrag,kapitalertragsteuer,anlage kap,solidaritätszuschlag
      Bausparvertrag|Vertrag|F|J|bauspar|bausparvertrag,bausparurkunde,bausparkontoauszug,jahreskontoauszug bauspar*,bausparantrag|bausparsumme,zuteilung,bausparguthaben,bausparkasse,wohnungsbauprämie
      Renteninformation|Allgemeines Dokument|F|J|rente,vorsorge|renteninformation,rentenauskunft,versicherungsverlauf,rentenbescheid,kontenklärung*,feststellung der im versicherungsverlauf*|deutsche rentenversicherung,entgeltpunkte,regelaltersrente,versicherungsnummer,rentenanpassung
      Schufa-Auskunft|Allgemeines Dokument|F||schufa,bonitaet,bank|schufa-auskunft,bonitätsauskunft,datenkopie*,schufa-bonitätsauskunft|schufa,basisscore,bonität,auskunftei
      Inkasso|Rechnung|F||inkasso,mahnung|inkassoschreiben,zahlungsaufforderung,letzte mahnung vor*,forderungsaufstellung,forderung der firma*|inkasso,hauptforderung,inkassokosten,verzugszinsen,gläubiger
      Fahrzeugkaufvertrag|Vertrag|A||kaufvertrag,auto|kaufvertrag für ein gebrauchtes*,kaufvertrag kfz,kaufvertrag über ein*fahrzeug*,verbindliche bestellung*fahrzeug*,kfz-kaufvertrag,fahrzeugbestellung,gebrauchtwagen-kaufvertrag,kaufvertrag pkw|fahrgestellnummer,fin,erstzulassung,kilometerstand,laufleistung,fahrzeugschein,kennzeichen
      Leasingvertrag|Vertrag|A||leasing,vertr,auto|leasingvertrag,leasing-antrag,leasingantrag,privatleasing*,auto-abo*|leasingrate,leasingnehmer,laufleistung,sonderzahlung,restwert
      Werkstattrechnung|Rechnung|A||werkstatt,reparatur,service,wartung|werkstattrechnung,rechnung inspektion*,auftragsbestätigung werkstatt*,werkstattauftrag,inspektionsrechnung|fahrgestellnummer,kilometerstand,km-stand,kennzeichen,arbeitswerte,ölwechsel,inspektion,bremsflüssigkeit,erstzulassung
      Reifen und Zubehör|Rechnung|A||reifen,zubehoer,auto|rechnung reifen*,reifenrechnung,reifeneinlagerung,räderwechsel|sommerreifen,winterreifen,felgen,einlagerung,dot,kompletträder
      Hauptuntersuchung|Bescheinigung|A||tuev,hauptuntersuchung,auto|untersuchungsbericht,hauptuntersuchung*,prüfbericht hauptuntersuchung,bericht über die hauptuntersuchung,hu-bericht,änderungsabnahme*,anbauabnahme*|§ 29 stvzo,ohne festgestellte mängel,geringe mängel,erhebliche mängel,nächste hu,abgasuntersuchung,prüfplakette
      Fahrzeugpapiere|Bescheinigung|A||fahrzeugpapier,zulassung,auto|zulassungsbescheinigung*,fahrzeugschein,fahrzeugbrief,coc-papier*,eg-übereinstimmungsbescheinigung,certificate of conformity,allgemeine betriebserlaubnis,teilegutachten|erstzulassung,amtliches kennzeichen,typgenehmigung,fahrzeughalter,hubraum
      Unfallgutachten|Bescheinigung|A||unfall,schaden,gutachten,auto|schadengutachten,schadensgutachten,kfz-gutachten,unfallbericht,europäischer unfallbericht,fahrzeugbewertung|wiederbeschaffungswert,reparaturkosten,restwert,merkantiler minderwert,unfallhergang
      Tankbeleg|Kassenbon|A||tank,auto|tankbeleg,tankquittung,ladebeleg,laderechnung,rechnung ladevorgänge*|zapfsäule,liter,super e5,super e10,diesel,ladevorgang,säule
      Mitgliedschaft Automobilclub|Brief|A|J|adac,auto,mitglied|mitgliedsbeitrag automobilclub,adac mitgliedschaft*,adac-mitgliedschaft*,beitragsrechnung adac*|+adac,mitgliedsnummer,pannenhilfe
      Bestellbestätigung|Allgemeines Dokument|E||bestellung,einkauf,rechnung|bestellbestätigung,ihre bestellung*,vielen dank für ihre bestellung,auftragsbestätigung bestellung*,versandbestätigung|bestellnummer,lieferadresse,voraussichtliche lieferung,warenkorb,versandkosten
      Lieferschein|Allgemeines Dokument|E||lieferschein,bestellung|lieferschein,packzettel,paketschein,rücksendeschein,retourenschein,retourenlabel,einlieferungsbeleg|lieferdatum,artikelnummer,menge,paketnummer,sendungsnummer
      Garantie und Gewährleistung|Bescheinigung|E||garantie,gewaehrleistung|garantieurkunde,garantiekarte,garantiezertifikat,garantiebedingungen,garantieschein,reparaturbericht,reparaturauftrag|garantiezeit,seriennummer,kaufdatum,garantiegeber
      Gutschrift|Rechnung|E||gutschrift,rechnung|gutschrift,rechnungskorrektur,stornorechnung,storno-rechnung,erstattung ihrer bestellung,rückerstattung|erstattet,gutgeschrieben,ursprüngliche rechnung,storno
      Bedienungsanleitung|Ausdruck|E||anleitung,handbuch|bedienungsanleitung,gebrauchsanweisung,montageanleitung,aufbauanleitung,benutzerhandbuch,betriebsanleitung,installationsanleitung,user manual|sicherheitshinweise,lieferumfang,inbetriebnahme,technische daten
      Fluggastdokument|Ausdruck|R||urlaub,reise,flug|bordkarte,boarding pass,e-ticket*,elektronisches ticket,flugbestätigung,passenger receipt,itinerary*|flugnummer,boarding,gate,abflug,passagier,gepäck
      Bahnticket|Ausdruck|R||urlaub,reise,bahn|online-ticket,fahrkarte,handy-ticket,sitzplatzreservierung,reiseverbindung,deutschlandticket*|+deutsche bahn,wagen,sitzplatz,hinfahrt,rückfahrt,ice,zugbindung
      Hotelbuchung|Bescheinigung|R||urlaub,reise,hotel|buchungsbestätigung,reservierungsbestätigung,hotelrechnung,ihre buchung*,booking confirmation,ferienwohnung mietvertrag*,ferienhaus*|check-in,check-out,anreise,abreise,übernachtung,doppelzimmer,gäste,unterkunft
      Reiseunterlagen|Bescheinigung|R||urlaub,reise|reisebestätigung,reiseunterlagen,reisesicherungsschein,sicherungsschein,pauschalreise*,chartervertrag*,yachtcharter*,mietwagen*,mietwagenvertrag,rental agreement|reiseveranstalter,reisepreis,reiseteilnehmer,abflughafen,charter,mietwagen,anzahlung
      Eintrittskarte|Ausdruck|R||ticket,feier,freizeit,konzert|eintrittskarte,ticket*,konzertkarte,print@home*,tageskarte|einlass,veranstaltungsort,sitzplatz,reihe,block
      Vereinsmitgliedschaft|Vertrag|R|J|verein,sport,mitglied|aufnahmeantrag,mitgliedsantrag,beitrittserklärung,mitgliedsbeitrag,jahresbeitrag verein*,satzung|verein,vorstand,mitgliedsbeitrag,abteilung,mitgliederversammlung,satzung
      Fitnessstudio-Vertrag|Vertrag|R||sport,fitness,verein,vertr|fitnessvertrag,trainingsvertrag,mitgliedsvertrag,mitgliedschaftsvertrag,fitnessstudio*|fitnessstudio,trainingsbeginn,studio,mitgliedschaft,fitness
      Angel- und Jagdschein|Bescheinigung|R||angel,fischer,jagd|fischereischein,fischereierlaubnisschein,fischerprüfung*,angelkarte,erlaubnisschein zum fischfang*,jagdschein,gewässerschein|fischerei,gewässer,angel
      Tierarzt|Rechnung|P||tier,hund,katze|tierarztrechnung,rechnung tierarzt*,heimtierausweis|+got,tierarzt,tierärztin,hund,katze,chip-nr
      Hundesteuer|Bescheinigung|O|J|hund,tier,steuer|hundesteuerbescheid,hundesteuer,anmeldung hund*|hundemarke,hundesteuer,hundehalter
      Kündigungsbestätigung|Bescheinigung|-|*||kündigungsbestätigung,bestätigung ihrer kündigung,ihre kündigung,wir bestätigen ihre kündigung,bestätigung der kündigung|kündigung,vertragsende,bedauern
      Vertragsänderung|Brief|-|*||vertragsänderung,änderung ihres vertrags,preisanpassung,preisänderung,tarifänderung,änderung unserer agb*|sonderkündigungsrecht,ab dem,zustimmung
      SEPA-Lastschriftmandat|Vertrag|-|*||sepa-lastschriftmandat,sepa-mandat,erteilung einer einzugsermächtigung,lastschriftmandat|gläubiger-identifikationsnummer,mandatsreferenz,kontoinhaber
      Widerruf|Brief|-|*||widerruf,widerruf des vertrags*,widerrufsformular,muster-widerrufsformular|hiermit widerrufe
      Zugangsdaten|Brief|-|*||ihre zugangsdaten,zugangsdaten,ihre pin,ihr aktivierungscode,registrierungscode*,ihr passwort|benutzername,aktivierungscode,pin,registrierung
      Mahnung|Rechnung|-|*||mahnung,zahlungserinnerung,1. mahnung,2. mahnung,letzte mahnung,offene posten,offene rechnung|mahngebühr,offener betrag,überfällig,zahlungseingang
      Kaufvertrag|Vertrag|-|*||kaufvertrag,verbindliche bestellung,kaufbeleg|käufer,verkäufer,kaufpreis
      Angebot|Angebot|-|*||angebot,kostenvoranschlag,offerte,preisangebot,preisliste,preisinformation|+angebotsnummer,unverbindlich,bieten wir ihnen,angebotssumme,gültig bis
      Allgemeine Bedingungen|Allgemeines Dokument|-|*||allgemeine geschäftsbedingungen*,allgemeine versicherungsbedingungen*,allgemeine bedingungen*,nutzungsbedingungen*,datenschutzhinweise*,datenschutzerklärung*,datenschutzinformation*,hausordnung,produktinformationsblatt,informationsblatt zu versicherungsprodukten,widerrufsbelehrung|geltungsbereich,schlussbestimmungen,gerichtsstand
      Einladung|Brief|P|*|feier,einladung|einladung,herzliche einladung,save the date|feiern,rückmeldung bis,u.a.w.g
      """;

  /**
   * Bekannte Absender: {@code Thema | Kurzname | weitere Schreibweisen | Internet-Adressen}. Oeffentlich
   * bekannte Firmen und Einrichtungen; nur zum Wiedererkennen.
   */
  static final String SENDERS =
      """
      V|Allianz||allianz.de
      V|HUK-COBURG|huk coburg|huk.de
      V|HUK24||huk24.de
      V|DEVK||devk.de
      V|ERGO||ergo.de
      V|R+V|r+v versicherung,ruv|ruv.de
      V|AXA||axa.de
      V|Generali||generali.de
      V|SIGNAL IDUNA||signal-iduna.de
      V|Württembergische|württembergische versicherung|wuerttembergische.de
      V|WGV|wgv-versicherung,wgv versicherung,württembergische gemeinde-versicherung|wgv.de
      V|SV SparkassenVersicherung|sparkassenversicherung,sv sparkassen|sparkassenversicherung.de
      V|LVM|lvm versicherung|lvm.de
      V|VHV|vhv versicherung|vhv.de
      V|Gothaer||gothaer.de
      V|Debeka||debeka.de
      V|Barmenia||barmenia.de
      V|Zurich|zurich versicherung,zürich versicherung|zurich.de
      V|NÜRNBERGER|nürnberger versicherung|nuernberger.de
      V|Continentale||continentale.de
      V|Alte Leipziger||alte-leipziger.de
      V|Hallesche|hallesche krankenversicherung|hallesche.de
      V|Provinzial||provinzial.de
      V|ARAG||arag.de
      V|ROLAND|roland rechtsschutz|roland-rechtsschutz.de
      V|DA Direkt||da-direkt.de
      V|CosmosDirekt|cosmos versicherung|cosmosdirekt.de
      V|Verti||verti.de
      V|ADAC Versicherung|adac autoversicherung,adac versicherung|
      V|HanseMerkur|hanse merkur|hansemerkur.de
      V|die Bayerische||diebayerische.de
      V|Swiss Life||swisslife.de
      V|Stuttgarter|stuttgarter lebensversicherung|stuttgarter.de
      V|Volkswohl Bund||volkswohl-bund.de
      V|DKV|dkv deutsche krankenversicherung|dkv.com
      V|Janitos||janitos.de
      V|Haftpflichtkasse|die haftpflichtkasse|haftpflichtkasse.de
      V|GVV|gvv direkt|gvv.de
      V|Concordia|concordia versicherung|concordia.de
      V|Mecklenburgische||mecklenburgische.de
      V|Itzehoer||itzehoer.de
      V|Europa Versicherung||europa.de
      V|Hannoversche|hannoversche lebensversicherung|hannoversche.de
      V|Canada Life||canadalife.de
      V|Getsafe||hellogetsafe.com
      V|ottonova||ottonova.de
      G|AOK||aok.de
      G|Techniker Krankenkasse|die techniker|tk.de
      G|BARMER||barmer.de
      G|DAK-Gesundheit|dak gesundheit|dak.de
      G|IKK classic||ikk-classic.de
      G|KKH|kkh kaufmännische krankenkasse|kkh.de
      G|hkk|hkk krankenkasse|hkk.de
      G|SBK|siemens-betriebskrankenkasse|sbk.org
      G|Knappschaft||knappschaft.de
      G|mhplus||mhplus-krankenkasse.de
      G|HEK|hanseatische krankenkasse|hek.de
      G|Mobil Krankenkasse||mobil-krankenkasse.de
      G|Audi BKK||audibkk.de
      G|Bosch BKK||bosch-bkk.de
      G|VIACTIV||viactiv.de
      G|Pronova BKK||pronovabkk.de
      F|Sparkasse|kreissparkasse,stadtsparkasse,sparkasse|
      F|Volksbank|volksbank,vr bank,vr-bank,raiffeisenbank|
      F|comdirect||comdirect.de
      F|ING|ing-diba,ing diba|ing.de
      F|DKB|deutsche kreditbank|dkb.de
      F|Commerzbank||commerzbank.de
      F|Deutsche Bank||deutsche-bank.de
      F|Postbank||postbank.de
      F|TARGOBANK||targobank.de
      F|Santander|santander consumer bank|santander.de
      F|Consorsbank|bnp paribas|consorsbank.de
      F|Trade Republic||traderepublic.com
      F|Scalable Capital||scalable.capital
      F|N26||n26.com
      F|norisbank||norisbank.de
      F|Hanseatic Bank||hanseaticbank.de
      F|Barclays||barclays.de
      F|American Express||americanexpress.com
      F|Advanzia Bank|advanzia|advanzia.com
      F|Klarna||klarna.com
      F|PayPal||
      F|BW-Bank|baden-württembergische bank|bw-bank.de
      F|Schwäbisch Hall|bausparkasse schwäbisch hall|schwaebisch-hall.de
      F|Wüstenrot||wuestenrot.de
      F|LBS|lbs landesbausparkasse,landesbausparkasse|lbs.de
      F|flatexDEGIRO|flatex|flatex.de
      F|C24 Bank||c24.de
      F|Interhyp||interhyp.de
      F|Dr. Klein||drklein.de
      F|SCHUFA|schufa holding|schufa.de
      F|Union Investment||union-investment.de
      F|DekaBank|deka investment|deka.de
      F|Deutsche Rentenversicherung||deutsche-rentenversicherung.de
      W|EnBW||enbw.com
      W|E.ON|e.on energie|eon.de
      W|Vattenfall||vattenfall.de
      W|Yello|yello strom|yello.de
      W|EWE||ewe.de
      W|LichtBlick||lichtblick.de
      W|NATURSTROM||naturstrom.de
      W|Octopus Energy||octopusenergy.de
      W|Tibber||tibber.com
      W|Ostrom||ostrom.de
      W|eprimo||eprimo.de
      W|Netze BW||netze-bw.de
      W|Techem||techem.de
      W|ista||ista.com
      W|BRUNATA-METRONA|brunata metrona,brunata|brunata-metrona.de
      W|Minol||minol.de
      W|Vonovia||vonovia.de
      W|Beitragsservice|ard zdf deutschlandradio beitragsservice,beitragsservice von ard|rundfunkbeitrag.de
      W|Telekom|telekom deutschland,deutsche telekom|telekom.de
      W|Vodafone||vodafone.de
      W|O2|telefónica germany,o2 telefónica|o2online.de
      W|1&1|1&1 telecom,1 & 1,1&1 mobilfunk|1und1.de
      W|congstar||congstar.de
      W|freenet|freenet mobilfunk,mobilcom-debitel|freenet-mobilfunk.de
      W|klarmobil||klarmobil.de
      W|winSIM|drillisch online|winsim.de
      W|ALDI TALK||alditalk.de
      W|PŸUR|pyur|pyur.com
      W|NetCologne||netcologne.de
      W|M-net||m-net.de
      W|Deutsche Glasfaser||deutsche-glasfaser.de
      A|ADAC||adac.de
      A|TÜV SÜD||tuvsud.com
      A|TÜV NORD||tuev-nord.de
      A|TÜV Rheinland||tuv.com
      A|DEKRA||dekra.de
      A|GTÜ||gtue.de
      A|KÜS||kues.de
      A|ATU|a.t.u,auto-teile-unger|atu.de
      A|Euromaster||euromaster.de
      A|Vergölst||vergoelst.de
      A|reifen.com||reifen.com
      A|Volkswagen|volkswagen ag|volkswagen.de
      A|Volkswagen Bank|volkswagen financial services,volkswagen leasing|vwfs.de
      A|SEAT CUPRA|seat deutschland,cupra|
      A|Škoda|skoda auto deutschland|skoda-auto.de
      A|Mercedes-Benz|mercedes-benz ag|mercedes-benz.de
      A|BMW|bayerische motoren werke|bmw.de
      A|Audi|audi ag|audi.de
      A|Aral||aral.de
      A|Shell|shell deutschland|shell.de
      A|IONITY||ionity.eu
      A|SIXT||sixt.de
      A|Hauptzollamt||zoll.de
      A|Kraftfahrt-Bundesamt||kba.de
      O|Finanzamt||
      O|Bundeszentralamt für Steuern||bzst.de
      O|Agentur für Arbeit|bundesagentur für arbeit|arbeitsagentur.de
      O|Familienkasse||
      O|Jobcenter||
      O|Landratsamt||
      O|Bundesverwaltungsamt||bva.bund.de
      O|Bundesamt für Justiz||bundesjustizamt.de
      O|Amtsgericht||
      O|Vereinigte Lohnsteuerhilfe|lohnsteuerhilfe|vlh.de
      E|Amazon|amazon eu,amazon.de,amazon services|amazon.de
      E|IKEA|ikea deutschland|ikea.com
      E|MediaMarkt|media markt|mediamarkt.de
      E|SATURN||saturn.de
      E|OTTO|otto gmbh & co|otto.de
      E|Zalando||zalando.de
      E|eBay||ebay.de
      E|HORNBACH||hornbach.de
      E|OBI||obi.de
      E|BAUHAUS||bauhaus.info
      E|toom|toom baumarkt|toom.de
      E|hagebau|hagebaumarkt|hagebau.de
      E|Lidl||lidl.de
      E|ALDI|aldi süd,aldi nord|aldi-sued.de
      E|REWE||rewe.de
      E|EDEKA||edeka.de
      E|Kaufland||kaufland.de
      E|dm|dm-drogerie markt|dm.de
      E|ROSSMANN||rossmann.de
      E|DECATHLON||decathlon.de
      E|Cyberport||cyberport.de
      E|notebooksbilliger||notebooksbilliger.de
      E|ALTERNATE||alternate.de
      E|reichelt|reichelt elektronik|reichelt.de
      E|Conrad|conrad electronic|conrad.de
      E|Thomann||thomann.de
      E|Apple||
      E|Samsung|samsung electronics|samsung.com
      E|Bambu Lab||bambulab.com
      E|Breuninger||breuninger.com
      E|H&M|h & m|hm.com
      E|C&A||c-and-a.com
      E|XXXLutz||xxxlutz.de
      E|Höffner||hoeffner.de
      E|POCO||poco.de
      E|Tchibo||tchibo.de
      E|DHL|dhl paket|dhl.de
      E|Deutsche Post||deutschepost.de
      E|Hermes||myhermes.de
      E|DPD||dpd.com
      E|Fielmann||fielmann.de
      E|Engelhorn||engelhorn.de
      E|fahrrad.de|internetstores|fahrrad.de
      R|Deutsche Bahn|db fernverkehr,db vertrieb|bahn.de
      R|Lufthansa|deutsche lufthansa|lufthansa.com
      R|Eurowings||eurowings.com
      R|Ryanair||ryanair.com
      R|easyJet||easyjet.com
      R|Condor||condor.com
      R|TUI|tui deutschland|tui.com
      R|Booking.com||booking.com
      R|Airbnb||airbnb.de
      R|FTI||fti.de
      R|DERTOUR||dertour.de
      R|CHECK24||check24.de
      R|FlixBus|flixmobility|flixbus.de
      R|Eventim|cts eventim|eventim.de
      R|Ticketmaster||ticketmaster.de
      R|Europcar||europcar.de
      R|Hertz||hertz.de
      R|McFIT|rsg group|mcfit.com
      R|clever fit||clever-fit.com
      R|EGYM Wellpass|wellpass|egym-wellpass.com
      """;
}
