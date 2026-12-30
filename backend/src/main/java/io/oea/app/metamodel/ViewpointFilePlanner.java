package io.oea.app.metamodel;

import io.oea.app.metamodel.MetamodelExporter.PackageRef;
import io.oea.app.metamodel.ViewpointFileComparison.Existing;
import io.oea.app.metamodel.ViewpointFileComparison.Match;
import io.oea.app.metamodel.ViewpointFileComparison.Summary;
import io.oea.app.shared.ContinuumPackageRejectedException.PackageError;
import io.oea.core.metamodel.MetamodelExportStore;
import io.oea.core.metamodel.MetamodelExportStore.MetatypeRow;
import io.oea.core.metamodel.ViewpointStore;
import io.oea.core.metamodel.ViewpointStore.Fields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Compares a viewpoint file with the instance (change us-079-viewpoint-exchange, design D3): matches the types of the
 * file with the metatypes of the instance configuration, finds the viewpoint of the instance it conflicts with, and
 * unites the two with the rules of the metamodel file import. The comparison of the preview and the plan of the
 * import are made by the same code. It writes nothing and audits nothing.
 */
@Component
class ViewpointFilePlanner {

	private final MetamodelExportStore metatypes;

	private final Viewpoints viewpoints;

	private final NotationCatalog catalog;

	ViewpointFilePlanner(MetamodelExportStore metatypes, Viewpoints viewpoints, NotationCatalog catalog) {
		this.metatypes = metatypes;
		this.viewpoints = viewpoints;
		this.catalog = catalog;
	}

	/** A type of the file and the type of the instance it is matched with, {@code target} is {@code null} if missing. */
	record TypeMatch(ViewpointFile.Type type, boolean listed, String field, String packageVersion, MetatypeRow target,
			boolean byName) {

		boolean missing() {
			return this.target == null;
		}

	}

	/** What the file and the instance hold; the base of the comparison and of the import. */
	final class Plan {

		final ViewpointFile file;

		final List<TypeMatch> types;

		final List<Viewpoints.Viewpoint> all;

		final Map<UUID, Boolean> kinds;

		/** The viewpoint of the file with the IDs of the instance, {@code null} if a type is missing. */
		final Fields translated;

		Plan(ViewpointFile file, List<TypeMatch> types, List<Viewpoints.Viewpoint> all, Map<UUID, Boolean> kinds,
				Fields translated) {
			this.file = file;
			this.types = types;
			this.all = all;
			this.kinds = kinds;
			this.translated = translated;
		}

		List<TypeMatch> missing() {
			return this.types.stream().filter(TypeMatch::missing).toList();
		}

		/** The own viewpoint with the ID of the file, otherwise the viewpoint that holds the name of the file. */
		Viewpoints.Viewpoint existing() {
			UUID id = this.file.viewpoint().id();
			return this.all.stream()
				.filter((viewpoint) -> viewpoint.id().equals(id) && !viewpoint.systemDefined())
				.findFirst()
				.orElseGet(() -> holder(this.file.viewpoint().name()));
		}

		/** The viewpoint that holds the name, compared stripped and regardless of case; {@code null} if it is free. */
		Viewpoints.Viewpoint holder(String name) {
			String key = key(name);
			return this.all.stream().filter((viewpoint) -> key(viewpoint.name()).equals(key)).findFirst().orElse(null);
		}

		boolean idFree(UUID id) {
			return this.all.stream().noneMatch((viewpoint) -> viewpoint.id().equals(id));
		}

		/** The first free name {@code <name> (2)}, {@code (3)} and so on, with at most 255 characters. */
		String suggest(String name) {
			String base = name.strip();
			for (int n = 2;; n++) {
				String suffix = " (" + n + ")";
				String head = base.substring(0, Math.min(base.length(), 255 - suffix.length())).stripTrailing();
				if (holder(head + suffix) == null) {
					return head + suffix;
				}
			}
		}

		/** Unites the viewpoint of the file, with another name if the import names one, with the target. */
		ViewpointUnion.Result union(String name, Viewpoints.Viewpoint target) {
			Fields file = this.translated;
			Fields named = new Fields(name, file.description(), file.notation(), file.metatypeIds(),
					file.connectionTypeIds(), file.mappings(), file.sizes(), file.askNewParent(),
					file.defaultRouting());
			return ViewpointUnion.merge(ViewpointFilePlanner.this.catalog, this.kinds::get, named, fields(target));
		}

	}

	/** The comparison of the file with the instance. */
	ViewpointFileComparison compare(ViewpointFile file) {
		return comparison(plan(file));
	}

	Plan plan(ViewpointFile file) {
		Map<UUID, MetatypeRow> instance = new HashMap<>();
		Map<String, MetatypeRow> byName = new HashMap<>();
		Map<UUID, Boolean> kinds = new HashMap<>();
		for (MetatypeRow row : this.metatypes.metatypes()) {
			instance.put(row.id(), row);
			byName.put(row.connection() + key(row.name()), row);
			kinds.put(row.id(), row.connection());
		}
		List<TypeMatch> types = match(file, instance, byName);
		Map<UUID, UUID> translate = new HashMap<>();
		types.forEach((match) -> {
			if (!match.missing()) {
				translate.put(match.type().id(), match.target().id());
			}
		});
		Fields translated = types.stream().anyMatch(TypeMatch::missing) ? null : translated(file, translate);
		return new Plan(file, types, this.viewpoints.list(), kinds, translated);
	}

	private static List<TypeMatch> match(ViewpointFile file, Map<UUID, MetatypeRow> instance,
			Map<String, MetatypeRow> byName) {
		Map<UUID, ViewpointFile.Type> listed = new HashMap<>();
		Map<UUID, String> fields = new HashMap<>();
		for (int i = 0; i < file.metatypes().size(); i++) {
			ViewpointFile.Type type = file.metatypes().get(i);
			listed.put(type.id(), type);
			fields.put(type.id(), "/metatypes/" + i);
		}
		// the types the viewpoint uses, in the order of the use; a type the file does not list is named by its ID
		LinkedHashSet<UUID> used = new LinkedHashSet<>();
		Map<UUID, Boolean> kind = new HashMap<>();
		Map<UUID, String> uses = new HashMap<>();
		var viewpoint = file.viewpoint();
		for (int i = 0; i < viewpoint.metatypeIds().size(); i++) {
			use(used, kind, uses, viewpoint.metatypeIds().get(i), false, "/viewpoint/metatypeIds/" + i);
		}
		for (int i = 0; i < viewpoint.connectionTypeIds().size(); i++) {
			use(used, kind, uses, viewpoint.connectionTypeIds().get(i), true, "/viewpoint/connectionTypeIds/" + i);
		}
		for (int i = 0; i < viewpoint.mappings().size(); i++) {
			use(used, kind, uses, viewpoint.mappings().get(i).metatypeId(), false, "/viewpoint/mappings/" + i);
		}
		for (int i = 0; i < viewpoint.sizes().size(); i++) {
			use(used, kind, uses, viewpoint.sizes().get(i).metatypeId(), false, "/viewpoint/sizes/" + i);
		}
		List<ViewpointFile.Type> wanted = new ArrayList<>();
		used.forEach((id) -> wanted.add(listed.getOrDefault(id,
				new ViewpointFile.Type(id, id.toString(), kind.get(id), null))));
		Map<UUID, MetatypeRow> matched = new HashMap<>();
		Set<UUID> claimed = new HashSet<>();
		Set<UUID> byNameIds = new HashSet<>();
		// by ID with the same kind first, so that a name never takes the type another type of the file has by ID
		for (ViewpointFile.Type type : wanted) {
			MetatypeRow row = instance.get(type.id());
			if (row != null && row.connection() == type.connection() && claimed.add(row.id())) {
				matched.put(type.id(), row);
			}
		}
		for (ViewpointFile.Type type : wanted) {
			if (matched.containsKey(type.id()) || type.origin() == null) {
				continue;
			}
			MetatypeRow row = byName.get(type.connection() + key(type.name()));
			if (row != null && claimed.add(row.id())) {
				matched.put(type.id(), row);
				byNameIds.add(type.id());
			}
		}
		Map<String, String> versions = new HashMap<>();
		for (PackageRef ref : file.packages()) {
			versions.put(ref.packageId(), ref.version());
		}
		List<TypeMatch> result = new ArrayList<>();
		for (ViewpointFile.Type type : wanted) {
			boolean isListed = listed.containsKey(type.id());
			String version = (type.origin() != null && type.origin().packageId() != null)
					? versions.get(type.origin().packageId()) : null;
			result.add(new TypeMatch(type, isListed, isListed ? fields.get(type.id()) : uses.get(type.id()), version,
					matched.get(type.id()), byNameIds.contains(type.id())));
		}
		return result;
	}

	private static void use(Set<UUID> used, Map<UUID, Boolean> kind, Map<UUID, String> uses, UUID id,
			boolean connection, String pointer) {
		if (used.add(id)) {
			kind.put(id, connection);
			uses.put(id, pointer);
		}
	}

	private static Fields translated(ViewpointFile file, Map<UUID, UUID> translate) {
		var viewpoint = file.viewpoint();
		return new Fields(viewpoint.name(), viewpoint.description(), viewpoint.notation(),
				viewpoint.metatypeIds().stream().map(translate::get).toList(),
				viewpoint.connectionTypeIds().stream().map(translate::get).toList(),
				viewpoint.mappings()
					.stream()
					.map((m) -> new ViewpointStore.MappingRow(translate.get(m.metatypeId()), m.notationElement(),
							m.visualHint()))
					.toList(),
				viewpoint.sizes()
					.stream()
					.map((s) -> new ViewpointStore.SizeRow(translate.get(s.metatypeId()), s.width(), s.height(),
							s.length()))
					.toList(),
				viewpoint.askNewParent(), viewpoint.defaultRouting());
	}

	/** The viewpoint of the instance as the fields of a write; {@code null} for none. */
	static Fields fields(Viewpoints.Viewpoint viewpoint) {
		if (viewpoint == null) {
			return null;
		}
		return new Fields(viewpoint.name(), viewpoint.description(), viewpoint.notation(),
				viewpoint.metatypes().stream().map(Viewpoints.Type::id).toList(),
				viewpoint.connectionTypes().stream().map(Viewpoints.Type::id).toList(),
				viewpoint.mappings().stream().map(Viewpoints.Mapping::row).toList(),
				viewpoint.sizes().stream().map(Viewpoints.Size::row).toList(), viewpoint.askNewParent(),
				viewpoint.defaultRouting());
	}

	static String key(String name) {
		return name.strip().toLowerCase(Locale.ROOT);
	}

	// ── the preview ───────────────────────────────────────────────────────────

	private ViewpointFileComparison comparison(Plan plan) {
		var viewpoint = plan.file.viewpoint();
		Summary summary = new Summary(viewpoint.id(), viewpoint.name(), viewpoint.description(), viewpoint.notation(),
				viewpoint.origin().scope(), viewpoint.origin().packageId(), viewpoint.metatypeIds().size(),
				viewpoint.connectionTypeIds().size(), viewpoint.mappings().size(), viewpoint.sizes().size());
		List<ViewpointFileComparison.Type> types = plan.types.stream().map((match) -> {
			ViewpointFile.Type type = match.type();
			MetatypeRow target = match.target();
			return new ViewpointFileComparison.Type(type.id(), type.name(), type.connection(),
					(type.origin() != null) ? type.origin().scope() : null,
					(type.origin() != null) ? type.origin().packageId() : null, match.packageVersion(),
					new Match((target != null) ? target.id() : null, (target != null) ? target.name() : null,
							match.missing(), match.byName()));
		}).toList();
		String problem = null;
		if (plan.translated != null) {
			problem = plan.union(viewpoint.name(), null).problem();
		}
		Viewpoints.Viewpoint existing = plan.existing();
		String suggested = (plan.holder(viewpoint.name()) != null) ? plan.suggest(viewpoint.name()) : null;
		return new ViewpointFileComparison(plan.file.sourceInstance(), plan.file.exportedAt(), plan.file.oeaVersion(),
				summary, plan.translated != null && problem == null, problem, types,
				(existing != null) ? existing(plan, existing) : null, suggested);
	}

	private static Existing existing(Plan plan, Viewpoints.Viewpoint existing) {
		String packageId = (existing.sourcePackage() != null) ? existing.sourcePackage().packageId() : null;
		String reason = null;
		String message = null;
		List<String> changed = List.of();
		Viewpoints.Viewpoint holder = plan.holder(plan.file.viewpoint().name());
		if (existing.systemDefined()) {
			reason = "read-only";
			message = "A viewpoint of a package cannot be overwritten.";
		}
		else if (holder != null && !holder.id().equals(existing.id())) {
			reason = "name-taken";
			message = "The viewpoint '" + holder.name() + "' has the name of the file.";
		}
		else if (plan.translated == null) {
			reason = "missing-type";
			message = "A type of the file is missing in the instance.";
		}
		else {
			ViewpointUnion.Result merged = plan.union(plan.file.viewpoint().name(), existing);
			if (merged.problem() != null) {
				reason = "invalid";
				message = merged.problem();
			}
			else {
				changed = List.copyOf(merged.changed());
			}
		}
		return new Existing(existing.id(), existing.name(), existing.version(), packageId, existing.diagramCount(),
				changed, reason == null, reason, message);
	}

	/** The errors that name every missing type with its package (422 {@code UNKNOWN_TYPE}). */
	static List<PackageError> missingErrors(Plan plan) {
		return plan.missing().stream().map((match) -> {
			ViewpointFile.Type type = match.type();
			String where = (type.origin() != null && type.origin().packageId() != null)
					? " of the package " + type.origin().packageId()
							+ ((match.packageVersion() != null) ? " " + match.packageVersion() : "")
					: "";
			return new PackageError(null, match.field(), "UNKNOWN_TYPE", "The "
					+ (type.connection() ? "connection type '" : "type '") + type.name() + "'" + where
					+ " is missing in the instance.");
		}).toList();
	}

}
