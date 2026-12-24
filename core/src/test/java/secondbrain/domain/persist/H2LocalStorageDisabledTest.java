package secondbrain.domain.persist;

import io.smallrye.config.inject.ConfigExtension;
import jakarta.inject.Inject;
import org.jboss.weld.junit5.auto.AddBeanClasses;
import org.jboss.weld.junit5.auto.AddExtensions;
import org.jboss.weld.junit5.auto.EnableAutoWeld;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import secondbrain.domain.exceptionhandling.LoggingExceptionHandler;
import secondbrain.domain.files.FileUtilsImpl;
import secondbrain.domain.json.JsonDeserializerJackson;
import secondbrain.domain.logger.Loggers;
import secondbrain.domain.sanitize.FinancialLocationContactRedaction;
import secondbrain.domain.test.TestConfigUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Verifies that no H2 database is created when the cache is disabled.
 */
@SuppressWarnings("NullAway")
@EnableAutoWeld
@AddExtensions(ConfigExtension.class)
@AddBeanClasses(H2LocalStorage.class)
@AddBeanClasses(FileUtilsImpl.class)
@AddBeanClasses(Loggers.class)
@AddBeanClasses(LoggingExceptionHandler.class)
@AddBeanClasses(JsonDeserializerJackson.class)
@AddBeanClasses(FinancialLocationContactRedaction.class)
public class H2LocalStorageDisabledTest {

    @Inject
    H2LocalStorage h2LocalStorage;

    private Path databaseDirectory;

    /**
     * <a href="https://github.com/weld/weld-testing/issues/81#issuecomment-1564002983">...</a>
     */
    @BeforeEach
    void updateConfig(@TempDir final Path tempDir) {
        databaseDirectory = tempDir;
        TestConfigUtil.registerConfig(Map.of(
                "sb.infrastructure.mock", "true",
                "sb.cache.disable", "true",
                "sb.cache.autoserver", "false",
                "sb.h2cache.path", tempDir.toString()));
    }

    @Test
    public void testNoDatabaseCreatedWhenDisabled() throws IOException {
        final String randomValue = UUID.randomUUID().toString();
        Assertions.assertEquals(randomValue, h2LocalStorage.getOrPutString(
                        H2LocalStorageDisabledTest.class.getSimpleName(),
                        "test",
                        randomValue,
                        () -> randomValue)
                .result());

        try (Stream<Path> files = Files.list(databaseDirectory)) {
            Assertions.assertEquals(0, files.count(), "No database files should be created");
        }
    }
}
