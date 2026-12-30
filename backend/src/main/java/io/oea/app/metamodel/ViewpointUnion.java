package io.oea.app.metamodel;

import io.oea.core.metamodel.ViewpointStore;
import io.oea.core.metamodel.ViewpointStore.Fields;
import io.oea.core.metamodel.ViewpointStore.MappingRow;
import io.oea.core.metamodel.ViewpointStore.SizeRow;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;

/**
 * The union of the viewpoint of a file with the viewpoint of the instance and the checks of the result (changes
 * us-033-metamodel-file-import, design D5, and us-079-viewpoint-exchange, design D4), shared by the import of a
 * metamodel file and of a viewpoint file: the fields the file has are taken, the allowed types are united, and the
 * types, mappings and sizes that only the instance has are kept. Without a target the file is checked alone, so that
 * a new viewpoint and an overwritten one meet the same rules. The IDs of the file are those of the instance.
 */
final class ViewpointUnion {

	/** The most element types, and connection types, a viewpoint allows. */
	static final int MAXIMUM_TYPES = 500;

	/** The most mappings, and sizes, a viewpoint has. */
	static final int MAXIMUM_LINES = 1000;

	private ViewpointUnion() {
	}

	/**
	 * The result of the union: the fields to store, the names of the fields that differ from the target (empty
	 * without a target), or the first rule the result violates, in which case the fields are {@code null}.
	 */
	record Result(Fields fields, Set<String> changed, String problem) {
	}

	/**
	 * Unites the viewpoint of the file with the target.
	 *
	 * @param file the viewpoint of the file with the IDs of the instance
	 * @param target the viewpoint of the instance, or {@code null} for a new one
	 * @param connectionOf the kind of a metatype of the instance after the import, {@code null} if unknown
	 */
	static Result merge(NotationCatalog catalog, Function<UUID, Boolean> connectionOf, Fields file, Fields target) {
		LinkedHashSet<UUID> metatypeIds = new LinkedHashSet<>();
		LinkedHashSet<UUID> connectionIds = new LinkedHashSet<>();
		Map<UUID, MappingRow> mappings = new LinkedHashMap<>();
		Map<UUID, SizeRow> sizes = new LinkedHashMap<>();
		if (target != null) {
			metatypeIds.addAll(target.metatypeIds());
			connectionIds.addAll(target.connectionTypeIds());
			target.mappings().forEach((m) -> mappings.put(m.metatypeId(), m));
			target.sizes().forEach((s) -> sizes.put(s.metatypeId(), s));
		}
		metatypeIds.addAll(file.metatypeIds());
		connectionIds.addAll(file.connectionTypeIds());
		file.mappings().forEach((m) -> mappings.put(m.metatypeId(), m));
		file.sizes().forEach((s) -> sizes.put(s.metatypeId(), s));
		String problem = problem(catalog, connectionOf, file, metatypeIds, connectionIds, mappings.values(),
				sizes.values());
		if (problem != null) {
			return new Result(null, Set.of(), problem);
		}
		String description = (file.description() != null && !file.description().isBlank()) ? file.description()
				: (target != null) ? target.description() : null;
		Boolean ask = (file.askNewParent() != null) ? file.askNewParent()
				: (target != null) ? target.askNewParent() : null;
		Fields fields = new Fields(file.name().strip(), description, file.notation(), List.copyOf(metatypeIds),
				List.copyOf(connectionIds), List.copyOf(mappings.values()), List.copyOf(sizes.values()), ask,
				file.defaultRouting());
		Set<String> changed = new LinkedHashSet<>();
		if (target != null) {
			diff(changed, "name", target.name(), fields.name());
			diff(changed, "description", target.description(), description);
			diff(changed, "notation", target.notation(), fields.notation());
			diff(changed, "metatypeIds", new TreeSet<>(target.metatypeIds()), new TreeSet<>(metatypeIds));
			diff(changed, "connectionTypeIds", new TreeSet<>(target.connectionTypeIds()),
					new TreeSet<>(connectionIds));
			diff(changed, "mappings", new LinkedHashSet<>(target.mappings()), new LinkedHashSet<>(fields.mappings()));
			diff(changed, "sizes", new LinkedHashSet<>(target.sizes()), new LinkedHashSet<>(fields.sizes()));
			diff(changed, "askNewParent", target.askNewParent(), ask);
			diff(changed, "defaultRouting", target.defaultRouting(), fields.defaultRouting());
		}
		return new Result(fields, changed, null);
	}

	private static void diff(Set<String> changed, String field, Object before, Object after) {
		if (!Objects.equals(before, after)) {
			changed.add(field);
		}
	}

	private static String problem(NotationCatalog catalog, Function<UUID, Boolean> connectionOf, Fields file,
			Set<UUID> metatypes, Set<UUID> connections, Collection<MappingRow> mappings, Collection<SizeRow> sizes) {
		String name = file.name().strip();
		if (name.isEmpty() || name.length() > 255) {
			return "The name must have 1 to 255 characters.";
		}
		if (metatypes.isEmpty()) {
			return "A viewpoint needs at least one metatype.";
		}
		if (metatypes.size() > MAXIMUM_TYPES || connections.size() > MAXIMUM_TYPES) {
			return "A viewpoint allows at most 500 element types and 500 connection types.";
		}
		if (mappings.size() > MAXIMUM_LINES || sizes.size() > MAXIMUM_LINES) {
			return "A viewpoint has at most 1000 mappings and 1000 sizes.";
		}
		for (UUID id : metatypes) {
			Boolean connection = connectionOf.apply(id);
			if (connection == null || connection) {
				return "The metatype " + id + " is not an element metatype of the instance.";
			}
		}
		for (UUID id : connections) {
			Boolean connection = connectionOf.apply(id);
			if (connection == null || !connection) {
				return "The metatype " + id + " is not a connection metatype of the instance.";
			}
		}
		return ViewpointMappings.problem(catalog, file.notation(), metatypes, connections, List.copyOf(mappings))
			.or(() -> ViewpointSizes.problem(metatypes, connections, List.copyOf(sizes)))
			.orElse(null);
	}

}
