package io.oea.app.metamodel;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The comparison of a viewpoint file with the instance, the content of the preview (change us-079-viewpoint-exchange,
 * design D3): the viewpoint of the file in numbers, the types it uses with the type of the instance each is matched
 * with, the viewpoint it conflicts with and a free name when the name is taken.
 *
 * @param importable no type is missing and the viewpoint meets the checks of a viewpoint
 * @param message the first rule the viewpoint violates, or {@code null}
 * @param existing the viewpoint of the instance that has the ID or the name of the file, or {@code null}
 * @param suggestedName a free name when the name of the file is taken, otherwise {@code null}
 */
public record ViewpointFileComparison(String sourceInstance, Instant exportedAt, String oeaVersion, Summary viewpoint,
		boolean importable, String message, List<Type> types, Existing existing, String suggestedName) {

	/** The viewpoint of the file in numbers. */
	public record Summary(UUID id, String name, String description, String notation, String scope, String packageId,
			int metatypeCount, int connectionTypeCount, int mappingCount, int sizeCount) {
	}

	/**
	 * A type the viewpoint uses. {@code name} is the ID when the file does not list the type, {@code scope} then
	 * {@code null}.
	 */
	public record Type(UUID id, String name, boolean connection, String scope, String packageId, String packageVersion,
			Match match) {
	}

	/** The type of the instance a type of the file is matched with; both are {@code null} when it is missing. */
	public record Match(UUID id, String name, boolean missing, boolean byName) {
	}

	/**
	 * The viewpoint of the instance the file conflicts with.
	 *
	 * @param packageId set for a viewpoint of a package
	 * @param changedFields the fields an overwrite changes
	 * @param reason {@code read-only}, {@code name-taken}, {@code missing-type} or {@code invalid} when it cannot be
	 *            overwritten, otherwise {@code null}
	 */
	public record Existing(UUID id, String name, int version, String packageId, int diagramCount,
			List<String> changedFields, boolean overwritable, String reason, String message) {
	}

}
