package io.oea.app.metamodel;

import io.oea.app.metamodel.MetamodelExporter.Origin;
import io.oea.app.metamodel.MetamodelExporter.PackageRef;
import io.oea.app.metamodel.MetamodelExporter.Viewpoint;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A viewpoint file (change us-079-viewpoint-exchange, design D1): the viewpoint with its origin, the packages it
 * refers to and the types it uses, as the export writes it and the import reads it.
 *
 * @param metatypes every type the viewpoint uses, each ID once
 */
public record ViewpointFile(Instant exportedAt, String oeaVersion, String sourceInstance, List<PackageRef> packages,
		Viewpoint viewpoint, List<Type> metatypes) {

	/** The value of {@code format} in the head of a viewpoint file. */
	public static final String FORMAT = "oea-viewpoint-export";

	/** The version of the format. */
	public static final String FORMAT_VERSION = "1.0";

	/** A type the viewpoint uses, with the kind it has where the viewpoint uses it. */
	public record Type(UUID id, String name, boolean connection, Origin origin) {
	}

}
