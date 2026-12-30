package io.oea.app.catalog;

import java.util.Map;

/**
 * The texts of a catalog export in one language (design D3 of us-181-catalog-csv-export): the headers and the values of
 * enumerations by the rules of the catalog page of the client ({@code CatalogPage.vue}) and the fixed texts of its
 * language files, from the label bundle of the locale. {@code fr} and {@code it} write the fixed texts in English.
 */
final class CatalogLabels {

	private static final String PROPERTY_PREFIX = "property-def.";

	private final boolean german;

	private final Map<String, String> bundle;

	CatalogLabels(String locale, Map<String, String> bundle) {
		this.german = "de".equals(locale);
		this.bundle = bundle;
	}

	/** The header of a column; a configured header as it is, else by the rules of the catalog page. */
	String header(CatalogQueries.Column column) {
		if (column.customLabel()) {
			return column.label();
		}
		String key = column.key();
		int dot = key.indexOf('.');
		if (key.startsWith("source.") || key.startsWith("target.")) {
			String side = text("endpoint." + key.substring(0, dot));
			String attribute = key.substring(dot + 1);
			if (CatalogQueries.NAME_COLUMN.equals(attribute)) {
				return side;
			}
			String shown;
			if (column.propertyDefId() != null) {
				shown = this.bundle.getOrDefault(PROPERTY_PREFIX + column.propertyDefId() + ".label",
						withoutSide(column.label()));
			}
			else {
				String field = text("field." + attribute);
				shown = (field != null) ? field : withoutSide(column.label());
			}
			return side + ": " + shown;
		}
		if (CatalogQueries.NAME_COLUMN.equals(key)) {
			return text("name");
		}
		if (column.propertyDefId() != null) {
			return this.bundle.getOrDefault(PROPERTY_PREFIX + column.propertyDefId() + ".label", column.label());
		}
		String field = text("field." + key);
		return (field != null) ? field : column.label();
	}

	/** The value of a column: the label of an enumeration value, else the value as stored; {@code null} stays. */
	String value(CatalogQueries.Column column, String value) {
		if (value == null || column.propertyDefId() == null || column.enumValues() == null) {
			return value;
		}
		return this.bundle.getOrDefault(PROPERTY_PREFIX + column.propertyDefId() + ".value." + value, value);
	}

	/** The header of the column of deleted rows. */
	String deleted() {
		return this.german ? "Gelöscht" : "Deleted";
	}

	/** The last line of a cut file. */
	String truncated(int rows) {
		return (this.german ? "Abgeschnitten nach " : "Truncated after ") + rows + (this.german ? " Zeilen" : " rows");
	}

	/** The label of a column of a connection without its side: the label is "Source: attribute". */
	private static String withoutSide(String label) {
		int colon = label.indexOf(": ");
		return (colon >= 0) ? label.substring(colon + 2) : label;
	}

	/** The fixed text of {@code en.json} or {@code de.json}, {@code null} for an unknown key. */
	private String text(String key) {
		return switch (key) {
			case "name", "field.name" -> "Name";
			case "field.description" -> this.german ? "Beschreibung" : "Description";
			case "field.externalId" -> this.german ? "Externe ID" : "External ID";
			case "field.createdAt" -> this.german ? "Angelegt" : "Created";
			case "field.updatedAt" -> this.german ? "Geändert" : "Updated";
			case "field.entityVersion" -> "Version";
			case "endpoint.source" -> this.german ? "Quelle" : "Source";
			case "endpoint.target" -> this.german ? "Ziel" : "Target";
			default -> null;
		};
	}

}
