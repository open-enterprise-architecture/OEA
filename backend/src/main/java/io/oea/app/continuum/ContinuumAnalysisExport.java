package io.oea.app.continuum;

import io.oea.app.continuum.ContinuumAnalysis.Coverage;
import io.oea.app.continuum.ContinuumAnalysis.Diversity;
import io.oea.app.continuum.ContinuumAnalysis.DiversityCategory;
import io.oea.app.continuum.ContinuumAnalysis.Drift;
import io.oea.app.continuum.ContinuumAnalysis.DriftEntry;
import io.oea.app.continuum.ContinuumAnalysis.Row;
import io.oea.app.entity.Issue;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The export of the conformance analysis as a CSV per section or as a PDF report with an executive summary (design
 * D4, D5, D7 of us-120-technology-diversity; US-120 AC3, UC-20 A2). It reads the analysis with the rights of the
 * reader and in the scope chosen, writes what SCR-036 shows (restricted values as "Restricted", no override read),
 * and records the export in the audit trail before the file is handed out (REQ-175). The PDF is drawn with Apache
 * PDFBox without an HTML engine. Nothing is cached.
 */
@Service
public class ContinuumAnalysisExport {

	/** At most this many data rows per CSV section. */
	public static final int MAX_CSV_ROWS = 10000;

	/** At most this many rows per table of the PDF. */
	public static final int MAX_PDF_ROWS = 500;

	/** The sections of a CSV. */
	static final List<String> SECTIONS = List.of("coverage", "drift", "diversity");

	/** The values of {@code format}. */
	static final List<String> FORMATS = List.of("csv", "pdf");

	/** The values of {@code locale}. */
	static final List<String> LOCALES = List.of("de", "en", "fr", "it");

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'");

	private static final int NAMED_RISK_ENTITIES = 5;

	private static final int HOTSPOTS = 3;

	private final ContinuumAnalysis analysis;

	private final ExportFonts fonts;

	private final AuditWriter audit;

	private final Clock clock;

	ContinuumAnalysisExport(ContinuumAnalysis analysis, ExportFonts fonts, AuditWriter audit, Clock clock) {
		this.analysis = analysis;
		this.fonts = fonts;
		this.audit = audit;
		this.clock = clock;
	}

	/** The file to hand out. */
	public record Result(String filename, String contentType, byte[] body) {
	}

	/** One section of the export: header, rows as written and the number of rows of the scope. */
	private record Section(String key, List<String> header, List<List<Object>> rows, int total) {
	}

	/**
	 * Exports the analysis.
	 *
	 * @throws ContinuumException for an unknown {@code format}, {@code section} or {@code locale}, a CSV without
	 *     section, a PDF with a section or both scopes (400), for a scope that cannot be analysed (422)
	 */
	@Transactional(readOnly = true)
	public Result export(OeaPrincipal principal, UUID plateauId, UUID solutionId, String format, String section,
			String locale) {
		String language = (locale != null) ? locale : "en";
		require(FORMATS.contains(format), "format", "The format must be csv or pdf.");
		require(LOCALES.contains(language), "locale", "The locale must be de, en, fr or it.");
		boolean csv = "csv".equals(format);
		if (csv) {
			require(section != null && SECTIONS.contains(section), "section",
					"A CSV needs a section: coverage, drift or diversity.");
		}
		else {
			require(section == null, "section", "A PDF report has no section.");
		}
		ExportTexts texts = new ExportTexts(language);
		ZonedDateTime now = ZonedDateTime.now(this.clock.withZone(ZoneOffset.UTC));
		String date = now.format(DateTimeFormatter.ISO_LOCAL_DATE);
		Map<String, Object> rows = new LinkedHashMap<>();
		boolean truncated;
		Result result;
		Drift scopeOf;
		if (csv) {
			Section data = section(principal, plateauId, solutionId, section, texts);
			byte[] body = csv(data, texts);
			rows.put(section, Math.min(data.rows().size(), MAX_CSV_ROWS));
			truncated = data.total() > MAX_CSV_ROWS;
			result = new Result("conformance-" + section + "-" + date + ".csv", "text/csv; charset=UTF-8", body);
			scopeOf = null;
		}
		else {
			Coverage coverage = this.analysis.coverageAll(principal, plateauId, solutionId, MAX_CSV_ROWS + 1);
			Drift drift = this.analysis.driftAll(principal, plateauId, solutionId);
			Diversity diversity = this.analysis.diversityAll(plateauId, solutionId);
			Report report = new Report(texts, coverage, drift, diversity, now);
			byte[] body = pdf(report);
			rows.put("coverage", Math.min(coverage.items().size(), MAX_PDF_ROWS));
			rows.put("drift", Math.min(drift.items().size(), MAX_PDF_ROWS));
			rows.put("diversity", Math.min(diversity.categories().size(), MAX_PDF_ROWS));
			truncated = coverage.approvedAbbCount() > MAX_PDF_ROWS || drift.items().size() > MAX_PDF_ROWS
					|| diversity.categories().size() > MAX_PDF_ROWS;
			result = new Result("conformance-report-" + date + ".pdf", "application/pdf", body);
			scopeOf = drift;
		}
		ContinuumAnalysis.ScopeView scope = (scopeOf != null) ? scopeOf.scope() : scopeOfRequest(plateauId, solutionId);
		record(principal, format, section, language, scope, rows, truncated);
		return result;
	}

	/** The scope of the request for the audit event, by its kind and ID. */
	private static ContinuumAnalysis.ScopeView scopeOfRequest(UUID plateauId, UUID solutionId) {
		if (plateauId != null) {
			return new ContinuumAnalysis.ScopeView("plateau", plateauId, null);
		}
		return (solutionId != null) ? new ContinuumAnalysis.ScopeView("solution", solutionId, null)
				: new ContinuumAnalysis.ScopeView("repository", null, null);
	}

	/** The audit event of the export, in its own transaction; a failure fails the export and no file is sent. */
	private void record(OeaPrincipal principal, String format, String section, String language,
			ContinuumAnalysis.ScopeView scope, Map<String, Object> rows, boolean truncated) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("format", format);
		if (section != null) {
			details.put("section", section);
		}
		details.put("scopeKind", scope.kind());
		if (scope.id() != null) {
			details.put("scopeId", scope.id().toString());
		}
		details.put("locale", language);
		details.put("rows", rows);
		details.put("truncated", truncated);
		this.audit.appendIndependently(new AuditEvent("continuum.analysis-exported", AuditEvent.Category.ACCESS,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"continuum-analysis", (scope.id() != null) ? scope.id().toString() : "repository", details));
	}

	// ---------------------------------------------------------------------------------------------------------
	// Sections

	private Section section(OeaPrincipal principal, UUID plateauId, UUID solutionId, String key, ExportTexts texts) {
		return switch (key) {
			case "coverage" -> coverageSection(
					this.analysis.coverageAll(principal, plateauId, solutionId, MAX_CSV_ROWS + 1), texts);
			case "drift" -> driftSection(this.analysis.driftAll(principal, plateauId, solutionId), texts);
			default -> diversitySection(this.analysis.diversityAll(plateauId, solutionId), texts);
		};
	}

	private static Section coverageSection(Coverage coverage, ExportTexts texts) {
		List<List<Object>> rows = new ArrayList<>();
		for (Row row : coverage.items()) {
			String level = row.levelRestricted() ? texts.t("restricted")
					: (row.level() != null) ? row.level().value() : "";
			rows.add(List.of(row.abb().name(), row.metatypeName(), level, row.conformingCount(), row.viaSbbCount(),
					names(row.implementingSbbs().stream().map(ContinuumAnalysis.Ref::name).toList(),
							row.implementingSbbCount()),
					texts.yesNo(row.covered())));
		}
		return new Section("coverage",
				List.of(texts.t("col.abb"), texts.t("col.type"), texts.t("col.level"), texts.t("col.conforming"),
						texts.t("col.viaSbb"), texts.t("col.sbbs"), texts.t("col.covered")),
				rows, coverage.approvedAbbCount());
	}

	private static Section driftSection(Drift drift, ExportTexts texts) {
		List<List<Object>> rows = new ArrayList<>();
		for (DriftEntry entry : drift.items()) {
			List<String> products = entry.products()
				.stream()
				.map((product) -> product.name() + " (" + texts.t(product.status()) + ")")
				.toList();
			rows.add(List.of(entry.name(), entry.metatypeName(), texts.yesNo(entry.prohibited()),
					texts.yesNo(entry.deprecated()), texts.yesNo(entry.trmDeviation()),
					texts.yesNo(entry.classifiedWithoutProduct()), names(products, entry.productCount()),
					names(entry.trmCategories().stream().map(ContinuumAnalysis.Ref::name).toList(),
							entry.trmCategoryCount())));
		}
		return new Section("drift",
				List.of(texts.t("col.entity"), texts.t("col.type"), texts.t("prohibited"), texts.t("deprecated"),
						texts.t("trmDeviation"), texts.t("withoutProduct"), texts.t("col.products"),
						texts.t("col.categories")),
				rows, drift.items().size());
	}

	private static Section diversitySection(Diversity diversity, ExportTexts texts) {
		Map<Integer, String> names = new HashMap<>();
		diversity.categories().forEach((category) -> names.put(category.entityId(), category.name()));
		List<List<Object>> rows = new ArrayList<>();
		for (DiversityCategory category : diversity.categories()) {
			rows.add(List.of(category.name(), category.level(),
					(category.parentEntityId() != null) ? names.getOrDefault(category.parentEntityId(), "") : "",
					category.sbbCount(),
					(category.preferredStandard() != null) ? category.preferredStandard().name() : "",
					category.classifiedEntityCount(), texts.yesNo(category.standardizationPotential()),
					texts.yesNo(category.missingStandard())));
		}
		return new Section("diversity",
				List.of(texts.t("col.category"), texts.t("col.categoryLevel"), texts.t("col.parent"),
						texts.t("col.sbbCount"), texts.t("col.preferred"), texts.t("col.classified"),
						texts.t("col.potential"), texts.t("col.missing")),
				rows, diversity.categories().size());
	}

	/** The names separated by a semicolon and a space, then "+N" for the names not listed. */
	private static String names(List<String> names, int count) {
		String joined = String.join("; ", names);
		return (count > names.size()) ? (joined.isEmpty() ? "" : joined + "; ") + "+" + (count - names.size())
				: joined;
	}

	// ---------------------------------------------------------------------------------------------------------
	// CSV

	private static byte[] csv(Section section, ExportTexts texts) {
		StringBuilder out = new StringBuilder("﻿");
		line(out, new ArrayList<Object>(section.header()));
		int written = 0;
		for (List<Object> row : section.rows()) {
			if (written == MAX_CSV_ROWS) {
				break;
			}
			line(out, row);
			written++;
		}
		if (section.total() > MAX_CSV_ROWS) {
			line(out, List.of(texts.t("truncated", MAX_CSV_ROWS)));
		}
		return out.toString().getBytes(StandardCharsets.UTF_8);
	}

	private static void line(StringBuilder out, List<Object> cells) {
		for (int i = 0; i < cells.size(); i++) {
			if (i > 0) {
				out.append(',');
			}
			out.append(cell(cells.get(i)));
		}
		out.append("\r\n");
	}

	/** A cell: a number as is, a text with a formula prefix escaped and quoted as RFC 4180 asks. */
	static String cell(Object value) {
		if (value instanceof Number) {
			return value.toString();
		}
		String text = String.valueOf(value);
		if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
			text = "'" + text;
		}
		if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0
				|| text.indexOf('\t') >= 0) {
			return "\"" + text.replace("\"", "\"\"") + "\"";
		}
		return text;
	}

	// ---------------------------------------------------------------------------------------------------------
	// PDF

	/** What the PDF is drawn from. */
	private record Report(ExportTexts texts, Coverage coverage, Drift drift, Diversity diversity,
			ZonedDateTime time) {
	}

	private byte[] pdf(Report report) {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			PDType0Font regular = PDType0Font.load(document, new ByteArrayInputStream(this.fonts.regular()), true);
			PDType0Font bold = (this.fonts.bold() == this.fonts.regular()) ? regular
					: PDType0Font.load(document, new ByteArrayInputStream(this.fonts.bold()), true);
			try (Pages pages = new Pages(document, regular, bold)) {
				draw(pages, report);
			}
			document.save(out);
			return out.toByteArray();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private static void draw(Pages pages, Report report) throws IOException {
		ExportTexts texts = report.texts();
		pages.line(texts.t("title"), true, 18);
		ContinuumAnalysis.ScopeView scope = report.drift().scope();
		String scopeText = "repository".equals(scope.kind()) ? texts.t("scope.repository")
				: texts.t("scope." + scope.kind()) + ": " + scope.name();
		pages.paragraph(texts.t("scope") + ": " + scopeText, false, 10);
		pages.paragraph(texts.t("exported") + ": " + report.time().format(TIME), false, 10);
		pages.gap(8);

		Coverage coverage = report.coverage();
		Drift drift = report.drift();
		Diversity diversity = report.diversity();
		pages.line(texts.t("summary"), true, 13);
		String gapRate = (coverage.gapRate() != null) ? texts.percent(coverage.gapRate()) : texts.t("notAvailable");
		pages.paragraph(texts.t("gapRate") + ": " + gapRate + ((coverage.gapRate() != null)
				? " (" + texts.t("gapRate.detail", coverage.uncoveredAbbCount(), coverage.approvedAbbCount()) + ")" : ""),
				false, 10);
		pages.paragraph(texts.t("driftCounts") + ": " + texts.t("prohibited") + " " + drift.prohibitedEntityCount()
				+ ", " + texts.t("deprecated") + " " + drift.deprecatedEntityCount() + ", " + texts.t("trmDeviation")
				+ " " + drift.trmDeviationEntityCount() + ", " + texts.t("withoutProduct") + " "
				+ drift.classifiedWithoutProductEntityCount(), false, 10);
		pages.paragraph(texts.t("diversityCounts") + ": " + texts.t("potential") + " " + diversity.potentialCount()
				+ ", " + texts.t("missingInUse") + " " + diversity.missingStandardInUseCount(), false, 10);
		pages.gap(6);

		pages.line(texts.t("risks"), true, 11);
		List<String> prohibited = drift.items()
			.stream()
			.filter(DriftEntry::prohibited)
			.map(DriftEntry::name)
			.limit(NAMED_RISK_ENTITIES)
			.toList();
		pages.paragraph("1. " + texts.t("risk.prohibited") + ": " + drift.prohibitedEntityCount() + " - "
				+ (prohibited.isEmpty() ? texts.t("none") : String.join(", ", prohibited)), false, 10);
		List<String> uncovered = coverage.items()
			.stream()
			.filter((row) -> !row.covered())
			.map((row) -> row.abb().name())
			.limit(NAMED_RISK_ENTITIES)
			.toList();
		pages.paragraph("2. " + texts.t("gapRate") + ": " + gapRate + " - " + texts.t("risk.gap") + ": "
				+ (uncovered.isEmpty() ? texts.t("none") : String.join(", ", uncovered)), false, 10);
		List<String> hotspots = diversity.categories()
			.stream()
			.filter(DiversityCategory::standardizationPotential)
			.sorted(Comparator.comparingInt(DiversityCategory::sbbCount)
				.reversed()
				.thenComparing((category) -> category.name().toLowerCase(Locale.ROOT))
				.thenComparingInt(DiversityCategory::entityId))
			.limit(HOTSPOTS)
			.map((category) -> category.name() + " (" + texts.t("sbbs", category.sbbCount()) + ")")
			.toList();
		pages.paragraph("3. " + texts.t("risk.hotspots") + ": "
				+ (hotspots.isEmpty() ? texts.t("none") : String.join(", ", hotspots)), false, 10);

		table(pages, texts.t("section.coverage"), coverageTable(coverage, texts), coverage.approvedAbbCount(), texts);
		table(pages, texts.t("section.drift"), driftTable(drift, texts), drift.items().size(), texts);
		table(pages, texts.t("section.diversity"), diversityTable(diversity, texts), diversity.categories().size(),
				texts);
	}

	/** A table of the PDF: header, relative column widths and rows of texts. */
	private record Table(List<String> header, double[] widths, List<List<String>> rows) {
	}

	private static Table coverageTable(Coverage coverage, ExportTexts texts) {
		List<List<String>> rows = new ArrayList<>();
		for (Row row : coverage.items()) {
			rows.add(List.of(row.abb().name(), row.metatypeName(),
					row.levelRestricted() ? texts.t("restricted") : (row.level() != null) ? row.level().value() : "",
					String.valueOf(row.conformingCount()), String.valueOf(row.viaSbbCount()),
					names(row.implementingSbbs().stream().map(ContinuumAnalysis.Ref::name).toList(),
							row.implementingSbbCount()),
					texts.yesNo(row.covered())));
		}
		return new Table(List.of(texts.t("col.abb"), texts.t("col.type"), texts.t("col.level"),
				texts.t("col.conforming"), texts.t("col.viaSbb"), texts.t("col.sbbs"), texts.t("col.covered")),
				new double[] { 0.16, 0.14, 0.13, 0.15, 0.15, 0.17, 0.10 }, rows);
	}

	private static Table driftTable(Drift drift, ExportTexts texts) {
		List<List<String>> rows = new ArrayList<>();
		for (DriftEntry entry : drift.items()) {
			List<String> kinds = new ArrayList<>();
			if (entry.prohibited()) {
				kinds.add(texts.t("prohibited"));
			}
			if (entry.deprecated()) {
				kinds.add(texts.t("deprecated"));
			}
			if (entry.trmDeviation()) {
				kinds.add(texts.t("trmDeviation"));
			}
			if (entry.classifiedWithoutProduct()) {
				kinds.add(texts.t("withoutProduct"));
			}
			rows.add(List.of(entry.name(), entry.metatypeName(), String.join(", ", kinds),
					names(entry.products().stream().map(ContinuumAnalysis.Product::name).toList(),
							entry.productCount()),
					names(entry.trmCategories().stream().map(ContinuumAnalysis.Ref::name).toList(),
							entry.trmCategoryCount())));
		}
		return new Table(List.of(texts.t("col.entity"), texts.t("col.type"), texts.t("section.drift"),
				texts.t("col.products"), texts.t("col.categories")), new double[] { 0.20, 0.13, 0.25, 0.22, 0.20 },
				rows);
	}

	private static Table diversityTable(Diversity diversity, ExportTexts texts) {
		List<List<String>> rows = new ArrayList<>();
		for (DiversityCategory category : diversity.categories()) {
			List<String> notes = new ArrayList<>();
			if (category.standardizationPotential()) {
				notes.add(texts.t("col.potential"));
			}
			if (category.missingStandard()) {
				notes.add(texts.t("col.missing"));
			}
			rows.add(List.of(category.name(), String.valueOf(category.level()), String.valueOf(category.sbbCount()),
					(category.preferredStandard() != null) ? category.preferredStandard().name() : "",
					String.valueOf(category.classifiedEntityCount()), String.join(", ", notes)));
		}
		return new Table(List.of(texts.t("col.category"), texts.t("col.categoryLevel"), texts.t("col.sbbCount"),
				texts.t("col.preferred"), texts.t("col.classified"), ""), new double[] { 0.24, 0.07, 0.12, 0.20, 0.15,
						0.22 }, rows);
	}

	private static void table(Pages pages, String title, Table table, int total, ExportTexts texts)
			throws IOException {
		pages.gap(10);
		pages.line(title, true, 13);
		if (table.rows().isEmpty()) {
			pages.paragraph(texts.t("noRows"), false, 9);
			return;
		}
		pages.row(table.header(), table.widths(), true);
		pages.header = table;
		int shown = Math.min(table.rows().size(), MAX_PDF_ROWS);
		for (int i = 0; i < shown; i++) {
			pages.row(table.rows().get(i), table.widths(), false);
		}
		pages.header = null;
		if (total > shown) {
			pages.paragraph(texts.t("more", total - shown), false, 9);
		}
	}

	/** The pages of the report: the cursor, the fonts and the layout of lines, paragraphs and table rows. */
	private static final class Pages implements AutoCloseable {

		private static final float MARGIN = 40;

		private static final float WIDTH = PDRectangle.A4.getWidth() - 2 * MARGIN;

		private static final float ROW = 13;

		private static final float CELL_PADDING = 2;

		private final PDDocument document;

		private final PDType0Font regular;

		private final PDType0Font bold;

		private final Map<PDType0Font, Map<Integer, Boolean>> glyphs = new HashMap<>();

		private PDPageContentStream stream;

		private float y;

		/** The table being drawn; its header is repeated after a page break. */
		private Table header;

		private Pages(PDDocument document, PDType0Font regular, PDType0Font bold) throws IOException {
			this.document = document;
			this.regular = regular;
			this.bold = bold;
			newPage();
		}

		private void newPage() throws IOException {
			if (this.stream != null) {
				this.stream.close();
			}
			PDPage page = new PDPage(PDRectangle.A4);
			this.document.addPage(page);
			this.stream = new PDPageContentStream(this.document, page);
			this.y = PDRectangle.A4.getHeight() - MARGIN;
		}

		private void ensure(float height) throws IOException {
			if (this.y - height < MARGIN) {
				Table repeated = this.header;
				newPage();
				if (repeated != null) {
					this.header = null;
					row(repeated.header(), repeated.widths(), true);
					this.header = repeated;
				}
			}
		}

		private void gap(float height) {
			this.y -= height;
		}

		/** A single line, cut with an ellipsis where it exceeds the page width. */
		private void line(String text, boolean bold, float size) throws IOException {
			ensure(size + 6);
			PDType0Font font = bold ? this.bold : this.regular;
			this.y -= size;
			write(ellipsize(font, size, text, WIDTH), font, size, MARGIN);
			this.y -= 4;
		}

		/** A paragraph wrapped at the page width. */
		private void paragraph(String text, boolean bold, float size) throws IOException {
			PDType0Font font = bold ? this.bold : this.regular;
			for (String wrapped : wrap(font, size, clean(font, text), WIDTH)) {
				ensure(size + 3);
				this.y -= size + 2;
				write(wrapped, font, size, MARGIN);
			}
			this.y -= 3;
		}

		private void row(List<String> cells, double[] widths, boolean header) throws IOException {
			ensure(ROW);
			PDType0Font font = header ? this.bold : this.regular;
			float size = header ? 7 : 8;
			this.y -= ROW;
			float x = MARGIN;
			for (int i = 0; i < cells.size(); i++) {
				float width = (float) (widths[i] * WIDTH);
				write(ellipsize(font, size, cells.get(i), width - 2 * CELL_PADDING), font, size, x + CELL_PADDING);
				x += width;
			}
			if (header) {
				this.stream.moveTo(MARGIN, this.y - 3);
				this.stream.lineTo(MARGIN + WIDTH, this.y - 3);
				this.stream.stroke();
			}
		}

		private void write(String text, PDType0Font font, float size, float x) throws IOException {
			this.stream.beginText();
			this.stream.setFont(font, size);
			this.stream.newLineAtOffset(x, this.y);
			this.stream.showText(clean(font, text));
			this.stream.endText();
		}

		/** The text with every character the font lacks, and every control character, replaced. */
		private String clean(PDType0Font font, String text) {
			StringBuilder out = new StringBuilder();
			Map<Integer, Boolean> known = this.glyphs.computeIfAbsent(font, (key) -> new HashMap<>());
			text.codePoints().forEach((codePoint) -> {
				if (Character.isISOControl(codePoint)) {
					out.append(' ');
				}
				else if (known.computeIfAbsent(codePoint, (cp) -> encodable(font, cp))) {
					out.appendCodePoint(codePoint);
				}
				else {
					out.append('?');
				}
			});
			return out.toString();
		}

		private static boolean encodable(PDType0Font font, int codePoint) {
			try {
				font.encode(new String(Character.toChars(codePoint)));
				return true;
			}
			catch (IllegalArgumentException | IOException ex) {
				return false;
			}
		}

		private float width(PDType0Font font, float size, String text) throws IOException {
			return font.getStringWidth(clean(font, text)) / 1000 * size;
		}

		private String ellipsize(PDType0Font font, float size, String text, float max) throws IOException {
			String cleaned = clean(font, text);
			if (width(font, size, cleaned) <= max) {
				return cleaned;
			}
			String ellipsis = clean(font, "…");
			String cut = cleaned;
			while (!cut.isEmpty() && width(font, size, cut + ellipsis) > max) {
				cut = cut.substring(0, cut.length() - 1);
			}
			return cut + ellipsis;
		}

		private List<String> wrap(PDType0Font font, float size, String text, float max) throws IOException {
			List<String> lines = new ArrayList<>();
			StringBuilder current = new StringBuilder();
			for (String word : text.split(" ")) {
				String candidate = (current.length() == 0) ? word : current + " " + word;
				if (current.length() > 0 && width(font, size, candidate) > max) {
					lines.add(current.toString());
					current = new StringBuilder(word);
				}
				else {
					current = new StringBuilder(candidate);
				}
			}
			lines.add(current.toString());
			return lines.stream().map((line) -> {
				try {
					return ellipsize(font, size, line, max);
				}
				catch (IOException ex) {
					throw new UncheckedIOException(ex);
				}
			}).toList();
		}

		@Override
		public void close() throws IOException {
			this.stream.close();
		}

	}

	private static void require(boolean valid, String field, String message) {
		if (!valid) {
			throw new ContinuumException(ContinuumException.Reason.INVALID_REQUEST, message,
					List.of(new Issue(field, "INVALID_VALUE", message)));
		}
	}

}
