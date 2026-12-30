package io.oea.app.metamodel;

import io.oea.app.metamodel.MetamodelExporter.Export;
import io.oea.app.metamodel.MetamodelExporter.InvalidRequestException;
import io.oea.app.metamodel.MetamodelExporter.Metatype;
import io.oea.app.metamodel.MetamodelExporter.Origin;
import io.oea.app.metamodel.MetamodelExporter.PackageRef;
import io.oea.app.metamodel.MetamodelExporter.Viewpoint;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import java.util.ArrayList;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The export of one viewpoint (change us-079-viewpoint-exchange, US-079, REQ-059, UC-12 A3): reads the viewpoint with
 * the types it uses and the packages they come from in one read-only transaction with the isolation
 * {@code REPEATABLE READ}, from the same read as the export of the metamodel, and audits it as
 * {@code viewpoint.exported} in its own transaction before the result is returned; if the event cannot be written,
 * the export fails.
 */
@Service
public class ViewpointExporter {

	private final MetamodelExporter exporter;

	private final AuditWriter audit;

	ViewpointExporter(MetamodelExporter exporter, AuditWriter audit) {
		this.exporter = exporter;
		this.audit = audit;
	}

	/** The viewpoint file and the format it is written in. */
	public record Exported(String format, ViewpointFile file) {
	}

	/**
	 * Exports the viewpoint.
	 *
	 * @param format {@code yaml} or {@code json}; {@code null} means {@code yaml}
	 * @throws InvalidRequestException for another {@code format}, an empty one included (400)
	 * @throws NoSuchElementException for an unknown viewpoint (404)
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Exported export(OeaPrincipal principal, UUID id, String format) {
		String fileFormat = (format != null) ? format : MetamodelExporter.FORMATS.getFirst();
		if (!MetamodelExporter.FORMATS.contains(fileFormat)) {
			throw new InvalidRequestException("format", "The format must be yaml or json.");
		}
		Export snapshot = this.exporter.snapshot();
		Viewpoint viewpoint = snapshot.viewpoints()
			.stream()
			.filter((candidate) -> candidate.id().equals(id))
			.findFirst()
			.orElseThrow(() -> new NoSuchElementException("viewpoint " + id));
		ViewpointFile file = file(snapshot, viewpoint);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("format", fileFormat);
		details.put("name", viewpoint.name());
		// in its own transaction: the read-only transaction cannot write; a failure fails the export
		this.audit.appendIndependently(new AuditEvent("viewpoint.exported", AuditEvent.Category.ACCESS,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"viewpoint", id.toString(), details));
		return new Exported(fileFormat, file);
	}

	private static ViewpointFile file(Export snapshot, Viewpoint viewpoint) {
		Set<UUID> used = new HashSet<>(viewpoint.metatypeIds());
		used.addAll(viewpoint.connectionTypeIds());
		viewpoint.mappings().forEach((mapping) -> used.add(mapping.metatypeId()));
		viewpoint.sizes().forEach((size) -> used.add(size.metatypeId()));
		Map<UUID, Metatype> known = new HashMap<>();
		snapshot.metatypes().forEach((metatype) -> known.put(metatype.id(), metatype));
		List<ViewpointFile.Type> types = new ArrayList<>();
		Set<String> packages = new HashSet<>();
		addPackage(packages, viewpoint.origin());
		for (UUID typeId : used) {
			Metatype metatype = known.get(typeId);
			if (metatype != null) {
				types.add(new ViewpointFile.Type(metatype.id(), metatype.name(), metatype.connection(),
						metatype.origin()));
				addPackage(packages, metatype.origin());
			}
		}
		types.sort(Comparator.comparing((ViewpointFile.Type type) -> type.name().toLowerCase(Locale.ROOT))
			.thenComparing((type) -> type.id().toString()));
		List<PackageRef> refs = snapshot.packages().stream().filter((ref) -> packages.contains(ref.packageId())).toList();
		return new ViewpointFile(snapshot.exportedAt(), snapshot.oeaVersion(), snapshot.sourceInstance(), refs,
				viewpoint, types);
	}

	private static void addPackage(Set<String> packages, Origin origin) {
		if (origin.packageId() != null) {
			packages.add(origin.packageId());
		}
	}

}
