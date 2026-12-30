package io.oea.api.metamodel;

import io.oea.api.generated.model.MetamodelScope;
import io.oea.api.generated.model.ViewpointFileExisting;
import io.oea.api.generated.model.ViewpointFilePreview;
import io.oea.api.generated.model.ViewpointFileSummary;
import io.oea.api.generated.model.ViewpointFileType;
import io.oea.api.generated.model.ViewpointFileTypeMatch;
import io.oea.api.generated.model.ViewpointNotation;
import io.oea.app.metamodel.ViewpointFileComparison;
import java.time.ZoneOffset;

/** The contract's view of the preview of a viewpoint file (change us-079-viewpoint-exchange, design D3). */
final class ViewpointFileViews {

	private ViewpointFileViews() {
	}

	static ViewpointFilePreview preview(ViewpointFileComparison comparison) {
		ViewpointFileComparison.Summary summary = comparison.viewpoint();
		ViewpointFileSummary viewpoint = new ViewpointFileSummary(summary.id(), summary.name(), summary.description(),
				ViewpointNotation.fromValue(summary.notation()),
				ViewpointFileSummary.ScopeEnum.fromValue(summary.scope()), summary.packageId(),
				summary.metatypeCount(), summary.connectionTypeCount(), summary.mappingCount(), summary.sizeCount());
		return new ViewpointFilePreview(comparison.sourceInstance(), comparison.exportedAt().atOffset(ZoneOffset.UTC),
				comparison.oeaVersion(), viewpoint, comparison.importable(),
				comparison.types().stream().map(ViewpointFileViews::type).toList(),
				(comparison.existing() != null) ? existing(comparison.existing()) : null, comparison.suggestedName())
			.message(comparison.message());
	}

	private static ViewpointFileType type(ViewpointFileComparison.Type type) {
		ViewpointFileComparison.Match match = type.match();
		return new ViewpointFileType(type.id(), type.name(), type.connection(),
				(type.scope() != null) ? MetamodelScope.fromValue(type.scope()) : null, type.packageId(),
				new ViewpointFileTypeMatch(match.id(), match.name(), match.missing(), match.byName()))
			.packageVersion(type.packageVersion());
	}

	private static ViewpointFileExisting existing(ViewpointFileComparison.Existing existing) {
		return new ViewpointFileExisting(existing.id(), existing.name(), existing.version(), existing.packageId(),
				existing.diagramCount(),
				existing.changedFields().stream().map(ViewpointFileExisting.ChangedFieldsEnum::fromValue).toList(),
				existing.overwritable(),
				(existing.reason() != null) ? ViewpointFileExisting.ReasonEnum.fromValue(existing.reason()) : null,
				existing.message());
	}

}
