package io.oea.api.admin;

import io.oea.api.ContractViolationResponse;
import io.oea.api.IfMatch;
import io.oea.api.generated.AdminApi;
import io.oea.api.generated.model.AuthProvider;
import io.oea.api.generated.model.AuthProviderWrite;
import io.oea.api.generated.model.HistoryVisibility;
import io.oea.api.generated.model.HistoryVisibilityEntry;
import io.oea.api.generated.model.HistoryVisibilityUpdate;
import io.oea.api.generated.model.ImportMetamodelPackageRequest;
import io.oea.api.generated.model.ImportResult;
import io.oea.api.generated.model.PasswordPolicy;
import io.oea.api.generated.model.PasswordPolicyFloors;
import io.oea.api.generated.model.PersonMetatype;
import io.oea.api.generated.model.PropertyVisibilityEntry;
import io.oea.api.generated.model.PropertyVisibilityOverride;
import io.oea.api.generated.model.SecondFactorPolicy;
import io.oea.api.generated.model.ServiceAccount;
import io.oea.api.generated.model.ServiceAccountCreated;
import io.oea.api.generated.model.ServiceAccountRotation;
import io.oea.api.generated.model.ServiceAccountWrite;
import io.oea.api.generated.model.StarterPackage;
import io.oea.api.generated.model.SystemAdminAccountState;
import io.oea.app.access.AuthProviders;
import io.oea.app.access.LocalAdminAccount;
import io.oea.app.access.PasswordPolicies;
import io.oea.app.access.SecondFactorPolicies;
import io.oea.app.access.ServiceAccounts;
import io.oea.app.metamodel.HistoryVisibility.Entry;
import io.oea.app.metamodel.PackageImporter;
import io.oea.app.metamodel.PersonMetatypes;
import io.oea.app.metamodel.PropertyVisibility;
import io.oea.app.metamodel.StarterPackages;
import io.oea.app.metamodel.VisibilityOverride;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.ConditionsEnforcedByHandler;
import io.oea.config.security.OeaAuthentication;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;


/**
 * Administration: OIDC providers (design D10 of us-013-system-admin-login; deleting and testing
 * a provider are not implemented, a provider is deactivated with {@code enabled: false}) and
 * metamodel package imports (us-033-import-metamodel), the password policy
 * (us-027-password-administration), the second-factor policy (us-031-second-factor-enforcement)
 * the history visibility (us-098-entity-history D3) and the service accounts
 * (us-142-service-accounts).
 */
@RestController
public class AdminController implements AdminApi {

	private final AuthProviders providers;

	private final PackageImporter packageImporter;

	private final StarterPackages starterPackages;

	private final LocalAdminAccount localAdmin;

	private final PasswordPolicies policies;

	private final SecondFactorPolicies secondFactorPolicies;

	private final PropertyVisibility visibility;

	private final PersonMetatypes personMetatypes;

	private final io.oea.app.metamodel.PersonLinkMappings linkMappings;

	private final VisibilityOverride override;

	private final io.oea.app.metamodel.HistoryVisibility historyVisibility;

	private final ServiceAccounts serviceAccounts;

	/**
	 * Probe of the role conditions of the service account operations: a role with
	 * {@code service-account:manage} without {@code role:assign}, which no built-in role is, and a
	 * service account without roles; both are created by the probe test.
	 */
	public static final String PROBE_ACCOUNT_MANAGER = "probe-account-manager";

	public static final String PROBE_SERVICE_ACCOUNT = "00000000-0000-4000-8000-00000000a11c";

	public AdminController(AuthProviders providers, PackageImporter packageImporter,
			StarterPackages starterPackages, LocalAdminAccount localAdmin, PasswordPolicies policies,
			SecondFactorPolicies secondFactorPolicies, PropertyVisibility visibility, PersonMetatypes personMetatypes,
			VisibilityOverride override, io.oea.app.metamodel.HistoryVisibility historyVisibility,
			ServiceAccounts serviceAccounts, io.oea.app.metamodel.PersonLinkMappings linkMappings) {
		this.linkMappings = linkMappings;
		this.historyVisibility = historyVisibility;
		this.serviceAccounts = serviceAccounts;
		this.personMetatypes = personMetatypes;
		this.override = override;
		this.providers = providers;
		this.packageImporter = packageImporter;
		this.starterPackages = starterPackages;
		this.localAdmin = localAdmin;
		this.policies = policies;
		this.secondFactorPolicies = secondFactorPolicies;
		this.visibility = visibility;
	}

	@Override
	public ResponseEntity<PersonMetatype> getPersonMetatype() {
		return versioned(personMetatype(this.personMetatypes.get()));
	}

	@Override
	public ResponseEntity<PersonMetatype> setPersonMetatype(String ifMatch, PersonMetatype request) {
		return versioned(personMetatype(
				this.personMetatypes.set(principal(), request.getMetatypeId(), IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<PropertyVisibilityOverride> getPropertyVisibilityOverride() {
		return versioned(override(this.override.config()));
	}

	private static PropertyVisibilityOverride override(VisibilityOverride.Config config) {
		return new PropertyVisibilityOverride().roles(new LinkedHashSet<>(config.roles())).version(config.version());
	}

	@Override
	public ResponseEntity<PropertyVisibilityOverride> updatePropertyVisibilityOverride(String ifMatch,
			PropertyVisibilityOverride request) {
		return versioned(override(this.override.set(principal(),
				(request.getRoles() != null) ? request.getRoles() : java.util.Set.of(),
				IfMatch.expectedVersion(ifMatch))));
	}

	@Override
	public ResponseEntity<HistoryVisibility> getHistoryVisibility() {
		return versioned(historyVisibility(this.historyVisibility.config()));
	}

	@Override
	public ResponseEntity<HistoryVisibility> updateHistoryVisibility(String ifMatch, HistoryVisibilityUpdate request) {
		return versioned(historyVisibility(this.historyVisibility.update(principal(),
				request.getEntries()
					.stream()
					.map((entry) -> new Entry(entry.getRoleId(), entry.getMetatypeId(), entry.getMode()))
					.toList(),
				IfMatch.expectedVersion(ifMatch))));
	}

	private static HistoryVisibility historyVisibility(io.oea.app.metamodel.HistoryVisibility.Config config) {
		return new HistoryVisibility().entries(config.entries()
			.stream()
			.map((entry) -> new HistoryVisibilityEntry().roleId(entry.roleId())
				.metatypeId(entry.metatypeId())
				.mode(HistoryVisibilityEntry.ModeEnum.fromValue(entry.mode())))
			.toList()).version(config.version());
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.PersonLinkMapping> getPersonLinkMapping() {
		return versioned(linkMapping(this.linkMappings.get()));
	}

	@Override
	public ResponseEntity<io.oea.api.generated.model.PersonLinkMapping> updatePersonLinkMapping(String ifMatch,
			io.oea.api.generated.model.PersonLinkMapping request) {
		return versioned(linkMapping(this.linkMappings.set(principal(), request.getPropertyDefId(),
				(request.getAccountAttribute() != null) ? request.getAccountAttribute().getValue() : null,
				IfMatch.expectedVersion(ifMatch))));
	}

	private static io.oea.api.generated.model.PersonLinkMapping linkMapping(
			io.oea.app.metamodel.PersonLinkMappings.View view) {
		return new io.oea.api.generated.model.PersonLinkMapping(view.propertyDefId(),
				(view.accountAttribute() != null)
						? io.oea.api.generated.model.PersonLinkMapping.AccountAttributeEnum
							.fromValue(view.accountAttribute())
						: null)
			.propertyName(view.propertyName())
			.version(view.version());
	}

	private static PersonMetatype personMetatype(PersonMetatypes.View view) {
		return new PersonMetatype(view.metatypeId()).metatypeName(view.metatypeName()).version(view.version());
	}

	@Override
	public ResponseEntity<List<PropertyVisibilityEntry>> getPropertyVisibility() {
		return visibilityEntries(this.visibility.listing());
	}

	@Override
	public ResponseEntity<List<PropertyVisibilityEntry>> updatePropertyVisibility(String ifMatch,
			List<PropertyVisibilityEntry> entries) {
		List<PropertyVisibility.Change> changes = entries.stream()
			.map((entry) -> new PropertyVisibility.Change(entry.getPropertyDefId(),
					(entry.getVisibilityMode() != null) ? entry.getVisibilityMode().getValue() : null,
					(entry.getReadRoles() != null) ? List.copyOf(entry.getReadRoles()) : List.of(),
					(entry.getWriteRoles() != null) ? List.copyOf(entry.getWriteRoles()) : List.of(),
					entry.getScopingConnectionType()))
			.toList();
		return visibilityEntries(this.visibility.update(principal(), changes, IfMatch.expectedVersion(ifMatch)));
	}

	/** The entries as the body and the version of the configuration as the {@code ETag}. */
	private static ResponseEntity<List<PropertyVisibilityEntry>> visibilityEntries(PropertyVisibility.Listing listing) {
		return ResponseEntity.ok()
			.eTag(IfMatch.etag(listing.version()))
			.body(listing.entries().stream().map(AdminController::visibilityEntry).toList());
	}

	private static <T> ResponseEntity<T> versioned(T body) {
		int version = switch (body) {
			case PersonMetatype value -> value.getVersion();
			case PropertyVisibilityOverride value -> value.getVersion();
			case HistoryVisibility value -> value.getVersion();
			case io.oea.api.generated.model.PersonLinkMapping value -> value.getVersion();
			case SecondFactorPolicy value -> value.getVersion();
			case PasswordPolicy value -> value.getVersion();
			case AuthProvider value -> value.getVersion();
			case ServiceAccount value -> value.getVersion();
			default -> throw new IllegalArgumentException("not a versioned resource: " + body);
		};
		return ResponseEntity.ok().eTag(IfMatch.etag(version)).body(body);
	}

	/** One property's visibility as the contract's {@code PropertyVisibilityEntry} (us-124 D2). */
	private static PropertyVisibilityEntry visibilityEntry(PropertyVisibility.Entry entry) {
		PropertyVisibility.Visibility visibility = entry.visibility();
		return new PropertyVisibilityEntry(PropertyVisibilityEntry.VisibilityModeEnum.fromValue(visibility.mode()),
				new LinkedHashSet<>(visibility.readRoles()), new LinkedHashSet<>(visibility.writeRoles()),
				entry.propertyDefId())
			.scopingConnectionType(visibility.scopingType())
			.propertyName(entry.name())
			.label(entry.name())
			.metatypes(entry.metatypes());
	}

	@Override
	public ResponseEntity<SecondFactorPolicy> getSecondFactorPolicy() {
		return versioned(secondFactorPolicy(this.secondFactorPolicies.view()));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid second-factor policy", detail = "Some fields are invalid.")
	public ResponseEntity<SecondFactorPolicy> updateSecondFactorPolicy(String ifMatch, SecondFactorPolicy request) {
		return versioned(secondFactorPolicy(this.secondFactorPolicies.update(principal(), request.getEnforced(),
				request.getExemptRoles(), IfMatch.expectedVersion(ifMatch))));
	}

	private static SecondFactorPolicy secondFactorPolicy(SecondFactorPolicies.View view) {
		return new SecondFactorPolicy(view.enforced(), view.exemptRoles())
			.enforcedByOperator(view.enforcedByOperator())
			.version(view.version());
	}

	@Override
	public ResponseEntity<PasswordPolicy> getPasswordPolicy() {
		return versioned(policy(this.policies.view()));
	}

	@Override
	@ContractViolationResponse(status = 422, title = "Invalid password policy", detail = "Some fields are invalid.")
	public ResponseEntity<PasswordPolicy> updatePasswordPolicy(String ifMatch, PasswordPolicy request) {
		return versioned(policy(this.policies.update(principal(),
				new PasswordPolicies.Settings(request.getMinLength(), request.getRequireUppercase(),
						request.getRequireLowercase(), request.getRequireDigits(), request.getRequireSpecialChars(),
						request.getExpiryDays(), request.getHistoryCount(), request.getPersonPasswordLogin()),
				IfMatch.expectedVersion(ifMatch))));
	}

	private static PasswordPolicy policy(PasswordPolicies.View view) {
		PasswordPolicies.Settings settings = view.settings();
		return new PasswordPolicy(settings.minLength(), settings.requireUppercase(), settings.requireLowercase(),
				settings.requireDigits(), settings.requireSpecialChars(), settings.expiryDays(),
				settings.historyCount(), settings.personPasswordLogin())
			.personPasswordLoginPermitted(view.personPasswordLoginPermitted())
			.version(view.version())
			.floors(new PasswordPolicyFloors(view.floors().minLength(), view.floors().requireUppercase(),
					view.floors().requireLowercase(), view.floors().requireDigits(),
					view.floors().requireSpecialChars(), view.floors().maxExpiryDays(),
					view.floors().minHistoryCount()));
	}

	@Override
	public ResponseEntity<SystemAdminAccountState> getSystemAdminAccount() {
		return ResponseEntity.ok(account(this.localAdmin.state()));
	}

	@Override
	public ResponseEntity<SystemAdminAccountState> deactivateSystemAdminAccount() {
		return ResponseEntity.ok(account(this.localAdmin.deactivate(principal())));
	}

	private static SystemAdminAccountState account(LocalAdminAccount.State state) {
		return new SystemAdminAccountState(state.loginName(),
				SystemAdminAccountState.StatusEnum.fromValue(state.status()),
				time(state.createdAt()))
			.firstLoginAt(time(state.firstLoginAt()))
			.lastUsedAt(time(state.lastUsedAt()))
			.deactivatedAt(time(state.deactivatedAt()));
	}

	private static OffsetDateTime time(Instant instant) {
		return (instant != null) ? instant.atOffset(ZoneOffset.UTC) : null;
	}

	@Override
	public ResponseEntity<List<StarterPackage>> listStarterPackages() {
		return ResponseEntity.ok(this.starterPackages.list()
			.stream()
			.map((summary) -> {
				StarterPackages.Shipped shipped = summary.shipped();
				return new StarterPackage(shipped.packageId(), shipped.name(), shipped.version(), shipped.publisher(),
						shipped.description(), shipped.metatypeNames().size(), shipped.propertyDefinitionCount(),
						shipped.metatypeNames(), summary.imported()).importedVersion(summary.importedVersion());
			})
			.toList());
	}

	@Override
	public ResponseEntity<ImportResult> importStarterPackage(String packageId) {
		ImportMetamodelPackageRequest request = MetamodelPackages.read(this.starterPackages.get(packageId).content());
		// a conflict is answered by ApiExceptionHandler as package-conflict (issue #262 API-3)
		return ResponseEntity.ok(MetamodelPackages
			.result(this.packageImporter.importPackage(principal(), MetamodelPackages.definition(request))));
	}

	@Override
	@ContractViolationResponse(shape = ContractViolationResponse.Shape.PACKAGE, status = 422, title = "Invalid package",
			detail = "The package is not valid JSON or does not match the package format.")
	public ResponseEntity<ImportResult> importMetamodelPackage(ImportMetamodelPackageRequest request) {
		// a conflict is answered by ApiExceptionHandler as package-conflict (issue #262 API-3)
		return ResponseEntity.ok(MetamodelPackages
			.result(this.packageImporter.importPackage(principal(), MetamodelPackages.definition(request))));
	}

	@Override
	public ResponseEntity<List<AuthProvider>> listAuthProviders() {
		return ResponseEntity.ok(this.providers.list().stream().map(AdminController::provider).toList());
	}

	@Override
	public ResponseEntity<AuthProvider> getAuthProvider(UUID id) {
		return versioned(provider(this.providers.get(id)));
	}

	@Override
	public ResponseEntity<AuthProvider> createAuthProvider(AuthProviderWrite request) {
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(provider(this.providers.create(principal(), settings(request))));
	}

	@Override
	public ResponseEntity<AuthProvider> updateAuthProvider(UUID id, String ifMatch, AuthProviderWrite request) {
		return versioned(provider(this.providers.update(principal(), id, IfMatch.expectedVersion(ifMatch),
				settings(request))));
	}

	private static AuthProviders.Settings settings(AuthProviderWrite request) {
		return new AuthProviders.Settings(request.getType().getValue(),
				(request.getVendor() != null) ? request.getVendor().getValue() : null, request.getName(),
				request.getIssuerUrl(), request.getClientId(), request.getClientSecret(), request.getScopes(),
				!Boolean.FALSE.equals(request.getEnabled()), request.getClaimMappings());
	}

	private static AuthProvider provider(AuthProviders.Provider provider) {
		return new AuthProvider(provider.version(), provider.id(), provider.name(), AuthProvider.TypeEnum.OIDC,
				provider.enabled())
			.vendor(AuthProvider.VendorEnum.fromValue(provider.vendor()))
			.issuerUrl(provider.issuer())
			.clientId(provider.clientId())
			.scopes(provider.scopes())
			.clientSecretSet(provider.clientSecretSet());
	}

	@Override
	public ResponseEntity<List<ServiceAccount>> listServiceAccounts(Boolean active) {
		return ResponseEntity
			.ok(this.serviceAccounts.list(active).stream().map(ServiceAccountViews::account).toList());
	}

	@Override
	public ResponseEntity<ServiceAccount> getServiceAccount(UUID id) {
		return versioned(ServiceAccountViews.account(this.serviceAccounts.get(id)));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "ServiceAccounts.requireRoleAssign: roles in the body need role:assign",
			probeRole = PROBE_ACCOUNT_MANAGER, probeBody = """
					{"name": "probe-created", "roles": ["viewer"]}""")
	public ResponseEntity<ServiceAccountCreated> createServiceAccount(ServiceAccountWrite request) {
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(ServiceAccountViews
				.created(this.serviceAccounts.create(principal(), ServiceAccountViews.request(request))));
	}

	@Override
	@ConditionsEnforcedByHandler(value = "ServiceAccounts.requireRoleAssign: changed roles need role:assign",
			probeRole = PROBE_ACCOUNT_MANAGER, probeBody = """
					{"name": "probe-account", "roles": ["viewer"]}""",
			probePath = "/api/v1/admin/service-accounts/" + PROBE_SERVICE_ACCOUNT)
	public ResponseEntity<ServiceAccount> updateServiceAccount(UUID id, String ifMatch, ServiceAccountWrite request) {
		return versioned(ServiceAccountViews.account(this.serviceAccounts.update(principal(), id,
				IfMatch.expectedVersion(ifMatch), ServiceAccountViews.request(request))));
	}

	@Override
	public ResponseEntity<ServiceAccountCreated> rotateServiceAccountCredentials(UUID id,
			ServiceAccountRotation request) {
		Integer validity = (request != null) ? request.getSecretValidityDays() : null;
		return ResponseEntity.ok(ServiceAccountViews.created(this.serviceAccounts.rotate(principal(), id, validity)));
	}

	@Override
	public ResponseEntity<Void> deleteServiceAccount(UUID id, String ifMatch) {
		this.serviceAccounts.deactivate(principal(), id, IfMatch.expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
