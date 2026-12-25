package io.oea.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The head of the audit chain, read as the state key of data that the live views announce (design D3
 * of us-172-message-log): every change a live view announces is an audit event of the same transaction, and
 * the chain sequence is assigned under the lock of {@code audit.chain_head} until commit, so it grows in
 * commit order. ADR-051: audit SQL stays in this package.
 */
@Component
public class AuditHead {

	private final JdbcTemplate jdbc;

	public AuditHead(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** The highest chain sequence of the audit events committed so far, 0 without one. */
	public long sequence() {
		Long head = this.jdbc.queryForObject("SELECT coalesce(max(chain_seq), 0) FROM audit.events", Long.class);
		return (head != null) ? head : 0;
	}

}
