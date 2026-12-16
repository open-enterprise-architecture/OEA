package io.oea.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * The origin of an entity is set only by the content package import (design D5 of us-112-continuum-content-import):
 * a {@code PackageWrite} is constructed only by {@code ContinuumPackages}, and {@code EntityStore.markOrigin} is called
 * only from {@code EntityBatch}.
 */
class PackageWriteArchitectureTests {

	private static final JavaClasses CLASSES = new ClassFileImporter()
		.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
		.importPackages("io.oea");

	@Test
	void packageWriteIsConstructedOnlyByTheContentPackageImport() {
		noClasses().that()
			.doNotHaveFullyQualifiedName("io.oea.app.continuum.ContinuumPackages")
			.and()
			.doNotHaveFullyQualifiedName("io.oea.app.continuum.ContinuumPackages$Writer")
			.should()
			.callConstructor(io.oea.app.entity.PackageWrite.class, String.class, String.class, String.class)
			.check(CLASSES);
	}

	@Test
	void markOriginIsCalledOnlyFromTheEntityBatch() {
		noClasses().that()
			.doNotHaveFullyQualifiedName("io.oea.app.entity.EntityBatch")
			.should()
			.callMethod(io.oea.core.entity.EntityStore.class, "markOrigin", java.util.Collection.class,
					io.oea.core.entity.EntityStore.Origin.class)
			.check(CLASSES);
	}

}
