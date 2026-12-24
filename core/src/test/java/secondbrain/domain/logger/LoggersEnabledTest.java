package secondbrain.domain.logger;

import io.smallrye.config.inject.ConfigExtension;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.jboss.weld.junit5.auto.AddBeanClasses;
import org.jboss.weld.junit5.auto.AddExtensions;
import org.jboss.weld.junit5.auto.EnableAutoWeld;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import secondbrain.domain.test.TestConfigUtil;

import java.util.Arrays;
import java.util.Map;
import java.util.logging.ConsoleHandler;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that logging is enabled by default.
 */
@SuppressWarnings("NullAway")
@EnableAutoWeld
@AddExtensions(ConfigExtension.class)
@AddBeanClasses(Loggers.class)
class LoggersEnabledTest {

    /**
     * The logger is looked up lazily so the configuration is registered before the logger is created.
     */
    @Inject
    private Instance<Logger> logger;

    @BeforeEach
    void updateConfig() {
        TestConfigUtil.registerConfig(Map.of());
    }

    @Test
    void injectedLoggerLogsByDefault() {
        assertTrue(Arrays.stream(logger.get().getHandlers()).anyMatch(ConsoleHandler.class::isInstance));
    }
}
