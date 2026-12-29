package io.oea.api.metamodel;

import io.oea.api.ContractViolationResponse;
import io.oea.api.generated.MetamodelPackagesApi;
import io.oea.api.generated.model.ImportMetamodelPackageRequest;
import io.oea.api.generated.model.ImportResult;
import io.oea.api.generated.model.StarterPackage;
import io.oea.app.metamodel.MetamodelExporter;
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

	public MetamodelPackageController(PackageImporter packageImporter, StarterPackages starterPackages,
			MetamodelExporter exporter) {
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

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
