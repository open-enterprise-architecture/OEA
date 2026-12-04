package io.oea.app.metamodel;

import io.oea.app.security.OeaPrincipal;
import io.oea.core.metamodel.DocumentCollectionStore;
import io.oea.core.metamodel.DocumentCollectionStore.CollectionRow;
import io.oea.core.metamodel.DocumentCollectionStore.MetatypeRef;
import io.oea.core.metamodel.DocumentCollectionStore.TemplateRow;
import io.oea.core.metamodel.MetatypeStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The document collections of the metamodel (design D2 to D5, D7 of us-070-document-collections;
 * US-070, REQ-067): documentation types with chapter templates, assigned to element metatypes. A
 * collection keeps its texts in the locale it was created in; a write in another locale stores
 * labels. Writes run under the metamodel lock, are rejected in {@code import-only} and check
 * {@code If-Match}; a collection with documentation is archived instead of deleted. The
 * permissions are checked from the contract.
 */
@Service
public class DocumentCollections {

	/** Maximum number of collections of the instance, archived ones included. */
	public static final int MAXIMUM_COLLECTIONS = 50;

	/** Maximum number of chapter templates of a collection. */
	public static final int MAXIMUM_CHAPTERS = 100;

	/** Maximum number of metatypes a collection is assigned to. */
	public static final int MAXIMUM_METATYPES = 200;

	static final int NAME_MAX_LENGTH = 200;

	static final int TEXT_MAX_LENGTH = 2000;

	private static final String ELEMENT = "document collection";

	private static final String TARGET = "document-collection";

	private static final String NAME = "name";

	private static final String DESCRIPTION = "description";

	private static final String TITLE = "title";

	private static final String PROMPT = "prompt";

	private static final String CHAPTERS = "chapters";

	private static final String METATYPE_IDS = "metatypeIds";

	private static final String DOCUMENTED_ENTITY_COUNT = "documentedEntityCount";

	private static final String DEFAULT_LOCALE = "en";

	private final DocumentCollectionStore store;

	private final MetatypeStore metatypes;

	private final DocumentedEntityCounts documented;

	private final DocumentCollectionTemplates templates;

	private final MetamodelEffects effects;

	private final MetamodelConfigurations configurations;

	private final MetamodelAudit audit;

	DocumentCollections(DocumentCollectionStore store, MetatypeStore metatypes, DocumentedEntityCounts documented,
			DocumentCollectionTemplates templates, MetamodelEffects effects, MetamodelConfigurations configurations,
			MetamodelAudit audit) {
		this.store = store;
		this.metatypes = metatypes;
		this.documented = documented;
		this.templates = templates;
		this.effects = effects;
		this.configurations = configurations;
		this.audit = audit;
	}

	/** A metatype a collection is assigned to. */
	public record Metatype(UUID id, String name) {
	}

	/** A chapter template with its texts in the requested locale. */
	public record Chapter(UUID id, String chapterId, String title, String prompt) {
	}

	/** A collection with its texts in the requested locale, or the base texts. */
	public record Collection(UUID id, String name, String description, String baseLocale, List<Metatype> metatypes,
			List<Chapter> chapters, long documentedEntityCount, boolean archived, Instant archivedAt, long version) {
	}

	/** A chapter template to write. */
	public record ChapterWrite(String chapterId, String title, String prompt) {
	}

	/**
	 * The whole collection to write; {@code locale} is the locale of the texts, {@code null} for the
	 * base locale (on an update) or English (on a create).
	 */
	public record Write(String name, String description, List<UUID> metatypeIds, List<ChapterWrite> chapters,
			String locale) {
	}

	/** A shipped template with its name and number of chapters in a locale. */
	public record TemplateSummary(String id, String name, int chapterCount) {
	}

	/**
	 * The collections ordered by name; archived ones only on request, and never with a metatype.
	 *
	 * @param locale the locale of the texts, or {@code null} for the base texts
	 * @param metatypeId only the collections offered for this metatype (assigned to it or to one of
	 *     its base types), or {@code null}
	 */
	@Transactional(readOnly = true)
	public List<Collection> list(String locale, boolean includeArchived, UUID metatypeId) {
		List<CollectionRow> rows;
		if (metatypeId != null) {
			rows = this.store.listOfferedFor(MetamodelEffects.chain(metatypeId, this.metatypes.bases()));
		}
		else {
			rows = this.store.list(includeArchived);
		}
		return views(rows, locale);
	}

	/**
	 * One collection.
	 *
	 * @throws NoSuchElementException for an unknown ID (404)
	 */
	@Transactional(readOnly = true)
	public Collection get(UUID id, String locale) {
		return views(List.of(row(id)), locale).get(0);
	}

	/**
	 * Creates a collection with version 1 in the locale of the texts and audits
	 * {@code metamodel.document-collection-created}.
	 *
	 * @throws MetamodelChangeException with {@code LOCKED} in {@code import-only} (403),
	 *     {@code NAME_TAKEN} (409) or {@code INVALID} for a field or the 51st collection (422)
	 */
	@Transactional
	public Collection create(OeaPrincipal principal, Write write) {
		this.effects.lock();
		this.configurations.requireWritable(principal, PackageImporter.INSTANCE_CONFIGURATION);
		String locale = (write.locale() != null) ? write.locale() : DEFAULT_LOCALE;
		Checked checked = check(write, true, null);
		requireRoom();
		UUID id = insert(principal, checked, locale);
		Map<String, Object> details = created(checked.name(), checked.chapters().size(), checked.metatypeIds());
		this.audit.changed("metamodel.document-collection-created", principal, TARGET, id, details);
		return get(id, locale);
	}

	/**
	 * Writes the whole collection in the locale of the texts; a write that changes nothing keeps the
	 * version and audits nothing, otherwise it audits {@code metamodel.document-collection-updated}.
	 *
	 * @throws NoSuchElementException for an unknown ID (404)
	 * @throws MetamodelChangeException for a missing version (428), a stale one (412), an archived
	 *     collection ({@code CONFLICT}, 409), a taken name (409) or an invalid field (422)
	 */
	@Transactional
	public Collection update(OeaPrincipal principal, UUID id, Write write, Long expectedVersion) {
		this.effects.lock();
		this.configurations.requireWritable(principal, PackageImporter.INSTANCE_CONFIGURATION);
		CollectionRow current = writable(id, expectedVersion);
		if (current.archivedAt() != null) {
			throw MetamodelChangeException.conflict("The document collection is archived; unarchive it first.");
		}
		String locale = (write.locale() != null) ? write.locale() : current.baseLocale();
		boolean base = locale.equals(current.baseLocale());
		// the name is unique among the base names; a name in another locale is a label and not checked
		Checked checked = check(write, base, id);
		Collection before = views(List.of(current), locale).get(0);
		List<String> changed = changedFields(before, checked);
		if (changed.isEmpty()) {
			return before;
		}
		long person = MetamodelEffects.author(principal);
		Instant now = this.effects.now();
		if (base) {
			this.store.update(id, checked.name(), checked.description(), person, now);
		}
		else {
			label(DocumentCollectionStore.COLLECTION_LABELS, id, locale, NAME, checked.name(), current.name(), now);
			label(DocumentCollectionStore.COLLECTION_LABELS, id, locale, DESCRIPTION, checked.description(),
					current.description(), now);
			this.store.touch(id, person, now);
		}
		if (changed.contains(METATYPE_IDS)) {
			this.store.assign(id, checked.metatypeIds());
		}
		saveChapters(id, checked.chapters(), locale, base, now);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put(NAME, base ? checked.name() : current.name());
		details.put("locale", locale);
		details.put("changedFields", changed);
		this.audit.changed("metamodel.document-collection-updated", principal, TARGET, id, details);
		return get(id, locale);
	}

	/**
	 * Deletes a collection without documentation, active or archived, with its templates,
	 * assignment and labels, and audits {@code metamodel.document-collection-deleted}.
	 *
	 * @throws NoSuchElementException for an unknown ID (404)
	 * @throws MetamodelChangeException for a missing version (428), a stale one (412) or a collection
	 *     with documentation ({@code INVALID} naming {@code documentedEntityCount}, 422)
	 */
	@Transactional
	public void delete(OeaPrincipal principal, UUID id, Long expectedVersion) {
		this.effects.lock();
		this.configurations.requireWritable(principal, PackageImporter.INSTANCE_CONFIGURATION);
		CollectionRow current = writable(id, expectedVersion);
		long documentedEntities = this.documented.count(id);
		if (documentedEntities > 0) {
			throw MetamodelChangeException.invalid(DOCUMENTED_ENTITY_COUNT, documentedEntities
					+ " entities have documentation of this collection; archive it instead.");
		}
		List<UUID> labelled = new ArrayList<>();
		labelled.add(id);
		this.store.templates(List.of(id)).getOrDefault(id, List.of()).forEach((template) -> labelled.add(template.id()));
		this.store.delete(id);
		this.store.removeLabels(labelled);
		this.effects.removeOrphanLabels();
		this.audit.changed("metamodel.document-collection-deleted", principal, TARGET, id,
				Map.of(NAME, current.name()));
	}

	/**
	 * Archives or unarchives a collection and audits {@code -archived} or {@code -unarchived}.
	 *
	 * @throws NoSuchElementException for an unknown ID (404)
	 * @throws MetamodelChangeException for a missing version (428), a stale one (412) or a collection
	 *     that is archived already or active already ({@code CONFLICT}, 409)
	 */
	@Transactional
	public Collection archive(OeaPrincipal principal, UUID id, boolean archive, Long expectedVersion) {
		this.effects.lock();
		this.configurations.requireWritable(principal, PackageImporter.INSTANCE_CONFIGURATION);
		CollectionRow current = writable(id, expectedVersion);
		if ((current.archivedAt() != null) == archive) {
			throw MetamodelChangeException.conflict(archive ? "The document collection is archived already."
					: "The document collection is not archived.");
		}
		this.store.setArchived(id, archive, MetamodelEffects.author(principal), this.effects.now());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put(NAME, current.name());
		details.put(DOCUMENTED_ENTITY_COUNT, this.documented.count(id));
		this.audit.changed(archive ? "metamodel.document-collection-archived"
				: "metamodel.document-collection-unarchived", principal, TARGET, id, details);
		return get(id, null);
	}

	/** The shipped templates with their names and numbers of chapters in the locale. */
	@Transactional(readOnly = true)
	public List<TemplateSummary> listTemplates(String locale) {
		String language = language(locale);
		return this.templates.ids().stream().map((id) -> {
			DocumentCollectionTemplates.Template template = this.templates.get(id);
			return new TemplateSummary(id, template.name().get(language), template.chapters().size());
		}).toList();
	}

	/**
	 * Imports a shipped template as an editable collection assigned to no type: the texts of
	 * {@code de} are the base texts for the locale {@code de}, English for every other one, and the
	 * other of en and de become labels. A taken name gets " (2)", " (3)" and so on. Audits
	 * {@code metamodel.document-collection-created} with {@code cause: template-import}.
	 *
	 * @throws NoSuchElementException for an unknown template (404)
	 * @throws MetamodelChangeException with {@code LOCKED} in {@code import-only} (403) or
	 *     {@code INVALID} for the 51st collection (422)
	 */
	@Transactional
	public Collection importTemplate(OeaPrincipal principal, String templateId, String locale) {
		this.effects.lock();
		this.configurations.requireWritable(principal, PackageImporter.INSTANCE_CONFIGURATION);
		DocumentCollectionTemplates.Template template = this.templates.get(templateId);
		requireRoom();
		String base = language(locale);
		String other = "de".equals(base) ? "en" : "de";
		String name = freeName(template.name().get(base));
		String suffix = name.substring(template.name().get(base).length());
		List<ChapterWrite> chapters = template.chapters()
			.stream()
			.map((chapter) -> new ChapterWrite(chapter.chapterId(), chapter.title().get(base), chapter.prompt().get(base)))
			.toList();
		Checked checked = new Checked(name, template.description().get(base), List.of(), chapters);
		UUID id = insert(principal, checked, base);
		Instant now = this.effects.now();
		this.store.setLabel(DocumentCollectionStore.COLLECTION_LABELS, id, other, NAME,
				template.name().get(other) + suffix, now);
		this.store.setLabel(DocumentCollectionStore.COLLECTION_LABELS, id, other, DESCRIPTION,
				template.description().get(other), now);
		List<TemplateRow> stored = this.store.templates(List.of(id)).get(id);
		for (int i = 0; i < stored.size(); i++) {
			DocumentCollectionTemplates.Chapter chapter = template.chapters().get(i);
			this.store.setLabel(DocumentCollectionStore.CHAPTER_LABELS, stored.get(i).id(), other, TITLE,
					chapter.title().get(other), now);
			this.store.setLabel(DocumentCollectionStore.CHAPTER_LABELS, stored.get(i).id(), other, PROMPT,
					chapter.prompt().get(other), now);
		}
		Map<String, Object> details = created(name, chapters.size(), List.of());
		details.put("cause", "template-import");
		details.put("templateId", templateId);
		this.audit.changed("metamodel.document-collection-created", principal, TARGET, id, details);
		return get(id, base);
	}

	/** The checked, stripped fields of a write. */
	private record Checked(String name, String description, List<UUID> metatypeIds, List<ChapterWrite> chapters) {
	}

	/**
	 * Checks the fields of a write.
	 *
	 * @param uniqueName whether the name is a base name, which no other collection may have
	 * @param self the collection written, or {@code null} for a new one
	 */
	private Checked check(Write write, boolean uniqueName, UUID self) {
		String name = (write.name() != null) ? write.name().strip() : "";
		if (name.isEmpty() || name.length() > NAME_MAX_LENGTH) {
			throw MetamodelChangeException.invalid(NAME, "The name must have 1 to " + NAME_MAX_LENGTH + " characters.");
		}
		String description = (write.description() != null) ? write.description() : "";
		if (description.length() > TEXT_MAX_LENGTH) {
			throw MetamodelChangeException.invalid(DESCRIPTION,
					"The description has at most " + TEXT_MAX_LENGTH + " characters.");
		}
		List<ChapterWrite> chapterWrites = (write.chapters() != null) ? write.chapters() : List.of();
		List<ChapterWrite> chapters = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (int i = 0; i < chapterWrites.size(); i++) {
			ChapterWrite chapter = chapterWrites.get(i);
			String title = (chapter.title() != null) ? chapter.title().strip() : "";
			if (title.isEmpty()) {
				throw MetamodelChangeException.invalid(CHAPTERS + "/" + i + "/" + TITLE, "A chapter needs a title.");
			}
			if (!seen.add(chapter.chapterId())) {
				throw MetamodelChangeException.invalid(CHAPTERS + "/" + i + "/chapterId",
						"The chapter ID " + chapter.chapterId() + " is used twice.");
			}
			chapters.add(new ChapterWrite(chapter.chapterId(), title, (chapter.prompt() != null) ? chapter.prompt() : ""));
		}
		Set<UUID> assigned = new LinkedHashSet<>((write.metatypeIds() != null) ? write.metatypeIds() : List.of());
		for (UUID metatype : assigned) {
			if (!this.metatypes.existsOfKind(metatype, false, PackageImporter.INSTANCE_CONFIGURATION,
					PackageImporter.INSTANCE_CONFIGURATION)) {
				throw MetamodelChangeException.invalid(METATYPE_IDS,
						"The metatype " + metatype + " is not an element metatype of the instance.");
			}
		}
		if (uniqueName && this.store.nameTaken(name, self)) {
			throw MetamodelChangeException.nameTaken(NAME);
		}
		return new Checked(name, description, List.copyOf(assigned), List.copyOf(chapters));
	}

	private void requireRoom() {
		if (this.store.count() >= MAXIMUM_COLLECTIONS) {
			throw MetamodelChangeException.invalid("documentCollections",
					"An instance has at most " + MAXIMUM_COLLECTIONS + " document collections, archived ones included.");
		}
	}

	/** Stores the collection with its assignment and templates (the base texts); returns its ID. */
	private UUID insert(OeaPrincipal principal, Checked checked, String locale) {
		long person = MetamodelEffects.author(principal);
		Instant now = this.effects.now();
		UUID id = UUID.randomUUID();
		if (!this.store.insert(id, checked.name(), checked.description(), locale, person, now)) {
			throw MetamodelChangeException.nameTaken(NAME);
		}
		this.store.assign(id, checked.metatypeIds());
		for (int i = 0; i < checked.chapters().size(); i++) {
			ChapterWrite chapter = checked.chapters().get(i);
			this.store.insertTemplate(UUID.randomUUID(), id, chapter.chapterId(), chapter.title(), chapter.prompt(), i);
		}
		return id;
	}

	/** The first free name: the name, then with " (2)", " (3)" and so on. */
	private String freeName(String name) {
		String candidate = name;
		for (int n = 2; this.store.nameTaken(candidate, null); n++) {
			candidate = name + " (" + n + ")";
		}
		return candidate;
	}

	/**
	 * Saves the templates: a sent {@code chapterId} that exists keeps its UUID and is moved (in the
	 * base locale with new texts, otherwise with new labels), a new one is inserted, a missing one
	 * is deleted with its labels.
	 */
	private void saveChapters(UUID id, List<ChapterWrite> chapters, String locale, boolean base, Instant now) {
		Map<String, TemplateRow> existing = new LinkedHashMap<>();
		this.store.templates(List.of(id)).getOrDefault(id, List.of()).forEach((row) -> existing.put(row.chapterId(), row));
		Set<String> sent = new HashSet<>();
		chapters.forEach((chapter) -> sent.add(chapter.chapterId()));
		List<UUID> removed = existing.values()
			.stream()
			.filter((row) -> !sent.contains(row.chapterId()))
			.map(TemplateRow::id)
			.toList();
		if (!removed.isEmpty()) {
			this.store.deleteTemplates(removed);
			this.store.removeLabels(removed);
		}
		for (int i = 0; i < chapters.size(); i++) {
			ChapterWrite chapter = chapters.get(i);
			TemplateRow row = existing.get(chapter.chapterId());
			if (row == null) {
				this.store.insertTemplate(UUID.randomUUID(), id, chapter.chapterId(), chapter.title(), chapter.prompt(), i);
			}
			else if (base) {
				this.store.updateTemplate(row.id(), chapter.title(), chapter.prompt(), i);
			}
			else {
				this.store.updateTemplate(row.id(), row.title(), row.prompt(), i);
				label(DocumentCollectionStore.CHAPTER_LABELS, row.id(), locale, TITLE, chapter.title(), row.title(), now);
				label(DocumentCollectionStore.CHAPTER_LABELS, row.id(), locale, PROMPT, chapter.prompt(), row.prompt(), now);
			}
		}
	}

	/** Stores the text as the label of the locale, or removes the label for a text equal to the base text or an empty one. */
	private void label(String entityType, UUID id, String locale, String field, String text, String baseText,
			Instant now) {
		if (text.isEmpty() || text.equals(baseText)) {
			this.store.removeLabel(entityType, id, locale, field);
		}
		else {
			this.store.setLabel(entityType, id, locale, field, text, now);
		}
	}

	/** The fields where the write differs from the collection as read in the same locale. */
	private static List<String> changedFields(Collection before, Checked checked) {
		List<String> changed = new ArrayList<>();
		if (!before.name().equals(checked.name())) {
			changed.add(NAME);
		}
		if (!before.description().equals(checked.description())) {
			changed.add(DESCRIPTION);
		}
		Set<UUID> assigned = new HashSet<>();
		before.metatypes().forEach((metatype) -> assigned.add(metatype.id()));
		if (!assigned.equals(new HashSet<>(checked.metatypeIds()))) {
			changed.add(METATYPE_IDS);
		}
		List<ChapterWrite> read = before.chapters()
			.stream()
			.map((chapter) -> new ChapterWrite(chapter.chapterId(), chapter.title(), chapter.prompt()))
			.toList();
		if (!Objects.equals(read, checked.chapters())) {
			changed.add(CHAPTERS);
		}
		return changed;
	}

	/** The collection at the expected version; the origin and the version are checked whatever the content. */
	private CollectionRow writable(UUID id, Long expectedVersion) {
		CollectionRow current = row(id);
		if (expectedVersion == null) {
			throw MetamodelChangeException.preconditionRequired(ELEMENT);
		}
		if (expectedVersion != current.version()) {
			throw MetamodelChangeException.staleVersion(ELEMENT, (int) current.version());
		}
		return current;
	}

	private CollectionRow row(UUID id) {
		return this.store.find(id).orElseThrow(() -> new NoSuchElementException("no document collection " + id));
	}

	private static Map<String, Object> created(String name, int chapterCount, List<UUID> metatypeIds) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put(NAME, name);
		details.put("chapterCount", chapterCount);
		details.put(METATYPE_IDS, metatypeIds.stream().map(UUID::toString).toList());
		return details;
	}

	/** The language of the shipped templates for a locale: German for {@code de}, else English. */
	private static String language(String locale) {
		return "de".equals(locale) ? "de" : "en";
	}

	private List<Collection> views(List<CollectionRow> rows, String locale) {
		if (rows.isEmpty()) {
			return List.of();
		}
		List<UUID> ids = rows.stream().map(CollectionRow::id).toList();
		Map<UUID, List<MetatypeRef>> assignments = this.store.assignments(ids);
		Map<UUID, List<TemplateRow>> templates = this.store.templates(ids);
		Map<String, String> labels = new HashMap<>();
		List<UUID> labelled = new ArrayList<>(ids);
		templates.values().forEach((list) -> list.forEach((template) -> labelled.add(template.id())));
		if (locale != null && rows.stream().anyMatch((row) -> !locale.equals(row.baseLocale()))) {
			labels.putAll(this.store.labels(labelled, locale));
		}
		List<Collection> views = new ArrayList<>();
		for (CollectionRow row : rows) {
			boolean translated = locale != null && !locale.equals(row.baseLocale());
			List<Chapter> chapters = templates.getOrDefault(row.id(), List.of())
				.stream()
				.map((template) -> new Chapter(template.id(), template.chapterId(),
						text(translated, labels, DocumentCollectionStore.CHAPTER_LABELS, template.id(), TITLE, template.title()),
						text(translated, labels, DocumentCollectionStore.CHAPTER_LABELS, template.id(), PROMPT, template.prompt())))
				.toList();
			views.add(new Collection(row.id(),
					text(translated, labels, DocumentCollectionStore.COLLECTION_LABELS, row.id(), NAME, row.name()),
					text(translated, labels, DocumentCollectionStore.COLLECTION_LABELS, row.id(), DESCRIPTION,
							row.description()),
					row.baseLocale(),
					assignments.getOrDefault(row.id(), List.of())
						.stream()
						.map((metatype) -> new Metatype(metatype.id(), metatype.name()))
						.toList(),
					chapters, this.documented.count(row.id()), row.archivedAt() != null, row.archivedAt(),
					row.version()));
		}
		return views;
	}

	private static String text(boolean translated, Map<String, String> labels, String entityType, UUID id, String field,
			String baseText) {
		return translated ? labels.getOrDefault(DocumentCollectionStore.labelKey(entityType, id, field), baseText)
				: baseText;
	}

}
