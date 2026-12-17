package io.oea.collab.spike;

import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registers the relay at {@code /collab} in a minimal context of its own: an embedded server and WebSocket, without the OEA
 * application, its security filter chain and the database (design D5 of us-160-collaboration-spike). A
 * {@code @TestConfiguration} is excluded from component scanning, so only a test that imports it by name gets the handler.
 */
@TestConfiguration(proxyBeanMethods = false)
@EnableWebSocket
@ImportAutoConfiguration({TomcatServletWebServerAutoConfiguration.class, DispatcherServletAutoConfiguration.class})
class RelayConfiguration {

	static final String PATH = "/collab";
	static final int SHAPES = 150;

	@Bean
	JsonMapper relayMapper() {
		return JsonMapper.builder().build();
	}

	@Bean
	DiagramSequencer diagramSequencer() {
		return new DiagramSequencer(SpikeDiagramState.of(SHAPES, 0));
	}

	@Bean
	RelayHandler relayHandler(DiagramSequencer sequencer, JsonMapper mapper) {
		return new RelayHandler(sequencer, mapper);
	}

	@Bean
	WebSocketConfigurer relayRegistration(RelayHandler handler) {
		return registry -> registry.addHandler(handler, PATH).setAllowedOrigins("*");
	}
}
