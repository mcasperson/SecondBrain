package secondbrain.domain.logger;

import ai.philterd.phileas.PhileasConfiguration;
import ai.philterd.phileas.services.context.DefaultContextService;
import ai.philterd.phileas.services.disambiguation.vector.InMemoryVectorService;
import ai.philterd.phileas.services.filters.filtering.PlainTextFilterService;
import io.vavr.control.Try;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.spi.InjectionPoint;
import org.jspecify.annotations.Nullable;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import java.util.logging.Handler;

import java.util.Properties;
import java.util.logging.ConsoleHandler;
import java.util.logging.FileHandler;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

@ApplicationScoped
public class Loggers {

    @Nullable
    private Handler fileHandler;

    @Nullable
    private Handler consoleHandler;

    @Inject
    @ConfigProperty(name = "sb.logging.redacted", defaultValue = "false")
    private Boolean redacted;

    /**
     * Disables all SecondBrain logging, to both the console and SecondBrain.log. This takes precedence over redaction.
     */
    @Inject
    @ConfigProperty(name = "sb.logging.disable", defaultValue = "false")
    private Boolean disabled;

    /**
     * Holds a reference to the parent of all SecondBrain loggers, as unreferenced loggers lose their configuration
     * when they are garbage collected.
     */
    @Nullable
    private Logger parentLogger;

    @PostConstruct
    private void init() {
        System.setProperty("java.util.logging.SimpleFormatter.format", "%4$s: %5$s %n");

        if (this.disabled) {
            // No handlers are created, so SecondBrain.log is not created either
            disableParentLogger();
        } else if (this.redacted) {
            configureRedactedHandlers();
        } else {
            configureRegularHandlers();
        }

    }

    /**
     * Some classes create their own loggers rather than injecting them. Those loggers inherit the default console
     * handler, so it must be detached as well.
     */
    private void disableParentLogger() {
        this.parentLogger = Logger.getLogger("secondbrain");
        this.parentLogger.setUseParentHandlers(false);
    }

    private void configureRegularHandlers() {
        final SimpleFormatter formatter = new SimpleFormatter();

        this.fileHandler = Try.of(() -> new FileHandler("SecondBrain.log", true))
                .onSuccess(handler -> handler.setFormatter(formatter))
                .getOrNull();

        this.consoleHandler = new ConsoleHandler();
    }

    private void configureRedactedHandlers() {
        final SimpleFormatter formatter = new SimpleFormatter();
        final PhileasConfiguration config = new PhileasConfiguration(new Properties());
        final PlainTextFilterService filterService = new PlainTextFilterService(
                config,
                new DefaultContextService(),
                new InMemoryVectorService(),
                null);

        this.fileHandler = Try.of(() -> new FileHandler("SecondBrain.log", true))
                .onSuccess(handler -> handler.setFormatter(formatter))
                .map(handler -> new PhileasRedactionHandler(handler, filterService))
                .getOrNull();

        this.consoleHandler = new PhileasRedactionHandler(new ConsoleHandler(), filterService);
    }

    @Produces
    public Logger getLogger(final InjectionPoint injectionPoint) {
        final Logger logger = Logger.getLogger(
                injectionPoint.getMember().getDeclaringClass().getName());

        // Only configure once to avoid duplicate handlers
        if (logger.getHandlers().length > 0) {
            return logger;
        }

        logger.setUseParentHandlers(false);

        if (consoleHandler != null) {
            logger.addHandler(consoleHandler);
        }

        if (fileHandler != null) {
            logger.addHandler(fileHandler);
        }

        return logger;
    }
}