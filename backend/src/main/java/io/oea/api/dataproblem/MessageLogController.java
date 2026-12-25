package io.oea.api.dataproblem;

import io.oea.api.generated.MessageLogApi;
import io.oea.api.generated.model.DataProblem;
import io.oea.api.generated.model.DataProblemPage;
import io.oea.api.generated.model.DataProblemSolution;
import io.oea.api.generated.model.EntityHistoryActor;
import io.oea.api.generated.model.EntityVersionChange;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.RecentChange;
import io.oea.api.generated.model.RecentChangePage;
import io.oea.app.dataproblem.DataProblems;
import io.oea.app.history.RecentChanges;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.NativeWebRequest;

/**
 * The message log at the bottom of the main window (US-172): the data problems of the repository and its recent
 * changes (design D1 and D4 of us-172-message-log). Both reads are not audited, as the change history.
 */
@RestController
public class MessageLogController implements MessageLogApi {

	private final DataProblems problems;

	private final RecentChanges changes;

	public MessageLogController(DataProblems problems, RecentChanges changes) {
		this.problems = problems;
		this.changes = changes;
	}

	/** No example responses are rendered. */
	@Override
	public Optional<NativeWebRequest> getRequest() {
		return Optional.empty();
	}

	@Override
	public ResponseEntity<DataProblemPage> listDataProblems(String severity, UUID metatypeId, UUID diagramId,
			UUID solutionId, UUID catalogId, Integer entityId, Integer page, Integer pageSize) {
		DataProblems.Page result = this.problems.list(principal(), new DataProblems.Query(severity, metatypeId, diagramId,
				solutionId, catalogId, entityId, (page != null) ? page : 0, (pageSize != null) ? pageSize : 50));
		return ResponseEntity.ok(new DataProblemPage()
			.items(result.items()
				.stream()
				.map((row) -> new DataProblem().severity(DataProblem.SeverityEnum.fromValue(row.severity()))
					.kind(DataProblem.KindEnum.fromValue(row.kind()))
					.entityId(row.entityId())
					.deltaId(row.deltaId())
					.entityName(row.entityName())
					.metatypeId(row.metatypeId())
					.metatypeName(row.metatypeName())
					.field(row.field())
					.label(row.label())
					.solution((row.solution() != null)
							? new DataProblemSolution().id(row.solution().id()).name(row.solution().name()) : null)
					.issueId(row.issueId()))
				.toList())
			.page(new PageMeta().page(result.page())
				.pageSize(result.pageSize())
				.totalElements(Math.toIntExact(result.totalElements()))
				.totalPages(result.totalPages())));
	}

	@Override
	public ResponseEntity<RecentChangePage> listRecentChanges(Integer pageSize, String cursor) {
		RecentChanges.Page result = this.changes.read(principal(), (pageSize != null) ? pageSize : 50, cursor);
		return ResponseEntity.ok(new RecentChangePage()
			.items(result.items()
				.stream()
				.map((item) -> new RecentChange()
					.kind(RecentChange.KindEnum.fromValue(item.kind().name().toLowerCase(Locale.ROOT).replace('_', '-')))
					.entityId(item.entityId())
					.entityName(item.entityName())
					.metatypeId(item.metatypeId())
					.metatypeName(item.metatypeName())
					.deleted(item.deleted())
					.version(item.version())
					.changedAt(OffsetDateTime.ofInstant(item.changedAt(), ZoneOffset.UTC))
					.changedBy(new EntityHistoryActor().id(item.changedBy().id()).name(item.changedBy().name()))
					.restoredFromVersion(item.restoredFromVersion())
					.cascadedCount(item.cascadedCount())
					.changes(item.changes()
						.stream()
						.map((change) -> new EntityVersionChange().field(change.field())
							.label(change.label())
							.isSystemField(change.systemField())
							.restricted(change.restricted()))
						.toList()))
				.toList())
			.nextCursor(result.nextCursor()));
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
