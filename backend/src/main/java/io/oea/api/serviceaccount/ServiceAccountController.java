package io.oea.api.serviceaccount;

import io.oea.api.IfMatch;
import io.oea.api.generated.ServiceAccountsApi;
import io.oea.api.generated.model.ServiceAccount;
import io.oea.api.generated.model.ServiceAccountCreated;
import io.oea.api.generated.model.ServiceAccountRotation;
import io.oea.api.generated.model.ServiceAccountWrite;
import io.oea.app.access.ServiceAccounts;
import io.oea.app.security.OeaPrincipal;
import io.oea.config.security.ConditionsEnforcedByHandler;
import io.oea.config.security.OeaAuthentication;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service accounts for external systems and their credentials (us-142-service-accounts). Split
 * from the former {@code AdminController} by the change api-admin-tag-split (issue #271).
 */
@RestController
public class ServiceAccountController implements ServiceAccountsApi {

	private final ServiceAccounts serviceAccounts;

	/**
	 * Probe of the role conditions of the service account operations: a role with
	 * {@code service-account:manage} without {@code role:assign}, which no built-in role is, and a
	 * service account without roles; both are created by the probe test.
	 */
	public static final String PROBE_ACCOUNT_MANAGER = "probe-account-manager";

	public static final String PROBE_SERVICE_ACCOUNT = "00000000-0000-4000-8000-00000000a11c";

	public ServiceAccountController(ServiceAccounts serviceAccounts) {
		this.serviceAccounts = serviceAccounts;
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

	private static <T> ResponseEntity<T> versioned(T body) {
		int version = switch (body) {
			case ServiceAccount value -> value.getVersion();
			default -> throw new IllegalArgumentException("not a versioned resource: " + body);
		};
		return ResponseEntity.ok().eTag(IfMatch.etag(version)).body(body);
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
