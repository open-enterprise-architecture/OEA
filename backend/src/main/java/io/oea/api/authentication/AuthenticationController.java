package io.oea.api.authentication;

import io.oea.api.ContractViolationResponse;
import io.oea.api.IfMatch;
import io.oea.api.generated.AuthenticationApi;
import io.oea.api.generated.model.AuthProvider;
import io.oea.api.generated.model.AuthProviderWrite;
import io.oea.api.generated.model.PasswordPolicy;
import io.oea.api.generated.model.PasswordPolicyFloors;
import io.oea.api.generated.model.SecondFactorPolicy;
import io.oea.api.generated.model.SystemAdminAccountState;
import io.oea.app.access.AuthProviders;
import io.oea.app.access.LocalAdminAccount;
import io.oea.app.access.PasswordPolicies;
import io.oea.app.access.SecondFactorPolicies;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.OeaAuthentication;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authentication administration: OIDC providers (design D10 of us-013-system-admin-login;
 * deleting and testing a provider are not implemented, a provider is deactivated with
 * {@code enabled: false}), the local system administrator account, the password policy
 * (us-027-password-administration) and the second-factor policy (us-031-second-factor-enforcement).
 * Split from the former {@code AdminController} by the change api-admin-tag-split (issue #271).
 */
@RestController
public class AuthenticationController implements AuthenticationApi {

	private final AuthProviders providers;

	private final LocalAdminAccount localAdmin;

	private final PasswordPolicies policies;

	private final SecondFactorPolicies secondFactorPolicies;

	public AuthenticationController(AuthProviders providers, LocalAdminAccount localAdmin,
			PasswordPolicies policies, SecondFactorPolicies secondFactorPolicies) {
		this.providers = providers;
		this.localAdmin = localAdmin;
		this.policies = policies;
		this.secondFactorPolicies = secondFactorPolicies;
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
	public ResponseEntity<List<AuthProvider>> listAuthProviders() {
		return ResponseEntity.ok(this.providers.list().stream().map(AuthenticationController::provider).toList());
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
				!Boolean.FALSE.equals(request.getEnabled()), Boolean.TRUE.equals(request.getOnlineTokenValidation()),
				request.getClaimMappings());
	}

	private static AuthProvider provider(AuthProviders.Provider provider) {
		return new AuthProvider(provider.version(), provider.id(), provider.name(), AuthProvider.TypeEnum.OIDC,
				provider.enabled(), provider.onlineTokenValidation())
			.vendor(AuthProvider.VendorEnum.fromValue(provider.vendor()))
			.issuerUrl(provider.issuer())
			.clientId(provider.clientId())
			.scopes(provider.scopes())
			.clientSecretSet(provider.clientSecretSet());
	}

	private static <T> ResponseEntity<T> versioned(T body) {
		int version = switch (body) {
			case SecondFactorPolicy value -> value.getVersion();
			case PasswordPolicy value -> value.getVersion();
			case AuthProvider value -> value.getVersion();
			default -> throw new IllegalArgumentException("not a versioned resource: " + body);
		};
		return ResponseEntity.ok().eTag(IfMatch.etag(version)).body(body);
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
