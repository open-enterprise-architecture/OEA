package io.oea.api.access;

import io.oea.api.IfMatch;
import io.oea.api.generated.AccessControlApi;
import io.oea.api.generated.model.ApprovalDecision;
import io.oea.api.generated.model.ApprovalRejection;
import io.oea.api.generated.model.ApprovalRequest;
import io.oea.api.generated.model.AuthorizationRole;
import io.oea.api.generated.model.AuthorizationRoleCreate;
import io.oea.api.generated.model.AuthorizationRoleWrite;
import io.oea.api.generated.model.GeneratedPassword;
import io.oea.api.generated.model.IdpGroupMapping;
import io.oea.api.generated.model.IdpGroupMappingWrite;
import io.oea.api.generated.model.InitialPassword;
import io.oea.api.generated.model.InitialPasswordResult;
import io.oea.api.generated.model.MappingWarning;
import io.oea.api.generated.model.PasswordReset;
import io.oea.api.generated.model.Permission;
import io.oea.api.generated.model.Person;
import io.oea.api.generated.model.LinkedPersonElement;
import io.oea.api.generated.model.PersonElement;
import io.oea.api.generated.model.PersonElementList;
import io.oea.api.generated.model.PersonEntityLink;
import io.oea.api.generated.model.PersonEntityLinkResult;
import io.oea.api.generated.model.PersonIdentity;
import io.oea.api.generated.model.PersonIdentityWrite;
import io.oea.api.generated.model.PersonStatusChange;
import io.oea.api.generated.model.PersonWrite;
import io.oea.api.generated.model.ListApprovalRequests200Response;
import io.oea.api.generated.model.PageMeta;
import io.oea.api.generated.model.PrincipalRef;
import io.oea.api.generated.model.PrivilegedChangeApproval;
import io.oea.api.generated.model.ProposedMapping;
import io.oea.api.generated.model.RoleAssignment;
import io.oea.api.generated.model.RoleAssignmentRevoke;
import io.oea.api.generated.model.RoleAssignmentWrite;
import io.oea.api.generated.model.RoleRef;
import io.oea.api.generated.model.SecondFactorReset;
import io.oea.api.generated.model.SecondFactorResetResult;
import io.oea.app.access.AccessCatalog;
import io.oea.app.access.ApprovalRequests;
import io.oea.app.access.PrivilegedChangeApprovals;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.app.access.AuthorizationRoles;
import io.oea.app.access.IdpGroupMappings;
import io.oea.app.access.PasswordResets;
import io.oea.app.access.PersonAccess;
import io.oea.app.access.PersonEntityLinks;
import io.oea.app.access.PersonLifecycle;
import io.oea.app.access.PersonPasswords;
import io.oea.app.access.Persons;
import io.oea.app.access.RoleAssignments;
import io.oea.app.access.SecondFactors;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.ContractAuthorizationRules;
import io.oea.config.security.OeaAuthentication;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * Permission catalog and authorization roles (US-143), persons with identity bindings, IdP
 * group mappings (design D10), local role assignments (US-144) and the status of persons
 * (US-148), initial passwords (US-023), password resets (US-030) and custom roles (US-151); further
 * operations follow
 * (UC-23).
 */
@RestController
public class AccessControlController implements AccessControlApi {

	private final AccessCatalog catalog;

	private final ContractAuthorizationRules rules;

	private final Persons persons;

	private final IdpGroupMappings mappings;

	private final RoleAssignments assignments;

	private final PersonLifecycle lifecycle;

	private final PersonPasswords passwords;

	private final PasswordResets resets;

	private final SecondFactors secondFactors;

	private final PersonEntityLinks links;

	private final PersonAccess access;

	private final AuthorizationRoles roles;

	private final ApprovalRequests approvals;

	private final PrivilegedChangeApprovals approvalSetting;

	public AccessControlController(AccessCatalog catalog, ContractAuthorizationRules rules, Persons persons,
			IdpGroupMappings mappings, RoleAssignments assignments, PersonLifecycle lifecycle,
			PersonPasswords passwords, PasswordResets resets, SecondFactors secondFactors, PersonEntityLinks links,
			AuthorizationRoles roles, ApprovalRequests approvals, PrivilegedChangeApprovals approvalSetting,
			PersonAccess access) {
		this.access = access;
		this.approvals = approvals;
		this.approvalSetting = approvalSetting;
		this.links = links;
		this.roles = roles;
		this.catalog = catalog;
		this.rules = rules;
		this.persons = persons;
		this.mappings = mappings;
		this.assignments = assignments;
		this.lifecycle = lifecycle;
		this.passwords = passwords;
		this.resets = resets;
		this.secondFactors = secondFactors;
	}

	@Override
	public ResponseEntity<SecondFactorResetResult> resetPersonSecondFactors(Integer personId,
			SecondFactorReset request) {
		return ResponseEntity.ok(new SecondFactorResetResult(
				this.secondFactors.reset(principal(), personId, (request != null) ? request.getReason() : null)));
	}

	@Override
	public ResponseEntity<InitialPasswordResult> setInitialPassword(Integer personId, InitialPassword request) {
		PersonPasswords.Result result = this.passwords.setInitial(principal(), personId, request.getPassword(),
				Boolean.TRUE.equals(request.getGenerate()));
		return ResponseEntity.ok(new InitialPasswordResult(time(result.expiresAt())).password(result.generatedPassword()));
	}

	@Override
	public ResponseEntity<GeneratedPassword> resetPersonPassword(Integer personId, PasswordReset request) {
		PasswordResets.Result result = this.resets.reset(principal(), personId,
				(request != null) ? request.getReason() : null);
		return ResponseEntity.ok(new GeneratedPassword(result.password(), time(result.expiresAt())));
	}

	@Override
	public ResponseEntity<Person> changePersonStatus(Integer personId, String ifMatch, PersonStatusChange request) {
		this.lifecycle.change(principal(), personId, IfMatch.expectedVersion(ifMatch), request.getStatus().getValue(),
				request.getReason());
		return versioned(person(this.persons.get(personId)));
	}

	@Override
	public ResponseEntity<AuthorizationRole> createAuthorizationRole(AuthorizationRoleCreate request) {
		AuthorizationRoles.Created created = this.roles.create(principal(),
				new AuthorizationRoles.NewRole(request.getId(), request.getName(), request.getDescription(),
						(request.getPermissions() != null) ? request.getPermissions() : Set.of(),
						Boolean.TRUE.equals(request.getAssignableToServiceAccounts())));
		if (created.request() != null) {
			return accepted(approvalRequest(created.request()));
		}
		return ResponseEntity.status(HttpStatus.CREATED).body(role(created.role()));
	}

	@Override
	public ResponseEntity<AuthorizationRole> getAuthorizationRole(String roleId) {
		return versioned(this.catalog.role(roleId));
	}

	@Override
	public ResponseEntity<AuthorizationRole> updateAuthorizationRole(String roleId, String ifMatch,
			AuthorizationRoleWrite request) {
		AuthorizationRoles.Created changed = this.roles.change(principal(), roleId, IfMatch.expectedVersion(ifMatch),
				new AuthorizationRoles.Definition(request.getName(), request.getDescription(),
						(request.getPermissions() != null) ? request.getPermissions() : Set.of(),
						Boolean.TRUE.equals(request.getAssignableToServiceAccounts())));
		if (changed.request() != null) {
			return acceptedVersioned(approvalRequest(changed.request()), changed.role().version());
		}
		return versioned(changed.role());
	}

	@Override
	public ResponseEntity<Void> deleteAuthorizationRole(String roleId, String ifMatch) {
		this.roles.delete(principal(), roleId, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	private static ResponseEntity<AuthorizationRole> versioned(AccessCatalog.RoleEntry role) {
		return ResponseEntity.ok().eTag(IfMatch.etag(role.version())).body(role(role));
	}

	@Override
	public ResponseEntity<List<RoleAssignment>> listRoleAssignments(Integer personId, List<String> status) {
		Set<String> statuses = (status == null || status.isEmpty()) ? Set.of("pending", "scheduled", "active")
				: Set.copyOf(status);
		return ResponseEntity.ok(this.assignments.list(personId, statuses)
			.stream()
			.map(AccessControlController::assignment)
			.toList());
	}

	@Override
	public ResponseEntity<RoleAssignment> createRoleAssignment(Integer personId, RoleAssignmentWrite request) {
		RoleAssignments.Created created = this.assignments.createOrRequest(principal(), personId,
				new RoleAssignments.NewAssignment(request.getRoleId(), instant(request.getValidFrom()),
						instant(request.getValidTo()), request.getReason(),
						Boolean.TRUE.equals(request.getAcknowledgeSodConflict())));
		if (created.request() != null) {
			return accepted(approvalRequest(created.request()));
		}
		return ResponseEntity.status(HttpStatus.CREATED).body(assignment(created.assignment()));
	}

	@Override
	public ResponseEntity<RoleAssignment> revokeRoleAssignment(Integer personId, UUID assignmentId,
			RoleAssignmentRevoke request) {
		return ResponseEntity.ok(assignment(this.assignments.revoke(principal(), personId, assignmentId,
				(request != null) ? request.getReason() : null)));
	}

	@Override
	public ResponseEntity<List<Permission>> listPermissions() {
		return ResponseEntity.ok(this.catalog.permissions()
			.stream()
			.map((p) -> new Permission(p.id(), p.category(), p.adminClass(),
					this.rules.permissionDescriptions().getOrDefault(p.id(), "")))
			.toList());
	}

	@Override
	public ResponseEntity<List<AuthorizationRole>> listAuthorizationRoles(Boolean assignableToServiceAccounts) {
		return ResponseEntity.ok(this.catalog.roles(assignableToServiceAccounts)
			.stream()
			.map(AccessControlController::role)
			.toList());
	}

	@Override
	public ResponseEntity<Person> createPerson(PersonWrite request) {
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(person(this.persons.create(principal(), request.getName(), request.getEmail())));
	}

	@Override
	public ResponseEntity<List<Person>> listPersons() {
		return ResponseEntity.ok(this.persons.list().stream().map(AccessControlController::person).toList());
	}

	@Override
	public ResponseEntity<PersonEntityLinkResult> setPersonEntityLink(Integer personId, String ifMatch,
			PersonEntityLink link) {
		PersonEntityLinks.Link result = this.links.set(principal(), personId, IfMatch.expectedVersion(ifMatch),
				link.getEntityId());
		return ResponseEntity.ok()
			.eTag(IfMatch.etag(result.version()))
			.body(new PersonEntityLinkResult(result.version(), Math.toIntExact(result.personId()), result.entityId())
				.entityName(result.entityName())
				.linkedAt(time(result.linkedAt())));
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.PersonAccess> getPersonAccess(Integer personId) {
		PersonAccess.View view = this.access.of(principal(), personId);
		PersonAccess.Element element = view.element();
		return ResponseEntity.ok(new io.oea.api.generated.model.PersonAccess(view.passwordLoginPossible(),
				io.oea.api.generated.model.PersonAccess.PasswordEnum
					.fromValue(view.password().name().toLowerCase(Locale.ROOT)),
				time(view.passwordExpiresAt()), view.secondFactors(), view.openSessions(), view.roleAssignments(),
				view.resetRestricted(), (element != null)
						? new LinkedPersonElement(element.entityId(), element.name(), element.deleted()) : null));
	}

	@Override
	public ResponseEntity<PersonElementList> listPersonLinkCandidates(String q) {
		PersonAccess.Found found = this.access.linkCandidates(q);
		return ResponseEntity.ok(new PersonElementList(found.items()
			.stream()
			.map((item) -> new PersonElement(item.entityId(), item.name(), item.typeName(), item.deleted()))
			.toList(), found.more()));
	}

	@Override
	public ResponseEntity<Person> getPerson(Integer personId) {
		return versioned(person(this.persons.get(personId)));
	}

	@Override
	public ResponseEntity<List<PersonIdentity>> listPersonIdentities(Integer personId) {
		return ResponseEntity
			.ok(this.persons.identities(personId).stream().map(AccessControlController::identity).toList());
	}

	@Override
	public ResponseEntity<PersonIdentity> createPersonIdentity(Integer personId, PersonIdentityWrite request) {
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(identity(this.persons.bind(principal(), personId, request.getAuthProviderId(), request.getSubject())));
	}

	@Override
	public ResponseEntity<Void> deletePersonIdentity(Integer personId, UUID identityId, String ifMatch) {
		this.persons.unbind(principal(), personId, identityId, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<IdpGroupMapping> createIdpGroupMapping(IdpGroupMappingWrite request) {
		IdpGroupMappings.Result result = this.mappings.create(principal(), request.getAuthProviderId(),
				request.getGroupIdentifier(), request.getRoleId(), !Boolean.FALSE.equals(request.getActive()));
		if (result.request() != null) {
			return accepted(approvalRequest(result.request()));
		}
		return ResponseEntity.status(HttpStatus.CREATED).body(mapping(result.mapping()));
	}

	@Override
	public ResponseEntity<List<IdpGroupMapping>> listIdpGroupMappings(UUID authProviderId, String roleId) {
		return ResponseEntity.ok(this.mappings.list(authProviderId, roleId).stream().map(AccessControlController::mapping).toList());
	}

	@Override
	public ResponseEntity<IdpGroupMapping> updateIdpGroupMapping(UUID mappingId, String ifMatch,
			IdpGroupMappingWrite request) {
		IdpGroupMappings.Result result = this.mappings.update(principal(), mappingId, IfMatch.expectedVersion(ifMatch),
				request.getAuthProviderId(), request.getGroupIdentifier(), request.getRoleId(),
				!Boolean.FALSE.equals(request.getActive()));
		if (result.request() != null) {
			// the version of the mapping is raised, so the client reads it again
			return acceptedVersioned(approvalRequest(result.request()), result.mapping().version());
		}
		IdpGroupMapping updated = mapping(result.mapping());
		return ResponseEntity.ok().eTag(IfMatch.etag(updated.getVersion())).body(updated);
	}

	@Override
	public ResponseEntity<PrivilegedChangeApproval> getPrivilegedChangeApproval() {
		return versionedSetting(this.approvalSetting.view());
	}

	@Override
	public ResponseEntity<PrivilegedChangeApproval> updatePrivilegedChangeApproval(String ifMatch,
			PrivilegedChangeApproval request) {
		return versionedSetting(this.approvalSetting.update(principal(), IfMatch.expectedVersion(ifMatch),
				request.getEnabled(), request.getTimeoutDays()));
	}

	@Override
	public ResponseEntity<ListApprovalRequests200Response> listApprovalRequests(String status, String kind,
			Integer page, Integer pageSize) {
		if (!Set.of("pending", "approved", "rejected", "expired", "cancelled").contains(status)) {
			throw new InvalidRequestFieldException("status", "The status is not known.");
		}
		if (kind != null && !Set.of(ApprovalRequests.ROLE_ASSIGNMENT, ApprovalRequests.IDP_GROUP_MAPPING,
				ApprovalRequests.ROLE_PERMISSION).contains(kind)) {
			throw new InvalidRequestFieldException("kind", "The kind is not known.");
		}
		ApprovalRequests.Page result = this.approvals.list(status, kind, page, pageSize);
		int total = Math.toIntExact(result.totalElements());
		return ResponseEntity.ok(new ListApprovalRequests200Response(
				result.items().stream().map(AccessControlController::approvalRequest).toList(),
				new PageMeta(page, pageSize, total, (total + pageSize - 1) / pageSize)));
	}

	@Override
	public ResponseEntity<ApprovalRequest> approveApprovalRequest(UUID requestId, ApprovalDecision request) {
		return ResponseEntity.ok(approvalRequest(this.approvals.approve(principal(), requestId,
				(request != null) ? blankToNull(request.getReason()) : null)));
	}

	@Override
	public ResponseEntity<ApprovalRequest> rejectApprovalRequest(UUID requestId, ApprovalRejection request) {
		return ResponseEntity.ok(approvalRequest(this.approvals.reject(principal(), requestId, request.getReason())));
	}

	private static String blankToNull(String value) {
		return (value == null || value.isBlank()) ? null : value.strip();
	}

	/** The {@code 202} of a change that waits for approval; the interface declares the type of the {@code 201}. */
	@SuppressWarnings("unchecked")
	private static <T> ResponseEntity<T> accepted(ApprovalRequest request) {
		return (ResponseEntity<T>) ResponseEntity.status(HttpStatus.ACCEPTED).body(request);
	}

	@SuppressWarnings("unchecked")
	private static <T> ResponseEntity<T> acceptedVersioned(ApprovalRequest request, int version) {
		return (ResponseEntity<T>) ResponseEntity.status(HttpStatus.ACCEPTED).eTag(IfMatch.etag(version)).body(request);
	}

	private static ResponseEntity<PrivilegedChangeApproval> versionedSetting(PrivilegedChangeApprovals.View view) {
		return ResponseEntity.ok()
			.eTag(IfMatch.etag(view.version()))
			.body(new PrivilegedChangeApproval(view.enabled(), view.timeoutDays()).version(view.version())
				.pendingCount(view.pendingCount())
				.cancelledCount(view.cancelledCount()));
	}

	private static ApprovalRequest approvalRequest(ApprovalRequests.Request r) {
		ApprovalRequest result = new ApprovalRequest(r.id(), ApprovalRequest.KindEnum.fromValue(r.kind()),
				ApprovalRequest.StatusEnum.fromValue(r.status()), principalRef(r.requestedBy()), time(r.requestedAt()),
				time(r.expiresAt()), r.sodConflict())
			.role(new RoleRef(r.roleId(), r.roleName(), r.rolePrivileged()))
			.idpGroupMappingId(r.mappingId())
			.validFrom(time(r.validFrom()))
			.validTo(time(r.validTo()))
			.reason(r.reason())
			.decidedBy((r.decidedBy() != null) ? principalRef(r.decidedBy()) : null)
			.decidedAt(time(r.decidedAt()))
			.decisionReason(r.decisionReason())
			.withdrawn(r.withdrawn())
			.assignmentId(r.assignmentId());
		if (r.personId() != null) {
			result.person(new PrincipalRef(PrincipalRef.PrincipalTypeEnum.PERSON, r.personName())
				.id(Math.toIntExact(r.personId())));
		}
		if (r.proposed() != null) {
			result.proposedMapping(new ProposedMapping(r.proposed().authProviderId(), r.proposed().groupIdentifier(),
					r.proposed().roleId(), r.proposed().active()));
		}
		result.permissions(new LinkedHashSet<>(r.permissions()));
		return result;
	}

	@Override
	public ResponseEntity<Void> deleteIdpGroupMapping(UUID mappingId, String ifMatch) {
		this.mappings.delete(principal(), mappingId, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	private static ResponseEntity<Person> versioned(Person person) {
		return ResponseEntity.ok().eTag(IfMatch.etag(person.getVersion())).body(person);
	}

	private static Person person(Persons.PersonView person) {
		return new Person(person.version(), Math.toIntExact(person.id()), Person.PersonTypeEnum.fromValue(person.personType()),
				person.name(), Person.StatusEnum.fromValue(person.status()), time(person.createdAt()))
			.email(person.email())
			.entityId(person.entityId())
			.mappedEntityId(person.mappedEntityId())
			.linkSource((person.linkSource() != null) ? Person.LinkSourceEnum.fromValue(person.linkSource()) : null)
			.mappingConflict((person.mappingConflict() != null)
					? new io.oea.api.generated.model.PersonMappingConflict(person.mappingConflict().entityIds(),
							person.mappingConflict().accountCount())
					: null);
	}

	private static PersonIdentity identity(Persons.IdentityView identity) {
		return new PersonIdentity(identity.version(), identity.id(), identity.authProviderId(), identity.issuer(), identity.subject(),
				PersonIdentity.LinkMethodEnum.fromValue(identity.linkMethod()), time(identity.linkedAt()))
			.lastLoginAt(time(identity.lastLoginAt()));
	}

	private static IdpGroupMapping mapping(IdpGroupMappings.Mapping mapping) {
		IdpGroupMappings.Creator creator = mapping.createdBy();
		PrincipalRef createdBy = new PrincipalRef(creator.systemAdminAccount()
				? PrincipalRef.PrincipalTypeEnum.SYSTEM_ADMIN_ACCOUNT : PrincipalRef.PrincipalTypeEnum.PERSON,
				creator.displayName())
			.id((creator.personId() != null) ? Math.toIntExact(creator.personId()) : null);
		return new IdpGroupMapping(mapping.version(), mapping.id(), mapping.authProviderId(), mapping.issuer(), mapping.groupIdentifier(),
				mapping.roleId(), mapping.active(), createdBy, time(mapping.createdAt()))
			.updatedAt(time(mapping.updatedAt()))
			.lastMatchedAt(time(mapping.lastMatchedAt()))
			.approvalStatus(IdpGroupMapping.ApprovalStatusEnum.fromValue(mapping.approvalStatus()))
			.approvalRequestId(mapping.approvalRequestId())
			.warnings(mapping.warnings().stream().map(AccessControlController::warning).toList());
	}

	private static MappingWarning warning(String code) {
		// IdpGroupMappings.GROUP_NOT_SEEN is the only code (US-018)
		return new MappingWarning(MappingWarning.CodeEnum.fromValue(code),
				"No login at this instance has presented this group yet: the mapping grants system admin access "
						+ "to nobody known until a member of the group logs in.");
	}

	private static AuthorizationRole role(AccessCatalog.RoleEntry r) {
		return new AuthorizationRole(r.id(), r.name(), r.builtin(), r.privileged(), r.assignableToServiceAccounts(),
				r.overridesPropertyVisibility(), new LinkedHashSet<>(r.permissions()), r.version())
			.pendingPermissions(new LinkedHashSet<>(r.pendingPermissions()))
			.approvalRequestId(r.approvalRequestId())
			.description(r.description());
	}

	private static RoleAssignment assignment(RoleAssignments.Assignment a) {
		return new RoleAssignment(a.id(), Math.toIntExact(a.personId()), new RoleRef(a.roleId(), a.roleName(), a.privileged()),
				RoleAssignment.SourceEnum.LOCAL, RoleAssignment.StatusEnum.fromValue(a.status()), time(a.validFrom()),
				principalRef(a.grantedBy()), time(a.grantedAt()), a.sodConflict())
			.validTo(time(a.validTo()))
			.reason(a.reason())
			.revokedBy((a.revokedBy() != null) ? principalRef(a.revokedBy()) : null)
			.approvedBy((a.approvedBy() != null) ? principalRef(a.approvedBy()) : null)
			.approvalRequestId(a.approvalRequestId())
			.revokedAt(time(a.revokedAt()));
	}

	private static PrincipalRef principalRef(RoleAssignments.Actor actor) {
		return new PrincipalRef(actor.systemAdminAccount() ? PrincipalRef.PrincipalTypeEnum.SYSTEM_ADMIN_ACCOUNT
				: PrincipalRef.PrincipalTypeEnum.PERSON, actor.displayName())
			.id((actor.personId() != null) ? Math.toIntExact(actor.personId()) : null);
	}

	private static Instant instant(OffsetDateTime time) {
		return (time != null) ? time.toInstant() : null;
	}

	private static OffsetDateTime time(Instant instant) {
		return (instant != null) ? instant.atOffset(ZoneOffset.UTC) : null;
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
