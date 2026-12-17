package io.oea.collab.spike;

import tools.jackson.databind.JsonNode;

/**
 * An operation of the relay prototype (design D1 of us-160-collaboration-spike). Fields that a kind does not use are
 * {@code null}. Test scope only: the production protocol follows with change 2 of S22.
 */
record SpikeOperation(
		String kind,
		String clientId,
		long clientSeq,
		String shapeId,
		Long entityId,
		Double x,
		Double y,
		Double width,
		Double height,
		String name) {

	static SpikeOperation of(JsonNode node, String clientId) {
		return new SpikeOperation(
				text(node, "kind"),
				clientId,
				node.path("clientSeq").asLong(),
				text(node, "shapeId"),
				node.hasNonNull("entityId") ? node.get("entityId").asLong() : null,
				number(node, "x"),
				number(node, "y"),
				number(node, "width"),
				number(node, "height"),
				text(node, "name"));
	}

	private static String text(JsonNode node, String field) {
		return node.hasNonNull(field) ? node.get(field).asString() : null;
	}

	private static Double number(JsonNode node, String field) {
		return node.hasNonNull(field) && node.get(field).isNumber() ? node.get(field).asDouble() : null;
	}
}
