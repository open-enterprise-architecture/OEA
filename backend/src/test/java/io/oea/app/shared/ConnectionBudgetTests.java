package io.oea.app.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The counter shared by the diagram and the document sessions (design D1 of us-178-document-co-editing). */
class ConnectionBudgetTests {

	@ParameterizedTest
	@CsvSource({ "499,true", "500,false", "501,false" })
	void aPlaceIsGivenWhileFewerThanTheLimitAreInUse(int inUse, boolean given) {
		ConnectionBudget budget = new ConnectionBudget();
		for (int index = 0; index < Math.min(inUse, 500); index++) {
			assertThat(budget.acquire(500)).isTrue();
		}
		assertThat(budget.used()).isEqualTo(Math.min(inUse, 500));
		assertThat(budget.acquire(500)).isEqualTo(given);
		assertThat(budget.used()).isEqualTo(given ? inUse + 1 : Math.min(inUse, 500));
	}

	@Test
	void aReleasedPlaceCanBeTakenAgainAndTheCounterNeverGoesBelowZero() {
		ConnectionBudget budget = new ConnectionBudget();
		assertThat(budget.acquire(1)).isTrue();
		assertThat(budget.acquire(1)).isFalse();
		budget.release();
		assertThat(budget.acquire(1)).isTrue();
		budget.release();
		budget.release();
		assertThat(budget.used()).isZero();
	}

}
