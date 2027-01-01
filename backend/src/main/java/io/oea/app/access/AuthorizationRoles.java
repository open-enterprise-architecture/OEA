package io.oea.app.access;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDenials;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.app.shared.InvalidAccessRequestException;
import io.oea.app.shared.Versions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.access.RoleStore;
import io.oea.core.metamodel.VisibilityStore;
import io.oea.core.shared.RowVersions;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Custom authorization roles (UC-23 A5, A9, US-151, US-183; design D4 of us-128-override-role-list): a role
 * with an explicit permission list, possibly empty, next to the built-in roles; created, changed and deleted. While four-eyes approval
 * is on (US-150), administrative permissions wait for a second administrator.
 */
@Service
public class AuthorizationRoles {

	/** SoD-2: metamodel administration never joins visibility administration in one role. */
	private static final Set<String> VISIBILITY_ADMINISTRATION = Set.of("visibility:configure",
			"visibility-scope:assign");

	private final RoleStore roles;

	private final AccessCatalog catalog;

	private final AuditWriter audit;

	private final ApprovalRequests approvals;

	private final PermissionResolver permissions;

	private final PermissionDenials denials;

	private final Versions versions;

	private final VisibilityStore visibility;

	private final Clock clock;

	public AuthorizationRoles(RoleStore roles, AccessCatalog catalog, AuditWriter audit, ApprovalRequests approvals,
			PermissionResolver permissions, PermissionDenials denials, Versions versions, VisibilityStore visibility,
			Clock clock) {
		this.permissions = permissions;
		this.denials = denials;
		this.versions = versions;
		this.visibility = visibility;
		this.clock = clock;
		this.roles = roles;
		this.catalog = catalog;
		this.audit = audit;
		this.approvals = approvals;
	}

	/** The role, and the request that holds its administrative permissions back while four-eyes approval is on (D2). */
	public record Created(AccessCatalog.RoleEntry role, ApprovalRequests.Request request) {
	}

	/** The definition of a new custom role; the contract checks ID pattern and lengths. */
	public record NewRole(String id, String name, String description, Set<String> permissions,
			boolean assignableToServiceAccounts) {
	}

	/**
	 * Creates the role and audits {@code role.created}. While four-eyes approval is on, the administrative permissions
	 * are stored as pending and held by one request; the role and its other permissions are created at once.
	 *
	 * @throws AccessConflictException for an ID that is taken
	 * @throws InvalidAccessRequestException for an unknown permission, SoD-2 or SoD-4
	 */
	@Transactional
	public Created create(OeaPrincipal principal, NewRole role) {
		Set<String> adminClass = new TreeSet<>(this.roles.adminClassPermissionIds());
		Set<String> permissions = new TreeSet<>(role.permissions());
		boolean privileged = validate(permissions, adminClass, role.assignableToServiceAccounts());
		int inserted = this.roles.insertRole(role.id(), role.name(), role.description(),
				role.assignableToServiceAccounts(), principal.personId(), principal.systemAdminAccountId());
		if (inserted == 0) {
			throw new AccessConflictException("The role ID " + role.id() + " is already taken.");
		}
		ApprovalRequests.Setting setting = this.approvals.setting();
		Set<String> pending = new TreeSet<>();
		if (setting.enabled()) {
			permissions.stream().filter(adminClass::contains).forEach(pending::add);
		}
		Set<String> approved = new TreeSet<>(permissions);
		approved.removeAll(pending);
		for (String permission : approved) {
			this.roles.insertApprovedPermission(role.id(), permission, principal.personId(),
					principal.systemAdminAccountId());
		}
		for (String permission : pending) {
			this.roles.insertPendingPermission(role.id(), permission, principal.personId(),
					principal.systemAdminAccountId());
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("name", role.name());
		details.put("permissions", List.copyOf(approved));
		if (!pending.isEmpty()) {
			details.put("pendingPermissions", List.copyOf(pending));
		}
		details.put("assignableToServiceAccounts", role.assignableToServiceAccounts());
		details.put("privileged", privileged);
		append(principal, "role.created", privileged, role.id(), details);
		ApprovalRequests.Request request = null;
		if (!pending.isEmpty()) {
			request = this.approvals.requestPermissions(principal, setting, role.id(), pending);
		}
		else if (privileged) {
			this.approvals.notifyPrivilegedChange(principal, ApprovalRequests.ROLE_PERMISSION, role.id(),
					Map.of("permissions", List.copyOf(permissions)));
		}
		return new Created(this.catalog.role(role.id()), request);
	}

	/** The new values of a custom role; the contract checks the lengths. */
	public record Definition(String name, String description, Set<String> permissions,
			boolean assignableToServiceAccounts) {
	}

	/**
	 * Changes a custom role for all its holders (design D1, D2 of us-183-change-delete-custom-role). While four-eyes
	 * approval is on, added administrative permissions wait in one request; everything else applies at once.
	 *
	 * @throws NoSuchElementException for an unknown or deleted role
	 * @throws SelfAdministrationException for a role the principal holds (SoD-1)
	 * @throws AccessConflictException for a built-in role (SoD-5)
	 * @throws RoleApprovalPendingException while permissions of the role wait for approval
	 * @throws InvalidAccessRequestException for an unknown permission, SoD-2, SoD-4 or an exempt role
	 */
	@Transactional
	public Created change(OeaPrincipal principal, String roleId, long expectedVersion, Definition definition) {
		AccessCatalog.RoleEntry old = changeable(principal, roleId, expectedVersion, "updateAuthorizationRole");
		// the lock of the settings row also keeps the exemption list as it is read below (D4)
		ApprovalRequests.Setting setting = this.approvals.setting();
		Set<String> adminClass = new TreeSet<>(this.roles.adminClassPermissionIds());
		Set<String> permissions = new TreeSet<>(definition.permissions());
		Instant now = this.clock.instant();
		RoleStore.Usage usage = this.roles.usage(roleId, now);
		if (usage.serviceAccounts() > 0 && !definition.assignableToServiceAccounts()) {
			throw new InvalidAccessRequestException("assignableToServiceAccounts",
					"A service account holds the role, so it has to stay assignable to service accounts (SoD-4).");
		}
		boolean privileged = validate(permissions, adminClass, definition.assignableToServiceAccounts());
		if (privileged && usage.secondFactorExemption()) {
			throw new InvalidAccessRequestException("permissions",
					"The role is exempt from the second factor and cannot get an administrative permission.");
		}
		Set<String> added = new TreeSet<>(permissions);
		added.removeAll(old.permissions());
		Set<String> removed = new TreeSet<>(old.permissions());
		removed.removeAll(permissions);
		boolean descriptionChanged = !Objects.equals(old.description(), definition.description());
		boolean assignableChanged = old.assignableToServiceAccounts() != definition.assignableToServiceAccounts();
		boolean nameChanged = !old.name().equals(definition.name());
		if (added.isEmpty() && removed.isEmpty() && !descriptionChanged && !assignableChanged && !nameChanged) {
			return new Created(old, null);
		}
		this.versions.raise(RowVersions.Row.AUTHORIZATION_ROLE, roleId);
		this.roles.updateRole(roleId, definition.name(), definition.description(),
				definition.assignableToServiceAccounts(), now, principal.personId(), principal.systemAdminAccountId());
		removed.forEach((permission) -> this.roles.deletePermission(roleId, permission));
		Set<String> addedAdministrative = new TreeSet<>(added);
		addedAdministrative.retainAll(adminClass);
		Set<String> pending = setting.enabled() ? addedAdministrative : Set.of();
		for (String permission : added) {
			if (pending.contains(permission)) {
				this.roles.insertPendingPermission(roleId, permission, principal.personId(),
						principal.systemAdminAccountId());
			}
			else {
				this.roles.insertApprovedPermission(roleId, permission, principal.personId(),
						principal.systemAdminAccountId());
			}
		}
		this.permissions.evictAll();
		Map<String, Object> before = new LinkedHashMap<>();
		Map<String, Object> after = new LinkedHashMap<>();
		if (nameChanged) {
			before.put("name", old.name());
			after.put("name", definition.name());
		}
		Set<String> approved = new TreeSet<>(permissions);
		approved.removeAll(pending);
		if (!approved.equals(new TreeSet<>(old.permissions()))) {
			before.put("permissions", List.copyOf(new TreeSet<>(old.permissions())));
			after.put("permissions", List.copyOf(approved));
		}
		if (assignableChanged) {
			before.put("assignableToServiceAccounts", old.assignableToServiceAccounts());
			after.put("assignableToServiceAccounts", definition.assignableToServiceAccounts());
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("old", before);
		details.put("new", after);
		details.put("descriptionChanged", descriptionChanged);
		if (!pending.isEmpty()) {
			details.put("pendingPermissions", List.copyOf(pending));
		}
		details.put("privileged", privileged);
		append(principal, "role.changed", old.privileged() || privileged, roleId, details);
		ApprovalRequests.Request request = null;
		if (!pending.isEmpty()) {
			request = this.approvals.requestPermissions(principal, setting, roleId, pending);
		}
		else if (!addedAdministrative.isEmpty()) {
			this.approvals.notifyPrivilegedChange(principal, ApprovalRequests.ROLE_PERMISSION, roleId,
					Map.of("permissions", List.copyOf(addedAdministrative)));
		}
		return new Created(this.catalog.role(roleId), request);
	}

	/**
	 * Deletes a custom role nothing uses (design D3 of us-183-change-delete-custom-role); the ID stays taken.
	 *
	 * @throws NoSuchElementException for an unknown or deleted role
	 * @throws SelfAdministrationException for a role the principal holds (SoD-1)
	 * @throws AccessConflictException for a built-in role (SoD-5)
	 * @throws RoleApprovalPendingException while permissions of the role wait for approval
	 * @throws RoleInUseException while something names the role
	 */
	@Transactional
	public void delete(OeaPrincipal principal, String roleId, long expectedVersion) {
		AccessCatalog.RoleEntry role = changeable(principal, roleId, expectedVersion, "deleteAuthorizationRole");
		this.approvals.setting();
		Instant now = this.clock.instant();
		RoleStore.Usage usage = this.roles.usage(roleId, now);
		if (usage.any()) {
			throw new RoleInUseException(roleId, usage);
		}
		this.versions.raise(RowVersions.Row.AUTHORIZATION_ROLE, roleId);
		this.roles.deleteRole(roleId, now, principal.personId(), principal.systemAdminAccountId());
		this.visibility.deleteHistoryOfRole(roleId);
		this.permissions.evictAll();
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("name", role.name());
		details.put("permissions", List.copyOf(new TreeSet<>(role.permissions())));
		append(principal, "role.deleted", role.privileged(), roleId, details);
	}

	/** The checks a change and a deletion share, in the order of D1; the role row stays locked. */
	private AccessCatalog.RoleEntry changeable(OeaPrincipal principal, String roleId, long expectedVersion,
			String operation) {
		this.catalog.role(roleId);
		if (holds(principal, roleId)) {
			this.denials.record(principal, operation, "authorization-role", roleId, PermissionDenials.SELF_ADMINISTRATION);
			throw new SelfAdministrationException();
		}
		this.versions.check(RowVersions.Row.AUTHORIZATION_ROLE, roleId, "role", expectedVersion);
		// read again under the lock
		AccessCatalog.RoleEntry role = this.catalog.role(roleId);
		if (role.builtin()) {
			throw new AccessConflictException("The built-in role " + roleId + " cannot be changed or deleted (SoD-5).");
		}
		if (!role.pendingPermissions().isEmpty()) {
			throw new RoleApprovalPendingException(roleId);
		}
		return role;
	}

	/** SoD-1: any current grant, effective or not, or a granted assignment that has not begun yet. */
	private boolean holds(OeaPrincipal principal, String roleId) {
		return this.permissions.grants(principal).stream().anyMatch((grant) -> grant.roleId().equals(roleId))
				|| (principal.personId() != null
						&& this.roles.isAssigned(principal.personId(), roleId, this.clock.instant()));
	}

	/** The rules of every definition; returns whether the role is privileged. */
	private boolean validate(Set<String> permissions, Set<String> adminClass, boolean assignableToServiceAccounts) {
		Set<String> known = this.roles.permissions()
			.stream()
			.map(RoleStore.PermissionRow::id)
			.collect(Collectors.toSet());
		List<String> unknown = permissions.stream().filter((p) -> !known.contains(p)).toList();
		if (!unknown.isEmpty()) {
			throw new InvalidAccessRequestException("permissions", "Unknown permissions: " + String.join(", ", unknown));
		}
		if (permissions.contains("metamodel:write")
				&& permissions.stream().anyMatch(VISIBILITY_ADMINISTRATION::contains)) {
			throw new InvalidAccessRequestException("permissions",
					"A role cannot combine metamodel:write with visibility:configure or visibility-scope:assign (SoD-2).");
		}
		boolean privileged = permissions.stream().anyMatch(adminClass::contains);
		if (privileged && assignableToServiceAccounts) {
			throw new InvalidAccessRequestException("assignableToServiceAccounts",
					"A role with an administrative permission cannot be assignable to service accounts (SoD-4).");
		}
		return privileged;
	}

	private void append(OeaPrincipal principal, String eventType, boolean privileged, String roleId,
			Map<String, Object> details) {
		this.audit.append(new AuditEvent(eventType, AuditEvent.Category.SECURITY,
				privileged ? AuditEvent.Severity.HIGH : AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS,
				AuditEvent.Source.API, Sessions.actor(principal), "authorization-role", roleId, details));
	}

}
