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

import java.util.Map;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Verifies that nothing is logged when logging is disabled, even if redaction is enabled.
 */
@SuppressWarnings("NullAway")
@EnableAutoWeld
@AddExtensions(ConfigExtension.class)
@AddBeanClasses(Loggers.class)
class LoggersDisabledTest {

    /**
     * The logger is looked up lazily so the configuration is registered before the logger is created.
     */
    @Inject
    private Instance<Logger> logger;

    @BeforeEach
    void updateConfig() {
        TestConfigUtil.registerConfig(Map.of(
                "sb.logging.disable", "true",
                "sb.logging.redacted", "true"));
    }

    @Test
    void injectedLoggerHasNowhereToLogTo() {
        final Logger injected = logger.get();

        assertEquals(LoggersDisabledTest.class.getName(), injected.getName());
        assertEquals(0, injected.getHandlers().length);
        assertFalse(injected.getUseParentHandlers());
    }

    @Test
    void loggersThatAreNotInjectedDoNotReachTheDefaultConsoleHandler() {
        logger.get();

        assertFalse(Logger.getLogger("secondbrain").getUseParentHandlers());
    }
}
