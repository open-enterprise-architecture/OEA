package io.oea.app.metamodel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.oea.core.catalog.ScopeStore;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Memo and prefetch of the scope answers of a snapshot (design D1, D2 of sec-scope-lookup-batch). */
class PropertyAccessScopeMemoTests {

	private static final int ANCHOR = 7;

	private static final UUID SALARY = UUID.randomUUID();

	private static final UUID GRADE = UUID.randomUUID();

	private static final UUID SALARY_TYPE = UUID.randomUUID();

	private static final UUID GRADE_TYPE = UUID.randomUUID();

	private static final Map<UUID, PropertyVisibility.Visibility> VISIBILITIES = Map.of(
			SALARY, new PropertyVisibility.Visibility("connection-scoped", List.of(), List.of(), SALARY_TYPE),
			GRADE, new PropertyVisibility.Visibility("connection-scoped", List.of(), List.of(), GRADE_TYPE));

	private ScopeStore store;

	@BeforeEach
	void store() {
		this.store = mock(ScopeStore.class);
		when(this.store.inScope(eq(ANCHOR), any(UUID.class), anyInt())).thenReturn(true);
	}

	private PropertyAccess.Snapshot snapshot(boolean override) {
		return new PropertyAccess.Snapshot(VISIBILITIES, Set.of(), ANCHOR, this.store, override);
	}

	@Test
	void readsOfTheSameEntityQueryOnce() {
		PropertyAccess.Snapshot snapshot = snapshot(false);
		assertThat(snapshot.readableFor(SALARY, 1)).isTrue();
		assertThat(snapshot.readableFor(SALARY, 1)).isTrue();
		verify(this.store, times(1)).inScope(ANCHOR, SALARY_TYPE, 1);
	}

	@Test
	void readThenOverrideCheckQueriesOnce() {
		// the read of an override holder needs no scope; the override check asks once
		PropertyAccess.Snapshot holder = snapshot(true);
		assertThat(holder.readableFor(SALARY, 1)).isTrue();
		assertThat(holder.throughOverrideFor(SALARY, 1)).isFalse();
		verify(this.store, times(1)).inScope(ANCHOR, SALARY_TYPE, 1);
	}

	@Test
	void anotherScopingTypeQueriesAgain() {
		PropertyAccess.Snapshot snapshot = snapshot(false);
		snapshot.readableFor(SALARY, 1);
		snapshot.readableFor(GRADE, 1);
		verify(this.store, times(1)).inScope(ANCHOR, SALARY_TYPE, 1);
		verify(this.store, times(1)).inScope(ANCHOR, GRADE_TYPE, 1);
	}

	@Test
	void anotherEntityQueriesAgain() {
		PropertyAccess.Snapshot snapshot = snapshot(false);
		snapshot.readableFor(SALARY, 1);
		snapshot.readableFor(SALARY, 2);
		verify(this.store, times(1)).inScope(ANCHOR, SALARY_TYPE, 1);
		verify(this.store, times(1)).inScope(ANCHOR, SALARY_TYPE, 2);
	}

	@Test
	void aNegativeAnswerIsRemembered() {
		when(this.store.inScope(ANCHOR, SALARY_TYPE, 9)).thenReturn(false);
		PropertyAccess.Snapshot snapshot = snapshot(false);
		assertThat(snapshot.readableFor(SALARY, 9)).isFalse();
		assertThat(snapshot.readableFor(SALARY, 9)).isFalse();
		verify(this.store, times(1)).inScope(ANCHOR, SALARY_TYPE, 9);
	}

	@Test
	void writeChecksStayFresh() {
		PropertyAccess.Snapshot snapshot = snapshot(false);
		assertThat(snapshot.writableFor(SALARY, 1)).isTrue();
		assertThat(snapshot.writableFor(SALARY, 1)).isTrue();
		verify(this.store, times(2)).inScope(ANCHOR, SALARY_TYPE, 1);
		snapshot.readableFor(SALARY, 1);
		snapshot.writableFor(SALARY, 1);
		// two writes, one read, one write: the write after the read is a call of its own
		verify(this.store, times(4)).inScope(ANCHOR, SALARY_TYPE, 1);
	}

	@Test
	void prefetchAnswersOneBatchPerScopingType() {
		when(this.store.inScope(eq(ANCHOR), eq(SALARY_TYPE), anyCollection())).thenReturn(Set.of(1, 2));
		when(this.store.inScope(eq(ANCHOR), eq(GRADE_TYPE), anyCollection())).thenReturn(Set.of(3));
		PropertyAccess.Snapshot holder = snapshot(true);
		holder.prefetch(List.of(1, 2, 3));
		verify(this.store, times(1)).inScope(eq(ANCHOR), eq(SALARY_TYPE), anyCollection());
		verify(this.store, times(1)).inScope(eq(ANCHOR), eq(GRADE_TYPE), anyCollection());
		PropertyAccess.Snapshot reader = snapshot(false);
		reader.prefetch(List.of(1, 2, 3));
		assertThat(reader.readableFor(SALARY, 1)).isTrue();
		assertThat(reader.readableFor(SALARY, 3)).isFalse();
		assertThat(reader.readableFor(GRADE, 3)).isTrue();
		assertThat(reader.readableFor(GRADE, 1)).isFalse();
		verify(this.store, never()).inScope(eq(ANCHOR), any(UUID.class), anyInt());
	}

	@Test
	void prefetchedFalseRedactsLikeTheSingleFalse() {
		when(this.store.inScope(eq(ANCHOR), any(UUID.class), anyCollection())).thenReturn(Set.of());
		PropertyAccess.Snapshot holder = snapshot(true);
		holder.prefetch(List.of(5));
		// the override holder reads the value, but only through the override
		assertThat(holder.readableFor(SALARY, 5)).isTrue();
		assertThat(holder.throughOverrideFor(SALARY, 5)).isTrue();
		PropertyAccess.Snapshot reader = snapshot(false);
		reader.prefetch(List.of(5));
		assertThat(reader.readableFor(SALARY, 5)).isFalse();
		verify(this.store, never()).inScope(eq(ANCHOR), any(UUID.class), anyInt());
	}

	@Test
	void prefetchQueriesOnlyWhatIsMissing() {
		when(this.store.inScope(eq(ANCHOR), any(UUID.class), anyCollection())).thenReturn(Set.of());
		PropertyAccess.Snapshot snapshot = snapshot(false);
		snapshot.readableFor(SALARY, 1);
		snapshot.prefetch(List.of(1, 2, 3));
		ArgumentCaptor<Collection<Integer>> asked = ArgumentCaptor.captor();
		verify(this.store).inScope(eq(ANCHOR), eq(SALARY_TYPE), asked.capture());
		assertThat(asked.getValue()).containsExactlyInAnyOrder(2, 3);
		// all in the memo or nothing given: no further call
		snapshot.prefetch(List.of(1, 2, 3));
		snapshot.prefetch(List.of());
		verify(this.store, times(1)).inScope(eq(ANCHOR), eq(SALARY_TYPE), anyCollection());
		verify(this.store, times(1)).inScope(eq(ANCHOR), eq(GRADE_TYPE), anyCollection());
	}

	@Test
	void prefetchPassesDuplicatesOnce() {
		when(this.store.inScope(eq(ANCHOR), any(UUID.class), anyCollection())).thenReturn(Set.of());
		snapshot(false).prefetch(List.of(4, 4, 4));
		ArgumentCaptor<Collection<Integer>> asked = ArgumentCaptor.captor();
		verify(this.store).inScope(eq(ANCHOR), eq(SALARY_TYPE), asked.capture());
		assertThat(asked.getValue()).containsExactly(4);
	}

	@Test
	void prefetchWithoutAnchorOrScopedPropertyMakesNoQuery() {
		new PropertyAccess.Snapshot(VISIBILITIES, Set.of(), null, this.store, false).prefetch(List.of(1));
		new PropertyAccess.Snapshot(Map.of(UUID.randomUUID(), PropertyVisibility.Visibility.DEFAULT), Set.of(), ANCHOR,
				this.store, false)
			.prefetch(List.of(1));
		new PropertyAccess.Snapshot(VISIBILITIES, Set.of()).prefetch(List.of(1));
		verifyNoInteractions(this.store);
	}

	private static Collection<Integer> anyCollection() {
		return org.mockito.ArgumentMatchers.<Collection<Integer>>any();
	}

}
