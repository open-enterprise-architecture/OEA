package io.oea.app.metamodel;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.core.catalog.ScopeStore;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Which properties a principal may read and write under the visibility configuration (US-126,
 * REQ-126, REQ-160; design D1 of us-126-role-restricted-enforcement): {@code public} properties
 * are readable and writable; {@code role-restricted} ones are readable with an effective role
 * among the read roles and writable with one among the write roles; {@code connection-scoped}
 * ones are readable per entity in the scope of the caller's linked element (us-127). A holder
 * of a role on the override role list reads every property (design D2 of
 * us-128-override-role-list); writing is unchanged.
 */
@Service
public class PropertyAccess {

	private final PropertyVisibility visibility;

	private final PermissionResolver permissions;

	private final PersonEntityLinksView links;

	private final ScopeStore scopes;

	private final VisibilityOverride override;

	public PropertyAccess(PropertyVisibility visibility, PermissionResolver permissions, PersonEntityLinksView links,
			ScopeStore scopes, VisibilityOverride override) {
		this.override = override;
		this.visibility = visibility;
		this.permissions = permissions;
		this.links = links;
		this.scopes = scopes;
	}

	/** The effective linked element of a person (design D2, D4 of us-127-connection-scoped-visibility). */
	public interface PersonEntityLinksView {

		Integer anchor(long personId);

	}

	/** The scope of a connection-scoped property for one caller: its scoping type and the caller's element. */
	public record Scope(UUID scopingType, int anchor) {
	}

	/**
	 * The access of one principal at one point in time, used for a whole request. A snapshot is
	 * not thread-safe and lives for one request: it remembers the scope answers of read checks
	 * (design D1 of sec-scope-lookup-batch), which depend on connections that may change later.
	 */
	public static final class Snapshot {

		private record ScopeKey(UUID scopingType, int entityId) {
		}

		private final Map<ScopeKey, Boolean> scopeMemo = new HashMap<>();

		private final Map<UUID, PropertyVisibility.Visibility> visibilities;

		private final Set<String> roles;

		private final Integer anchor;

		private final ScopeStore scopes;

		private final boolean override;

		Snapshot(Map<UUID, PropertyVisibility.Visibility> visibilities, Set<String> roles) {
			this(visibilities, roles, null, null, false);
		}

		Snapshot(Map<UUID, PropertyVisibility.Visibility> visibilities, Set<String> roles, Integer anchor,
				ScopeStore scopes, boolean override) {
			this.visibilities = Map.copyOf(visibilities);
			this.roles = Collections.unmodifiableSet(new HashSet<>(roles));
			this.anchor = anchor;
			this.scopes = scopes;
			this.override = override;
		}

		/** Whether the principal holds a role on the override role list (REQ-128). */
		public boolean override() {
			return this.override;
		}

		/**
		 * Whether the property is readable only through the override for every entity: the
		 * principal holds an override role, the property is restricted, no read role grants it,
		 * and for a {@code connection-scoped} property the principal has no account link. A
		 * connection-scoped property with a link is decided per entity by its scope.
		 */
		public boolean throughOverride(UUID propertyDefId) {
			return this.override && restricted(propertyDefId) && !allowed(propertyDefId, false)
					&& scope(propertyDefId).isEmpty();
		}

		/**
		 * Whether the value of the property of this entity is readable only through the override:
		 * the principal holds an override role, the property is restricted, no read role grants
		 * it, and a {@code connection-scoped} property's entity is outside the caller's scope.
		 */
		public boolean throughOverrideFor(UUID propertyDefId, int entityId) {
			return this.override && restricted(propertyDefId) && !allowed(propertyDefId, false)
					&& !(connectionScoped(propertyDefId) && inScopeForRead(propertyDefId, entityId));
		}

		/**
		 * The scope of a {@code connection-scoped} property for this caller, empty for other
		 * properties and for a caller without an effective account link.
		 */
		public Optional<Scope> scope(UUID propertyDefId) {
			PropertyVisibility.Visibility visibility = this.visibilities.get(propertyDefId);
			if (this.anchor == null || visibility == null
					|| !PropertyVisibility.CONNECTION_SCOPED.equals(visibility.mode())) {
				return Optional.empty();
			}
			return Optional.of(new Scope(visibility.scopingType(), this.anchor));
		}

		/** Whether the caller may write the connection-scoped property of this existing entity. */
		public boolean writableFor(UUID propertyDefId, int entityId) {
			return scope(propertyDefId)
				.map((scope) -> this.scopes.inScope(scope.anchor(), scope.scopingType(), entityId))
				.orElse(false);
		}

		/**
		 * Whether the principal may read the values of the property; unknown properties are
		 * public. A connection-scoped property is readable per entity with an account link
		 * ({@link #scope}). A holder of an override role reads every property.
		 */
		public boolean readable(UUID propertyDefId) {
			return this.override || allowed(propertyDefId, false) || scope(propertyDefId).isPresent();
		}

		/**
		 * Whether the principal may read the values of the property of this entity: like
		 * {@link #readable}, but a {@code connection-scoped} property only for an entity in the
		 * caller's scope (design D4 of us-041-modified-delta).
		 */
		public boolean readableFor(UUID propertyDefId, int entityId) {
			if (this.override || allowed(propertyDefId, false)) {
				return true;
			}
			return connectionScoped(propertyDefId) && inScopeForRead(propertyDefId, entityId);
		}

		/**
		 * Whether the principal may read the values of the property of this entity without the override role,
		 * as {@link #readableFor}; the message log lists no problem that only the override role would show (design
		 * D2 of us-172-message-log), as aggregates ({@link #readableCompletely}).
		 */
		public boolean readableForWithoutOverride(UUID propertyDefId, int entityId) {
			return allowed(propertyDefId, false) || connectionScoped(propertyDefId) && inScopeForRead(propertyDefId, entityId);
		}

		/**
		 * Answers the scope of all given entities for every {@code connection-scoped} scoping type
		 * with one query per type, so that the following read checks of these entities make none
		 * (design D2 of sec-scope-lookup-batch). Does nothing without an account link.
		 */
		public void prefetch(Collection<Integer> entityIds) {
			if (this.anchor == null || this.scopes == null || entityIds.isEmpty()) {
				return;
			}
			Set<UUID> types = new HashSet<>();
			for (PropertyVisibility.Visibility visibility : this.visibilities.values()) {
				if (PropertyVisibility.CONNECTION_SCOPED.equals(visibility.mode()) && visibility.scopingType() != null) {
					types.add(visibility.scopingType());
				}
			}
			for (UUID type : types) {
				Set<Integer> missing = new HashSet<>(entityIds);
				missing.removeIf((id) -> this.scopeMemo.containsKey(new ScopeKey(type, id)));
				if (missing.isEmpty()) {
					continue;
				}
				Set<Integer> found = this.scopes.inScope(this.anchor, type, new ArrayList<>(missing));
				for (Integer id : missing) {
					this.scopeMemo.put(new ScopeKey(type, id), found.contains(id));
				}
			}
		}

		private boolean inScopeForRead(UUID propertyDefId, int entityId) {
			return scope(propertyDefId).map((scope) -> this.scopeMemo.computeIfAbsent(
					new ScopeKey(scope.scopingType(), entityId),
					(key) -> this.scopes.inScope(scope.anchor(), scope.scopingType(), entityId))).orElse(false);
		}

		/**
		 * Whether the principal may read a value of the property that belongs to no entity yet,
		 * such as a value of a delta {@code new} (issue #256, design D1 of s13-issue-fixes): like
		 * {@link #readable}, but a {@code connection-scoped} property only through the override,
		 * because no entity can be in the caller's scope.
		 */
		public boolean readableWithoutEntity(UUID propertyDefId) {
			return this.override || allowed(propertyDefId, false);
		}

		/**
		 * Whether the principal may read the values of the property for every entity, as an
		 * aggregate needs it (design D4 of us-056-kpi-and-chart-widgets): the property is public,
		 * or role-restricted with a read role. A {@code connection-scoped} property is never
		 * readable completely, with an account link or not, and an override role does not change
		 * that, because an aggregate is no audited read of values.
		 */
		public boolean readableCompletely(UUID propertyDefId) {
			return allowed(propertyDefId, false);
		}

		/** Whether the principal may write the values of the property. */
		public boolean writable(UUID propertyDefId) {
			return allowed(propertyDefId, true);
		}

		/** Whether the property's visibility is anything but {@code public}. */
		public boolean restricted(UUID propertyDefId) {
			PropertyVisibility.Visibility visibility = this.visibilities.get(propertyDefId);
			return visibility != null && !PropertyVisibility.PUBLIC.equals(visibility.mode());
		}

		/** Whether a definition with this ID exists, retired ones included; a deleted one does not (US-182). */
		public boolean known(UUID propertyDefId) {
			return this.visibilities.containsKey(propertyDefId);
		}

		/** Whether the property is {@code connection-scoped}. */
		public boolean connectionScoped(UUID propertyDefId) {
			PropertyVisibility.Visibility visibility = this.visibilities.get(propertyDefId);
			return visibility != null && PropertyVisibility.CONNECTION_SCOPED.equals(visibility.mode());
		}

		private boolean allowed(UUID propertyDefId, boolean write) {
			PropertyVisibility.Visibility visibility = this.visibilities.get(propertyDefId);
			if (visibility == null || PropertyVisibility.PUBLIC.equals(visibility.mode())) {
				return true;
			}
			if (!PropertyVisibility.ROLE_RESTRICTED.equals(visibility.mode())) {
				return false;
			}
			List<String> granted = write ? visibility.writeRoles() : visibility.readRoles();
			return granted.stream().anyMatch(this.roles::contains);
		}

	}

	/** The access of the principal under the current visibility and its effective roles. */
	public Snapshot of(OeaPrincipal principal) {
		Integer anchor = (principal.personId() != null) ? this.links.anchor(principal.personId()) : null;
		Set<String> roles = new HashSet<>(this.permissions.roles(principal));
		boolean override = this.override.roles().stream().anyMatch(roles::contains);
		return new Snapshot(this.visibility.all(), roles, anchor, this.scopes, override);
	}

	/** An access for given roles, e.g. for tests and system writes. */
	public Snapshot of(Set<String> roles) {
		return new Snapshot(this.visibility.all(), roles);
	}

}
