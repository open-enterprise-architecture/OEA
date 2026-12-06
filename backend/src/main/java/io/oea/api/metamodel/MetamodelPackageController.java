package io.oea.api.metamodel;

import io.oea.api.ContractViolationResponse;
import io.oea.api.generated.MetamodelPackagesApi;
import io.oea.api.generated.model.ImportMetamodelPackageRequest;
import io.oea.api.generated.model.ImportResult;
import io.oea.api.generated.model.StarterPackage;
import io.oea.app.metamodel.PackageImporter;
import io.oea.app.metamodel.StarterPackages;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * Starter packages and the import of metamodel packages (us-033-import-metamodel). Exporting a
 * package is not implemented. Split from the former {@code AdminController} by the change
 * api-admin-tag-split (issue #271).
 */
@RestController
public class MetamodelPackageController implements MetamodelPackagesApi {

	private final PackageImporter packageImporter;

	private final StarterPackages starterPackages;

	public MetamodelPackageController(PackageImporter packageImporter, StarterPackages starterPackages) {
		this.packageImporter = packageImporter;
		this.starterPackages = starterPackages;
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
