package io.oea.app.access;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDenials;
import io.oea.app.security.Sessions;
import io.oea.app.security.SetupPhase;
import io.oea.app.shared.InvalidAccessRequestException;
import io.oea.app.shared.Versions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.access.IdpMappingStore;
import io.oea.core.access.PersonStore;
import io.oea.core.access.RoleStore;
import io.oea.core.access.SessionStore;
import io.oea.core.access.SystemAdminAccountStore;
import io.oea.core.domain.auth.AuthProvider;
import io.oea.core.domain.auth.IdpGroupMapping;
import io.oea.core.repository.AuthProviderRepository;
import io.oea.core.repository.IdpGroupMappingRepository;
import io.oea.core.shared.RowVersions;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * IdP group mappings (US-147 AC1, AC4, AC7; REQ-167). Group identifiers must be UUIDs, the
 * immutable group IDs of Entra ID, Authentik and Keycloak (design D10). The first mapping of
 * an instance needs the second factor of the system admin and ends the setup phase (ADR-042).
 * The self-administration rule SoD-1 follows with the OIDC login (change 3b).
 */
@Service
public class IdpGroupMappings {

	private static final Pattern UUID_FORMAT = Pattern
		.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

	private static final String SYSTEM_ADMIN = "system-admin";

	private final IdpGroupMappingRepository mappings;

	private final AuthProviderRepository providers;

	private final SetupPhase setupPhase;

	private final AuditWriter audit;

	private final IdpMappingStore mappingStore;

	private final SessionStore sessionStore;

	private final SystemAdminAccountStore adminAccounts;

	private final PersonStore persons;

	private final Versions versions;

	private final RoleStore roles;

	private final Clock clock;

	private final PermissionDenials denials;

	private final AdministrationPaths paths;

	/** Who created a mapping, for {@code createdBy}. */
	public record Creator(boolean systemAdminAccount, Long personId, String displayName) {
	}

	/** A mapping as shown to administrators; {@code warnings} only after create and update (US-018). */
	public record Mapping(UUID id, UUID authProviderId, String issuer, String groupIdentifier, String roleId,
			boolean active, Creator createdBy, Instant createdAt, Instant updatedAt, Instant lastMatchedAt,
			List<String> warnings, int version) {
	}

	/** Warning code of a mapping to {@code system-admin} without evidence of members (design D4). */
	public static final String GROUP_NOT_SEEN = "group-not-seen";

	public IdpGroupMappings(IdpGroupMappingRepository mappings, AuthProviderRepository providers,
			SetupPhase setupPhase, AuditWriter audit, IdpMappingStore mappingStore, SessionStore sessionStore,
			SystemAdminAccountStore adminAccounts, PersonStore persons, RoleStore roles, Clock clock,
			PermissionDenials denials, AdministrationPaths paths, Versions versions) {
		this.versions = versions;
		this.mappings = mappings;
		this.providers = providers;
		this.setupPhase = setupPhase;
		this.audit = audit;
		this.mappingStore = mappingStore;
		this.sessionStore = sessionStore;
		this.adminAccounts = adminAccounts;
		this.persons = persons;
		this.roles = roles;
		this.clock = clock;
		this.denials = denials;
		this.paths = paths;
	}

	@Transactional(readOnly = true)
	public List<Mapping> list(UUID authProviderId, String roleId) {
		return this.mappings.findLive(authProviderId, roleId).stream().map(this::view).toList();
	}

	private Mapping view(IdpGroupMapping mapping) {
		return view(mapping, mapping.getLastMatchedAt(), List.of());
	}

	private Mapping view(IdpGroupMapping mapping, Instant lastMatchedAt, List<String> warnings) {
		return view(mapping, lastMatchedAt, warnings, mapping.getVersion());
	}

	private Mapping view(IdpGroupMapping mapping, Instant lastMatchedAt, List<String> warnings, int version) {
		return new Mapping(mapping.getId(), mapping.getAuthProviderId(), mapping.getIssuer(),
				mapping.getGroupIdentifier(), mapping.getRoleId(), mapping.isActive(), creator(mapping),
				mapping.getCreatedAt(), mapping.getUpdatedAt(), lastMatchedAt, warnings, version);
	}

	/**
	 * US-018, design D4: a mapping to {@code system-admin} that has never matched and whose group
	 * is in no current session of its provider grants access to nobody known. Never blocks.
	 */
	private Mapping viewWithWarnings(IdpGroupMapping mapping, Instant lastMatchedAt) {
		return viewWithWarnings(mapping, lastMatchedAt, mapping.getVersion());
	}

	private Mapping viewWithWarnings(IdpGroupMapping mapping, Instant lastMatchedAt, int version) {
		List<String> warnings = new ArrayList<>();
		if (SYSTEM_ADMIN.equals(mapping.getRoleId()) && lastMatchedAt == null) {
			if (!this.sessionStore.hasOpenSessionWithGroup(mapping.getAuthProviderId(), this.clock.instant(),
					mapping.getGroupIdentifier())) {
				warnings.add(GROUP_NOT_SEEN);
			}
		}
		return view(mapping, lastMatchedAt, List.copyOf(warnings), version);
	}

	private Creator creator(IdpGroupMapping mapping) {
		if (mapping.getCreatedByAdminId() != null) {
			return new Creator(true, null, this.adminAccounts.loginName(mapping.getCreatedByAdminId()));
		}
		return new Creator(false, mapping.getCreatedByPersonId(), this.persons.name(mapping.getCreatedByPersonId()));
	}

	@Transactional
	public Mapping create(OeaPrincipal principal, UUID authProviderId, String groupIdentifier, String roleId,
			boolean active) {
		AuthProvider provider = validate(authProviderId, groupIdentifier, roleId);
		String identifier = groupIdentifier.strip();
		rejectSelfAdministration(principal, provider, identifier, "createIdpGroupMapping");
		if (this.mappings.existsLive(provider.getIssuer(), identifier, roleId, new UUID(0, 0))) {
			throw new AccessConflictException("This group is already mapped to the role.");
		}
		this.setupPhase.requireSecondFactorFor("idp-group-mapping", principal);
		IdpGroupMapping mapping = this.mappings.save(IdpGroupMapping.create(provider, identifier, roleId, active,
				principal.systemAdminAccountId(), principal.personId(), this.clock.instant()));
		append(principal, "idp-mapping.created", mapping);
		return viewWithWarnings(mapping, null);
	}

	@Transactional
	public Mapping update(OeaPrincipal principal, UUID mappingId, Long expectedVersion, UUID authProviderId,
			String groupIdentifier, String roleId, boolean active) {
		IdpGroupMapping mapping = live(mappingId);
		int version = this.versions.checkAndRaise(RowVersions.Row.IDP_GROUP_MAPPING, mappingId, "group mapping",
				expectedVersion);
		AuthProvider provider = validate(authProviderId, groupIdentifier, roleId);
		String identifier = groupIdentifier.strip();
		rejectSelfAdministration(principal, provider, mapping.getGroupIdentifier(), "updateIdpGroupMapping");
		rejectSelfAdministration(principal, provider, identifier, "updateIdpGroupMapping");
		if (this.mappings.existsLive(provider.getIssuer(), identifier, roleId, mappingId)) {
			throw new AccessConflictException("This group is already mapped to the role.");
		}
		boolean sameGroup = provider.getIssuer().equals(mapping.getIssuer())
				&& identifier.equals(mapping.getGroupIdentifier()) && roleId.equals(mapping.getRoleId());
		Instant lastMatchedAt = sameGroup ? mapping.getLastMatchedAt() : null;
		// SoD-7: a usable mapping stays usable only if it keeps its group, its role and stays active
		if (this.paths.isUsableMapping(mappingId) && !(sameGroup && active && SYSTEM_ADMIN.equals(roleId))) {
			this.paths.requireRemainingPath(AdministrationPaths.Removal.mapping(mappingId));
		}
		if (!sameGroup) {
			// a match of another group or role is no evidence for the changed mapping (SoD-7 path)
			this.mappingStore.clearLastMatch(mappingId);
		}
		mapping.change(provider, identifier, roleId, active, principal.systemAdminAccountId(), principal.personId(),
				this.clock.instant());
		append(principal, "idp-mapping.changed", mapping);
		return viewWithWarnings(mapping, lastMatchedAt, version);
	}

	@Transactional
	public void delete(OeaPrincipal principal, UUID mappingId, Long expectedVersion) {
		IdpGroupMapping mapping = live(mappingId);
		this.versions.checkAndRaise(RowVersions.Row.IDP_GROUP_MAPPING, mappingId, "group mapping", expectedVersion);
		if (this.paths.isUsableMapping(mappingId)) {
			this.paths.requireRemainingPath(AdministrationPaths.Removal.mapping(mappingId));
		}
		mapping.delete(principal.systemAdminAccountId(), principal.personId(), this.clock.instant());
		append(principal, "idp-mapping.deleted", mapping);
	}

	/**
	 * SoD-1 (ADR-032, US-147 AC5): a person must not grant a role to a group of the own current
	 * groups claim. The system admin account has no IdP groups and is never affected.
	 */
	private void rejectSelfAdministration(OeaPrincipal principal, AuthProvider provider, String groupIdentifier,
			String operation) {
		if (principal.type() != OeaPrincipal.Type.PERSON || principal.sessionId() == null) {
			return;
		}
		if (this.sessionStore.sessionHasGroup(groupIdentifier, principal.sessionId(), provider.getIssuer())) {
			this.denials.record(principal, operation, "idp-group-mapping", null, PermissionDenials.SELF_ADMINISTRATION);
			throw new SelfAdministrationException();
		}
	}

	private IdpGroupMapping live(UUID mappingId) {
		return this.mappings.findById(mappingId)
			.filter((mapping) -> !mapping.isDeleted())
			.orElseThrow(() -> new NoSuchElementException("no mapping " + mappingId));
	}

	private AuthProvider validate(UUID authProviderId, String groupIdentifier, String roleId) {
		AuthProvider provider = this.providers.findById(authProviderId)
			.orElseThrow(() -> new InvalidAccessRequestException("authProviderId", "The provider does not exist."));
		if (!UUID_FORMAT.matcher(groupIdentifier.strip()).matches()) {
			// REQ-167: immutable identifiers only, never display names
			throw new InvalidAccessRequestException("groupIdentifier",
					"The group identifier must be the immutable group ID (a UUID) of the provider, not a display name.");
		}
		if (!this.roles.existsLiveRole(roleId)) {
			throw new InvalidAccessRequestException("roleId", "The role does not exist.");
		}
		return provider;
	}

	private void append(OeaPrincipal principal, String eventType, IdpGroupMapping mapping) {
		this.audit.append(new AuditEvent(eventType, AuditEvent.Category.SECURITY, AuditEvent.Severity.HIGH,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "idp-group-mapping",
				mapping.getId().toString(),
				Map.of("authProviderId", mapping.getAuthProviderId().toString(), "groupIdentifier",
						mapping.getGroupIdentifier(), "roleId", mapping.getRoleId(), "active", mapping.isActive())));
	}

}
