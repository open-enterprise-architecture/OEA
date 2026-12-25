package io.oea.app.portal;

import io.oea.core.navigation.NavigationTreeStore;
import io.oea.core.navigation.NavigationTreeStore.StoredNode;
import io.oea.core.navigation.NavigationTreeStore.StoredVisibleItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The navigation tree as the web portal shows it (design D1 of us-175-portal-frame, REQ-220):
 * entries of shared catalogs and of active entities that a shared catalog lists, in the manual
 * order. A folder without such an entry in it or below is left out, the root included. The answer
 * holds no position, version or count, because a gap or a number would tell that something is
 * missing. The rule is applied before the answer is built; the tree of the client stays unchanged.
 */
@Service
public class PortalTree {

	/** Item type of a catalog entry. */
	public static final String CATALOG = NavigationTreeStore.CATALOG;

	/** Item type of an entity entry. */
	public static final String ENTITY = NavigationTreeStore.ENTITY;

	/** Folders in their manual order, then by name regardless of case. */
	private static final Comparator<StoredNode> NODE_ORDER = Comparator.comparingInt(StoredNode::sortOrder)
		.thenComparing((StoredNode node) -> node.name().toLowerCase(Locale.ROOT))
		.thenComparing(StoredNode::id);

	/** Entries in their manual order, then by the shown label regardless of case. */
	private static final Comparator<StoredVisibleItem> ITEM_ORDER = Comparator
		.comparingInt(StoredVisibleItem::sortOrder)
		.thenComparing((StoredVisibleItem item) -> shown(item).toLowerCase(Locale.ROOT))
		.thenComparing(StoredVisibleItem::id);

	private final NavigationTreeStore store;

	PortalTree(NavigationTreeStore store) {
		this.store = store;
	}

	/** A visible entry: {@code catalogId} for a catalog, {@code entityId} for an entity, else {@code null}. */
	public record Item(UUID id, String type, UUID catalogId, Integer entityId, String name) {
	}

	/** A folder with a visible entry in it or below. */
	public record Folder(UUID id, String name, List<Item> items, List<Folder> folders) {
	}

	/** The visible tree from the root, or empty when nothing is visible. */
	@Transactional(readOnly = true)
	public Optional<Folder> read() {
		List<StoredNode> nodes = this.store.nodes();
		Map<UUID, List<StoredNode>> children = new HashMap<>();
		StoredNode root = null;
		for (StoredNode node : nodes) {
			if (node.parentId() == null) {
				root = node;
			}
			else {
				children.computeIfAbsent(node.parentId(), (key) -> new ArrayList<>()).add(node);
			}
		}
		if (root == null) {
			return Optional.empty();
		}
		Map<UUID, List<StoredVisibleItem>> items = new HashMap<>();
		for (StoredVisibleItem item : this.store.portalItems()) {
			items.computeIfAbsent(item.nodeId(), (key) -> new ArrayList<>()).add(item);
		}
		return folder(root, children, items);
	}

	private static Optional<Folder> folder(StoredNode node, Map<UUID, List<StoredNode>> children,
			Map<UUID, List<StoredVisibleItem>> items) {
		List<Item> entries = items.getOrDefault(node.id(), List.of())
			.stream()
			.sorted(ITEM_ORDER)
			.map((item) -> new Item(item.id(), item.itemType(), item.referenceId(), item.entityId(), shown(item)))
			.toList();
		List<Folder> subfolders = children.getOrDefault(node.id(), List.of())
			.stream()
			.sorted(NODE_ORDER)
			.map((child) -> folder(child, children, items))
			.flatMap(Optional::stream)
			.toList();
		if (entries.isEmpty() && subfolders.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new Folder(node.id(), node.name(), entries, subfolders));
	}

	private static String shown(StoredVisibleItem item) {
		return (item.displayLabel() != null) ? item.displayLabel() : item.name();
	}

}
