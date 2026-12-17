package io.oea.app.continuum;

import java.util.Locale;
import java.util.Map;

/**
 * The static texts of the conformance export in English and German (design D7 of us-120-technology-diversity);
 * {@code fr} and {@code it} write English, as the frontend does.
 */
final class ExportTexts {

	private static final Map<String, String> EN = Map.ofEntries(Map.entry("title", "Conformance analysis"),
			Map.entry("scope", "Scope"), Map.entry("scope.repository", "Whole repository"),
			Map.entry("scope.plateau", "Plateau"), Map.entry("scope.solution", "Solution"),
			Map.entry("exported", "Exported"), Map.entry("summary", "Executive summary"),
			Map.entry("gapRate", "Gap rate"), Map.entry("gapRate.detail", "{0} of {1} approved ABBs without coverage"),
			Map.entry("notAvailable", "n/a"), Map.entry("driftCounts", "Standards drift (entities)"),
			Map.entry("diversityCounts", "Technology diversity"),
			Map.entry("potential", "Categories with standardization potential"),
			Map.entry("missingInUse", "Missing standards in use"), Map.entry("risks", "Top 3 risks"),
			Map.entry("risk.prohibited", "Entities with prohibited products"),
			Map.entry("risk.gap", "Approved ABBs without coverage"),
			Map.entry("risk.hotspots", "Diversity hotspots"), Map.entry("none", "None"),
			Map.entry("sbbs", "{0} SBBs"), Map.entry("restricted", "Restricted"), Map.entry("yes", "yes"),
			Map.entry("no", "no"), Map.entry("prohibited", "Prohibited"), Map.entry("deprecated", "Deprecated"),
			Map.entry("trmDeviation", "TRM deviation"), Map.entry("withoutProduct", "Classified without product"),
			Map.entry("section.coverage", "ABB coverage"), Map.entry("section.drift", "Standards drift"),
			Map.entry("section.diversity", "Technology diversity"), Map.entry("noRows", "No rows."),
			Map.entry("more", "{0} more \u2013 see the CSV export"), Map.entry("truncated", "Truncated after {0} rows"),
			Map.entry("col.abb", "ABB"), Map.entry("col.type", "Entity type"), Map.entry("col.level", "Continuum level"),
			Map.entry("col.conforming", "Conforming entities"), Map.entry("col.viaSbb", "Entities via SBB"),
			Map.entry("col.sbbs", "Implementing SBBs"), Map.entry("col.covered", "Covered"),
			Map.entry("col.entity", "Entity"), Map.entry("col.products", "Products"),
			Map.entry("col.categories", "TRM categories"), Map.entry("col.category", "Category"),
			Map.entry("col.categoryLevel", "Level"), Map.entry("col.parent", "Parent"),
			Map.entry("col.sbbCount", "SBBs in use"), Map.entry("col.preferred", "Preferred standard"),
			Map.entry("col.classified", "Classified entities"),
			Map.entry("col.potential", "Standardization potential"), Map.entry("col.missing", "Missing standard"));

	private static final Map<String, String> DE = Map.ofEntries(Map.entry("title", "Konformitätsanalyse"),
			Map.entry("scope", "Bereich"), Map.entry("scope.repository", "Gesamtes Repository"),
			Map.entry("scope.plateau", "Plateau"), Map.entry("scope.solution", "Lösung"),
			Map.entry("exported", "Exportiert"), Map.entry("summary", "Zusammenfassung für die Leitung"),
			Map.entry("gapRate", "Lückenquote"),
			Map.entry("gapRate.detail", "{0} von {1} freigegebenen ABBs ohne Abdeckung"),
			Map.entry("notAvailable", "k. A."), Map.entry("driftCounts", "Abweichung von Standards (Entitäten)"),
			Map.entry("diversityCounts", "Technologievielfalt"),
			Map.entry("potential", "Kategorien mit Standardisierungspotenzial"),
			Map.entry("missingInUse", "Fehlende Standards in Nutzung"), Map.entry("risks", "Die 3 größten Risiken"),
			Map.entry("risk.prohibited", "Entitäten mit verbotenen Produkten"),
			Map.entry("risk.gap", "Freigegebene ABBs ohne Abdeckung"),
			Map.entry("risk.hotspots", "Hotspots der Vielfalt"), Map.entry("none", "Keine"),
			Map.entry("sbbs", "{0} SBBs"), Map.entry("restricted", "Eingeschränkt"), Map.entry("yes", "ja"),
			Map.entry("no", "nein"), Map.entry("prohibited", "Verboten"), Map.entry("deprecated", "Veraltet"),
			Map.entry("trmDeviation", "TRM-Abweichung"), Map.entry("withoutProduct", "Klassifiziert ohne Produkt"),
			Map.entry("section.coverage", "ABB-Abdeckung"), Map.entry("section.drift", "Abweichung von Standards"),
			Map.entry("section.diversity", "Technologievielfalt"), Map.entry("noRows", "Keine Zeilen."),
			Map.entry("more", "{0} weitere \u2013 siehe CSV-Export"), Map.entry("truncated", "Abgeschnitten nach {0} Zeilen"),
			Map.entry("col.abb", "ABB"), Map.entry("col.type", "Entitätstyp"), Map.entry("col.level", "Ebene"),
			Map.entry("col.conforming", "Konforme Entitäten"), Map.entry("col.viaSbb", "Entitäten über SBB"),
			Map.entry("col.sbbs", "Implementierende SBBs"), Map.entry("col.covered", "Abgedeckt"),
			Map.entry("col.entity", "Entität"), Map.entry("col.products", "Produkte"),
			Map.entry("col.categories", "TRM-Kategorien"), Map.entry("col.category", "Kategorie"),
			Map.entry("col.categoryLevel", "Ebene"), Map.entry("col.parent", "Übergeordnet"),
			Map.entry("col.sbbCount", "SBBs in Nutzung"), Map.entry("col.preferred", "Bevorzugter Standard"),
			Map.entry("col.classified", "Klassifizierte Entitäten"),
			Map.entry("col.potential", "Standardisierungspotenzial"), Map.entry("col.missing", "Fehlender Standard"));

	private final Map<String, String> texts;

	private final Locale locale;

	ExportTexts(String language) {
		boolean german = "de".equals(language);
		this.texts = german ? DE : EN;
		this.locale = german ? Locale.GERMAN : Locale.ENGLISH;
	}

	/** The text of the key with {0}, {1} replaced by the arguments. */
	String t(String key, Object... arguments) {
		String text = this.texts.get(key);
		if (text == null) {
			throw new IllegalArgumentException("no export text " + key);
		}
		for (int i = 0; i < arguments.length; i++) {
			text = text.replace("{" + i + "}", String.valueOf(arguments[i]));
		}
		return text;
	}

	String yesNo(boolean value) {
		return t(value ? "yes" : "no");
	}

	/** A percentage with one decimal and the decimal separator of the language (27.0 % / 27,0 %). */
	String percent(double value) {
		return String.format(this.locale, "%.1f %%", value);
	}

}
