package io.oea.app.diagram.collaboration;

import io.oea.app.diagram.collaboration.DiagramOperations.AppliedOp;
import io.oea.app.metamodel.OverrideAccessAudit;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The filtering per participant (design D8 of us-162-diagram-co-editing): before an operation with values reaches a
 * participant, each value is checked with a snapshot of that participant for the entity; a value it may not read is replaced
 * by {@code {"restricted":true}}. A value delivered only through an override role is audited as
 * {@code property-override-access} with the channel {@code collaboration}.
 */
@Component
public class AppliedFilter {

	private static final Pattern VALUE = Pattern.compile("value:([0-9a-fA-F-]{36})");

	private final PropertyAccess access;

	private final OverrideAccessAudit overrideAudit;

	public AppliedFilter(PropertyAccess access, OverrideAccessAudit overrideAudit) {
		this.access = access;
		this.overrideAudit = overrideAudit;
	}

	/** The operation as the recipient may read it; {@code op} itself stays unchanged. */
	public ObjectNode forRecipient(OeaPrincipal recipient, UUID diagramId, AppliedOp applied) {
		ObjectNode op = applied.op();
		if (!carriesValues(op)) {
			return op;
		}
		ObjectNode copy = (ObjectNode) op.deepCopy();
		PropertyAccess.Snapshot snapshot = this.access.of(recipient);
		Map<UUID, List<Integer>> override = new HashMap<>();
		String attribute = copy.has("attribute") ? copy.get("attribute").asString() : null;
		if ("entity.set".equals(copy.path("kind").asString()) && attribute != null) {
			Matcher matcher = VALUE.matcher(attribute);
			if (matcher.matches()) {
				UUID property = UUID.fromString(matcher.group(1));
				restrict(snapshot, override, property, applied.entityId(), copy, "value");
				copy.remove("valueRef");
			}
		}
		JsonNode values = copy.get("values");
		if (values != null && values.isArray()) {
			for (JsonNode value : values) {
				UUID property = UUID.fromString(value.get("propertyDefId").asString());
				restrict(snapshot, override, property, applied.entityId(), (ObjectNode) value, "value");
				((ObjectNode) value).remove("valueRef");
			}
		}
		if (!override.isEmpty()) {
			Map<UUID, String> names = new HashMap<>();
			override.keySet().forEach((id) -> names.put(id, id.toString()));
			this.overrideAudit.append(recipient, "collaboration", 0, "diagram", diagramId.toString(), names, override);
		}
		return copy;
	}

	private static boolean carriesValues(ObjectNode op) {
		String kind = op.path("kind").asString();
		return "entity.set".equals(kind) || "entity.create".equals(kind) || "connection.create".equals(kind);
	}

	private void restrict(PropertyAccess.Snapshot snapshot, Map<UUID, List<Integer>> override, UUID property, int entityId,
			ObjectNode holder, String field) {
		if (!snapshot.readableFor(property, entityId)) {
			holder.set(field, DiagramOperations.MAPPER.createObjectNode().put("restricted", true));
		}
		else if (snapshot.throughOverrideFor(property, entityId)) {
			override.computeIfAbsent(property, (id) -> new ArrayList<>()).add(entityId);
		}
	}

	/** The old values of an {@code ack} for the sender: a value it may not read is restricted. */
	public ObjectNode forSender(OeaPrincipal sender, ObjectNode old, int entityId) {
		boolean any = false;
		for (var entry : old.properties()) {
			any |= entry.getKey().startsWith("value:");
		}
		if (!any) {
			return old;
		}
		PropertyAccess.Snapshot snapshot = this.access.of(sender);
		ObjectNode copy = (ObjectNode) old.deepCopy();
		for (var entry : old.properties()) {
			Matcher matcher = VALUE.matcher(entry.getKey());
			if (matcher.matches() && !snapshot.readableFor(UUID.fromString(matcher.group(1)), entityId)) {
				copy.set(entry.getKey(), DiagramOperations.MAPPER.createObjectNode().put("restricted", true));
			}
		}
		return copy;
	}

}
