package io.oea.api.metamodel;

import io.oea.api.ContractViolationResponse;
import io.oea.api.IfMatch;
import io.oea.api.generated.ViewpointsApi;
import io.oea.api.generated.model.DiagramEdgeRouting;
import io.oea.api.generated.model.DiagramSettings;
import io.oea.api.generated.model.DiagramSettingsWrite;
import io.oea.api.generated.model.EffectiveViewpointMapping;
import io.oea.api.generated.model.EntityHistoryActor;
import io.oea.api.generated.model.MetatypeSummary;
import io.oea.api.generated.model.NotationElement;
import io.oea.api.generated.model.ViewpointAffectedCount;
import io.oea.api.generated.model.ViewpointAffectedQuery;
import io.oea.api.generated.model.ViewpointFilePreview;
import io.oea.api.generated.model.ViewpointNotation;
import io.oea.api.generated.model.ViewpointSize;
import io.oea.api.generated.model.SourcePackage;
import io.oea.api.generated.model.ViewpointConfig;
import io.oea.api.generated.model.ViewpointMapping;
import io.oea.api.generated.model.ViewpointWrite;
import io.oea.app.metamodel.MetamodelFileRejectedException;
import io.oea.app.metamodel.NotationCatalog;
import io.oea.app.metamodel.ViewpointExporter;
import io.oea.app.metamodel.ViewpointFile;
import io.oea.app.metamodel.ViewpointFileImporter;
import io.oea.app.metamodel.Viewpoints;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.net.URI;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The generic viewpoints of the instance (US-090, US-093; design D3 of us-090-viewpoints). */
@RestController
public class ViewpointController implements ViewpointsApi {

	/** Path of the viewpoint collection. */
	public static final String VIEWPOINTS_PATH = "/api/v1/admin/viewpoints";

	private final Viewpoints viewpoints;

	private final NotationCatalog catalog;

	private final io.oea.app.metamodel.DiagramSettings settings;

	private final ViewpointExporter exporter;

	private final ViewpointFileImporter importer;

	private final ViewpointFiles files;

	public ViewpointController(Viewpoints viewpoints, NotationCatalog catalog,
			io.oea.app.metamodel.DiagramSettings settings, ViewpointExporter exporter, ViewpointFileImporter importer,
			ViewpointFiles files) {
		this.viewpoints = viewpoints;
		this.catalog = catalog;
		this.settings = settings;
		this.exporter = exporter;
		this.importer = importer;
		this.files = files;
	}

	@Override
	public ResponseEntity<Resource> exportViewpoint(UUID id, String format) {
		ViewpointFiles.Download file = ViewpointFiles.file(this.exporter.export(principal(), id, format));
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(file.contentType()))
			.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
			.header(HttpHeaders.CACHE_CONTROL, "no-store")
			.contentLength(file.body().length)
			.body(new ByteArrayResource(file.body()));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.METAMODEL_FILE, status = 422,
			title = "Invalid metamodel file", detail = "The request does not meet the contract.")
	public ResponseEntity<ViewpointFilePreview> previewViewpointFile(MultipartFile file) {
		return ResponseEntity.ok(ViewpointFileViews.preview(this.importer.preview(read(file))));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.METAMODEL_FILE, status = 422,
			title = "Invalid metamodel file", detail = "The choice does not meet the contract.")
	public ResponseEntity<ViewpointConfig> importViewpointFile(MultipartFile file, String mode, String name,
			UUID targetId, Integer targetVersion) {
		OeaPrincipal principal = principal();
		this.importer.requirePerson(principal);
		boolean overwrite = ViewpointFileImporter.OVERWRITE.equals(mode);
		// a part that does not fit the mode is a violation of the contract: checked before the file is read, not audited
		if (overwrite ? (name != null) : (targetId != null || targetVersion != null)) {
			throw MetamodelFileRejectedException.of(MetamodelFileRejectedException.Reason.INVALID_CHOICE,
					overwrite ? "name" : (targetId != null) ? "targetId" : "targetVersion", "INVALID_CHOICE",
					overwrite ? "The part name belongs to the mode create."
							: "The parts targetId and targetVersion belong to the mode overwrite.");
		}
		if (overwrite && (targetId == null || targetVersion == null)) {
			throw MetamodelFileRejectedException.of(MetamodelFileRejectedException.Reason.INVALID_CHOICE,
					(targetId == null) ? "targetId" : "targetVersion", "INVALID_CHOICE",
					"The mode overwrite needs targetId and targetVersion.");
		}
		ViewpointFile read;
		try {
			read = read(file);
		}
		catch (MetamodelFileRejectedException ex) {
			this.importer.rejectedFile(principal, ex.getErrors().size());
			throw ex;
		}
		ViewpointFileImporter.Result result = this.importer.importFile(principal, read, file.getOriginalFilename(),
				new ViewpointFileImporter.Choice(mode, name, targetId, targetVersion));
		ViewpointConfig stored = viewpoint(result.viewpoint());
		if (!result.created()) {
			return ResponseEntity.ok().eTag(etag(stored.getVersion())).body(stored);
		}
		return ResponseEntity.created(URI.create(VIEWPOINTS_PATH + "/" + stored.getId()))
			.eTag(etag(stored.getVersion()))
			.body(stored);
	}

	private ViewpointFile read(MultipartFile file) {
		try {
			return this.files.read(file.getBytes(), file.getOriginalFilename());
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	@Override
	public ResponseEntity<DiagramSettings> getDiagramSettings() {
		return settings(this.settings.get());
	}

	@Override
	public ResponseEntity<DiagramSettings> updateDiagramSettings(String ifMatch, DiagramSettingsWrite request) {
		return settings(this.settings.update(principal(), request.getAskNewParent(),
				IfMatch.expectedVersion(ifMatch)));
	}

	private static ResponseEntity<DiagramSettings> settings(io.oea.app.metamodel.DiagramSettings.Values values) {
		return ResponseEntity.ok()
			.eTag(etag(values.version()))
			.body(new DiagramSettings(values.askNewParent(), values.version()));
	}

	@Override
	public ResponseEntity<List<ViewpointConfig>> listViewpoints() {
		return ResponseEntity.ok(this.viewpoints.list().stream().map(ViewpointController::viewpoint).toList());
	}

	@Override
	public ResponseEntity<List<NotationElement>> listNotationElements() {
		return ResponseEntity.ok(this.catalog.list()
			.stream()
			.map((element) -> new NotationElement().key(element.key())
				.notation(ViewpointNotation.fromValue(element.notation()))
				.label(element.label())
				.kind(element.relationship() ? NotationElement.KindEnum.RELATIONSHIP : NotationElement.KindEnum.ELEMENT))
			.toList());
	}

	@Override
	public ResponseEntity<ViewpointConfig> createViewpoint(ViewpointWrite request) {
		ViewpointConfig created = viewpoint(this.viewpoints.create(principal(), input(request)));
		return ResponseEntity.created(URI.create(VIEWPOINTS_PATH + "/" + created.getId()))
			.eTag(etag(created.getVersion()))
			.body(created);
	}

	@Override
	public ResponseEntity<ViewpointConfig> getViewpoint(UUID id) {
		ViewpointConfig viewpoint = viewpoint(this.viewpoints.get(id));
		return ResponseEntity.ok().eTag(etag(viewpoint.getVersion())).body(viewpoint);
	}

	@Override
	public ResponseEntity<ViewpointConfig> updateViewpoint(UUID id, String ifMatch, ViewpointWrite request) {
		ViewpointConfig viewpoint = viewpoint(this.viewpoints.update(principal(), id, input(request),
				IfMatch.expectedVersion(ifMatch)));
		return ResponseEntity.ok().eTag(etag(viewpoint.getVersion())).body(viewpoint);
	}

	@Override
	public ResponseEntity<ViewpointAffectedCount> countViewpointAffectedDiagrams(UUID id,
			ViewpointAffectedQuery request) {
		return ResponseEntity.ok(new ViewpointAffectedCount(
				this.viewpoints.affectedDiagrams(id, request.getMetatypeIds(), request.getConnectionTypeIds())));
	}

	@Override
	public ResponseEntity<Void> deleteViewpoint(UUID id, String ifMatch) {
		this.viewpoints.delete(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	private static Viewpoints.ViewpointInput input(ViewpointWrite request) {
		return new Viewpoints.ViewpointInput(request.getName(), request.getDescription(),
				request.getNotation().getValue(), request.getMetatypeIds(), request.getConnectionTypeIds(),
				request.getMappings()
					.stream()
					.map((mapping) -> new Viewpoints.Mapping(mapping.getMetatypeId(), mapping.getNotationElement(),
							mapping.getVisualHint()))
					.toList(),
				(request.getSizes() == null) ? List.of()
						: request.getSizes()
							.stream()
							.map((size) -> new Viewpoints.Size(size.getMetatypeId(), size.getWidth(), size.getHeight(),
									size.getLength()))
							.toList(),
				request.getAskNewParent(), (request.getDefaultRouting() == null) ? "orthogonal" : request.getDefaultRouting().getValue());
	}

	/** The viewpoint as the contract's {@code ViewpointConfig}; shared with the diagram view. */
	public static ViewpointConfig viewpoint(Viewpoints.Viewpoint row) {
		return new ViewpointConfig().id(row.id())
			.name(row.name())
			.description(row.description())
			.notation(ViewpointNotation.fromValue(row.notation()))
			.viewpointType(row.systemDefined() ? ViewpointConfig.ViewpointTypeEnum.SYSTEM_DEFINED
					: ViewpointConfig.ViewpointTypeEnum.USER_DEFINED)
			.sourcePackage((row.sourcePackage() != null)
					? new SourcePackage(row.sourcePackage().packageId(), row.sourcePackage().version()) : null)
			.mappings(row.mappings()
				.stream()
				.map((mapping) -> new ViewpointMapping(mapping.metatypeId(), mapping.notationElement())
					.visualHint(mapping.visualHint()))
				.toList())
			.sizes(row.sizes()
				.stream()
				.map((size) -> new ViewpointSize(size.metatypeId()).width(size.width())
					.height(size.height())
					.length(size.length()))
				.toList())
			.effectiveMappings(row.effectiveMappings()
				.stream()
				.map((mapping) -> new EffectiveViewpointMapping(mapping.metatypeId(), mapping.notationElement(),
						mapping.width(), mapping.height(), mapping.length(), mapping.sizeStored(),
						mapping.visualHint(), mapping.fallback()))
				.toList())
			.allowedMetatypes(row.metatypes().stream().map(ViewpointController::summary).toList())
			.allowedRelations(row.connectionTypes().stream().map(ViewpointController::summary).toList())
			.askNewParent(row.askNewParent())
			.defaultRouting(DiagramEdgeRouting.fromValue(row.defaultRouting()))
			.diagramCount(row.diagramCount())
			.version(row.version())
			.createdAt(row.createdAt().atOffset(ZoneOffset.UTC))
			.createdBy(new EntityHistoryActor(row.createdById(), row.createdByName()));
	}

	private static MetatypeSummary summary(Viewpoints.Type type) {
		return new MetatypeSummary().id(type.id()).name(type.name()).abbreviation(type.abbreviation());
	}

	private static String etag(Integer version) {
		return "\"" + version + "\"";
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
