package io.oea.api.metamodel;

import io.oea.api.generated.model.MetamodelFileCounts;
import io.oea.api.generated.model.MetamodelFileEntry;
import io.oea.api.generated.model.MetamodelFileImportResult;
import io.oea.api.generated.model.MetamodelFileKindCount;
import io.oea.api.generated.model.MetamodelFilePackageLosses;
import io.oea.api.generated.model.MetamodelFilePreview;
import io.oea.app.metamodel.MetamodelFileImporter;
import io.oea.app.metamodel.MetamodelFilePlan;
import io.oea.app.metamodel.MetamodelExporter.Export;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** The contract's view of the preview and of the result of the import of a metamodel file (design D8). */
final class MetamodelFileViews {

	private MetamodelFileViews() {
	}

	static MetamodelFilePreview preview(MetamodelFilePlan plan) {
		Export export = plan.file().export();
		int created = 0;
		int changed = 0;
		int unchanged = 0;
		int blocked = 0;
		List<MetamodelFileEntry> entries = new ArrayList<>();
		for (MetamodelFilePlan.Entry entry : plan.entries()) {
			switch (entry.status()) {
				case "new" -> created++;
				case "changed" -> changed++;
				case "unchanged" -> unchanged++;
				default -> blocked++;
			}
			entries.add(entry(entry));
		}
		return new MetamodelFilePreview(MetamodelFilePreview.KindEnum.fromValue(plan.file().kind()),
				(export != null) ? export.sourceInstance() : null,
				(export != null) ? export.exportedAt().atOffset(ZoneOffset.UTC) : null,
				(export != null) ? export.oeaVersion() : null,
				(export != null) ? MetamodelFilePreview.ContentEnum.fromValue(export.content()) : null,
				plan.fingerprint(), new MetamodelFileCounts(created, changed, unchanged, blocked), entries);
	}

	private static MetamodelFileEntry entry(MetamodelFilePlan.Entry entry) {
		MetamodelFilePlan.Losses losses = entry.losses();
		return new MetamodelFileEntry(entry.key(), MetamodelFileEntry.KindEnum.fromValue(entry.kind()), entry.id(),
				entry.name(), MetamodelFileEntry.StatusEnum.fromValue(entry.status()),
				(entry.reason() != null) ? MetamodelFileEntry.ReasonEnum.fromValue(entry.reason()) : null,
				entry.message(), entry.changedFields(), entry.requires(), entry.selected(), entry.version(),
				entry.installedVersion(),
				(losses != null) ? new MetamodelFilePackageLosses(losses.entitiesWithRemovedValues(),
						losses.viewpointsDeleted(), losses.diagramsDeleted(), losses.organizationMappingsRemoved(),
						losses.layerAssignmentsCleared()) : null);
	}

	static MetamodelFileImportResult result(MetamodelFileImporter.Result result) {
		List<MetamodelFileKindCount> counts = new ArrayList<>();
		result.counts().forEach((kind, count) -> {
			if (count[0] + count[1] > 0) {
				counts.add(new MetamodelFileKindCount(MetamodelFileKindCount.KindEnum.fromValue(kind), count[0],
						count[1]));
			}
		});
		return new MetamodelFileImportResult(result.batchId(), counts, result.entitiesWithRemovedValues(),
				result.entitiesMarked(), result.viewpointsDeleted(), result.diagramsDeleted());
	}

}
