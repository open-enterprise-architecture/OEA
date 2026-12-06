package io.oea.testsupport.ifmatch;

import java.util.List;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

/**
 * Registers {@link CurrentVersionFilter} in every test context (change api-2-if-match-shared-resources, ADR-052): the
 * tests that exercise the behavior of a resource do not repeat the version round trip of a client that reads the
 * version first; the tests of the rule itself switch the filter off per request with
 * {@link CurrentVersionFilter#WITHOUT_FILTER}.
 */
public class CurrentVersionContextCustomizerFactory implements ContextCustomizerFactory {

	@Override
	public ContextCustomizer createContextCustomizer(Class<?> testClass,
			List<ContextConfigurationAttributes> configurationAttributes) {
		return new Customizer();
	}

	/** Registers the filter in a context; also used for the applications that the tests start without Spring Test. */
	public static void register(ConfigurableApplicationContext context) {
		if (context.getBeanFactory() instanceof BeanDefinitionRegistry registry
				&& !registry.containsBeanDefinition("currentVersionFilter")) {
			registry.registerBeanDefinition("currentVersionFilter", new RootBeanDefinition(CurrentVersionFilter.class));
		}
	}

	private static final class Customizer implements ContextCustomizer {

		@Override
		public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration configuration) {
			register(context);
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Customizer;
		}

		@Override
		public int hashCode() {
			return Customizer.class.hashCode();
		}

	}

}
