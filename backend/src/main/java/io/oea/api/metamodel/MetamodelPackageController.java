package io.oea.api.metamodel;

import io.oea.api.ContractViolationResponse;
import io.oea.api.generated.MetamodelPackagesApi;
import io.oea.api.generated.model.ImportMetamodelPackageRequest;
import io.oea.api.generated.model.ImportResult;
import io.oea.api.generated.model.StarterPackage;
import io.oea.api.generated.model.MetamodelFileImportResult;
import io.oea.api.generated.model.MetamodelFilePreview;
import io.oea.app.metamodel.MetamodelExporter;
import io.oea.app.metamodel.MetamodelFile;
import io.oea.app.metamodel.MetamodelFileImporter;
import io.oea.app.metamodel.MetamodelFilePlan;
import io.oea.app.metamodel.MetamodelFileRejectedException;
import io.oea.app.metamodel.PackageImporter;
import io.oea.app.metamodel.StarterPackages;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.util.List;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.RestController;

/**
 * Starter packages, the import of metamodel packages (us-033-import-metamodel) and the export of the metamodel
 * configuration (us-078-metamodel-export). Split from the former {@code AdminController} by the change
 * api-admin-tag-split (issue #271).
 */
@RestController
public class MetamodelPackageController implements MetamodelPackagesApi {

	private final PackageImporter packageImporter;

	private final StarterPackages starterPackages;

	private final MetamodelExporter exporter;

	private final MetamodelFileImporter fileImporter;

	private final MetamodelFiles files;

	public MetamodelPackageController(PackageImporter packageImporter, StarterPackages starterPackages,
			MetamodelExporter exporter, MetamodelFileImporter fileImporter, MetamodelFiles files) {
		this.fileImporter = fileImporter;
		this.files = files;
		this.packageImporter = packageImporter;
		this.starterPackages = starterPackages;
		this.exporter = exporter;
	}

	@Override
	public ResponseEntity<Resource> exportMetamodelPackage(String format, String content) {
		MetamodelExportFiles.File file = MetamodelExportFiles
			.file(this.exporter.export(principal(), format, content));
		return ResponseEntity.ok()
			.contentType(MediaType.parseMediaType(file.contentType()))
			.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
			.header(HttpHeaders.CACHE_CONTROL, "no-store")
			.contentLength(file.body().length)
			.body(new ByteArrayResource(file.body()));
	}

	@Override
	public ResponseEntity<List<StarterPackage>> listStarterPackages() {
		return ResponseEntity.ok(this.starterPackages.list()
			.stream()
			.map((summary) -> {
				StarterPackages.Shipped shipped = summary.shipped();
				return new StarterPackage(shipped.packageId(), shipped.name(), shipped.version(), shipped.publisher(),
						shipped.description(), shipped.metatypeNames().size(), shipped.propertyDefinitionCount(),
						shipped.metatypeNames(), summary.imported()).importedVersion(summary.importedVersion());
			})
			.toList());
	}

	@Override
	public ResponseEntity<ImportResult> importStarterPackage(String packageId) {
		ImportMetamodelPackageRequest request = MetamodelPackages.read(this.starterPackages.get(packageId).content());
		// a conflict is answered by ApiExceptionHandler as package-conflict (issue #262 API-3)
		return ResponseEntity.ok(MetamodelPackages
			.result(this.packageImporter.importPackage(principal(), MetamodelPackages.definition(request))));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.PACKAGE, status = 422, title = "Invalid package",
			detail = "The package is not valid JSON or does not match the package format.")
	public ResponseEntity<ImportResult> importMetamodelPackage(ImportMetamodelPackageRequest request) {
		// a conflict is answered by ApiExceptionHandler as package-conflict (issue #262 API-3)
		return ResponseEntity.ok(MetamodelPackages
			.result(this.packageImporter.importPackage(principal(), MetamodelPackages.definition(request))));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.METAMODEL_FILE, status = 422,
			title = "Invalid metamodel file", detail = "The request does not meet the contract.")
	public ResponseEntity<MetamodelFilePreview> previewMetamodelFile(MultipartFile file) {
		MetamodelFilePlan plan = this.fileImporter.preview(principal(), read(file));
		return ResponseEntity.ok(MetamodelFileViews.preview(plan));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.METAMODEL_FILE, status = 422,
			title = "Invalid metamodel file", detail = "The choice or the fingerprint does not meet the contract.")
	public ResponseEntity<MetamodelFileImportResult> importMetamodelFile(MultipartFile file, List<String> entries,
			String fingerprint) {
		OeaPrincipal principal = principal();
		this.fileImporter.requirePerson(principal);
		MetamodelFile read;
		try {
			read = read(file);
		}
		catch (MetamodelFileRejectedException ex) {
			this.fileImporter.rejected(principal, ex.getReason(), ex.getErrors().size());
			throw ex;
		}
		return ResponseEntity.ok(MetamodelFileViews.result(this.fileImporter.importFile(principal, read, entries,
				fingerprint)));
	}

	private MetamodelFile read(MultipartFile file) {
		try {
			return this.files.read(file.getBytes(), file.getOriginalFilename());
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
