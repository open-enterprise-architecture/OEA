package io.oea.app.diagram.collaboration;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * The tokens of uploaded values (design D13 of us-162-diagram-co-editing): random, single use, bound to the person, the login
 * session, the diagram, the entity and the property, valid for 60 s, held in memory (one node, ADR-047).
 */
@Component
public class CollaborationValueTokens {

	/** How long a token is valid. */
	public static final Duration VALIDITY = Duration.ofSeconds(60);

	/** Unused tokens one person holds at most. */
	public static final int PER_PERSON = 5;

	/** What a token is bound to, and the value it holds. */
	public record Binding(long personId, UUID sessionId, UUID diagramId, int entityId, UUID propertyDefId) {
	}

	private record Entry(Binding binding, String value, Instant expiresAt) {
	}

	/** An issued token with its expiry. */
	public record Issued(String token, Instant expiresAt) {
	}

	private final SecureRandom random = new SecureRandom();

	private final Map<String, Entry> tokens = new ConcurrentHashMap<>();

	private final Clock clock;

	public CollaborationValueTokens(Clock clock) {
		this.clock = clock;
	}

	/** Issues a token; empty when the person already holds {@value #PER_PERSON} unused tokens. */
	public synchronized Optional<Issued> issue(Binding binding, String value) {
		Instant now = this.clock.instant();
		long held = this.tokens.values()
			.stream()
			.filter((entry) -> entry.binding().personId() == binding.personId() && entry.expiresAt().isAfter(now))
			.count();
		if (held >= PER_PERSON) {
			return Optional.empty();
		}
		byte[] bytes = new byte[32];
		this.random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		Instant expires = now.plus(VALIDITY);
		this.tokens.put(token, new Entry(binding, value, expires));
		return Optional.of(new Issued(token, expires));
	}

	/** The value of the token when it is valid and bound exactly to {@code binding}; the token stays. */
	public Optional<String> peek(String token, Binding binding) {
		Entry entry = this.tokens.get(token);
		if (entry == null || !entry.expiresAt().isAfter(this.clock.instant()) || !entry.binding().equals(binding)) {
			return Optional.empty();
		}
		return Optional.of(entry.value());
	}

	/** Uses the token up. */
	public void consume(String token) {
		this.tokens.remove(token);
	}

	/** Drops the expired tokens; called by the sweep. */
	public void dropExpired() {
		Instant now = this.clock.instant();
		this.tokens.values().removeIf((entry) -> !entry.expiresAt().isAfter(now));
	}

}
