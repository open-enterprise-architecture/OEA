package io.oea.app.metamodel;

import io.oea.app.metamodel.MetamodelFileRejectedException.Reason;
import io.oea.app.metamodel.ViewpointFilePlanner.Plan;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.Sessions;
import io.oea.app.shared.ContinuumPackageRejectedException.PackageError;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.metamodel.ViewpointStore;
import io.oea.core.metamodel.ViewpointStore.Fields;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Previews and imports a viewpoint file (change us-079-viewpoint-exchange, US-079, REQ-059, UC-12 A4, design D3 to
 * D5). The preview is a read-only comparison. The import runs in one transaction, computes the comparison again from
 * the file, stores an own viewpoint or overwrites one, and audits {@code viewpoint.imported} inside it. A rejection
 * rolls the transaction back and is audited afterwards in its own transaction as {@code viewpoint.import-rejected}:
 * the audit chain head is locked until the commit of a transaction that appended, so an independent append inside it
 * would wait for itself.
 */
@Service
public class ViewpointFileImporter {

	/** The value of {@code mode} that stores a new viewpoint. */
	public static final String CREATE = "create";

	/** The value of {@code mode} that overwrites an own viewpoint. */
	public static final String OVERWRITE = "overwrite";

	private static final String FIELD = "/viewpoint";

	private final ViewpointFilePlanner planner;

	private final ViewpointStore store;

	private final Viewpoints viewpoints;

	private final AuditWriter audit;

	private final Clock clock;

	private final TransactionTemplate readOnly;

	private final TransactionTemplate write;

	ViewpointFileImporter(ViewpointFilePlanner planner, ViewpointStore store, Viewpoints viewpoints, AuditWriter audit,
			Clock clock, PlatformTransactionManager transactions) {
		this.planner = planner;
		this.store = store;
		this.viewpoints = viewpoints;
		this.audit = audit;
		this.clock = clock;
		this.readOnly = new TransactionTemplate(transactions);
		this.readOnly.setReadOnly(true);
		this.readOnly.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
		this.write = new TransactionTemplate(transactions);
	}

	/**
	 * The choice of the import: {@code create} with an optional {@code name}, or {@code overwrite} with the viewpoint
	 * and the version of the preview.
	 */
	public record Choice(String mode, String name, UUID targetId, Integer targetVersion) {
	}

	/** The stored viewpoint, and whether it was created; an overwrite without a difference is not. */
	public record Result(Viewpoints.Viewpoint viewpoint, boolean created) {
	}

	/** The comparison of the file with the instance; writes nothing and no audit event. */
	public ViewpointFileComparison preview(ViewpointFile file) {
		return this.readOnly.execute((status) -> this.planner.compare(file));
	}

	/** A principal without a person cannot be recorded as the author of the change (403). */
	public void requirePerson(OeaPrincipal principal) {
		if (principal.personId() == null) {
			throw new PermissionDeniedException();
		}
	}

	/**
	 * Imports the viewpoint of the file.
	 *
	 * @throws PermissionDeniedException for a principal without a person (403)
	 * @throws MetamodelFileRejectedException for a missing type, a viewpoint that violates a check, a viewpoint of a
	 *             package as the target (422), or a target that changed since the preview (409)
	 * @throws ViewpointNameTakenException if another viewpoint has the name (409)
	 */
	public Result importFile(OeaPrincipal principal, ViewpointFile file, String fileName, Choice choice) {
		requirePerson(principal);
		String name = (choice.name() != null) ? choice.name() : file.viewpoint().name();
		try {
			return this.write.execute((status) -> execute(principal, file, fileName, choice, name));
		}
		catch (MetamodelFileRejectedException ex) {
			rejected(principal, file, fileName, ex.getReason().text(), ex.getErrors().size());
			throw ex;
		}
		catch (ViewpointNameTakenException ex) {
			rejected(principal, file, fileName, "name-taken", 1);
			throw ex;
		}
		catch (DuplicateKeyException ex) {
			// a unique index of a parallel write was violated after the checks
			rejected(principal, file, fileName, "name-taken", 1);
			throw taken(name, this.readOnly.execute((status) -> this.planner.plan(file).suggest(name)));
		}
	}

	/** Audits a file that could not be read, after the request was rejected. */
	public void rejectedFile(OeaPrincipal principal, int errors) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("reason", Reason.INVALID_FILE.text());
		details.put("errors", errors);
		this.audit.appendIndependently(rejection(principal, "file", details));
	}

	private void rejected(OeaPrincipal principal, ViewpointFile file, String fileName, String reason, int errors) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("reason", reason);
		details.put("errors", errors);
		details.put("name", file.viewpoint().name());
		details.put("fileName", cut(fileName));
		this.audit.appendIndependently(rejection(principal, file.viewpoint().id().toString(), details));
	}

	private static AuditEvent rejection(OeaPrincipal principal, String id, Map<String, Object> details) {
		return new AuditEvent("viewpoint.import-rejected", AuditEvent.Category.CHANGE, AuditEvent.Severity.WARNING,
				AuditEvent.Outcome.FAILURE, AuditEvent.Source.API, Sessions.actor(principal), "viewpoint", id, details);
	}

	// ── execution ─────────────────────────────────────────────────────────────

	private Result execute(OeaPrincipal principal, ViewpointFile file, String fileName, Choice choice, String name) {
		if (OVERWRITE.equals(choice.mode())) {
			return overwrite(principal, file, fileName, choice);
		}
		Plan plan = this.planner.plan(file);
		missing(plan);
		String stripped = name.strip();
		ViewpointUnion.Result merged = plan.union(name, null);
		invalid(merged);
		if (plan.holder(stripped) != null) {
			throw taken(stripped, plan.suggest(stripped));
		}
		var viewpoint = file.viewpoint();
		UUID id = ("organization".equals(viewpoint.origin().scope()) && plan.idFree(viewpoint.id())) ? viewpoint.id()
				: UUID.randomUUID();
		if (!this.store.insert(id, merged.fields(), person(principal), this.clock.instant())) {
			// the insert answers false for a name and for an ID that a parallel write took
			if (this.store.nameTaken(stripped, null)) {
				throw taken(stripped, this.planner.plan(file).suggest(stripped));
			}
			throw outdated("The viewpoint was created in parallel. Preview the file again.");
		}
		audit(principal, file, fileName, id, merged.fields(), "created", List.of());
		return new Result(this.viewpoints.get(id), true);
	}

	private Result overwrite(OeaPrincipal principal, ViewpointFile file, String fileName, Choice choice) {
		UUID targetId = choice.targetId();
		// the row is locked before the comparison is made, so that it sees every edit committed before the lock
		if (this.store.lockVersion(targetId).isEmpty()) {
			throw outdated("The viewpoint no longer exists. Preview the file again.");
		}
		Plan plan = this.planner.plan(file);
		Viewpoints.Viewpoint existing = plan.existing();
		if (existing == null || !existing.id().equals(targetId) || existing.version() != choice.targetVersion()) {
			throw outdated("The viewpoint changed since the preview. Preview the file again.");
		}
		if (existing.systemDefined()) {
			throw MetamodelFileRejectedException.of(Reason.READ_ONLY_VIEWPOINT, FIELD, "READ_ONLY_VIEWPOINT",
					"A viewpoint of a package cannot be overwritten.");
		}
		missing(plan);
		String name = file.viewpoint().name().strip();
		Viewpoints.Viewpoint holder = plan.holder(name);
		ViewpointUnion.Result merged = plan.union(name, existing);
		invalid(merged);
		if (holder != null && !holder.id().equals(existing.id())) {
			throw taken(name, plan.suggest(name));
		}
		if (merged.changed().isEmpty()) {
			return new Result(existing, false);
		}
		this.store.update(targetId, merged.fields(), person(principal), this.clock.instant());
		audit(principal, file, fileName, targetId, merged.fields(), "overwritten", List.copyOf(merged.changed()));
		return new Result(this.viewpoints.get(targetId), false);
	}

	private static void missing(Plan plan) {
		if (!plan.missing().isEmpty()) {
			throw MetamodelFileRejectedException.of(Reason.UNKNOWN_TYPE, ViewpointFilePlanner.missingErrors(plan));
		}
	}

	private static void invalid(ViewpointUnion.Result merged) {
		if (merged.problem() != null) {
			throw MetamodelFileRejectedException.of(Reason.INVALID_VIEWPOINT,
					List.of(new PackageError(null, FIELD, "INVALID_VIEWPOINT", merged.problem())));
		}
	}

	private static ViewpointNameTakenException taken(String name, String suggested) {
		return new ViewpointNameTakenException(name, suggested);
	}

	private static MetamodelFileRejectedException outdated(String message) {
		return MetamodelFileRejectedException.of(Reason.PREVIEW_OUTDATED, "viewpoint", "PREVIEW_OUTDATED", message);
	}

	private static long person(OeaPrincipal principal) {
		return principal.personId();
	}

	private void audit(OeaPrincipal principal, ViewpointFile file, String fileName, UUID id, Fields fields,
			String action, List<String> changed) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("name", fields.name());
		details.put("notation", fields.notation());
		details.put("action", action);
		details.put("fields", changed);
		details.put("fileName", cut(fileName));
		details.put("sourceInstance", file.sourceInstance());
		if (file.viewpoint().origin().packageId() != null) {
			details.put("package", file.viewpoint().origin().packageId());
		}
		this.audit.append(new AuditEvent("viewpoint.imported", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "viewpoint",
				id.toString(), details));
	}

	private static String cut(String fileName) {
		if (fileName == null) {
			return null;
		}
		return (fileName.length() > 255) ? fileName.substring(0, 255) : fileName;
	}

}
