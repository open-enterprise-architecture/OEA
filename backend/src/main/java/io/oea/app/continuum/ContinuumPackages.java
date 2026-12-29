package io.oea.app.continuum;

import io.oea.app.shared.ContinuumPackageReader;
import io.oea.app.shared.ContinuumPackageRejectedException;
import io.oea.app.continuum.ContinuumContent.Connection;
import io.oea.app.continuum.ContinuumContent.ConnectionPart;
import io.oea.app.continuum.ContinuumContent.Content;
import io.oea.app.continuum.ContinuumContent.Element;
import io.oea.app.continuum.ContinuumContent.ElementPart;
import io.oea.app.shared.ContinuumPackageReader.Parsed;
import io.oea.app.shared.ContinuumPackageRejectedException.PackageError;
import io.oea.app.shared.ContinuumPackageRejectedException.Reason;
import io.oea.app.continuum.ContinuumPackageValidator.CheckedConnection;
import io.oea.app.continuum.ContinuumPackageValidator.CheckedElement;
import io.oea.app.continuum.ContinuumPackageValidator.Validated;
import io.oea.app.entity.AtomicBatchFailedException;
import io.oea.app.entity.ConnectionInput;
import io.oea.app.entity.EntityBatch;
import io.oea.app.entity.EntityBlocks;
import io.oea.app.entity.EntityInput;
import io.oea.app.entity.EntityVersionConflictException;
import io.oea.app.entity.EntityWriter;
import io.oea.app.entity.ImportedEntities;
import io.oea.app.entity.Issue;
import io.oea.app.entity.MetatypeRules;
import io.oea.app.entity.PackageWrite;
import io.oea.app.hierarchy.EntityHierarchy;
import io.oea.app.hierarchy.InvalidHierarchyException;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.continuum.ContinuumPackageStore;
import io.oea.core.continuum.ContinuumPackageStore.Existing;
import io.oea.core.continuum.ContinuumPackageStore.Imported;
import io.oea.core.entity.EntityStore.Origin;
import io.oea.core.metamodel.MetatypeStore;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.json.JsonMapper;

/**
 * The import of continuum content packages (design D4 to D8 of us-112-continuum-content-import; US-112, US-113,
 * US-114): the shipped packages of {@code classpath:packages/content/}, the preview of a shipped or uploaded package
 * with its conflicts, and the atomic import through the in-transaction writes of {@link EntityBatch} and
 * {@link EntityHierarchy} with one batch ID and the origin of an internal {@link PackageWrite}. A package is parsed
 * and checked in stage A ({@link ContinuumPackageValidator}) before anything is written; stage B is the write path
 * itself, whose errors are mapped back to the pointer and line of the file.
 */
@Service
public class ContinuumPackages {

	/** The kinds of the answers, in the order of the log. */
	static final List<String> KINDS = List.of("abb", "sbb", "pattern", "referenceArchitecture", "trmCategory",
			"connection");

	/** At most this many names are listed. */
	public static final int MAX_LISTED = 100;

	/** The first top-level categories shown. */
	public static final int MAIN_CATEGORIES = 12;

	/** The most conflicts a package has: all its elements and connections. */
	public static final int MAX_UPDATE = 25000;

	private static final Pattern ITEM = Pattern.compile("^(entities|connections|entityUpdates)\\[(\\d+)](.*)$");

	private static final Pattern PROPERTY = Pattern.compile("properties\\[(\\d+)]");

	private final ContinuumPackageReader reader;

	private final ContinuumPackageValidator validator;

	private final ContinuumPackageStore store;

	private final EntityBatch batch;

	private final EntityHierarchy hierarchy;

	private final EntityBlocks blocks;

	private final ImportedEntities imported;

	private final MetatypeStore metatypes;

	private final AuditWriter audit;

	private final Clock clock;

	private final TransactionTemplate transaction;

	private final Map<String, Shipped> shipped;

	public ContinuumPackages(ContinuumPackageValidator validator, ContinuumPackageStore store, EntityBatch batch,
			EntityHierarchy hierarchy, EntityBlocks blocks, ImportedEntities imported, MetatypeStore metatypes,
			AuditWriter audit, Clock clock, PlatformTransactionManager transactionManager,
			@Value("${oea.metamodel.import.max-size:10MB}") DataSize maxSize) {
		this.validator = validator;
		this.store = store;
		this.batch = batch;
		this.hierarchy = hierarchy;
		this.blocks = blocks;
		this.imported = imported;
		this.metatypes = metatypes;
		this.audit = audit;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactionManager);
		this.reader = new ContinuumPackageReader(maxSize.toBytes());
		this.shipped = readShipped(this.reader);
	}

	// ── shipped packages ──────────────────────────────────────────────────────

	/** A shipped package: its file and its metadata. */
	public record Shipped(String packageId, String name, String version, String publisher, String description,
			String source, byte[] content, Counts counts, List<String> mainCategories) {
	}

	private static Map<String, Shipped> readShipped(ContinuumPackageReader reader) {
		Map<String, Shipped> packages = new LinkedHashMap<>();
		try {
			List<Resource> resources = new ArrayList<>(
					List.of(new PathMatchingResourcePatternResolver().getResources("classpath*:packages/content/*.json")));
			resources.sort(Comparator.comparing((Resource resource) -> String.valueOf(resource.getFilename())));
			for (Resource resource : resources) {
				byte[] content;
				try (InputStream in = resource.getInputStream()) {
					content = in.readAllBytes();
				}
				Parsed parsed = reader.read(content, ContinuumPackageReader.Format.JSON);
				ContinuumContentParser.Errors errors = new ContinuumContentParser.Errors(parsed);
				Content parsedContent = ContinuumContentParser.parse(parsed, errors);
				if (!errors.isEmpty() || parsedContent == null) {
					throw new IllegalStateException("The shipped content package " + resource.getFilename()
							+ " is invalid: " + errors.list().get(0));
				}
				packages.put(parsedContent.packageId(),
						new Shipped(parsedContent.packageId(), parsedContent.name(), parsedContent.version(),
								parsedContent.publisher(), nullToEmpty(parsedContent.description()),
								nullToEmpty(parsedContent.source()), content, counts(parsedContent),
								mainCategories(parsedContent)));
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException("content packages cannot be read", ex);
		}
		return packages;
	}

	/** The summary of a shipped package with the version of its latest import. */
	public record Summary(Shipped shipped, String importedVersion) {
	}

	/** The shipped packages ordered by package ID. */
	public List<Summary> list() {
		Map<String, String> versions = this.transaction.execute((status) -> this.store.importedVersions());
		return this.shipped.values()
			.stream()
			.sorted(Comparator.comparing(Shipped::packageId))
			.map((entry) -> new Summary(entry, versions.get(entry.packageId())))
			.toList();
	}

	/** The shipped package with this ID; {@link NoSuchElementException} (404) otherwise. */
	public Shipped shipped(String packageId) {
		Shipped found = this.shipped.get(packageId);
		if (found == null) {
			throw new NoSuchElementException("no content package " + packageId);
		}
		return found;
	}

	// ── results ───────────────────────────────────────────────────────────────

	/** The number of elements per kind and of connections of a package. */
	public record Counts(int abb, int sbb, int pattern, int referenceArchitecture, int trmCategory, int connections) {
	}

	/** An element or connection of the package that exists in the repository. */
	public record Conflict(String id, String kind, String name, String existingName, String existingKind,
			io.oea.app.entity.SourcePackage existingSourcePackage, boolean existingDeleted, boolean updatable,
			String reason) {
	}

	/** The preview of a package. */
	public record Preview(String packageId, String name, String version, String publisher, String description,
			String source, String sourceKind, String importedVersion, Counts counts, List<String> mainCategories,
			int conflictCount, List<Conflict> conflicts, int noLongerInPackageCount, List<String> noLongerInPackage) {
	}

	/** The counts of the log for one kind. */
	public record KindCounts(String kind, int created, int updated, int unchanged, int skipped, int incomplete,
			int noLongerInPackage) {
	}

	/** A skipped element or connection with the reason. */
	public record Skipped(String id, String kind, String name, String reason) {
	}

	/** The log of an import. */
	public record ImportLog(String packageId, String version, String name, String source, UUID batchId,
			List<KindCounts> kinds, int skippedCount, List<Skipped> skipped, int noLongerInPackageCount,
			List<String> noLongerInPackage) {
	}

	// ── preview ───────────────────────────────────────────────────────────────

	/** The preview of a shipped package. */
	public Preview previewShipped(OeaPrincipal principal, String packageId) {
		Shipped found = shipped(packageId);
		return preview(principal, this.reader.read(found.content(), ContinuumPackageReader.Format.JSON), "shipped");
	}

	/**
	 * The preview of an uploaded file.
	 *
	 * @throws ContinuumPackageRejectedException for a file type that is not supported, a syntax error or a package
	 *     that fails stage A
	 */
	public Preview preview(OeaPrincipal principal, byte[] content, String fileName) {
		return preview(principal, this.reader.read(content, fileName), "upload");
	}

	private Preview preview(OeaPrincipal principal, Parsed parsed, String sourceKind) {
		return this.transaction.execute((status) -> {
			Validated validated = this.validator.validate(principal, parsed);
			Analysis analysis = analyze(validated);
			Content content = validated.content();
			String importedVersion = this.store.importedVersions().get(content.packageId());
			List<Conflict> conflicts = analysis.conflicts().values().stream().map(Analysis.Entry::conflict)
				.sorted(Comparator.comparingInt((Conflict c) -> KINDS.indexOf(c.kind()))
					.thenComparing(Conflict::name, String.CASE_INSENSITIVE_ORDER))
				.toList();
			List<String> names = analysis.noLonger().stream().map(Imported::name).limit(MAX_LISTED).toList();
			return new Preview(content.packageId(), content.name(), content.version(), content.publisher(),
					nullToEmpty(content.description()), nullToEmpty(content.source()), sourceKind, importedVersion,
					counts(content), mainCategories(content), conflicts.size(), conflicts,
					analysis.noLonger().size(), names);
		});
	}

	// ── conflicts ─────────────────────────────────────────────────────────────

	/** The conflicts of a package with the repository and the entities no longer in the package. */
	private record Analysis(Map<String, Entry> conflicts, List<Imported> noLonger) {

		/** A conflict with the existing entity it names. */
		record Entry(Conflict conflict, Existing existing) {
		}

	}

	private Analysis analyze(Validated validated) {
		Content content = validated.content();
		Map<String, String> names = new HashMap<>();
		List<String> ids = new ArrayList<>();
		for (CheckedElement element : validated.elements()) {
			ids.add(element.element().id());
			names.put(element.element().id(), element.element().name());
		}
		validated.connections().forEach((connection) -> ids.add(connection.connection().id()));
		Map<String, Existing> existing = this.store.existing(ids);
		Set<Integer> active = new HashSet<>();
		existing.values().stream().filter((found) -> !found.deleted()).forEach((found) -> active.add(found.id()));
		Set<Integer> blocked = this.blocks.blocked(active);
		Map<UUID, String> typeNames = new HashMap<>();
		Map<String, Analysis.Entry> conflicts = new LinkedHashMap<>();
		for (CheckedElement checked : validated.elements()) {
			Element element = checked.element();
			Existing found = existing.get(element.id());
			if (found != null) {
				conflicts.put(element.id(), entry(element.id(), element.part().kind(), element.name(), found,
						checked.metatypeId(), false, null, null, blocked, typeNames, content.packageId()));
			}
		}
		for (CheckedConnection checked : validated.connections()) {
			Connection connection = checked.connection();
			Existing found = existing.get(connection.id());
			if (found != null) {
				conflicts.put(connection.id(), entry(connection.id(), "connection", checked.input().name(), found,
						checked.metatypeId(), true, connection.sourceId(), connection.targetId(), blocked, typeNames,
						content.packageId()));
			}
		}
		List<String> keep = new ArrayList<>(ids);
		return new Analysis(conflicts, this.store.notIn(content.packageId(), keep));
	}

	private Analysis.Entry entry(String id, String kind, String name, Existing found, UUID metatypeId,
			boolean connection, String sourceId, String targetId, Set<Integer> blocked, Map<UUID, String> typeNames,
			String packageId) {
		String reason;
		if (found.deleted()) {
			reason = "deleted";
		}
		else if (found.origin() == null) {
			reason = "own";
		}
		else if (!packageId.equals(found.origin().packageId())) {
			reason = "other-package";
		}
		else if (!found.metatypeId().equals(metatypeId) || found.connection() != connection) {
			reason = "other-type";
		}
		else if (connection && (!sourceId.equalsIgnoreCase(found.sourceExternalId())
				|| !targetId.equalsIgnoreCase(found.targetExternalId()))) {
			reason = "other-endpoints";
		}
		else if (blocked.contains(found.id())) {
			reason = "blocked";
		}
		else {
			reason = null;
		}
		String existingKind = typeNames.computeIfAbsent(found.metatypeId(),
				(type) -> this.metatypes.nameAndAbbreviation(type).name());
		Conflict conflict = new Conflict(id, kind, name, found.name(), existingKind,
				(found.origin() != null) ? new io.oea.app.entity.SourcePackage(found.origin().packageId(),
						found.origin().version(), found.origin().name()) : null,
				found.deleted(), reason == null, reason);
		return new Analysis.Entry(conflict, found);
	}

	// ── import ────────────────────────────────────────────────────────────────

	/**
	 * Imports a shipped package.
	 *
	 * @throws NoSuchElementException for an unknown package ID (404)
	 */
	public ImportLog importShipped(OeaPrincipal principal, String packageId, Collection<UUID> update) {
		Shipped found = shipped(packageId);
		return doImport(principal, "shipped", found.content(), ContinuumPackageReader.Format.JSON, update);
	}

	/** Imports an uploaded file. */
	public ImportLog importUpload(OeaPrincipal principal, byte[] content, String fileName, Collection<UUID> update) {
		ContinuumPackageReader.Format format;
		try {
			format = ContinuumPackageReader.format(fileName);
		}
		catch (ContinuumPackageRejectedException ex) {
			rejected(principal, ex);
			throw ex;
		}
		return doImport(principal, "upload", content, format, update);
	}

	private ImportLog doImport(OeaPrincipal principal, String source, byte[] content, ContinuumPackageReader.Format format,
			Collection<UUID> update) {
		String packageId = null;
		try {
			Parsed parsed = this.reader.read(content, format);
			Validated validated = this.validator.validate(principal, parsed);
			packageId = validated.content().packageId();
			Set<String> updateIds = new HashSet<>();
			update.forEach((id) -> updateIds.add(id.toString().toLowerCase(Locale.ROOT)));
			return this.transaction.execute((status) -> write(principal, source, content, validated, updateIds));
		}
		catch (ContinuumPackageRejectedException ex) {
			ContinuumPackageRejectedException named = (ex.getPackageId() == null && packageId != null)
					? ex.forPackage(packageId) : ex;
			rejected(principal, named);
			throw named;
		}
		catch (DuplicateKeyException | EntityVersionConflictException ex) {
			rejectedConflict(principal, packageId);
			throw new ContinuumPackageConflictException(packageId, ex);
		}
	}

	private void rejected(OeaPrincipal principal, ContinuumPackageRejectedException ex) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("reason", ex.getReason().text());
		if (ex.getPackageId() != null) {
			details.put("packageId", ex.getPackageId());
		}
		details.put("errors", ex.getErrors().size());
		appendRejected(principal, details);
	}

	private void rejectedConflict(OeaPrincipal principal, String packageId) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("reason", "conflict");
		if (packageId != null) {
			details.put("packageId", packageId);
		}
		details.put("errors", 0);
		appendRejected(principal, details);
	}

	private void appendRejected(OeaPrincipal principal, Map<String, Object> details) {
		this.audit.appendIndependently(new AuditEvent("continuum.package-rejected", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.WARNING, AuditEvent.Outcome.FAILURE, AuditEvent.Source.API, Sessions.actor(principal),
				"continuum-package", (String) details.get("packageId"), details));
	}

	/** What the import does with an element or connection of the package. */
	private enum Action {

		CREATE, UPDATE, SKIP, SKIP_ENDPOINT

	}

	private ImportLog write(OeaPrincipal principal, String source, byte[] content, Validated validated,
			Set<String> updateIds) {
		Content pkg = validated.content();
		this.store.lock(pkg.packageId());
		Analysis analysis = analyze(validated);
		Map<String, Analysis.Entry> conflicts = analysis.conflicts();
		// an ID in update that is a conflict and not updatable fails; an ID that is no conflict is ignored
		List<PackageError> notAllowed = new ArrayList<>();
		for (String id : updateIds.stream().sorted().toList()) {
			Analysis.Entry entry = conflicts.get(id);
			if (entry != null && !entry.conflict().updatable()) {
				notAllowed.add(new PackageError(null, "update", "PACKAGE_UPDATE_NOT_ALLOWED", "The "
						+ entry.conflict().kind() + " " + id + " (" + entry.conflict().name() + ") cannot be updated: "
						+ entry.conflict().reason() + "."));
			}
		}
		if (!notAllowed.isEmpty()) {
			boolean truncated = notAllowed.size() > ContinuumPackageRejectedException.MAX_ERRORS;
			throw new ContinuumPackageRejectedException(
					truncated ? notAllowed.subList(0, ContinuumPackageRejectedException.MAX_ERRORS) : notAllowed,
					truncated, Reason.UPDATE_NOT_ALLOWED, pkg.packageId());
		}
		PackageWrite packageWrite = new PackageWrite(pkg.packageId(), pkg.version(), pkg.name());
		EntityWriter.WriteContext context = new EntityWriter.WriteContext(UUID.randomUUID(), AuditEvent.Agent.NONE);
		Map<String, Action> actions = new HashMap<>();
		Set<String> foreignSkipped = new HashSet<>();
		Map<String, String> skippedReason = new HashMap<>();
		for (CheckedElement checked : validated.elements()) {
			String id = checked.element().id();
			Analysis.Entry entry = conflicts.get(id);
			if (entry == null) {
				actions.put(id, Action.CREATE);
			}
			else if (entry.conflict().updatable() && updateIds.contains(id)) {
				actions.put(id, Action.UPDATE);
			}
			else {
				actions.put(id, Action.SKIP);
				skippedReason.put(id, "conflict");
				if (!entry.conflict().updatable()) {
					foreignSkipped.add(id);
				}
			}
		}
		for (CheckedConnection checked : validated.connections()) {
			Connection connection = checked.connection();
			Analysis.Entry entry = conflicts.get(connection.id());
			if (entry == null) {
				if (foreignSkipped.contains(connection.sourceId()) || foreignSkipped.contains(connection.targetId())) {
					actions.put(connection.id(), Action.SKIP_ENDPOINT);
					skippedReason.put(connection.id(), "endpoint-skipped");
				}
				else {
					actions.put(connection.id(), Action.CREATE);
				}
			}
			else if (entry.conflict().updatable() && updateIds.contains(connection.id())) {
				actions.put(connection.id(), Action.UPDATE);
			}
			else {
				actions.put(connection.id(), Action.SKIP);
				skippedReason.put(connection.id(), "conflict");
			}
		}
		Writer writer = new Writer(principal, validated, conflicts, actions, foreignSkipped, packageWrite, context);
		writer.run();
		int[][] counts = writer.counts;
		Map<String, Integer> noLongerByKind = noLongerByKind(validated, analysis.noLonger());
		List<KindCounts> kinds = new ArrayList<>();
		for (int i = 0; i < KINDS.size(); i++) {
			kinds.add(new KindCounts(KINDS.get(i), counts[i][0], counts[i][1], counts[i][2], counts[i][3], counts[i][4],
					noLongerByKind.getOrDefault(KINDS.get(i), 0)));
		}
		List<Skipped> skipped = new ArrayList<>();
		int skippedCount = 0;
		for (CheckedElement checked : validated.elements()) {
			String reason = writer.skipReasons.get(checked.element().id());
			if (reason != null) {
				skippedCount++;
				if (skipped.size() < MAX_LISTED) {
					skipped.add(new Skipped(checked.element().id(), checked.element().part().kind(),
							checked.element().name(), reason));
				}
			}
		}
		for (CheckedConnection checked : validated.connections()) {
			String reason = writer.skipReasons.get(checked.connection().id());
			if (reason != null) {
				skippedCount++;
				if (skipped.size() < MAX_LISTED) {
					skipped.add(new Skipped(checked.connection().id(), "connection", checked.input().name(), reason));
				}
			}
		}
		List<String> noLonger = analysis.noLonger().stream().map(Imported::name).limit(MAX_LISTED).toList();
		String sha = sha256(content);
		Map<String, Object> countsDetail = new LinkedHashMap<>();
		for (KindCounts kind : kinds) {
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("created", kind.created());
			one.put("updated", kind.updated());
			one.put("unchanged", kind.unchanged());
			one.put("skipped", kind.skipped());
			one.put("incomplete", kind.incomplete());
			one.put("noLongerInPackage", kind.noLongerInPackage());
			countsDetail.put(kind.kind(), one);
		}
		this.store.insertImport(pkg.packageId(), pkg.version(), pkg.name(), source, sha, principal.personId(),
				context.batchId(), JsonMapper.shared().writeValueAsString(countsDetail), this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("batchId", context.batchId().toString());
		details.put("packageId", pkg.packageId());
		details.put("version", pkg.version());
		details.put("source", source);
		details.put("sha256", sha);
		details.put("counts", countsDetail);
		this.audit.append(new AuditEvent("continuum.package-imported", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"continuum-package", pkg.packageId(), details));
		return new ImportLog(pkg.packageId(), pkg.version(), pkg.name(), source, context.batchId(), kinds, skippedCount,
				skipped, analysis.noLonger().size(), noLonger);
	}

	private Map<String, Integer> noLongerByKind(Validated validated, List<Imported> noLonger) {
		MetatypeRules rules = validated.rules();
		Map<String, Integer> counts = new HashMap<>();
		for (Imported entity : noLonger) {
			String kind = null;
			if (entity.connection()) {
				kind = "connection";
			}
			else {
				for (ElementPart part : ElementPart.values()) {
					if (rules.isA(entity.metatypeId(), ContinuumContent.id(part.part(), validated.parts()))) {
						kind = part.kind();
						break;
					}
				}
			}
			if (kind != null) {
				counts.merge(kind, 1, Integer::sum);
			}
		}
		return counts;
	}

	/** The writes of one import, in the order of design D6; collects the counts of the log. */
	private final class Writer {

		private final OeaPrincipal principal;

		private final Validated validated;

		private final Map<String, Analysis.Entry> conflicts;

		private final Map<String, Action> actions;

		private final Set<String> foreignSkipped;

		private final PackageWrite packageWrite;

		private final EntityWriter.WriteContext context;

		/** Per kind in the order of {@link #KINDS}: created, updated, unchanged, skipped, incomplete. */
		private final int[][] counts = new int[KINDS.size()][5];

		private final Map<String, String> skipReasons = new LinkedHashMap<>();

		/** The entity IDs by external ID: the existing and the created ones. */
		private final Map<String, Integer> entityIds = new HashMap<>();

		Writer(OeaPrincipal principal, Validated validated, Map<String, Analysis.Entry> conflicts,
				Map<String, Action> actions, Set<String> foreignSkipped, PackageWrite packageWrite,
				EntityWriter.WriteContext context) {
			this.principal = principal;
			this.validated = validated;
			this.conflicts = conflicts;
			this.actions = actions;
			this.foreignSkipped = foreignSkipped;
			this.packageWrite = packageWrite;
			this.context = context;
			conflicts.forEach((id, entry) -> this.entityIds.put(id, entry.existing().id()));
		}

		void run() {
			createElements();
			placeCategories();
			update();
			createConnections();
			countSkipped();
		}

		private int kind(String name) {
			return KINDS.indexOf(name);
		}

		private void createElements() {
			List<CheckedElement> create = this.validated.elements().stream()
				.filter((checked) -> this.actions.get(checked.element().id()) == Action.CREATE)
				.toList();
			if (create.isEmpty()) {
				return;
			}
			try {
				EntityBatch.Result result = ContinuumPackages.this.batch.createInTransaction(this.principal,
						create.stream().map(CheckedElement::input).toList(), this.context, this.packageWrite);
				for (int i = 0; i < create.size(); i++) {
					EntityBatch.ItemResult item = result.items().get(i);
					this.entityIds.put(create.get(i).element().id(), item.entityId());
					int[] row = this.counts[kind(create.get(i).element().part().kind())];
					row[0]++;
					if (incomplete(item)) {
						row[4]++;
					}
				}
			}
			catch (AtomicBatchFailedException ex) {
				throw mapped(ex, create, List.of(), List.of());
			}
		}

		private boolean incomplete(EntityBatch.ItemResult item) {
			return item.warnings().stream().anyMatch((warning) -> "MANDATORY_MISSING".equals(warning.code()));
		}

		/** The new categories under their parents, top-down; a parent that was skipped leaves the category on the top level. */
		private void placeCategories() {
			Map<String, CheckedElement> byId = new HashMap<>();
			this.validated.elements().forEach((checked) -> byId.put(checked.element().id(), checked));
			List<CheckedElement> categories = new ArrayList<>();
			for (CheckedElement checked : this.validated.elements()) {
				if (this.actions.get(checked.element().id()) == Action.CREATE && checked.element().parentId() != null) {
					categories.add(checked);
				}
			}
			categories.sort(Comparator.comparingInt((CheckedElement checked) -> depth(checked.element(), byId)));
			for (CheckedElement checked : categories) {
				Element element = checked.element();
				if (this.foreignSkipped.contains(element.parentId())) {
					this.skipReasons.put(element.id(), "parent-skipped");
					continue;
				}
				Integer parent = this.entityIds.get(element.parentId());
				try {
					ContinuumPackages.this.hierarchy.checkNewParent(checked.metatypeId(), parent);
					ContinuumPackages.this.hierarchy.placeNew(this.entityIds.get(element.id()), parent);
				}
				catch (InvalidHierarchyException ex) {
					throw invalidParent(element, ex);
				}
			}
		}

		private int depth(Element element, Map<String, CheckedElement> byId) {
			int depth = 0;
			for (Element current = element; current.parentId() != null; current = byId.get(current.parentId()).element()) {
				depth++;
			}
			return depth;
		}

		private ContinuumPackageRejectedException invalidParent(Element element, InvalidHierarchyException ex) {
			String pointer = "/elements/" + element.index() + "/parentId";
			return new ContinuumPackageRejectedException(
					List.of(new PackageError(line(pointer), pointer, (ex.getCode() != null) ? ex.getCode() : "INVALID_PARENT",
							ex.getMessage())),
					false, Reason.INVALID_PACKAGE, this.validated.content().packageId());
		}

		private Integer line(String pointer) {
			return this.validated.parsed().lineOf(pointer);
		}

		private void update() {
			List<EntityBatch.EntityUpdate> updates = new ArrayList<>();
			List<CheckedElement> updatedElements = new ArrayList<>();
			List<CheckedConnection> updatedConnections = new ArrayList<>();
			for (CheckedElement checked : this.validated.elements()) {
				if (this.actions.get(checked.element().id()) == Action.UPDATE) {
					Existing existing = this.conflicts.get(checked.element().id()).existing();
					updates.add(new EntityBatch.EntityUpdate(existing.id(), existing.version(), checked.element().name(),
							nullToEmpty(checked.element().description()), locked(checked.input(), existing)));
					updatedElements.add(checked);
				}
			}
			for (CheckedConnection checked : this.validated.connections()) {
				if (this.actions.get(checked.connection().id()) == Action.UPDATE) {
					Existing existing = this.conflicts.get(checked.connection().id()).existing();
					updates.add(new EntityBatch.EntityUpdate(existing.id(), existing.version(), null,
							nullToEmpty(checked.connection().description()), locked(checked.input(), existing)));
					updatedConnections.add(checked);
				}
			}
			if (updates.isEmpty()) {
				return;
			}
			EntityBatch.Result result;
			try {
				result = ContinuumPackages.this.batch.updateInTransaction(this.principal, updates, this.context,
						this.packageWrite);
			}
			catch (AtomicBatchFailedException ex) {
				throw mapped(ex, List.of(), updatedElements, updatedConnections);
			}
			Set<String> moved = parents(updatedElements);
			for (int i = 0; i < updates.size(); i++) {
				boolean element = i < updatedElements.size();
				String id = element ? updatedElements.get(i).element().id()
						: updatedConnections.get(i - updatedElements.size()).connection().id();
				String kind = element ? updatedElements.get(i).element().part().kind() : "connection";
				int[] row = this.counts[kind(kind)];
				if (result.items().get(i).status() == EntityBatch.ItemStatus.UPDATED || moved.contains(id)) {
					row[1]++;
				}
				else {
					row[2]++;
				}
			}
		}

		/** The skipped conflicts and connections, counted per kind and listed with their reason. */
		private void countSkipped() {
			this.actions.forEach((id, action) -> {
				if (action == Action.SKIP || action == Action.SKIP_ENDPOINT) {
					this.counts[kind(kindOf(id))][3]++;
					this.skipReasons.putIfAbsent(id, (action == Action.SKIP) ? "conflict" : "endpoint-skipped");
				}
			});
		}

		private String kindOf(String id) {
			for (CheckedElement checked : this.validated.elements()) {
				if (checked.element().id().equals(id)) {
					return checked.element().part().kind();
				}
			}
			return "connection";
		}

		/** The changed parents of the updated categories, applied after all new categories are placed. */
		private Set<String> parents(List<CheckedElement> updated) {
			Set<String> moved = new HashSet<>();
			for (CheckedElement checked : updated) {
				Element element = checked.element();
				if (element.part() != ElementPart.TRM_CATEGORY || this.foreignSkipped.contains(element.parentId())) {
					continue;
				}
				Existing existing = this.conflicts.get(element.id()).existing();
				Integer wanted = (element.parentId() != null) ? this.entityIds.get(element.parentId()) : null;
				if (!java.util.Objects.equals(existing.parentEntityId(), wanted)) {
					try {
						ContinuumPackages.this.hierarchy.setParentInTransaction(this.principal, existing.id(), wanted,
								this.context.agent(), this.packageWrite);
						moved.add(element.id());
					}
					catch (InvalidHierarchyException ex) {
						throw invalidParent(element, ex);
					}
				}
			}
			return moved;
		}

		/** The values of the package that are locked on an imported entity; the organization's own values stay. */
		private List<EntityInput.PropertyInput> locked(EntityInput input, Existing existing) {
			return input.properties().stream()
				.filter((property) -> ContinuumPackages.this.imported.lockedProperty(this.validated.rules(),
						existing.metatypeId(), property.propertyDefId()))
				.toList();
		}

		private void createConnections() {
			List<CheckedConnection> create = this.validated.connections().stream()
				.filter((checked) -> this.actions.get(checked.connection().id()) == Action.CREATE)
				.toList();
			if (create.isEmpty()) {
				return;
			}
			List<ConnectionInput> inputs = create.stream()
				.map((checked) -> new ConnectionInput(checked.input(), null, checked.connection().sourceId(), null,
						checked.connection().targetId()))
				.toList();
			try {
				EntityBatch.Result result = ContinuumPackages.this.batch.createConnectionsInTransaction(this.principal,
						inputs, this.context, this.packageWrite);
				for (EntityBatch.ItemResult item : result.items()) {
					int[] row = this.counts[kind("connection")];
					row[0]++;
					if (incomplete(item)) {
						row[4]++;
					}
				}
			}
			catch (AtomicBatchFailedException ex) {
				throw mapped(ex, List.of(), List.of(), create);
			}
		}

		/** Maps the errors of the write path back to the pointer and line of the file. */
		private ContinuumPackageRejectedException mapped(AtomicBatchFailedException ex, List<CheckedElement> created,
				List<CheckedElement> updatedElements, List<CheckedConnection> connections) {
			List<PackageError> errors = new ArrayList<>();
			for (Issue issue : ex.getErrors()) {
				if (errors.size() > ContinuumPackageRejectedException.MAX_ERRORS) {
					break;
				}
				Matcher matcher = ITEM.matcher(issue.field());
				String pointer = "/";
				if (matcher.matches()) {
					int index = Integer.parseInt(matcher.group(2));
					String rest = matcher.group(3);
					String base = null;
					List<String> keys = List.of();
					switch (matcher.group(1)) {
						case "entities" -> {
							CheckedElement checked = created.get(index);
							base = "/elements/" + checked.element().index();
							keys = checked.keys();
						}
						case "connections" -> {
							CheckedConnection checked = connections.get(index);
							base = "/connections/" + checked.connection().index();
							keys = checked.keys();
						}
						default -> {
							if (index < updatedElements.size()) {
								CheckedElement checked = updatedElements.get(index);
								base = "/elements/" + checked.element().index();
								keys = checked.keys();
							}
							else {
								CheckedConnection checked = connections.get(index - updatedElements.size());
								base = "/connections/" + checked.connection().index();
								keys = checked.keys();
							}
						}
					}
					pointer = pointer(base, rest, keys);
				}
				errors.add(new PackageError(line(pointer), pointer, issue.code(), issue.message()));
			}
			boolean truncated = errors.size() > ContinuumPackageRejectedException.MAX_ERRORS
					|| ex.getErrors().size() > ContinuumPackageRejectedException.MAX_ERRORS;
			return new ContinuumPackageRejectedException(
					errors.size() > ContinuumPackageRejectedException.MAX_ERRORS
							? errors.subList(0, ContinuumPackageRejectedException.MAX_ERRORS) : errors,
					truncated, Reason.INVALID_PACKAGE, this.validated.content().packageId());
		}

		private String pointer(String base, String rest, List<String> keys) {
			if (rest.startsWith(".name") || rest.startsWith(".description")
					|| rest.startsWith(".sourceId") || rest.startsWith(".targetId")) {
				return base + "/" + rest.substring(1).replaceAll("[^A-Za-z].*$", "").replace("ExternalId", "Id");
			}
			if (rest.startsWith(".properties")) {
				Matcher matcher = PROPERTY.matcher(rest);
				if (matcher.find() && Integer.parseInt(matcher.group(1)) < keys.size()) {
					return base + "/values/" + keys.get(Integer.parseInt(matcher.group(1)));
				}
			}
			return base;
		}

	}

	// ── helpers ───────────────────────────────────────────────────────────────

	private static Counts counts(Content content) {
		int[] elements = new int[ElementPart.values().length];
		content.elements().forEach((element) -> elements[element.part().ordinal()]++);
		return new Counts(elements[ElementPart.ABB.ordinal()], elements[ElementPart.SBB.ordinal()],
				elements[ElementPart.PATTERN.ordinal()], elements[ElementPart.REFERENCE_ARCHITECTURE.ordinal()],
				elements[ElementPart.TRM_CATEGORY.ordinal()], content.connections().size());
	}

	private static List<String> mainCategories(Content content) {
		return content.elements().stream()
			.filter((element) -> element.part() == ElementPart.TRM_CATEGORY && element.parentId() == null)
			.map(Element::name)
			.limit(MAIN_CATEGORIES)
			.toList();
	}

	private static String nullToEmpty(String text) {
		return (text != null) ? text : "";
	}

	private static String sha256(byte[] content) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
			StringBuilder hex = new StringBuilder();
			for (byte b : digest) {
				hex.append(String.format("%02x", b));
			}
			return hex.toString();
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
