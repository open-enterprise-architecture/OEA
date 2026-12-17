package io.oea.collab.spike;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Spec diagram/collaboration-operations (design D2, D5 and D7 of us-160-collaboration-spike): the sequencer of the relay
 * prototype gives gap-free serverSeq values under 20 concurrent senders and the same final state as the sequential
 * application of the assigned order; a dropped operation gets no serverSeq; the limits apply on both sides.
 */
class DiagramSequencerTest {

	private static SpikeOperation move(String client, long seq, String shape, double x, double y) {
		return new SpikeOperation("shape.move", client, seq, shape, null, x, y, null, null, null);
	}

	private static SpikeOperation delete(String client, long seq, String shape) {
		return new SpikeOperation("shape.delete", client, seq, shape, null, null, null, null, null, null);
	}

	private static SpikeOperation resize(String client, long seq, String shape, double width, double height) {
		return new SpikeOperation("shape.resize", client, seq, shape, null, null, null, width, height, null);
	}

	private static SpikeOperation rename(String client, long seq, long entity, String name) {
		return new SpikeOperation("entity.rename", client, seq, null, entity, null, null, null, null, name);
	}

	private static DiagramSequencer sequencer() {
		return new DiagramSequencer(SpikeDiagramState.of(150, 0));
	}

	@Test
	void twentyConcurrentSendersGetGapFreeServerSeqAndTheStateOfTheSequentialApplication() throws Exception {
		DiagramSequencer sequencer = sequencer();
		int clients = 20;
		int perClient = 100;
		List<Long> serverSeqs = java.util.Collections.synchronizedList(new ArrayList<>());
		AtomicInteger dropped = new AtomicInteger();
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(clients);
		for (int c = 0; c < clients; c++) {
			String client = "c" + c;
			Random random = new Random(c);
			pool.submit(() -> {
				start.await();
				for (int i = 1; i <= perClient; i++) {
					String shape = "s" + (1 + random.nextInt(150));
					int kind = random.nextInt(4);
					SpikeOperation op = switch (kind) {
						case 0 -> move(client, i, shape, random.nextInt(1000), random.nextInt(1000));
						case 1 -> resize(client, i, shape, 1 + random.nextInt(300), 1 + random.nextInt(300));
						case 2 -> rename(client, 1 + random.nextInt(150), 1 + random.nextInt(150), "n" + random.nextInt(100));
						default -> random.nextInt(10) == 0 ? delete(client, i, shape) : move(client, i, shape, 5, 5);
					};
					DiagramSequencer.Outcome outcome = sequencer.submit(op);
					if (outcome.applied()) {
						serverSeqs.add(outcome.serverSeq());
					} else {
						dropped.incrementAndGet();
						assertThat(outcome.serverSeq()).isZero();
					}
				}
				return null;
			});
		}
		start.countDown();
		pool.shutdown();
		assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

		List<SpikeOperation> accepted = sequencer.acceptedInOrder();
		assertThat(accepted.size() + dropped.get()).isEqualTo(clients * perClient);
		assertThat(dropped.get()).as("the senders also produce drops").isPositive();
		assertThat(serverSeqs.stream().sorted().toList()).isEqualTo(java.util.stream.LongStream.rangeClosed(1, accepted.size()).boxed().toList());

		SpikeDiagramState sequential = SpikeDiagramState.of(150, 0);
		for (SpikeOperation op : accepted) {
			assertThat(sequential.apply(op)).as("accepted in order: %s", op).isNull();
		}
		assertThat(sequencer.shapes()).isEqualTo(sequential.shapes());
		assertThat(sequencer.names()).isEqualTo(sequential.names());
	}

	@Test
	void aMoveOfADeletedShapeIsDroppedAsDeletedAndGetsNoServerSeq() {
		DiagramSequencer sequencer = sequencer();
		assertThat(sequencer.submit(delete("kurt", 1, "s1")).serverSeq()).isEqualTo(1);
		DiagramSequencer.Outcome outcome = sequencer.submit(move("michael", 1, "s1", 1, 1));
		assertThat(outcome.reason()).isEqualTo("deleted");
		assertThat(outcome.serverSeq()).isZero();
		// the next accepted operation continues without a gap
		assertThat(sequencer.submit(move("michael", 2, "s2", 1, 1)).serverSeq()).isEqualTo(2);
		assertThat(sequencer.shapes().get("s1").deleted()).isTrue();
	}

	@Test
	void aRenameAndAMoveOfTheSameShapeAreBothKept() {
		DiagramSequencer sequencer = sequencer();
		sequencer.submit(rename("franz", 1, 1, "ERP"));
		sequencer.submit(move("kurt", 1, "s1", 200, 100));
		assertThat(sequencer.names().get(1L)).isEqualTo("ERP");
		assertThat(sequencer.shapes().get("s1")).extracting(SpikeDiagramState.Shape::x, SpikeDiagramState.Shape::y).containsExactly(200.0, 100.0);
	}

	@ParameterizedTest(name = "move to x = {0} is {1}")
	@CsvSource({
		"-100000, applied",
		"100000, applied",
		"-100000.01, invalid",
		"100000.01, invalid",
		"12.34, applied",
		"12.345, invalid",
	})
	void positionLimits(double x, String expected) {
		DiagramSequencer sequencer = sequencer();
		DiagramSequencer.Outcome outcome = sequencer.submit(move("c", 1, "s1", x, 0));
		assertThat(outcome.applied() ? "applied" : outcome.reason()).isEqualTo(expected);
		assertThat(sequencer.shapes().get("s1").x()).isEqualTo(outcome.applied() ? x : 10.0);
	}

	@ParameterizedTest(name = "resize to width {0} is {1}")
	@CsvSource({
		"1, applied",
		"10000, applied",
		"0.99, invalid",
		"10000.01, invalid",
	})
	void sizeLimits(double width, String expected) {
		DiagramSequencer sequencer = sequencer();
		DiagramSequencer.Outcome outcome = sequencer.submit(resize("c", 1, "s1", width, 30));
		assertThat(outcome.applied() ? "applied" : outcome.reason()).isEqualTo(expected);
		assertThat(sequencer.shapes().get("s1").width()).isEqualTo(outcome.applied() ? width : 90.0);
	}

	@ParameterizedTest(name = "rename to {0} characters is {1}")
	@CsvSource({
		"1, applied",
		"255, applied",
		"256, invalid",
		"0, invalid",
	})
	void nameLimits(int length, String expected) {
		DiagramSequencer sequencer = sequencer();
		DiagramSequencer.Outcome outcome = sequencer.submit(rename("c", 1, 1, "a".repeat(length)));
		assertThat(outcome.applied() ? "applied" : outcome.reason()).isEqualTo(expected);
	}

	@Test
	void aBlankNameIsInvalid() {
		assertThat(sequencer().submit(rename("c", 1, 1, "   ")).reason()).isEqualTo("invalid");
	}
}
