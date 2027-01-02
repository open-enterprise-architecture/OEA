package io.oea.app.access;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.SessionProperties;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.core.access.CredentialStore;
import io.oea.core.access.PersonStore;
import io.oea.core.access.RoleStore;
import io.oea.core.access.SessionStore;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the access of a person consists of, and the elements an account can be linked to, for the
 * page of a person (US-191; design D1, D2 of us-191-administer-persons). Read only; the rules
 * themselves stay with the services that change something.
 */
@Service
public class PersonAccess {

	/** The most elements of a search. */
	public static final int MAX_CANDIDATES = 50;

	/** The shortest and the longest text of a search, after trimming. */
	static final int MIN_SEARCH = 2;

	static final int MAX_SEARCH = 100;

	private final PersonStore persons;

	private final CredentialStore credentials;

	private final SessionStore sessions;

	private final RoleStore roles;

	private final PasswordPolicies policies;

	private final SessionProperties sessionProperties;

	private final Clock clock;

	public PersonAccess(PersonStore persons, CredentialStore credentials, SessionStore sessions, RoleStore roles,
			PasswordPolicies policies, SessionProperties sessionProperties, Clock clock) {
		this.persons = persons;
		this.credentials = credentials;
		this.sessions = sessions;
		this.roles = roles;
		this.policies = policies;
		this.sessionProperties = sessionProperties;
		this.clock = clock;
	}

	/** The password of a person: none, chosen by the person, or set by an administrator. */
	public enum Password {

		NONE, OWN, TEMPORARY

	}

	/** An element that stands for a person. */
	public record Element(int entityId, String name, String typeName, boolean deleted) {

		static Element of(PersonStore.PersonElement element) {
			return new Element(element.entityId(), element.name(), element.typeName(), element.deleted());
		}

	}

	/** The access of a person; {@code element} is {@code null} without a link. */
	public record View(boolean passwordLoginPossible, Password password, Instant passwordExpiresAt, int secondFactors,
			int openSessions, int roleAssignments, boolean resetRestricted, Element element) {
	}

	/** The elements found; {@code more} if others match too. */
	public record Found(List<Element> items, boolean more) {
	}

	/**
	 * The access of a human person.
	 * @throws NoSuchElementException for an unknown person and for a service account
	 */
	@Transactional(readOnly = true)
	public View of(OeaPrincipal principal, long personId) {
		this.persons.personType(personId)
			.filter("human"::equals)
			.orElseThrow(() -> new NoSuchElementException("no person " + personId));
		Instant now = this.clock.instant();
		Optional<CredentialStore.PasswordKind> password = this.credentials.activePasswordKind(personId);
		return new View(this.policies.personPasswordLoginPossible(),
				password.map((kind) -> "self-set".equals(kind.origin()) ? Password.OWN : Password.TEMPORARY)
					.orElse(Password.NONE),
				password.map(CredentialStore.PasswordKind::expiresAt).orElse(null),
				this.credentials.countActiveSecondFactors(personId),
				this.sessions.countOpenOfPerson(personId, now, now.minus(this.sessionProperties.idleTimeout())),
				this.roles.countUnexpiredAssignments(personId, now),
				principal.type() != OeaPrincipal.Type.SYSTEM_ADMIN_ACCOUNT
						&& this.roles.holdsAdminClassPermission(personId, now),
				this.persons.linkedElement(personId).map(Element::of).orElse(null));
	}

	/**
	 * The active person elements without an account whose name contains the text.
	 * @throws InvalidRequestFieldException for a text outside 2 to 100 characters
	 */
	@Transactional(readOnly = true)
	public Found linkCandidates(String text) {
		String trimmed = (text != null) ? text.strip() : "";
		int length = trimmed.codePointCount(0, trimmed.length());
		if (length < MIN_SEARCH || length > MAX_SEARCH) {
			throw new InvalidRequestFieldException("q", "The search text needs 2 to 100 characters.");
		}
		List<Element> found = this.persons.linkCandidates(trimmed, MAX_CANDIDATES + 1).stream().map(Element::of).toList();
		boolean more = found.size() > MAX_CANDIDATES;
		return new Found(more ? found.subList(0, MAX_CANDIDATES) : found, more);
	}

}
