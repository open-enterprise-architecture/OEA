package io.oea.app.live;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * The content of one {@code changes} event (design D2 of us-167-live-views): identifiers only. More than
 * {@link #LIMIT} identifiers of a kind are replaced by the mark {@code all} and empty lists.
 */
final class ChangesPayload {

	/** Identifiers of a kind an event lists (200 are listed, 201 make {@code all}). */
	static final int LIMIT = Collected.LIST_LIMIT;

	private final Map<Integer, UUID> entities = new LinkedHashMap<>();

	private final Set<UUID> catalogs = new LinkedHashSet<>();

	private final Set<UUID> dashboards = new LinkedHashSet<>();

	private final Set<UUID> solutions = new LinkedHashSet<>();

	private boolean all;

	static ChangesPayload everything() {
		ChangesPayload payload = new ChangesPayload();
		payload.all = true;
		return payload;
	}

	ChangesPayload entity(int id, UUID metatypeId) {
		this.entities.put(id, metatypeId);
		return normalize();
	}

	ChangesPayload catalog(UUID id) {
		this.catalogs.add(id);
		return normalize();
	}

	ChangesPayload dashboard(UUID id) {
		this.dashboards.add(id);
		return normalize();
	}

	/** A solution changed; named for holders of {@code entity:read} only (design D5 of us-168). */
	ChangesPayload solution(UUID id) {
		this.solutions.add(id);
		return normalize();
	}

	/** Adds the other payload; the sum may exceed the limit and then becomes {@code all}. */
	synchronized ChangesPayload merge(ChangesPayload other) {
		if (other.all) {
			this.all = true;
		}
		this.entities.putAll(other.entities);
		this.catalogs.addAll(other.catalogs);
		this.dashboards.addAll(other.dashboards);
		this.solutions.addAll(other.solutions);
		return normalize();
	}

	private ChangesPayload normalize() {
		if (this.all || this.entities.size() > LIMIT || this.catalogs.size() > LIMIT
				|| this.dashboards.size() > LIMIT || this.solutions.size() > LIMIT) {
			this.all = true;
			this.solutions.clear();
			this.entities.clear();
			this.catalogs.clear();
			this.dashboards.clear();
		}
		return this;
	}

	boolean isEmpty() {
		return !this.all && this.entities.isEmpty() && this.catalogs.isEmpty() && this.dashboards.isEmpty()
				&& this.solutions.isEmpty();
	}

	boolean all() {
		return this.all;
	}

	Map<Integer, UUID> entities() {
		return this.entities;
	}

	Set<UUID> catalogs() {
		return this.catalogs;
	}

	Set<UUID> solutions() {
		return this.solutions;
	}

	Set<UUID> dashboards() {
		return this.dashboards;
	}

	String json() {
		Map<String, Object> event = new LinkedHashMap<>();
		event.put("type", "changes");
		java.util.List<Map<String, Object>> list = new java.util.ArrayList<>();
		this.entities.forEach((id, metatype) -> {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", id);
			item.put("metatypeId", metatype.toString());
			list.add(item);
		});
		event.put("entities", list);
		event.put("catalogs", this.catalogs.stream().map(UUID::toString).toList());
		event.put("dashboards", this.dashboards.stream().map(UUID::toString).toList());
		event.put("solutions", this.solutions.stream().map(UUID::toString).toList());
		event.put("all", this.all);
		return JsonMapper.shared().writeValueAsString(event);
	}

}
