package io.oea.testsupport.containers;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.springframework.test.annotation.DirtiesContext.HierarchyMode;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

/**
 * Closes the Spring context of a test class that has a database of its own at the end of the class, and only then drops the retired
 * databases (design D8 of us-165-diagram-notes-and-threads). Such a context is never used by another class, because its database URL
 * differs. Without this it stayed in the context cache, was stopped when the cache was full and found its database dropped, which made
 * its lifecycle beans wait for the connection timeout. Registered through {@code META-INF/spring.factories}.
 */
public class FreshDatabaseListener extends AbstractTestExecutionListener {

	@Override
	public int getOrder() {
		// after the dependency injection and the cleaning of the Spring listeners; their own cleaning of the class comes first
		return 5000;
	}

	@Override
	public void afterTestClass(TestContext testContext) {
		if (hasDatabase(testContext.getTestClass())) {
			testContext.markApplicationContextDirty(HierarchyMode.EXHAUSTIVE);
		}
		OeaDatabases.dropRetired();
	}

	/** Whether the class (or a superclass) holds a database of its own in a static field. */
	static boolean hasDatabase(Class<?> type) {
		for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
			for (Field field : current.getDeclaredFields()) {
				if (Modifier.isStatic(field.getModifiers()) && OeaDatabase.class.isAssignableFrom(field.getType())) {
					return true;
				}
			}
		}
		return false;
	}

}
