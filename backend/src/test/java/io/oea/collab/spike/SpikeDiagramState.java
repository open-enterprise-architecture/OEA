package io.oea.collab.spike;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The state of one co-edited diagram and the application of an operation to it (design D2 of
 * us-160-collaboration-spike): per attribute the operation with the higher serverSeq wins, a deleted shape stays deleted,
 * and the result depends only on the previous state and the operation. The same rules as {@code apply.ts} of the frontend.
 */
final class SpikeDiagramState {

	static final double POSITION_LIMIT = 100_000;
	static final double SIZE_MIN = 1;
	static final double SIZE_MAX = 10_000;
	static final int NAME_MAX = 255;

	record Shape(String id, long entityId, double x, double y, double width, double height, boolean deleted) {
	}

	private final Map<String, Shape> shapes = new LinkedHashMap<>();
	private final Map<Long, String> names = new LinkedHashMap<>();

	/** A diagram of {@code count} shapes s1..sN, each showing the entity i, plus {@code extraEntities} entities without a shape. */
	static SpikeDiagramState of(int count, int extraEntities) {
		SpikeDiagramState state = new SpikeDiagramState();
		for (long i = 1; i <= count + extraEntities; i++) {
			state.names.put(i, "Entity " + i);
		}
		for (int i = 1; i <= count; i++) {
			state.shapes.put("s" + i, new Shape("s" + i, i, i * 10.0, i * 5.0, 90, 30, false));
		}
		return state;
	}

	/** Applies the operation; returns the drop reason ({@code deleted}, {@code duplicate}, {@code unknown}, {@code invalid}) or {@code null} when applied. */
	String apply(SpikeOperation op) {
		switch (op.kind()) {
			case "shape.add" -> {
				if (shapes.containsKey(op.shapeId())) {
					return "duplicate";
				}
				if (op.entityId() == null || !names.containsKey(op.entityId())) {
					return "unknown";
				}
				if (!coordinate(op.x()) || !coordinate(op.y()) || !extent(op.width()) || !extent(op.height())) {
					return "invalid";
				}
				shapes.put(op.shapeId(), new Shape(op.shapeId(), op.entityId(), op.x(), op.y(), op.width(), op.height(), false));
			}
			case "shape.move" -> {
				Shape shape = shapes.get(op.shapeId());
				if (shape == null) {
					return "unknown";
				}
				if (shape.deleted()) {
					return "deleted";
				}
				if (!coordinate(op.x()) || !coordinate(op.y())) {
					return "invalid";
				}
				shapes.put(shape.id(), new Shape(shape.id(), shape.entityId(), op.x(), op.y(), shape.width(), shape.height(), false));
			}
			case "shape.resize" -> {
				Shape shape = shapes.get(op.shapeId());
				if (shape == null) {
					return "unknown";
				}
				if (shape.deleted()) {
					return "deleted";
				}
				if (!extent(op.width()) || !extent(op.height())) {
					return "invalid";
				}
				shapes.put(shape.id(), new Shape(shape.id(), shape.entityId(), shape.x(), shape.y(), op.width(), op.height(), false));
			}
			case "shape.delete" -> {
				Shape shape = shapes.get(op.shapeId());
				if (shape == null) {
					return "unknown";
				}
				if (shape.deleted()) {
					return "deleted";
				}
				shapes.put(shape.id(), new Shape(shape.id(), shape.entityId(), shape.x(), shape.y(), shape.width(), shape.height(), true));
			}
			case "entity.rename" -> {
				if (op.entityId() == null || shapes.values().stream().noneMatch(shape -> shape.entityId() == op.entityId())) {
					return "unknown";
				}
				if (op.name() == null || op.name().isBlank() || op.name().length() > NAME_MAX) {
					return "invalid";
				}
				names.put(op.entityId(), op.name());
			}
			default -> {
				return "invalid";
			}
		}
		return null;
	}

	Map<String, Shape> shapes() {
		return Map.copyOf(shapes);
	}

	Map<Long, String> names() {
		return Map.copyOf(names);
	}

	/** At most two decimals: 12.34 is valid, 12.345 is not. */
	private static boolean twoDecimals(double value) {
		return BigDecimal.valueOf(value).stripTrailingZeros().scale() <= 2;
	}

	private static boolean coordinate(Double value) {
		return value != null && Double.isFinite(value) && Math.abs(value) <= POSITION_LIMIT && twoDecimals(value);
	}

	private static boolean extent(Double value) {
		return value != null && Double.isFinite(value) && value >= SIZE_MIN && value <= SIZE_MAX && twoDecimals(value);
	}
}
