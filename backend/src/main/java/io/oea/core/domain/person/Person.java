package io.oea.core.domain.person;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** A human account or a service account (business object person). */
@Entity
@Table(name = "persons")
public class Person {

	public enum Status {

		INVITED, ACTIVE, INACTIVE, OFFBOARDED

	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** The version for optimistic locking; raised by the writes of the application layer (ADR-052), never by JPA. */
	@Column(name = "version", insertable = false, updatable = false)
	private int version = 1;

	@Column(name = "person_type", nullable = false, updatable = false)
	private String personType;

	@Column(nullable = false)
	private String name;

	private String email;

	@Column(nullable = false)
	private String status;

	@Column(name = "status_changed_at", nullable = false)
	private Instant statusChangedAt;

	@Column(name = "status_changed_by_admin_id")
	private UUID statusChangedByAdminId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** The linked element of the EA model (ADR-032 DM-7); written only by the account link. */
	@Column(name = "entity_id", insertable = false, updatable = false)
	private Integer entityId;

	/** The element linked through the account mapping (V53); written only by the recomputation. */
	@Column(name = "mapped_entity_id", insertable = false, updatable = false)
	private Integer mappedEntityId;

	protected Person() {
	}

	/** A human account in status {@code invited} (pre-provisioning). */
	public static Person invited(String name, String email, UUID byAdminId, Instant now) {
		Person person = new Person();
		person.personType = "human";
		person.name = name;
		person.email = email;
		person.status = "invited";
		person.statusChangedAt = now;
		person.statusChangedByAdminId = byAdminId;
		person.createdAt = now;
		return person;
	}

	/** First successful login of an invited person (REQ-007); returns true if the status changed. */
	public boolean activateOnFirstLogin(Instant now) {
		if (!"invited".equals(this.status)) {
			return false;
		}
		this.status = "active";
		this.statusChangedAt = now;
		this.statusChangedByAdminId = null;
		return true;
	}

	/** Persons in status {@code invited} or {@code active} may log in (REQ-004). */
	public boolean mayLogIn() {
		return "invited".equals(this.status) || "active".equals(this.status);
	}

	public Long getId() {
		return this.id;
	}

	public String getPersonType() {
		return this.personType;
	}

	public String getName() {
		return this.name;
	}

	public String getEmail() {
		return this.email;
	}

	public Status getStatus() {
		return Status.valueOf(this.status.toUpperCase(Locale.ROOT));
	}

	public Integer getEntityId() {
		return this.entityId;
	}

	public Integer getMappedEntityId() {
		return this.mappedEntityId;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

	public int getVersion() {
		return this.version;
	}

}
