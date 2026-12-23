package io.oea.app.security;

import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.domain.auth.LoginSession;
import io.oea.core.domain.auth.SystemAdminAccount;
import io.oea.core.domain.person.Person;
import io.oea.core.repository.LoginSessionRepository;
import io.oea.core.repository.PersonRepository;
import io.oea.core.repository.SystemAdminAccountRepository;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, authenticates and ends sessions (design D1, D2). The cookie value is 256 random
 * bits; only its SHA-256 is stored. The CSRF token is derived from the cookie value.
 */
@Service
public class Sessions {

	private static final SecureRandom RANDOM = new SecureRandom();

	private final LoginSessionRepository sessions;

	private final SystemAdminAccountRepository accounts;

	private final PersonRepository persons;

	private final SessionProperties properties;

	private final AuditWriter audit;

	private final ObjectProvider<IdpSessionRefresh> idpRefresh;

	private final Clock clock;

	public Sessions(LoginSessionRepository sessions, SystemAdminAccountRepository accounts, PersonRepository persons,
			SessionProperties properties, AuditWriter audit, ObjectProvider<IdpSessionRefresh> idpRefresh,
			Clock clock) {
		this.sessions = sessions;
		this.accounts = accounts;
		this.persons = persons;
		this.properties = properties;
		this.audit = audit;
		this.idpRefresh = idpRefresh;
		this.clock = clock;
	}

	/** A new session with its secrets; the token goes into the cookie, never into the database. */
	public record NewSession(String token, String csrfToken, OeaPrincipal principal) {
	}

	@Transactional
	public NewSession createForSystemAdmin(SystemAdminAccount account, boolean secondFactorVerified, String clientIp,
			String userAgent) {
		String token = randomToken();
		Instant now = this.clock.instant();
		LoginSession session = this.sessions.save(LoginSession.forSystemAdmin(account.getId(), hash(token),
				secondFactorVerified ? "password-totp" : "password", secondFactorVerified, now,
				this.properties.absoluteLifetime(), clientIp, userAgent));
		return new NewSession(token, csrfToken(token), principal(session, account));
	}

	/** New session of a person established through an OIDC provider (US-001, design D6). */
	@Transactional
	public NewSession createForPerson(Person person, UUID authProviderId, boolean secondFactorVerified,
			String clientIp, String userAgent) {
		String token = randomToken();
		Instant now = this.clock.instant();
		// flushed at once: the derived roles are written with plain SQL in the same transaction
		LoginSession session = this.sessions.saveAndFlush(LoginSession.forPerson(person.getId(), authProviderId,
				hash(token), secondFactorVerified, now, this.properties.absoluteLifetime(), clientIp, userAgent));
		return new NewSession(token, csrfToken(token), new OeaPrincipal(OeaPrincipal.Type.PERSON, null, person.getId(),
				person.getName(), session.getId(), secondFactorVerified, now));
	}

	/**
	 * New session of a person after a local login (US-011, design D2/D4 of
	 * us-011-local-password): second-factor-verified for every method but {@code password}
	 * (design D4 of us-021-person-totp, design D4 of us-022-passkeys).
	 */
	@Transactional
	public NewSession createForPersonPassword(Person person, String requiredAction, String authMethod,
			String clientIp, String userAgent) {
		String token = randomToken();
		Instant now = this.clock.instant();
		LoginSession session = this.sessions.saveAndFlush(LoginSession.forPersonPassword(person.getId(), hash(token),
				requiredAction, authMethod, now, this.properties.absoluteLifetime(), clientIp, userAgent));
		return new NewSession(token, csrfToken(token), new OeaPrincipal(OeaPrincipal.Type.PERSON, null, person.getId(),
				person.getName(), session.getId(), !"password".equals(authMethod), now, requiredAction));
	}

	/** Lifts the required action of a session after the password change (REQ-173 AC2). */
	@Transactional
	public void clearRequiredAction(UUID sessionId) {
		this.sessions.findById(sessionId).ifPresent(LoginSession::clearRequiredAction);
	}

	/** The session must enroll a second factor before anything else (US-031 AC2). */
	@Transactional
	public void requireSecondFactorEnrollment(UUID sessionId) {
		this.sessions.findById(sessionId).ifPresent(LoginSession::requireSecondFactorEnrollment);
	}

	/** The principal of an active session, or empty for unknown, revoked or expired sessions. */
	@Transactional
	public Optional<OeaPrincipal> authenticate(String token) {
		return authenticate(token, true);
	}

	/**
	 * As {@link #authenticate(String)}; with {@code touch} false the request is no activity of the session
	 * (a background read, design D5 of us-167-live-views): every other rule stays, an expired session is
	 * refused and the IdP evaluation runs.
	 */
	@Transactional
	public Optional<OeaPrincipal> authenticate(String token, boolean touch) {
		if (token == null || token.isBlank()) {
			return Optional.empty();
		}
		Instant now = this.clock.instant();
		Optional<LoginSession> found = this.sessions.findByTokenHash(hash(token));
		if (found.isEmpty()) {
			return Optional.empty();
		}
		LoginSession session = found.get();
		if (!session.isActive(now, this.properties.idleTimeout())) {
			if (session.getRevokedAt() == null) {
				session.revoke("expired", null, now);
			}
			return Optional.empty();
		}
		if ("oidc".equals(session.getAuthMethod())) {
			// the session ends with the IdP refresh token (owner decision 2026-10-15, REQ-001)
			boolean usable = !session.isIdpTokenExpired(now);
			if (usable && session.isIdpEvaluationDue(now, IdpRoles.MAXIMUM_AGE)) {
				IdpSessionRefresh refresh = this.idpRefresh.getIfAvailable();
				usable = refresh == null || refresh.refreshIfDue(session);
			}
			if (!usable) {
				end(session, "idp-refresh-failed", now);
				return Optional.empty();
			}
		}
		if (touch) {
			session.touch(now);
		}
		if (session.getPersonId() != null) {
			return this.persons.findById(session.getPersonId())
				.filter((person) -> person.getStatus() == Person.Status.ACTIVE
						|| person.getStatus() == Person.Status.INVITED)
				.map((person) -> new OeaPrincipal(OeaPrincipal.Type.PERSON, null, person.getId(), person.getName(),
						session.getId(), session.isSecondFactorVerified(), session.getAuthenticatedAt(),
						session.getRequiredAction()));
		}
		// a deactivated account has no valid session (US-019), even if a revocation was missed
		return this.accounts.findById(session.getSystemAdminAccountId())
			.filter(SystemAdminAccount::canLogIn)
			.map((account) -> principal(session, account));
	}

	/**
	 * The login sessions among {@code sessionIds} that are no longer valid, by the rules of
	 * {@link #authenticate} (not revoked, idle and absolute lifetime, IdP token, person active or
	 * invited, account can log in), checked without side effects: the sessions are neither touched nor
	 * refreshed at the IdP nor revoked (design D5 of us-161-collaboration-presence). One query per
	 * kind of subject, independent of the number of sessions.
	 */
	@Transactional(readOnly = true)
	public Set<UUID> invalid(Collection<UUID> sessionIds) {
		if (sessionIds.isEmpty()) {
			return Set.of();
		}
		Instant now = this.clock.instant();
		Map<UUID, LoginSession> found = new HashMap<>();
		for (LoginSession session : this.sessions.findAllById(sessionIds)) {
			found.put(session.getId(), session);
		}
		Set<Long> personIds = new HashSet<>();
		Set<UUID> accountIds = new HashSet<>();
		for (LoginSession session : found.values()) {
			if (session.getPersonId() != null) {
				personIds.add(session.getPersonId());
			}
			else if (session.getSystemAdminAccountId() != null) {
				accountIds.add(session.getSystemAdminAccountId());
			}
		}
		Map<Long, Person> persons = new HashMap<>();
		this.persons.findAllById(personIds).forEach((person) -> persons.put(person.getId(), person));
		Map<UUID, SystemAdminAccount> accounts = new HashMap<>();
		this.accounts.findAllById(accountIds).forEach((account) -> accounts.put(account.getId(), account));
		Set<UUID> invalid = new HashSet<>();
		for (UUID id : sessionIds) {
			LoginSession session = found.get(id);
			boolean valid = session != null && session.isActive(now, this.properties.idleTimeout())
					&& !("oidc".equals(session.getAuthMethod()) && session.isIdpTokenExpired(now));
			if (valid && session.getPersonId() != null) {
				Person person = persons.get(session.getPersonId());
				valid = person != null
						&& (person.getStatus() == Person.Status.ACTIVE || person.getStatus() == Person.Status.INVITED);
			}
			else if (valid) {
				SystemAdminAccount account = accounts.get(session.getSystemAdminAccountId());
				valid = account != null && account.canLogIn();
			}
			if (!valid) {
				invalid.add(id);
			}
		}
		return invalid;
	}

	/**
	 * The reason each of the sessions ended for, of those among {@code sessionIds} that are no longer valid
	 * ({@link #invalid}), as the {@code reason} of the event {@code session_ended}: {@code logout},
	 * {@code idle-timeout}, {@code lifetime-expired}, otherwise {@code revoked}. Without side effects.
	 */
	@Transactional(readOnly = true)
	public Map<UUID, String> endReasons(Collection<UUID> sessionIds) {
		Set<UUID> invalid = invalid(sessionIds);
		Map<UUID, String> reasons = new HashMap<>();
		if (invalid.isEmpty()) {
			return reasons;
		}
		Instant now = this.clock.instant();
		Map<UUID, LoginSession> found = new HashMap<>();
		for (LoginSession session : this.sessions.findAllById(invalid)) {
			found.put(session.getId(), session);
		}
		for (UUID id : invalid) {
			LoginSession session = found.get(id);
			String reason = "revoked";
			if (session != null) {
				if (session.getRevokedAt() != null) {
					reason = switch (String.valueOf(session.getRevokedReason())) {
						case "logout" -> "logout";
						case "expired" -> "idle-timeout";
						case "refresh-reuse" -> "refresh-reuse";
						default -> "revoked";
					};
				}
				else if (!now.isBefore(session.getAbsoluteExpiresAt())) {
					reason = "lifetime-expired";
				}
				else if (!session.isActive(now, this.properties.idleTimeout())) {
					reason = "idle-timeout";
				}
			}
			reasons.put(id, reason);
		}
		return reasons;
	}

	/**
	 * Counts input in an open collaboration session as activity of the login sessions (REQ-165): each
	 * session that is still active is touched, with the 60 s throttle of {@link LoginSession#touch}.
	 */
	@Transactional
	public void recordActivity(Collection<UUID> sessionIds) {
		Instant now = this.clock.instant();
		for (LoginSession session : this.sessions.findAllById(sessionIds)) {
			if (session.isActive(now, this.properties.idleTimeout())) {
				session.touch(now);
			}
		}
	}

	private void end(LoginSession session, String reason, Instant now) {
		session.revoke(reason, null, now);
		this.audit.append(new AuditEvent("session.revoked", AuditEvent.Category.SECURITY, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, AuditEvent.Actor.system(), "session",
				session.getId().toString(), Map.of("reason", reason)));
	}

	/** Second factor confirmed in the running session (design D7, ADR-042). */
	@Transactional
	public void confirmSecondFactor(UUID sessionId) {
		this.sessions.findById(sessionId).ifPresent((session) -> session.confirmSecondFactor(this.clock.instant()));
	}

	/** Logout (REQ-164 AC1): the session is never accepted again. */
	@Transactional
	public void logout(OeaPrincipal principal) {
		this.sessions.findById(principal.sessionId())
			.ifPresent((session) -> session.revoke("logout", principal.systemAdminAccountId(), principal.personId(),
					this.clock.instant()));
		this.audit.append(new AuditEvent("auth.logout", AuditEvent.Category.SECURITY, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, actor(principal), "session",
				principal.sessionId().toString(), Map.of()));
	}

	/** CSRF token of a session: HMAC-SHA256 of the cookie value (signed double submit, D2). */
	public static String csrfToken(String token) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.US_ASCII), "HmacSHA256"));
			return Base64.getUrlEncoder()
				.withoutPadding()
				.encodeToString(mac.doFinal("oea-csrf".getBytes(StandardCharsets.US_ASCII)));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

	public static AuditEvent.Actor actor(OeaPrincipal principal) {
		return switch (principal.type()) {
			case SYSTEM_ADMIN_ACCOUNT -> AuditEvent.Actor.systemAdminAccount(principal.systemAdminAccountId());
			case SERVICE_ACCOUNT -> AuditEvent.Actor.serviceAccount(principal.personId(), principal.clientId());
			case PERSON -> new AuditEvent.Actor("person", principal.personId(), null);
		};
	}

	public Duration absoluteLifetime() {
		return this.properties.absoluteLifetime();
	}

	static byte[] hash(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String randomToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static OeaPrincipal principal(LoginSession session, SystemAdminAccount account) {
		return new OeaPrincipal(OeaPrincipal.Type.SYSTEM_ADMIN_ACCOUNT, account.getId(), null, account.getLoginName(),
				session.getId(), session.isSecondFactorVerified(), session.getAuthenticatedAt(),
				session.getRequiredAction());
	}

}
