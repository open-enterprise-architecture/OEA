package io.oea.app.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.solution.EntityMentions;
import io.oea.core.portal.PortalReleaseStore;
import io.oea.core.portal.PortalReleaseStore.Release;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

/**
 * Every operation of every portal service asks the release first (us-186-portal-release, design D2): without it a list is
 * empty, an object does not exist, and nothing is read. A new service or operation is covered without a change here.
 */
class PortalReleaseGateTests {

	static Stream<Arguments> operations() {
		return new ClassPathScanningCandidateComponentProvider(true).findCandidateComponents("io.oea.app.portal")
			.stream()
			.map((bean) -> type(bean.getBeanClassName()))
			.filter((type) -> type != PortalReleases.class)
			.flatMap((type) -> Arrays.stream(type.getDeclaredMethods())
				.filter((method) -> Modifier.isPublic(method.getModifiers()) && !method.isSynthetic())
				.map((method) -> Arguments.of(type.getSimpleName() + "." + method.getName() + "/" + method.getParameterCount(),
						type, method)));
	}

	@Test
	void theSixServicesOfThePortalAreFound() {
		assertThat(operations().map((arguments) -> arguments.get()[1]).distinct()).hasSizeGreaterThanOrEqualTo(6);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("operations")
	void withoutTheReleaseNothingIsAnsweredAndNothingIsRead(String name, Class<?> type, Method method) throws Exception {
		PortalReleaseStore store = mock(PortalReleaseStore.class);
		when(store.get()).thenReturn(new Release(false, true, 1));
		Constructor<?> constructor = type.getDeclaredConstructors()[0];
		constructor.setAccessible(true);
		Object[] parts = Arrays.stream(constructor.getParameterTypes())
			.map((part) -> (part == PortalReleases.class) ? new PortalReleases(store, null, null, Clock.systemUTC())
					: mock(part))
			.toArray();
		Object service = constructor.newInstance(parts);
		Object[] arguments = Arrays.stream(method.getParameterTypes()).map(PortalReleaseGateTests::argument).toArray();
		Throwable thrown = catchThrowable(() -> {
			try {
				Object answer = method.invoke(service, arguments);
				assertThat(Set.of(List.of(), Optional.empty(), new EntityMentions.Names(List.of(), List.of()),
						new PortalDiagrams.Page(List.of(), 1, 1, 0, 0)))
					.contains(answer);
			}
			catch (InvocationTargetException ex) {
				throw ex.getCause();
			}
		});
		if (thrown != null) {
			assertThat(thrown).isInstanceOf(NoSuchElementException.class);
		}
		for (Object part : parts) {
			if (!(part instanceof PortalReleases)) {
				assertThat(mockingDetails(part).getInvocations()).isEmpty();
			}
		}
	}

	private static Object argument(Class<?> type) {
		if (type == int.class) {
			return 1;
		}
		if (type == boolean.class) {
			return false;
		}
		if (type == UUID.class) {
			return UUID.randomUUID();
		}
		if (type == OeaPrincipal.class) {
			return OeaPrincipal.serviceAccount(1, UUID.randomUUID(), "robot", Instant.now());
		}
		return null;
	}

	private static Class<?> type(String name) {
		try {
			return Class.forName(name);
		}
		catch (ClassNotFoundException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
