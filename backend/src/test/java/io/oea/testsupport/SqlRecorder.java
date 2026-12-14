package io.oea.testsupport;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Records the SQL text of the statements that the application prepares, to assert the number of statements of a request
 * (a count independent of the size of the data) and that a write of another type runs no statement of a rule. Imported
 * with {@code @Import(SqlRecorder.class)}; the record is process-wide, tests {@link #clear()} before the request.
 */
@TestConfiguration
public class SqlRecorder {

	private static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

	/** Forgets the statements recorded so far. */
	public static void clear() {
		STATEMENTS.clear();
	}

	/** The statements prepared since the last {@link #clear()}. */
	public static List<String> statements() {
		return List.copyOf(STATEMENTS);
	}

	@Bean
	static BeanPostProcessor recordingDataSource() {
		return new BeanPostProcessor() {
			@Override
			public Object postProcessAfterInitialization(Object bean, String beanName) {
				if (!(bean instanceof DataSource) || Proxy.isProxyClass(bean.getClass())) {
					return bean;
				}
				DataSource target = (DataSource) bean;
				return Proxy.newProxyInstance(DataSource.class.getClassLoader(), new Class<?>[] { DataSource.class },
						(proxy, method, args) -> {
							Object result = invoke(target, method, args);
							return (result instanceof Connection connection) ? recording(connection) : result;
						});
			}
		};
	}

	private static Connection recording(Connection target) {
		return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] { Connection.class },
				(proxy, method, args) -> {
					if (("prepareStatement".equals(method.getName()) || "prepareCall".equals(method.getName()))
							&& args != null && args.length > 0 && args[0] instanceof String sql) {
						STATEMENTS.add(sql);
					}
					return invoke(target, method, args);
				});
	}

	private static Object invoke(Object target, java.lang.reflect.Method method, Object[] args) throws Throwable {
		try {
			return method.invoke(target, args);
		}
		catch (InvocationTargetException ex) {
			throw ex.getTargetException();
		}
	}

}
