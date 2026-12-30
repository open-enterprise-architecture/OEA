package io.oea.api.metamodel;

import io.oea.api.generated.model.MetamodelExportPackage;
import io.oea.api.generated.model.MetamodelExportViewpoint;
import io.oea.api.generated.model.ViewpointExport;
import io.oea.api.generated.model.ViewpointExportMetatype;
import io.oea.app.metamodel.MetamodelExporter;
import io.oea.app.metamodel.MetamodelFileRejectedException;
import io.oea.app.metamodel.MetamodelFileRejectedException.Reason;
import io.oea.app.metamodel.ViewpointExporter;
import io.oea.app.metamodel.ViewpointFile;
import io.oea.app.shared.ContinuumPackageReader.Kind;
import io.oea.app.shared.ContinuumPackageReader.Node;
import io.oea.app.shared.ContinuumPackageReader.Parsed;
import io.oea.app.shared.ContinuumPackageRejectedException.PackageError;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Writes and reads the file of one viewpoint (change us-079-viewpoint-exchange, design D1, D2): the mapping between the
 * records of the export and the import and the generated model {@code ViewpointExport}, the name of the file, and the
 * checks the contract cannot state. Reading is the safe reader of the metamodel file import with its bean validation
 * and its errors with line and field, at most 100.
 */
@Component
public class ViewpointFiles {

	private static final int MAXIMUM_NAME = 60;

	private final MetamodelFiles files;

	ViewpointFiles(MetamodelFiles files) {
		this.files = files;
	}

	/** The file to hand out. */
	public record Download(String filename, String contentType, byte[] body) {
	}

	// ── writing ───────────────────────────────────────────────────────────────

	/** The file of the export in the format it names. */
	public static Download file(ViewpointExporter.Exported exported) {
		ViewpointFile file = exported.file();
		ViewpointExport model = model(file);
		boolean yaml = "yaml".equals(exported.format());
		String name = fileName(file.viewpoint().name(), file.viewpoint().id(), file.exportedAt()
			.atOffset(ZoneOffset.UTC)
			.toLocalDate()
			.toString()) + (yaml ? ".yaml" : ".json");
		String comment = "# OEA viewpoint export | instance: " + file.sourceInstance() + " | exported: "
				+ DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(model.getExportedAt()) + " | oea-version: "
				+ file.oeaVersion().replaceAll("[\\r\\n]", " ") + "\n";
		MetamodelExportFiles.File written = MetamodelExportFiles.write(model, yaml, name, comment);
		return new Download(written.filename(), written.contentType(), written.body());
	}

	static ViewpointExport model(ViewpointFile file) {
		return new ViewpointExport(ViewpointFile.FORMAT, ViewpointFile.FORMAT_VERSION,
				OffsetDateTime.ofInstant(file.exportedAt().truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC),
				file.oeaVersion(), file.sourceInstance(),
				MetamodelExportFiles.list(file.packages(),
						(ref) -> new MetamodelExportPackage(ref.packageId(), ref.version(), ref.publisher())),
				MetamodelExportFiles.viewpoint(file.viewpoint()),
				MetamodelExportFiles.list(file.metatypes(),
						(type) -> new ViewpointExportMetatype(type.id(), type.name(), type.connection(),
								MetamodelExportFiles.scope(type.origin()))
							.packageId(type.origin().packageId())));
	}

	/**
	 * {@code oea-viewpoint-<name>-<yyyy-mm-dd>}: the name in lower-case ASCII (accents removed, every other run of
	 * characters one hyphen, at most 60 characters, no hyphen at either end), the ID when nothing is left.
	 */
	static String fileName(String viewpointName, UUID id, String date) {
		String ascii = Normalizer.normalize(viewpointName, Normalizer.Form.NFD)
			.replaceAll("\\p{M}+", "")
			.toLowerCase(Locale.ROOT)
			.replaceAll("[^a-z0-9]+", "-");
		String cut = ascii.substring(0, Math.min(ascii.length(), MAXIMUM_NAME)).replaceAll("^-+|-+$", "");
		return "oea-viewpoint-" + (cut.isEmpty() ? id.toString() : cut) + "-" + date;
	}

	// ── reading ───────────────────────────────────────────────────────────────

	/**
	 * Reads the file.
	 *
	 * @throws MetamodelFileRejectedException with the errors if the file is not a valid viewpoint file
	 */
	public ViewpointFile read(byte[] content, String fileName) {
		Parsed parsed = this.files.parse(content, fileName);
		Node root = parsed.root();
		if (root.kind() != Kind.OBJECT) {
			throw MetamodelFiles.reject(parsed, "/", "INVALID_VALUE", "The file must hold one object.");
		}
		JsonNode tree = MetamodelFiles.tree(root);
		Node format = root.get("format");
		if (format != null && MetamodelFiles.EXPORT_FORMAT.equals(format.scalar())) {
			throw MetamodelFiles.reject(parsed, "/format", "UNKNOWN_FILE", "The file holds the whole metamodel (format: "
					+ MetamodelFiles.EXPORT_FORMAT + "). Import it on the tab \"Import\" of the metamodel.");
		}
		if (format == null || !ViewpointFile.FORMAT.equals(format.scalar())) {
			throw MetamodelFiles.reject(parsed, (format != null) ? "/format" : "/", "UNKNOWN_FILE",
					"The file is not an OEA viewpoint export (format: " + ViewpointFile.FORMAT + ").");
		}
		Node version = root.get("formatVersion");
		if (version == null || !ViewpointFile.FORMAT_VERSION.equals(version.scalar())) {
			throw MetamodelFiles.reject(parsed, "/formatVersion", "UNSUPPORTED_FORMAT_VERSION",
					(version != null) ? "The format version " + version.scalar() + " is not supported, only "
							+ ViewpointFile.FORMAT_VERSION + " is."
							: "The format version is missing, only " + ViewpointFile.FORMAT_VERSION + " is supported.");
		}
		ViewpointExport model = this.files.bind(parsed, tree, ViewpointExport.class);
		this.files.validate(parsed, model, null);
		checkTypes(parsed, model);
		return new ViewpointFile(model.getExportedAt().toInstant(), model.getOeaVersion(), model.getSourceInstance(),
				MetamodelFiles.list(model.getPackages(), (ref) -> new MetamodelExporter.PackageRef(ref.getPackageId(),
						ref.getVersion(), ref.getPublisher())),
				MetamodelFiles.viewpoint(model.getViewpoint()),
				MetamodelFiles.list(model.getMetatypes(),
						(type) -> new ViewpointFile.Type(type.getId(), type.getName(), type.getIsConnection(),
								new MetamodelExporter.Origin(type.getScope().getValue(), type.getPackageId()))));
	}

	/** Every type once, the kind of an entry where the viewpoint uses it, and no ID as element and connection type. */
	private static void checkTypes(Parsed parsed, ViewpointExport model) {
		List<PackageError> errors = new ArrayList<>();
		MetamodelExportViewpoint viewpoint = model.getViewpoint();
		Set<UUID> elements = new HashSet<>(viewpoint.getMetatypeIds());
		Set<UUID> connections = new HashSet<>(viewpoint.getConnectionTypeIds());
		Set<UUID> seen = new HashSet<>();
		for (int i = 0; i < model.getMetatypes().size(); i++) {
			ViewpointExportMetatype type = model.getMetatypes().get(i);
			String pointer = "/metatypes/" + i;
			if (!seen.add(type.getId())) {
				errors.add(new PackageError(parsed.lineOf(pointer), pointer, "DUPLICATE_ID",
						"The type " + type.getId() + " is listed more than once."));
			}
			else if (type.getIsConnection() ? elements.contains(type.getId()) : connections.contains(type.getId())) {
				errors.add(new PackageError(parsed.lineOf(pointer + "/isConnection"), pointer + "/isConnection",
						"INVALID_VALUE", "The kind of the type contradicts where the viewpoint uses it."));
			}
		}
		for (UUID id : viewpoint.getMetatypeIds()) {
			if (connections.contains(id)) {
				String pointer = "/viewpoint/connectionTypeIds";
				errors.add(new PackageError(parsed.lineOf(pointer), pointer, "INVALID_VALUE",
						"The type " + id + " is used as an element type and as a connection type."));
			}
		}
		if (!errors.isEmpty()) {
			throw MetamodelFileRejectedException.of(Reason.INVALID_FILE, errors);
		}
	}

}
