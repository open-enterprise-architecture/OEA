package io.oea.app.access;

import io.oea.app.notification.Notifications;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDenials;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.access.ApprovalStore;
import io.oea.core.access.IdpMappingStore;
import io.oea.core.access.PersonStore;
import io.oea.core.access.RoleStore;
import io.oea.core.access.SessionStore;
import io.oea.core.domain.auth.AuthProvider;
import io.oea.core.repository.AuthProviderRepository;
import io.oea.core.repository.IdpGroupMappingRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Four-eyes approval of privileged changes (US-150, REQ-194; design D2, D4, D5, D6 and D7 of
 * us-150-four-eyes-approval): the requests of the three kinds, their approval, rejection, withdrawal, expiry and
 * cancellation, and the audit and the notifications of each. A pending request has no effect; the target rows
 * (a pending assignment, a pending mapping, pending permissions) never grant anything.
 */
@Service
public class ApprovalRequests {

	/** The kind of an assignment of a privileged role to a person. */
	public static final String ROLE_ASSIGNMENT = "role-assignment";

	/** The kind of a mapping to a privileged role. */
	public static final String IDP_GROUP_MAPPING = "idp-group-mapping";

	/** The kind of the administrative permissions of a new role. */
	public static final String ROLE_PERMISSION = "role-permission";

	private static final String SYSTEM_ADMIN = "system-admin";

	private static final Set<String> VISIBILITY = Set.of("visibility:configure", "visibility-scope:assign");

	private final ApprovalStore store;

	private final RoleStore roles;

	private final IdpMappingStore mappingStore;

	private final PersonStore persons;

	private final SessionStore sessionStore;

	private final AccessCatalog catalog;

	private final AdministrationPaths paths;

	private final PermissionResolver permissions;

	private final PermissionDenials denials;

	private final Notifications notifications;

	private final AuditWriter audit;

	private final AuthProviderRepository providers;

	private final IdpGroupMappingRepository mappings;

	private final Clock clock;

	private final TransactionTemplate transaction;

	/** The setting as a change of D2 reads it. */
	public record Setting(boolean enabled, int timeoutDays) {
	}

	/** The values a mapping gets after the approval. */
	public record Proposed(UUID authProviderId, String groupIdentifier, String roleId, boolean active) {
	}

	/** A request as shown to administrators. */
	public record Request(UUID id, String kind, String status, Long personId, String personName, String roleId,
			String roleName, boolean rolePrivileged, UUID mappingId, Proposed proposed, List<String> permissions,
			Instant validFrom, Instant validTo, String reason, RoleAssignments.Actor requestedBy, Instant requestedAt,
			Instant expiresAt, RoleAssignments.Actor decidedBy, Instant decidedAt, String decisionReason,
			boolean withdrawn, UUID assignmentId, boolean sodConflict) {
	}

	/** A page of requests. */
	public record Page(List<Request> items, int page, int pageSize, long totalElements) {
	}

	/** The answer of a decision that must be rolled back or kept apart from the request it concerns. */
	private record Outcome(Request request, boolean expired) {
	}

	public ApprovalRequests(ApprovalStore store, RoleStore roles, IdpMappingStore mappingStore, PersonStore persons,
			SessionStore sessionStore, AccessCatalog catalog, AdministrationPaths paths, PermissionResolver permissions,
			PermissionDenials denials, Notifications notifications, AuditWriter audit, AuthProviderRepository providers,
			IdpGroupMappingRepository mappings, Clock clock, PlatformTransactionManager transactions) {
		this.store = store;
		this.roles = roles;
		this.mappingStore = mappingStore;
		this.persons = persons;
		this.sessionStore = sessionStore;
		this.catalog = catalog;
		this.paths = paths;
		this.permissions = permissions;
		this.denials = denials;
		this.notifications = notifications;
		this.audit = audit;
		this.providers = providers;
		this.mappings = mappings;
		this.clock = clock;
		this.transaction = new TransactionTemplate(transactions);
	}

	// ---- the setting as the changes read it (D1) ----

	/**
	 * The setting, read with its row locked against a concurrent switch-off ({@code FOR SHARE}). A change of D2 calls it
	 * in its own transaction, after its checks.
	 */
	public Setting setting() {
		ApprovalStore.Setting stored = this.store.settingForShare();
		return new Setting(stored.enabled(), stored.timeoutDays());
	}

	// ---- creating requests (D2) ----

	/** Stores the request of a pending assignment, audits {@code approval.requested} and notifies the administrators. */
	public Request requestAssignment(OeaPrincipal principal, Setting setting, long personId, String roleId, UUID assignmentId, Instant validFrom, Instant validTo, String reason, boolean sodConflict) {
		return create(principal, setting, new ApprovalStore.NewRequest(UUID.randomUUID(), ROLE_ASSIGNMENT, roleId,
				personId, assignmentId, null, null, null, null, null, List.of(), validFrom, validTo, reason, sodConflict,
				principal.personId(), principal.systemAdminAccountId(), now(), null), Set.of(personId),
				Map.of());
	}

	/** Stores the request of a mapping to a privileged role: a new mapping or the proposed values of an update. */
	public Request requestMapping(OeaPrincipal principal, Setting setting, UUID mappingId, Proposed proposed,
			boolean update) {
		Map<String, Object> names = new LinkedHashMap<>();
		names.put("update", update);
		return create(principal, setting, new ApprovalStore.NewRequest(UUID.randomUUID(), IDP_GROUP_MAPPING,
				proposed.roleId(), null, null, mappingId, proposed.authProviderId(), proposed.groupIdentifier(),
				proposed.roleId(), proposed.active(), List.of(), null, null, null, false, principal.personId(),
				principal.systemAdminAccountId(), now(), null), Set.of(), names);
	}

	/** Stores the request of the administrative permissions of a new role. */
	public Request requestPermissions(OeaPrincipal principal, Setting setting, String roleId,
			Collection<String> adminPermissions) {
		List<String> list = new ArrayList<>(new TreeSet<>(adminPermissions));
		return create(principal, setting, new ApprovalStore.NewRequest(UUID.randomUUID(), ROLE_PERMISSION, roleId, null,
				null, null, null, null, null, null, list, null, null, null, false, principal.personId(),
				principal.systemAdminAccountId(), now(), null), Set.of(), Map.of());
	}

	private Request create(OeaPrincipal principal, Setting setting, ApprovalStore.NewRequest draft,
			Set<Long> assignees, Map<String, Object> names) {
		// PostgreSQL keeps microseconds: the stored expiry is exactly the one compared later
		Instant requestedAt = now().truncatedTo(ChronoUnit.MICROS);
		Instant expiresAt = requestedAt.plus(setting.timeoutDays(), ChronoUnit.DAYS);
		ApprovalStore.NewRequest request = new ApprovalStore.NewRequest(draft.id(), draft.kind(), draft.roleId(),
				draft.personId(), draft.assignmentId(), draft.mappingId(), draft.proposedProviderId(),
				draft.proposedGroup(), draft.proposedRoleId(), draft.proposedActive(), draft.permissions(),
				draft.validFrom(), draft.validTo(), draft.reason(), draft.sodConflict(), draft.requestedByPersonId(),
				draft.requestedByAdminId(), requestedAt, expiresAt);
		if (!this.store.insert(request)) {
			throw new AccessConflictException("A request for this change is already pending.");
		}
		ApprovalStore.RequestRow row = this.store.find(request.id()).orElseThrow();
		Map<String, Object> details = details(row);
		details.put("expiresAt", expiresAt.toString());
		details.put("timeoutDays", setting.timeoutDays());
		append(Sessions.actor(principal), AuditEvent.Source.API, "approval.requested", row.id(), details);
		Set<Long> excluded = new LinkedHashSet<>(assignees);
		if (principal.type() == OeaPrincipal.Type.PERSON && principal.personId() != null) {
			excluded.add(principal.personId());
		}
		Map<String, Object> payload = payload(row, principal.displayName());
		payload.putAll(names);
		this.notifications.send(administrators(excluded), "approval-requested", row.id(), payload);
		return view(row);
	}

	/**
	 * With the setting off, a privileged change that takes effect notifies the administrators except the actor
	 * (design D2, D7).
	 */
	public void notifyPrivilegedChange(OeaPrincipal principal, String kind, String roleId, Map<String, Object> names) {
		Set<Long> excluded = new LinkedHashSet<>();
		if (principal.type() == OeaPrincipal.Type.PERSON && principal.personId() != null) {
			excluded.add(principal.personId());
		}
		if (names.get("assigneeId") instanceof Long assigneeId) {
			excluded.add(assigneeId);
		}
		Map<String, Object> payload = new LinkedHashMap<>(names);
		payload.remove("assigneeId");
		payload.put("requestKind", kind);
		payload.put("role", this.roles.summary(roleId).name());
		payload.put("roleId", roleId);
		payload.put("actor", principal.displayName());
		this.notifications.send(administrators(excluded), "privileged-change", null, payload);
	}

	// ---- cancelling (D1, D2) ----

	/**
	 * Cancels the pending request of a mapping that is deactivated or deleted (D2, REQ-194 AC9); the mapping row is
	 * changed by the caller.
	 */
	public void cancelForMapping(OeaPrincipal principal, UUID mappingId, String cause) {
		this.store.lockPendingOfMapping(mappingId).ifPresent((row) -> {
			Instant at = now();
			this.store.decide(row.id(), "cancelled", at, principal.personId(), principal.systemAdminAccountId(), null,
					cause, false);
			if ("mapping-changed".equals(cause)) {
				this.mappingStore.settlePending(mappingId, at, principal.personId(), principal.systemAdminAccountId());
			}
			cancelled(row, cause, Sessions.actor(principal));
		});
	}

	/**
	 * Cancels every pending request in the transaction of the switch-off (D1): without effect, the target rows as for a
	 * rejection.
	 *
	 * @return the number of cancelled requests
	 */
	@Transactional
	public int cancelAllPending(OeaPrincipal principal) {
		List<ApprovalStore.RequestRow> pending = this.store.lockAllPending();
		Instant at = now();
		for (ApprovalStore.RequestRow row : pending) {
			this.store.decide(row.id(), "cancelled", at, principal.personId(), principal.systemAdminAccountId(),
					"Four-eyes approval was switched off.", "setting-off", false);
			rejectTargets(row, at, principal.personId(), principal.systemAdminAccountId(), "Four-eyes approval was switched off.");
			cancelled(row, "setting-off", Sessions.actor(principal));
		}
		return pending.size();
	}

	private void cancelled(ApprovalStore.RequestRow row, String cause, AuditEvent.Actor actor) {
		Map<String, Object> details = details(row);
		details.put("cause", cause);
		append(actor, AuditEvent.Source.API, "approval.cancelled", row.id(), details);
		notifyRequester(row, "approval-cancelled", Map.of("cause", cause));
	}

	// ---- listing (D8) ----

	@Transactional(readOnly = true)
	public Page list(String status, String kind, int page, int pageSize) {
		List<Request> items = this.store.list(status, kind, pageSize, page * pageSize).stream().map(this::view).toList();
		return new Page(items, page, pageSize, this.store.count(status, kind));
	}

	// ---- decisions (D4, D5) ----

	/**
	 * Approves a pending request after the eligibility and the rule checks.
	 * @throws NoSuchElementException for an unknown request
	 * @throws AccessConflictException if the request is not pending or past its expiry (it is then expired)
	 * @throws ApprovalDeniedException for an approver who is not eligible
	 * @throws ApprovalNoLongerValidException if the change is no longer valid; the request stays pending
	 * @throws LastAdminPathException if an approved update would take the last usable mapping off {@code system-admin}
	 */
	public Request approve(OeaPrincipal principal, UUID requestId, String reason) {
		return decide(() -> doApprove(principal, requestId, reason));
	}

	/**
	 * Rejects a pending request; the requester withdraws the own one.
	 * @throws InvalidRequestFieldException for a blank reason
	 */
	public Request reject(OeaPrincipal principal, UUID requestId, String reason) {
		if (reason == null || reason.isBlank()) {
			throw new InvalidRequestFieldException("reason", "A reason is required.");
		}
		return decide(() -> doReject(principal, requestId, reason.strip()));
	}

	private Request decide(Supplier<Outcome> decision) {
		Outcome outcome = this.transaction.execute((status) -> decision.get());
		if (outcome.expired()) {
			// the expiry is stored; the decision itself is refused
			throw new AccessConflictException("The request has expired.");
		}
		return outcome.request();
	}

	private Outcome doApprove(OeaPrincipal principal, UUID requestId, String reason) {
		ApprovalStore.RequestRow row = this.store.lock(requestId)
			.orElseThrow(() -> new NoSuchElementException("no approval request " + requestId));
		requirePending(row);
		Instant now = now();
		if (!row.expiresAt().isAfter(now)) {
			expire(row, now);
			return new Outcome(null, true);
		}
		requireEligible(principal, row, "approveApprovalRequest", false);
		boolean sodConflict = false;
		Long approver = principal.personId();
		switch (row.kind()) {
			case ROLE_ASSIGNMENT -> sodConflict = approveAssignment(principal, row, now, reason);
			case IDP_GROUP_MAPPING -> approveMapping(principal, row, now);
			default -> approvePermissions(principal, row, now);
		}
		if (this.store.decide(row.id(), "approved", now, approver, null, reason, null, false) == 0) {
			throw new AccessConflictException("The request is not pending any more.");
		}
		Map<String, Object> details = details(row);
		details.put("requestedBy", requesterName(row));
		if (reason != null) {
			details.put("reason", reason);
		}
		if (ROLE_ASSIGNMENT.equals(row.kind())) {
			details.put("sodConflict", sodConflict);
		}
		append(Sessions.actor(principal), AuditEvent.Source.API, "approval.approved", row.id(), details);
		notifyRequesterOfDecision(principal, row, "approval-approved", reason);
		this.permissions.evictAll();
		return new Outcome(view(this.store.find(row.id()).orElseThrow()), false);
	}

	private Outcome doReject(OeaPrincipal principal, UUID requestId, String reason) {
		ApprovalStore.RequestRow row = this.store.lock(requestId)
			.orElseThrow(() -> new NoSuchElementException("no approval request " + requestId));
		requirePending(row);
		Instant now = now();
		if (!row.expiresAt().isAfter(now)) {
			expire(row, now);
			return new Outcome(null, true);
		}
		boolean withdrawn = requireEligible(principal, row, "rejectApprovalRequest", true);
		if (this.store.decide(row.id(), "rejected", now, principal.personId(), principal.systemAdminAccountId(),
				reason, null, withdrawn) == 0) {
			throw new AccessConflictException("The request is not pending any more.");
		}
		rejectTargets(row, now, principal.personId(), principal.systemAdminAccountId(), reason);
		Map<String, Object> details = details(row);
		details.put("requestedBy", requesterName(row));
		details.put("withdrawn", withdrawn);
		details.put("reason", reason);
		append(Sessions.actor(principal), AuditEvent.Source.API, "approval.rejected", row.id(), details);
		if (!withdrawn) {
			notifyRequesterOfDecision(principal, row, "approval-rejected", reason);
		}
		return new Outcome(view(this.store.find(row.id()).orElseThrow()), false);
	}

	private static void requirePending(ApprovalStore.RequestRow row) {
		if (!"pending".equals(row.status())) {
			throw new AccessConflictException("The request is already " + row.status() + ".");
		}
	}

	/**
	 * Moves the pending requests whose expiry is due to {@code expired} (D5), for the job.
	 *
	 * @return the number of expired requests
	 */
	@Transactional
	public int expireDue() {
		Instant now = now();
		List<ApprovalStore.RequestRow> due = this.store.lockDue(now);
		for (ApprovalStore.RequestRow row : due) {
			expire(row, now);
		}
		return due.size();
	}

	private void expire(ApprovalStore.RequestRow row, Instant now) {
		this.store.decide(row.id(), "expired", now, null, null, null, null, false);
		rejectTargets(row, now, null, null, "The request expired.");
		Map<String, Object> details = details(row);
		details.put("requestedAt", row.requestedAt().toString());
		details.put("expiresAt", row.expiresAt().toString());
		append(AuditEvent.Actor.system(), AuditEvent.Source.JOB, "approval.expired", row.id(), details);
		notifyRequester(row, "approval-expired", Map.of());
	}

	// ---- eligibility (D4) ----

	/**
	 * Checks that the principal may decide on the request; returns whether it is a withdrawal by the requester (only
	 * when {@code withdrawalAllowed}).
	 */
	private boolean requireEligible(OeaPrincipal principal, ApprovalStore.RequestRow row, String operation,
			boolean withdrawalAllowed) {
		boolean requester = isRequester(principal, row);
		if (requester && withdrawalAllowed) {
			return true;
		}
		String denied = null;
		if (principal.type() != OeaPrincipal.Type.PERSON) {
			denied = PermissionDenials.APPROVER_NOT_PERSON;
		}
		else if (requester || Objects.equals(row.personId(), principal.personId()) || concerns(principal, row)) {
			denied = PermissionDenials.SELF_APPROVAL;
		}
		if (denied != null) {
			this.denials.record(principal, operation, "approval-request", row.id().toString(), denied);
			throw new ApprovalDeniedException(denied);
		}
		return false;
	}

	private static boolean isRequester(OeaPrincipal principal, ApprovalStore.RequestRow row) {
		return switch (principal.type()) {
			case PERSON -> principal.personId() != null && Objects.equals(row.requestedByPersonId(), principal.personId());
			case SYSTEM_ADMIN_ACCOUNT -> principal.systemAdminAccountId() != null
					&& Objects.equals(row.requestedByAdminId(), principal.systemAdminAccountId());
			case SERVICE_ACCOUNT -> false;
		};
	}

	/** Whether the request concerns the principal: its group (current and proposed) or the role of its permissions. */
	private boolean concerns(OeaPrincipal principal, ApprovalStore.RequestRow row) {
		if (IDP_GROUP_MAPPING.equals(row.kind()) && principal.sessionId() != null) {
			IdpMappingStore.StoredMapping mapping = this.mappingStore.lock(row.mappingId()).orElse(null);
			if (mapping != null && this.sessionStore.sessionHasGroup(mapping.groupIdentifier(), principal.sessionId(),
					mapping.issuer())) {
				return true;
			}
			AuthProvider provider = this.providers.findById(row.proposedProviderId()).orElse(null);
			return provider != null && this.sessionStore.sessionHasGroup(row.proposedGroup(), principal.sessionId(),
					provider.getIssuer());
		}
		if (ROLE_PERMISSION.equals(row.kind())) {
			return this.permissions.grants(principal).stream().anyMatch((grant) -> grant.roleId().equals(row.roleId()));
		}
		return false;
	}

	// ---- the rules again and the effect (D4) ----

	private boolean approveAssignment(OeaPrincipal principal, ApprovalStore.RequestRow row, Instant now, String reason) {
		if (!this.roles.existsLiveRole(row.roleId())) {
			throw new ApprovalNoLongerValidException("The role " + row.roleId() + " does not exist any more.");
		}
		AccessCatalog.RoleEntry role = this.catalog.role(row.roleId());
		if (!role.privileged()) {
			throw new ApprovalNoLongerValidException("The role " + row.roleId() + " is not privileged any more.");
		}
		PersonStore.LockedPerson assignee = this.persons.lockPerson(row.personId())
			.orElseThrow(() -> new ApprovalNoLongerValidException("The assignee does not exist any more."));
		if (!"active".equals(assignee.status()) && !"invited".equals(assignee.status())) {
			throw new ApprovalNoLongerValidException("The assignee is " + assignee.status() + ".");
		}
		if ("service-account".equals(assignee.personType()) && !role.assignableToServiceAccounts()) {
			throw new ApprovalNoLongerValidException("The role cannot be assigned to a service account (SoD-4).");
		}
		if (this.roles.isAssigned(row.personId(), row.roleId(), now)) {
			throw new ApprovalNoLongerValidException("The role is already assigned to the person.");
		}
		if (row.validTo() != null && !row.validTo().isAfter(now)) {
			throw new ApprovalNoLongerValidException("The end of the assignment has passed.");
		}
		Instant at = now.truncatedTo(ChronoUnit.MICROS);
		List<String> held = new ArrayList<>(this.roles.heldPermissionIds(row.personId(), at));
		held.addAll(role.permissions());
		// SoD-3 flags and does not forbid: a conflict that arose meanwhile is recorded
		boolean sodConflict = held.contains("metamodel:write") && held.stream().anyMatch(VISIBILITY::contains);
		Instant validFrom = (row.validFrom() != null && row.validFrom().isAfter(at)) ? row.validFrom() : at;
		if (this.roles.grantPendingAssignment(row.assignmentId(), validFrom, at, principal.personId(), null, reason,
				sodConflict) == 0) {
			throw new ApprovalNoLongerValidException("The assignment is not pending any more.");
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("personId", row.personId());
		details.put("roleId", row.roleId());
		details.put("validFrom", validFrom.toString());
		if (row.validTo() != null) {
			details.put("validTo", row.validTo().toString());
		}
		if (row.reason() != null) {
			details.put("reason", row.reason());
		}
		details.put("sodConflict", sodConflict);
		details.put("approvalRequestId", row.id().toString());
		details.put("approvedBy", principal.personId());
		append(Sessions.actor(principal), AuditEvent.Source.API, "role.assigned", row.assignmentId(), details,
				"role-assignment", AuditEvent.Severity.HIGH);
		return sodConflict;
	}

	private void approveMapping(OeaPrincipal principal, ApprovalStore.RequestRow row, Instant now) {
		IdpMappingStore.StoredMapping mapping = this.mappingStore.lock(row.mappingId())
			.filter((stored) -> !stored.deleted())
			.orElseThrow(() -> new ApprovalNoLongerValidException("The mapping does not exist any more."));
		AuthProvider provider = this.providers.findById(row.proposedProviderId())
			.orElseThrow(() -> new ApprovalNoLongerValidException("The provider does not exist any more."));
		if (!this.roles.existsLiveRole(row.proposedRoleId())) {
			throw new ApprovalNoLongerValidException("The role " + row.proposedRoleId() + " does not exist any more.");
		}
		if (this.mappings.existsLive(provider.getIssuer(), row.proposedGroup(), row.proposedRoleId(), mapping.id())) {
			throw new ApprovalNoLongerValidException("This group is already mapped to the role.");
		}
		boolean sameGroup = provider.getIssuer().equals(mapping.issuer())
				&& row.proposedGroup().equals(mapping.groupIdentifier()) && row.proposedRoleId().equals(mapping.roleId());
		// SoD-7: a usable mapping stays usable only if it keeps its group and role and stays active
		if (this.paths.isUsableMapping(mapping.id())
				&& !(sameGroup && row.proposedActive() && SYSTEM_ADMIN.equals(row.proposedRoleId()))) {
			this.paths.requireRemainingPath(AdministrationPaths.Removal.mapping(mapping.id()));
		}
		boolean created = "pending".equals(mapping.approvalStatus());
		this.mappingStore.applyApproved(mapping.id(), row.proposedProviderId(), row.proposedGroup(),
				row.proposedRoleId(), row.proposedActive(), now, principal.personId(), principal.systemAdminAccountId(),
				!sameGroup);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("authProviderId", row.proposedProviderId().toString());
		details.put("groupIdentifier", row.proposedGroup());
		details.put("roleId", row.proposedRoleId());
		details.put("active", row.proposedActive());
		details.put("approvalRequestId", row.id().toString());
		details.put("approvedBy", principal.personId());
		append(Sessions.actor(principal), AuditEvent.Source.API, created ? "idp-mapping.created" : "idp-mapping.changed",
				mapping.id(), details, "idp-group-mapping", AuditEvent.Severity.HIGH);
	}

	private void approvePermissions(OeaPrincipal principal, ApprovalStore.RequestRow row, Instant now) {
		if (!this.roles.existsLiveRole(row.roleId())) {
			throw new ApprovalNoLongerValidException("The role " + row.roleId() + " does not exist any more.");
		}
		AccessCatalog.RoleEntry role = this.catalog.role(row.roleId());
		Set<String> all = new TreeSet<>(role.permissions());
		all.addAll(row.permissions());
		if (all.contains("metamodel:write") && all.stream().anyMatch(VISIBILITY::contains)) {
			throw new ApprovalNoLongerValidException(
					"The role would combine metamodel:write with visibility administration (SoD-2).");
		}
		if (role.assignableToServiceAccounts()) {
			throw new ApprovalNoLongerValidException(
					"A role assignable to service accounts cannot hold an administrative permission (SoD-4).");
		}
		this.roles.approvePendingPermissions(row.roleId(), now, principal.personId(), principal.systemAdminAccountId());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("roleId", row.roleId());
		details.put("permissions", row.permissions());
		details.put("approvalRequestId", row.id().toString());
		details.put("approvedBy", principal.personId());
		append(Sessions.actor(principal), AuditEvent.Source.API, "role.permissions-approved", row.roleId(), details,
				"authorization-role", AuditEvent.Severity.HIGH);
	}

	/** The target rows of a rejected, expired or cancelled request (D5); nothing is effective. */
	private void rejectTargets(ApprovalStore.RequestRow row, Instant at, Long byPersonId, UUID byAdminId, String comment) {
		switch (row.kind()) {
			case ROLE_ASSIGNMENT -> this.roles.rejectPendingAssignment(row.assignmentId(), at, byPersonId, byAdminId,
					comment);
			case IDP_GROUP_MAPPING -> this.mappingStore.rejectNew(row.mappingId(), at, byPersonId, byAdminId);
			default -> this.roles.deletePendingPermissions(row.roleId());
		}
	}

	// ---- audit, notifications, views ----

	private Map<String, Object> details(ApprovalStore.RequestRow row) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("kind", row.kind());
		details.put("roleId", row.roleId());
		switch (row.kind()) {
			case ROLE_ASSIGNMENT -> {
				details.put("personId", row.personId());
				details.put("assignmentId", row.assignmentId().toString());
				if (row.validFrom() != null) {
					details.put("validFrom", row.validFrom().toString());
				}
				if (row.validTo() != null) {
					details.put("validTo", row.validTo().toString());
				}
				if (row.reason() != null) {
					details.put("reason", row.reason());
				}
				details.put("sodConflict", row.sodConflict());
			}
			case IDP_GROUP_MAPPING -> {
				details.put("idpGroupMappingId", row.mappingId().toString());
				details.put("authProviderId", row.proposedProviderId().toString());
				details.put("groupIdentifier", row.proposedGroup());
				details.put("proposedRoleId", row.proposedRoleId());
				details.put("active", row.proposedActive());
			}
			default -> details.put("permissions", row.permissions());
		}
		return details;
	}

	private void append(AuditEvent.Actor actor, AuditEvent.Source source, String eventType, UUID requestId,
			Map<String, Object> details) {
		append(actor, source, eventType, requestId, details, "approval-request", AuditEvent.Severity.HIGH);
	}

	private void append(AuditEvent.Actor actor, AuditEvent.Source source, String eventType, UUID targetId,
			Map<String, Object> details, String targetType, AuditEvent.Severity severity) {
		append(actor, source, eventType, targetId.toString(), details, targetType, severity);
	}

	private void append(AuditEvent.Actor actor, AuditEvent.Source source, String eventType, String targetId,
			Map<String, Object> details, String targetType, AuditEvent.Severity severity) {
		this.audit.append(new AuditEvent(eventType, AuditEvent.Category.SECURITY, severity, AuditEvent.Outcome.SUCCESS,
				source, actor, targetType, targetId, details));
	}

	/** The snapshot names of a notification; the client localizes the text from the kind and these names. */
	private static Map<String, Object> payload(ApprovalStore.RequestRow row, String actor) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("requestKind", row.kind());
		payload.put("role", row.roleName());
		payload.put("roleId", row.roleId());
		if (actor != null) {
			payload.put("actor", actor);
		}
		if (row.personName() != null) {
			payload.put("assignee", row.personName());
		}
		if (row.proposedGroup() != null) {
			payload.put("group", row.proposedGroup());
		}
		if (!row.permissions().isEmpty()) {
			payload.put("permissions", row.permissions());
		}
		return payload;
	}

	private List<Long> administrators(Set<Long> excluded) {
		return this.store.administratorIds(now()).stream().filter((id) -> !excluded.contains(id)).toList();
	}

	private void notifyRequesterOfDecision(OeaPrincipal principal, ApprovalStore.RequestRow row, String kind, String reason) {
		if (row.requestedByPersonId() != null && !row.requestedByPersonId().equals(principal.personId())) {
			Map<String, Object> extra = new LinkedHashMap<>();
			extra.put("actor", principal.displayName());
			if (reason != null) {
				extra.put("reason", reason);
			}
			notifyRequester(row, kind, extra);
		}
	}

	private void notifyRequester(ApprovalStore.RequestRow row, String kind, Map<String, Object> extra) {
		if (row.requestedByPersonId() == null) {
			// the local system admin account is never a recipient
			return;
		}
		Map<String, Object> payload = payload(row, null);
		payload.putAll(extra);
		this.notifications.send(List.of(row.requestedByPersonId()), kind, row.id(), payload);
	}

	private static String requesterName(ApprovalStore.RequestRow row) {
		return (row.requestedByAdminId() != null) ? row.requestedByAdminName() : row.requestedByPersonName();
	}

	private Instant now() {
		return this.clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private Request view(ApprovalStore.RequestRow row) {
		Proposed proposed = (row.mappingId() != null)
				? new Proposed(row.proposedProviderId(), row.proposedGroup(), row.proposedRoleId(), row.proposedActive())
				: null;
		return new Request(row.id(), row.kind(), row.status(), row.personId(), row.personName(), row.roleId(),
				row.roleName(), row.rolePrivileged(), row.mappingId(), proposed, row.permissions(), row.validFrom(),
				row.validTo(), row.reason(),
				actor(row.requestedByAdminId(), row.requestedByPersonId(), row.requestedByPersonName(),
						row.requestedByAdminName()),
				row.requestedAt(), row.expiresAt(),
				(row.decidedAt() != null && (row.decidedByAdminId() != null || row.decidedByPersonId() != null))
						? actor(row.decidedByAdminId(), row.decidedByPersonId(), row.decidedByPersonName(),
								row.decidedByAdminName())
						: null,
				row.decidedAt(), row.decisionReason(), row.withdrawn(), row.assignmentId(), row.sodConflict());
	}

	private static RoleAssignments.Actor actor(UUID adminId, Long personId, String personName, String adminName) {
		if (adminId != null) {
			return new RoleAssignments.Actor(true, null, adminName);
		}
		return new RoleAssignments.Actor(false, personId, personName);
	}

}
