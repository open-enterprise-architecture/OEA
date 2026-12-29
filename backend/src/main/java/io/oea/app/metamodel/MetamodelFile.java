package io.oea.app.metamodel;

import io.oea.app.metamodel.MetamodelExporter.Export;

/**
 * A metamodel file as the import reads it (change us-033-metamodel-file-import, design D1): the bytes it was read from
 * (they enter the fingerprint of the preview), and either an export of the metamodel or a metamodel package.
 *
 * @param kind {@code export} or {@code package}
 * @param export the content of an export file, {@code null} for a package
 * @param packageFile the package of a package file, {@code null} for an export
 */
public record MetamodelFile(String kind, byte[] bytes, Export export, PackageDefinition packageFile) {

	/** The kind of an export file. */
	public static final String EXPORT = "export";

	/** The kind of a file that holds one metamodel package. */
	public static final String PACKAGE = "package";

}
