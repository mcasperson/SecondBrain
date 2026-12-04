package secondbrain.domain.tools.teams;

import io.smallrye.common.annotation.Identifier;
import io.vavr.control.Try;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jooq.lambda.Seq;
import secondbrain.domain.args.ArgsAccessor;
import secondbrain.domain.args.Argument;
import secondbrain.domain.config.LocalConfigFilteredItem;
import secondbrain.domain.config.LocalConfigFilteredParent;
import secondbrain.domain.config.LocalConfigKeywordsEntity;
import secondbrain.domain.constants.Constants;
import secondbrain.domain.context.RagDocumentContext;
import secondbrain.domain.context.RagMultiDocumentContext;
import secondbrain.domain.converter.HtmlToText;
import secondbrain.domain.encryption.Encryptor;
import secondbrain.domain.exceptionhandling.ExceptionMapping;
import secondbrain.domain.exceptions.InternalFailure;
import secondbrain.domain.hooks.HooksContainer;
import secondbrain.domain.injection.Preferred;
import secondbrain.domain.limit.DocumentTrimmer;
import secondbrain.domain.objects.ToStringGenerator;
import secondbrain.domain.persist.LocalStorage;
import secondbrain.domain.processing.DataToRagDoc;
import secondbrain.domain.processing.RatingFilter;
import secondbrain.domain.processing.RatingMetadata;
import secondbrain.domain.tooldefs.IntermediateResult;
import secondbrain.domain.tooldefs.Tool;
import secondbrain.domain.tooldefs.ToolArgs;
import secondbrain.domain.tooldefs.ToolArguments;
import secondbrain.domain.tools.CommonArguments;
import secondbrain.domain.tools.keyword.Keywords;
import secondbrain.infrastructure.llm.LlmClient;
import secondbrain.infrastructure.teams.MicrosoftTeams;
import secondbrain.infrastructure.teams.api.*;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Returns the messages from a named Microsoft Teams chat. The chat is matched against the topic of the chats
 * returned by the Microsoft Graph API for the user that owns the access token.
 */
@ApplicationScoped
public class TeamsChat implements Tool<Void> {
    public static final String TEAMS_CHAT_ARG = "teamsChat";
    public static final String TTL_SECONDS_ARG = "teamsTtlSeconds";
    public static final String ACCESS_TOKEN_CONTEXT = "ms_graph_access_token";

    private static final String INSTRUCTIONS = """
            You are professional agent that understands Microsoft Teams conversations.
            You are given the history of a Microsoft Teams chat and asked to answer questions based on the messages provided.
            """;

    @Inject
    @Preferred
    private RatingMetadata ratingMetadata;

    @Inject
    private RatingFilter ratingFilter;

    @Inject
    private TeamsChatConfig config;

    @Inject
    @Preferred
    private LlmClient llmClient;

    @Inject
    @Preferred
    private MicrosoftTeams microsoftTeams;

    @Inject
    private Logger logger;

    @Inject
    private ExceptionMapping exceptionMapping;

    @Inject
    private HooksContainer hooksContainer;

    @Inject
    @Preferred
    private LocalStorage localStorage;

    @Inject
    private DataToRagDoc dataToRagDoc;

    @Inject
    private DocumentTrimmer documentTrimmer;

    @Inject
    private HtmlToText htmlToText;

    @Override
    public String getName() {
        return TeamsChat.class.getSimpleName();
    }

    @Override
    public String getDescription() {
        return "Returns messages from a Microsoft Teams chat";
    }

    @Override
    public List<ToolArguments> getArguments() {
        return List.of(
                new ToolArguments(TEAMS_CHAT_ARG, "The name (topic) of the Microsoft Teams chat to read", ""),
                new ToolArguments(CommonArguments.DAYS_ARG, "The number of days worth of messages to return", "7"),
                new ToolArguments(CommonArguments.KEYWORDS_ARG, "The keywords to limit the Teams messages to", ""),
                new ToolArguments(CommonArguments.KEYWORD_WINDOW_ARG, "The window size around any matching keywords", ""),
                new ToolArguments(CommonArguments.AUTO_GENERATE_KEYWORDS_ARG, "Set to true to automatically generate keywords from the prompt using the Keywords LLM tool", "false"),
                new ToolArguments(CommonArguments.CONTENT_RATING_QUESTION_ARG, "The question used to determine the content rating of the Teams messages", ""),
                new ToolArguments(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, "The minimum rating the Teams messages must have to be included in the context", "0"),
                new ToolArguments(CommonArguments.DEFAULT_RATING_ARG, "The default rating to assign to the Teams messages when no rating can be determined", "10"),
                new ToolArguments(CommonArguments.FILTER_GREATER_THAN_ARG, "Set to true to filter out any Teams messages with a rating greater than the specified minimum rating", "false"),
                new ToolArguments(CommonArguments.PREINITIALIZATION_HOOKS_ARG, "The names of pre-initialization hooks to apply before collecting Teams data", ""),
                new ToolArguments(CommonArguments.PREPROCESSOR_HOOKS_ARG, "The names of pre-processor hooks to apply before processing the Teams messages", ""),
                new ToolArguments(CommonArguments.POSTINFERENCE_HOOKS_ARG, "The names of post-inference hooks to apply after the LLM has processed the Teams messages", ""),
                new ToolArguments(TTL_SECONDS_ARG, "The number of seconds to cache the Teams chat results", "86400")
        );
    }

    @Override
    public int contextHashCode(final Map<String, String> environmentSettings, final List<String> prompts, final List<ToolArgs> arguments) {
        final TeamsChatConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);
        return 31 * parsedArgs.hashCode() + prompts.hashCode();
    }

    @Override
    public String getContextLabel() {
        return "Microsoft Teams Messages";
    }

    public String getContextLabelWithChatName(final String chatName) {
        return "Microsoft Teams Messages from " + chatName;
    }

    @Override
    public List<RagDocumentContext<Void>> getContext(
            final Map<String, String> environmentSettings,
            final List<String> prompts,
            final List<ToolArgs> arguments) {
        final String prompt = prompts.isEmpty() ? "" : prompts.getFirst();
        final TeamsChatConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);

        if (StringUtils.isBlank(parsedArgs.getChat())) {
            logger.fine("No chat defined, so " + getName() + " is returning an empty list");
            return List.of();
        }

        logger.fine("Getting Teams chat context for " + getName() + " for chat " + parsedArgs.getChat());

        return Try.of(() -> localStorage.getOrPutGeneric(
                                getName(),
                                getName(),
                                Integer.toString((parsedArgs + prompt + parsedArgs.getChat()).hashCode()),
                                parsedArgs.getCacheTtl(),
                                List.class,
                                RagDocumentContext.class,
                                Void.class,
                                () -> getContextPrivate(environmentSettings, parsedArgs))
                        .result())
                .filter(Objects::nonNull)
                .map(List::stream)
                .onFailure(NoSuchElementException.class, ex -> logger.warning("Error while getting Teams chat context: " + ExceptionUtils.getRootCauseMessage(ex)))
                .getOrElse(Stream::of)
                .toList();
    }

    private List<RagDocumentContext<Void>> getContextPrivate(
            final Map<String, String> environmentSettings,
            final TeamsChatConfig.LocalArguments parsedArgs) {

        // Get preinitialization hooks before ragdocs
        final List<RagDocumentContext<TeamsChatResource>> preinitHooks = Seq.seq(hooksContainer.getMatchingPreProcessorHooks(parsedArgs.getPreinitializationHooks()))
                .foldLeft(List.of(), (docs, hook) -> hook.process(getName(), docs));

        final List<RagDocumentContext<TeamsChatResource>> ragDocs = exceptionMapping.map(getChatRagDocs(parsedArgs)).get();

        // Combine preinitialization hooks with ragDocs
        final List<RagDocumentContext<TeamsChatResource>> combinedDocs =
                Stream.concat(preinitHooks.stream(), ragDocs.stream()).toList();

        // Apply preprocessing hooks
        final List<RagDocumentContext<Void>> context = Seq.seq(hooksContainer.getMatchingPreProcessorHooks(parsedArgs.getPreprocessingHooks()))
                .foldLeft(combinedDocs, (docs, hook) -> hook.process(getName(), docs))
                .stream()
                .map(ragDoc -> ragDoc.updateDocument(documentTrimmer.trimDocumentToKeywords(ragDoc.document(), parsedArgs.getKeywords(), parsedArgs.getKeywordWindow())))
                .filter(ragDoc -> StringUtils.isNotBlank(ragDoc.document()))
                // Get the metadata, which includes a rating against the filter question if present
                .map(ragDoc ->
                        ratingMetadata.getMetadata(getName(), environmentSettings, ragDoc, parsedArgs)
                                .map(results -> ragDoc
                                        .addMetadata(results.getMetadata())
                                        .addIntermediateResults(results.getIntermediateResults()))
                                .orElse(ragDoc)
                )
                // Filter out any documents that don't meet the rating criteria
                .filter(ragDoc -> ratingFilter.contextMeetsRating(ragDoc, parsedArgs))
                .map(ragDoc -> ragDoc.addIntermediateResult(new IntermediateResult(ragDoc.document(), "Data-TeamsChat-" + ragDoc.id() + "-" + parsedArgs.getEntity() + ".txt")))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();

        logger.info("Found " + context.size() + " Teams chat message block in " + parsedArgs.getChat());

        return context;
    }

    @Override
    public RagMultiDocumentContext<Void> call(
            final Map<String, String> environmentSettings,
            final List<String> prompts,
            final List<ToolArgs> arguments) {
        logger.fine("Calling " + getName());

        final TeamsChatConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);

        final List<RagDocumentContext<Void>> contextList = getContext(environmentSettings, prompts, arguments);

        final Try<RagMultiDocumentContext<Void>> result = Try.of(() -> contextList)
                .map(ragDoc -> new RagMultiDocumentContext<>(prompts, INSTRUCTIONS, ragDoc))
                .map(ragDoc -> llmClient.callWithCache(
                        ragDoc,
                        environmentSettings,
                        getName()));

        final RagMultiDocumentContext<Void> mappedResult = exceptionMapping.map(result).get();

        // Apply postinference hooks
        return Seq.seq(hooksContainer.getMatchingPostInferenceHooks(parsedArgs.getPostInferenceHooks()))
                .foldLeft(mappedResult, (docs, hook) -> hook.process(getName(), docs));
    }

    private Try<List<RagDocumentContext<TeamsChatResource>>> getChatRagDocs(final TeamsChatConfig.LocalArguments parsedArgs) {
        final String accessToken = parsedArgs.getSecretAccessToken();

        return Try.of(() -> findChat(accessToken, parsedArgs.getChat()))
                .map(TeamsChatResource::new)
                .map(c -> c.updateConversation(getConversation(accessToken, c.chatId(), parsedArgs.getOldest())))
                .filter(c -> StringUtils.isNotBlank(c.generateText()))
                .map(c -> dataToRagDoc.getDocumentContext(c, getName(), getContextLabelWithChatName(c.topic()), parsedArgs))
                .map(List::of)
                .recover(NoSuchElementException.class, ex -> {
                    logger.info("No messages found in Teams chat " + parsedArgs.getChat());
                    return List.of();
                });
    }

    /**
     * Finds the chat whose topic matches the supplied name, ignoring case.
     *
     * @throws NoSuchElementException if no chat matches
     */
    private MicrosoftTeamsChat findChat(final String accessToken, final String chatName) {
        return microsoftTeams.getChats(accessToken)
                .getValue()
                .stream()
                .filter(chat -> Strings.CI.equals(StringUtils.trim(chat.topic()), chatName))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Failed to find a Teams chat called " + chatName));
    }

    /**
     * Returns the messages created on or after the oldest date, as plain text, in the order they were sent.
     */
    private String getConversation(final String accessToken, final String chatId, final Instant oldest) {
        return microsoftTeams.getMessages(accessToken, chatId)
                .getValue()
                .stream()
                .filter(message -> "message".equals(message.messageType()))
                .filter(message -> getCreated(message).map(created -> !created.isBefore(oldest)).orElse(false))
                .sorted(Comparator.comparing(message -> getCreated(message).orElse(Instant.EPOCH)))
                .map(this::formatMessage)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.joining("\n"));
    }

    private Optional<Instant> getCreated(final MicrosoftTeamsMessage message) {
        return Try.of(() -> Instant.parse(Objects.requireNonNull(message.createdDateTime())))
                .toJavaOptional();
    }

    private String formatMessage(final MicrosoftTeamsMessage message) {
        final String content = Optional.ofNullable(message.body())
                .map(MicrosoftTeamsMessageBody::content)
                .map(htmlToText::getText)
                .map(String::trim)
                .orElse("");

        if (StringUtils.isBlank(content)) {
            return "";
        }

        final String sender = Optional.ofNullable(message.from())
                .map(MicrosoftTeamsIdentitySet::user)
                .map(MicrosoftTeamsUserIdentity::displayName)
                .filter(StringUtils::isNotBlank)
                .orElse("Unknown");

        return sender + ": " + content;
    }
}

@ApplicationScoped
class TeamsChatConfig {
    private static final int DEFAULT_RATING = 10;
    private static final int DEFAULT_TTL_SECONDS = 60 * 60 * 24; // 24 hours

    @Inject
    private ToStringGenerator toStringGenerator;

    @Inject
    @ConfigProperty(name = "sb.teams.accesstoken")
    private Optional<String> configAccessToken;

    @Inject
    @ConfigProperty(name = "sb.teams.chat")
    private Optional<String> configChat;

    @Inject
    @ConfigProperty(name = "sb.teams.days")
    private Optional<String> configDays;

    @Inject
    @ConfigProperty(name = "sb.teams.keywords")
    private Optional<String> configKeywords;

    @Inject
    @ConfigProperty(name = "sb.teams.generatekeywords")
    private Optional<String> configGenerateKeywords;

    @Inject
    @ConfigProperty(name = "sb.teams.keywordwindow")
    private Optional<String> configKeywordWindow;

    @Inject
    @ConfigProperty(name = "sb.teams.contextFilterQuestion")
    private Optional<String> configContextFilterQuestion;

    @Inject
    @ConfigProperty(name = "sb.teams.contextFilterMinimumRating")
    private Optional<String> configContextFilterMinimumRating;

    @Inject
    @ConfigProperty(name = "sb.teams.contextFilterDefaultRating")
    private Optional<String> configContextFilterDefaultRating;

    @Inject
    @ConfigProperty(name = "sb.teams.contextFilterGreaterThan")
    private Optional<String> configContextFilterGreaterThan;

    @Inject
    @ConfigProperty(name = "sb.teamschat.preprocessorHooks", defaultValue = "")
    private Optional<String> configPreprocessorHooks;

    @Inject
    @ConfigProperty(name = "sb.teamschat.preinitializationHooks", defaultValue = "")
    private Optional<String> configPreinitializationHooks;

    @Inject
    @ConfigProperty(name = "sb.teamschat.postinferenceHooks", defaultValue = "")
    private Optional<String> configPostInferenceHooks;

    @Inject
    @ConfigProperty(name = "sb.teamschat.ttlSeconds")
    private Optional<String> configTtlSeconds;

    @Inject
    private Keywords keywords;

    @Inject
    private ArgsAccessor argsAccessor;

    @Inject
    @Identifier("AES")
    private Encryptor textEncryptor;

    public Optional<String> getConfigAccessToken() {
        return configAccessToken;
    }

    public Optional<String> getConfigChat() {
        return configChat;
    }

    public Optional<String> getConfigDays() {
        return configDays;
    }

    public Optional<String> getConfigKeywords() {
        return configKeywords;
    }

    public Optional<String> getConfigGenerateKeywords() {
        return configGenerateKeywords;
    }

    public Optional<String> getConfigKeywordWindow() {
        return configKeywordWindow;
    }

    public Optional<String> getConfigContextFilterQuestion() {
        return configContextFilterQuestion;
    }

    public Optional<String> getConfigContextFilterMinimumRating() {
        return configContextFilterMinimumRating;
    }

    public Optional<String> getConfigContextFilterDefaultRating() {
        return configContextFilterDefaultRating;
    }

    public Optional<String> getConfigContextFilterGreaterThan() {
        return configContextFilterGreaterThan;
    }

    public Optional<String> getConfigPreprocessorHooks() {
        return configPreprocessorHooks;
    }

    public Optional<String> getConfigPreinitializationHooks() {
        return configPreinitializationHooks;
    }

    public Optional<String> getConfigPostInferenceHooks() {
        return configPostInferenceHooks;
    }

    public Optional<String> getConfigTtlSeconds() {
        return configTtlSeconds;
    }

    public ToStringGenerator getToStringGenerator() {
        return toStringGenerator;
    }

    public Keywords getKeywordsTool() {
        return keywords;
    }

    public ArgsAccessor getArgsAccessor() {
        return argsAccessor;
    }

    public Encryptor getTextEncryptor() {
        return textEncryptor;
    }

    public class LocalArguments implements LocalConfigFilteredItem, LocalConfigFilteredParent, LocalConfigKeywordsEntity {
        private final List<ToolArgs> arguments;

        private final List<String> prompts;

        private final Map<String, String> context;

        public LocalArguments(final List<ToolArgs> arguments, final List<String> prompts, final Map<String, String> context) {
            this.arguments = List.copyOf(arguments);
            this.prompts = List.copyOf(prompts);
            this.context = Map.copyOf(context);
        }

        @Override
        public String toString() {
            return getToStringGenerator().generateGetterConfig(this);
        }

        @Override
        public int hashCode() {
            return getToStringGenerator().generateHashGetterConfig(this);
        }

        public String getChat() {
            return getArgsAccessor().getArgument(
                            getConfigChat()::get,
                            arguments,
                            context,
                            TeamsChat.TEAMS_CHAT_ARG,
                            TeamsChat.TEAMS_CHAT_ARG,
                            "")
                    .getSafeValue()
                    .trim();
        }

        public int getDays() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigDays()::get,
                    arguments,
                    context,
                    CommonArguments.DAYS_ARG,
                    CommonArguments.DAYS_ARG,
                    "7");

            return Math.max(0, NumberUtils.toInt(argument.getSafeValue(), 7));
        }

        /*
            Get the oldest date to search from, starting from the start of the current day.
            This improves the cache if we have to rerun the tool multiple times in a day, as the
            oldest date will be the same.
        */
        public Instant getOldest() {
            return LocalDateTime.now(ZoneId.systemDefault())
                    .toLocalDate()
                    .atStartOfDay()
                    .minusDays(getDays())
                    .atZone(ZoneId.systemDefault())
                    .toInstant();
        }

        @SuppressWarnings("NullAway")
        public String getSecretAccessToken() {
            return Try.of(() -> getTextEncryptor().decrypt(context.get(TeamsChat.ACCESS_TOKEN_CONTEXT)))
                    .recover(e -> context.get(TeamsChat.ACCESS_TOKEN_CONTEXT))
                    .mapTry(Objects::requireNonNull)
                    .recoverWith(e -> Try.of(() -> getConfigAccessToken().get()))
                    .getOrElseThrow(() -> new InternalFailure("Microsoft Graph access token not found"));
        }

        @Override
        public List<String> getKeywords() {
            final List<String> keywords = getArgsAccessor().getArgumentList(
                            getConfigKeywords()::get,
                            arguments,
                            context,
                            CommonArguments.KEYWORDS_ARG,
                            CommonArguments.KEYWORDS_ARG,
                            "")
                    .stream()
                    .map(Argument::value)
                    .toList();

            if (getAutoGenerateKeywords()) {
                // Supplied keywords come first, followed by any new generated keywords, without duplicates
                return Stream.concat(
                                keywords.stream(),
                                getKeywordsTool().getKeywords(Map.of(), Stream.concat(prompts.stream(), Stream.of(getContextFilterQuestion())).toList(), List.of()).stream())
                        .distinct()
                        .toList();
            }

            return keywords;
        }

        public boolean getAutoGenerateKeywords() {
            final String value = getArgsAccessor().getArgument(
                    getConfigGenerateKeywords()::get,
                    arguments,
                    context,
                    CommonArguments.AUTO_GENERATE_KEYWORDS_ARG,
                    CommonArguments.AUTO_GENERATE_KEYWORDS_ARG,
                    "false").getSafeValue();

            return BooleanUtils.toBoolean(value);
        }

        @Override
        public int getKeywordWindow() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigKeywordWindow()::get,
                    arguments,
                    context,
                    CommonArguments.KEYWORD_WINDOW_ARG,
                    CommonArguments.KEYWORD_WINDOW_ARG,
                    Constants.DEFAULT_DOCUMENT_TRIMMED_SECTION_LENGTH + "");

            return NumberUtils.toInt(argument.getSafeValue(), Constants.DEFAULT_DOCUMENT_TRIMMED_SECTION_LENGTH);
        }

        @Override
        public String getEntity() {
            return getArgsAccessor().getArgument(
                    null,
                    arguments,
                    context,
                    CommonArguments.ENTITY_NAME_CONTEXT_ARG,
                    CommonArguments.ENTITY_NAME_CONTEXT_ARG,
                    "").getSafeValue();
        }

        @Override
        public String getContextFilterQuestion() {
            return getArgsAccessor().getArgument(
                            getConfigContextFilterQuestion()::get,
                            arguments,
                            context,
                            CommonArguments.CONTENT_RATING_QUESTION_ARG,
                            CommonArguments.CONTENT_RATING_QUESTION_ARG,
                            "")
                    .getSafeValue();
        }

        @Override
        public Integer getContextFilterMinimumRating() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigContextFilterMinimumRating()::get,
                    arguments,
                    context,
                    CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG,
                    CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG,
                    "0");

            return NumberUtils.toInt(argument.getSafeValue(), 0);
        }

        @Override
        public Integer getDefaultRating() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigContextFilterDefaultRating()::get,
                    arguments,
                    context,
                    CommonArguments.DEFAULT_RATING_ARG,
                    CommonArguments.DEFAULT_RATING_ARG,
                    DEFAULT_RATING + "");

            return Math.max(0, NumberUtils.toInt(argument.getSafeValue(), DEFAULT_RATING));
        }

        @Override
        public boolean isContextFilterUpperLimit() {
            final String value = getArgsAccessor().getArgument(
                    getConfigContextFilterGreaterThan()::get,
                    arguments,
                    context,
                    CommonArguments.FILTER_GREATER_THAN_ARG,
                    CommonArguments.FILTER_GREATER_THAN_ARG,
                    "").getSafeValue();

            return BooleanUtils.toBoolean(value);
        }

        public String getPreprocessingHooks() {
            return getArgsAccessor().getArgument(
                    getConfigPreprocessorHooks()::get,
                    arguments,
                    context,
                    CommonArguments.PREPROCESSOR_HOOKS_ARG,
                    CommonArguments.PREPROCESSOR_HOOKS_ARG,
                    "").getSafeValue();
        }

        public String getPreinitializationHooks() {
            return getArgsAccessor().getArgument(
                    getConfigPreinitializationHooks()::get,
                    arguments,
                    context,
                    CommonArguments.PREINITIALIZATION_HOOKS_ARG,
                    CommonArguments.PREINITIALIZATION_HOOKS_ARG,
                    "").getSafeValue();
        }

        public String getPostInferenceHooks() {
            return getArgsAccessor().getArgument(
                    getConfigPostInferenceHooks()::get,
                    arguments,
                    context,
                    CommonArguments.POSTINFERENCE_HOOKS_ARG,
                    CommonArguments.POSTINFERENCE_HOOKS_ARG,
                    "").getSafeValue();
        }

        public int getCacheTtl() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigTtlSeconds()::get,
                    arguments,
                    context,
                    TeamsChat.TTL_SECONDS_ARG,
                    TeamsChat.TTL_SECONDS_ARG,
                    DEFAULT_TTL_SECONDS + "");

            return Math.max(0, NumberUtils.toInt(argument.getSafeValue(), DEFAULT_TTL_SECONDS));
        }
    }
}
