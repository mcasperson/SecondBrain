package secondbrain.domain.tools.slackzengoogle;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.google.common.collect.ImmutableList;
import io.smallrye.common.annotation.Identifier;
import io.vavr.control.Try;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang.math.NumberUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jspecify.annotations.Nullable;
import secondbrain.domain.args.ArgsAccessor;
import secondbrain.domain.args.Argument;
import secondbrain.domain.concurrency.SharedVirtualThreadExecutor;
import secondbrain.domain.config.LocalSkipEmptyInLastDuration;
import secondbrain.domain.constants.Constants;
import secondbrain.domain.context.EnvironmentSettings;
import secondbrain.domain.context.HashMapEnvironmentSettings;
import secondbrain.domain.context.RagDocumentContext;
import secondbrain.domain.context.RagMultiDocumentContext;
import secondbrain.domain.exceptionhandling.ExceptionHandler;
import secondbrain.domain.exceptionhandling.ExceptionMapping;
import secondbrain.domain.exceptions.ExternalFailure;
import secondbrain.domain.exceptions.InsufficientContext;
import secondbrain.domain.exceptions.InternalFailure;
import secondbrain.domain.injection.Preferred;
import secondbrain.domain.json.JsonDeserializer;
import secondbrain.domain.objects.ToStringGenerator;
import secondbrain.domain.persist.LocalStorage;
import secondbrain.domain.reader.FileReader;
import secondbrain.domain.sanitize.SanitizeDocument;
import secondbrain.domain.tooldefs.*;
import secondbrain.domain.tools.CommonArguments;
import secondbrain.domain.tools.gong.Gong;
import secondbrain.domain.tools.googledocs.GoogleDocs;
import secondbrain.domain.tools.keyword.Keywords;
import secondbrain.domain.tools.planhat.PlanHat;
import secondbrain.domain.tools.planhat.PlanHatUsage;
import secondbrain.domain.tools.rating.RatingTool;
import secondbrain.domain.tools.salesforce.Salesforce;
import secondbrain.domain.tools.salesforce.SalesforceAccountDetails;
import secondbrain.domain.tools.slack.SlackChannel;
import secondbrain.domain.tools.slack.SlackSearch;
import secondbrain.domain.tools.teams.TeamsChat;
import secondbrain.domain.tools.zendesk.ZenDeskOrganization;
import secondbrain.domain.yaml.YamlDeserializer;
import secondbrain.infrastructure.llm.LlmClient;

import java.util.*;
import java.util.concurrent.Callable;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.pivovarit.collectors.ParallelCollectors.parallelToStream;


/**
 * This source-tool calls the zendesk, slack, and google tools to answer a prompt against multiple
 * entities defined in an external directory. The directory YAM looks like this:
 * <p>
 * entities:
 * - name: Entity1
 * zendesk: [1235484986222]
 * slack: [account-entity1]
 * googledocs: [2eoub28oeyb2o8yevb82oev2e]
 * - name: Entity2
 * zendesk: [789858675]
 * slack: [account-entity2]
 * googledocs: [789752yoyf2eo86fe2o86ef982o6ef]
 */
@ApplicationScoped
public class MultiSlackZenGoogle implements Tool<Void> {
    public static final String MULTI_SLACK_ZEN_EXCLUDE_CACHE_GETTER_ARG = "excludedGettersFromCacheKey";
    public static final String MULTI_SLACK_ZEN_TTL_SECONDS_ARG = "ttlSeconds";
    public static final String MULTI_SLACK_ZEN_URL_ARG = "url";
    public static final String MULTI_SLACK_ZEN_ADDITIONAL_SYSTEM_PROMPT = "additionalSystemPrompt";
    public static final String MULTI_SLACK_ZEN_STRIP_MARKDOWN_CODE_BLOCK = "stripMarkdownCodeBlock";
    public static final String MULTI_SLACK_ZEN_MAX_ENTITIES_ARG = "maxEntities";
    public static final String MULTI_SLACK_ZEN_MAX_ANNOTATION_PREFIX_ARG = "annotationPrefix";
    public static final String MULTI_SLACK_ZEN_META_REPORT_ARG = "metaReport";
    public static final String MULTI_SLACK_ZEN_META_FIELD_1_ARG = "contextMetaField1";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_1_ARG = "contextMetaPrompt1";
    public static final String MULTI_SLACK_ZEN_META_FIELD_2_ARG = "contextMetaField2";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_2_ARG = "contextMetaPrompt2";
    public static final String MULTI_SLACK_ZEN_META_FIELD_3_ARG = "contextMetaField3";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_3_ARG = "contextMetaPrompt3";
    public static final String MULTI_SLACK_ZEN_META_FIELD_4_ARG = "contextMetaField4";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_4_ARG = "contextMetaPrompt4";
    public static final String MULTI_SLACK_ZEN_META_FIELD_5_ARG = "contextMetaField5";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_5_ARG = "contextMetaPrompt5";
    public static final String MULTI_SLACK_ZEN_META_FIELD_6_ARG = "contextMetaField6";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_6_ARG = "contextMetaPrompt6";
    public static final String MULTI_SLACK_ZEN_META_FIELD_7_ARG = "contextMetaField7";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_7_ARG = "contextMetaPrompt7";
    public static final String MULTI_SLACK_ZEN_META_FIELD_8_ARG = "contextMetaField8";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_8_ARG = "contextMetaPrompt8";
    public static final String MULTI_SLACK_ZEN_META_FIELD_9_ARG = "contextMetaField9";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_9_ARG = "contextMetaPrompt9";
    public static final String MULTI_SLACK_ZEN_META_FIELD_10_ARG = "contextMetaField10";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_10_ARG = "contextMetaPrompt10";
    public static final String MULTI_SLACK_ZEN_META_FIELD_11_ARG = "contextMetaField11";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_11_ARG = "contextMetaPrompt11";
    public static final String MULTI_SLACK_ZEN_META_FIELD_12_ARG = "contextMetaField12";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_12_ARG = "contextMetaPrompt12";
    public static final String MULTI_SLACK_ZEN_META_FIELD_13_ARG = "contextMetaField13";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_13_ARG = "contextMetaPrompt13";
    public static final String MULTI_SLACK_ZEN_META_FIELD_14_ARG = "contextMetaField14";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_14_ARG = "contextMetaPrompt14";
    public static final String MULTI_SLACK_ZEN_META_FIELD_15_ARG = "contextMetaField15";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_15_ARG = "contextMetaPrompt15";
    public static final String MULTI_SLACK_ZEN_META_FIELD_16_ARG = "contextMetaField16";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_16_ARG = "contextMetaPrompt16";
    public static final String MULTI_SLACK_ZEN_META_FIELD_17_ARG = "contextMetaField17";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_17_ARG = "contextMetaPrompt17";
    public static final String MULTI_SLACK_ZEN_META_FIELD_18_ARG = "contextMetaField18";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_18_ARG = "contextMetaPrompt18";
    public static final String MULTI_SLACK_ZEN_META_FIELD_19_ARG = "contextMetaField19";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_19_ARG = "contextMetaPrompt19";
    public static final String MULTI_SLACK_ZEN_META_FIELD_20_ARG = "contextMetaField20";
    public static final String MULTI_SLACK_ZEN_META_PROMPT_20_ARG = "contextMetaPrompt20";
    public static final String MULTI_SLACK_ZEN_MIN_TIME_BASED_CONTENT_ARG = "minTimeBasedContent";

    private static final int BATCH_SIZE = 10;
    private static final String INSTRUCTIONS = """
            You are helpful agent.
            You are given the contents of a multiple Slack channels, Microsoft Teams chats, Google Documents, PlanHat activities, Gong calls, Salesforce emails, and the help desk tickets from ZenDesk.
            You must answer the prompt based on the information provided.
            """;

    @Inject
    private ToStringGenerator toStringGenerator;

    @Inject
    private SlackChannel slackChannel;

    @Inject
    private SlackSearch slackSearch;

    @Inject
    private TeamsChat teamsChat;

    @Inject
    private GoogleDocs googleDocs;

    @Inject
    private PlanHat planHat;

    @Inject
    private PlanHatUsage planHatUsage;

    @Inject
    private ZenDeskOrganization zenDeskOrganization;

    @Inject
    private Gong gong;

    @Inject
    private Salesforce salesforce;

    @Inject
    private SalesforceAccountDetails salesforceAccountDetails;

    @Inject
    private RatingTool ratingTool;

    @Inject
    @Preferred
    private LlmClient llmClient;

    @Inject
    private YamlDeserializer yamlDeserializer;

    @Inject
    private FileReader fileReader;

    @Inject
    private MultiSlackZenGoogleConfig config;

    @Inject
    private ExceptionHandler exceptionHandler;

    @Inject
    private Logger logger;

    @Inject
    private JsonDeserializer jsonDeserializer;

    @Inject
    @Identifier("findFirstMarkdownBlock")
    private SanitizeDocument findFirstMarkdownBlock;

    @Inject
    private ExceptionMapping exceptionMapping;

    @Inject
    @Preferred
    private LocalStorage localStorage;

    @Inject
    private SharedVirtualThreadExecutor sharedExecutor;

    @Override
    public String getName() {
        return MultiSlackZenGoogle.class.getSimpleName();
    }

    @Override
    public String getDescription() {
        return """
                Queries an entity directory stored in a URL.
                Example queries include:
                * Load the entity directory from "https://example.org/directory.yaml" and find all references to the person John Smith.
                * Given the directory from "/home/user/data/entities.yml" write a story about the use of the astro framework.
                """.stripIndent();
    }

    @Override
    public List<ToolArguments> getArguments() {
        return ImmutableList.of(
                new ToolArguments(MULTI_SLACK_ZEN_URL_ARG, "The entity directory URL", ""),
                new ToolArguments(CommonArguments.KEYWORDS_ARG, "The keywords to limit the child context to", ""),
                new ToolArguments(CommonArguments.KEYWORD_WINDOW_ARG, "The window size around any matching keywords", ""),
                new ToolArguments(CommonArguments.AUTO_GENERATE_KEYWORDS_ARG, "Set to true to automatically generate keywords from the prompt using the Keywords LLM tool", "false"),
                new ToolArguments(CommonArguments.ENTITY_NAME_CONTEXT_ARG, "The optional name of the entity to query", ""),
                new ToolArguments(MULTI_SLACK_ZEN_MAX_ENTITIES_ARG, "The optional maximum number of entities to process", "0"),
                new ToolArguments(CommonArguments.DAYS_ARG, "The number of days to query", ""),
                new ToolArguments(CommonArguments.MINIMUM_CONTENT_LENGTH, "The minimum number of characters a context item must have to be included (0 = no minimum)", "0"),
                new ToolArguments(CommonArguments.REQUIRE_COMPANY, "Set to true to require a company name to be supplied before retrieving data from sub-tools", "false"));
    }

    @Override
    public List<RagDocumentContext<Void>> getContext(
            final Map<String, String> environmentSettings,
            final List<String> prompts,
            final List<ToolArgs> arguments) {
        final String prompt = prompts.isEmpty() ? "" : prompts.getFirst();
        logger.fine("Getting context for " + getName());

        final MultiSlackZenGoogleConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);

        logger.fine("Settings are:\n" + parsedArgs);

        final EntityDirectory entityDirectory = Try.of(() -> fileReader.read(parsedArgs.getUrl()))
                .map(file -> yamlDeserializer.deserialize(file, EntityDirectory.class))
                .getOrElseThrow(ex -> new ExternalFailure("Failed to download or parse the entity directory", ex));

        /*
            We want to randomize the order of the entities to allow multiple concurrent instances of this tool
            to process different entities. If the list is processed in the same order, we risk each instance
            of the tool running into API limits for the same entities over and over again.
         */
        final List<PositionalEntity> shuffledList = new ArrayList<>(entityDirectory.getPositionalEntities().stream()
                .filter(entity -> parsedArgs.getEntityName().isEmpty() || parsedArgs.getEntityName().contains(entity.entity.name().toLowerCase(Locale.ROOT)))
                .limit(parsedArgs.getMaxEntities() == 0 ? Long.MAX_VALUE : parsedArgs.getMaxEntities())
                .toList());
        Collections.shuffle(shuffledList);

        final List<RagDocumentContext<Void>> ragContext = shuffledList
                .stream()
                // This needs java 24 to be useful with HTTP clients like RESTEasy: https://github.com/orgs/resteasy/discussions/4300
                // We batch here to interleave API requests to the various external data sources
                .collect(parallelToStream(entity -> getEntityContext(entity, environmentSettings, prompt, parsedArgs).stream(), c -> c.batching().executor(sharedExecutor.getExecutor()).parallelism(BATCH_SIZE)))
                .flatMap(stream -> stream)
                // We want the context sorted back into a predictable order to avoid a cache miss due to the contents of the system prompt changing
                .sorted(Comparator.comparing(RagDocumentContext::tool))
                .toList();

        if (ragContext.isEmpty()) {
            throw new InsufficientContext("No Salesforce emails, ZenDesk tickets, Slack messages, or PlanHat activities found.");
        }

        return ragContext;
    }

    @SuppressWarnings("unchecked")
    @Override
    public RagMultiDocumentContext<Void> call(
            final Map<String, String> environmentSettings,
            final List<String> prompts,
            final List<ToolArgs> arguments) {
        logger.fine("Calling " + getName());

        final MultiSlackZenGoogleConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);

        logger.fine(parsedArgs.toString());

        final String cacheKey = generateCacheKey(parsedArgs, prompts);

        @SuppressWarnings("unchecked") final RagMultiDocumentContext<Void> result = (RagMultiDocumentContext<Void>) Try.of(() -> localStorage.getOrPutObject(
                                getName(),
                                getName() + "V2",
                                cacheKey,
                                parsedArgs.getCacheTtl(),
                                RagMultiDocumentContext.class,
                                () -> callPrivate(environmentSettings, prompts, arguments))
                        .result())
                .filter(Objects::nonNull)
                .onFailure(NoSuchElementException.class, ex -> logger.info("No value found for " + getName() + " " + cacheKey))
                .get();
        return result;
    }

    private String generateCacheKey(final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final List<String> prompts) {
        // We need to exclude some static values that do not affect the output from the string that generates the cache key
        return Integer.toString((toStringGenerator.generateGetterConfig(parsedArgs, parsedArgs.getExcludeCacheGetters()) + "_" + String.join("_", prompts)).hashCode());
    }

    private RagMultiDocumentContext<Void> callPrivate(
            final Map<String, String> environmentSettings,
            final List<String> prompts,
            final List<ToolArgs> arguments) {
        final MultiSlackZenGoogleConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);

        final Try<RagMultiDocumentContext<Void>> result = Try.of(() -> getContext(environmentSettings, prompts, arguments))
                .map(ragContext -> mergeContext(
                        prompts,
                        getInstructions(ragContext)
                                + "\n" + parsedArgs.getAdditionalSystemPrompt(),
                        ragContext,
                        parsedArgs))
                .map(ragDoc -> llmClient.callWithCache(
                        ragDoc,
                        environmentSettings,
                        getName()))
                /*
                    Some LLMs, like Gemini flash, just will not strip the markdown code block.
                    See https://community.n8n.io/t/psa-extracting-output-from-gemini-models/83374
                    Se we do this manually if required.
                 */
                .map(ragDoc -> parsedArgs.getStripMarkdownCodeBlock()
                        ? ragDoc.updateResponses(ragDoc.getResponses().stream()
                        .map(r -> StringUtils.trim(findFirstMarkdownBlock.sanitize(r)))
                        .toList())
                        : ragDoc)
                .recover(InsufficientContext.class, e -> new RagMultiDocumentContext<Void>(prompts)
                        .updateResponse(e.getClass().getSimpleName() + ": No Salesforce emails, ZenDesk tickets, Slack messages, or PlanHat activities found."))
                .recover(NoSuchElementException.class, e -> new RagMultiDocumentContext<Void>(prompts)
                        .updateResponse(e.getClass().getSimpleName() + ": Resulting content does meet minimum context rating."));

        return exceptionMapping.map(result).get();
    }

    private String getInstructions(final List<RagDocumentContext<Void>> individualContexts) {
        return INSTRUCTIONS
                + getAdditionalSlackInstructions(individualContexts)
                + getAdditionalTeamsInstructions(individualContexts)
                + getAdditionalPlanHatInstructions(individualContexts)
                + getAdditionalGoogleDocsInstructions(individualContexts)
                + getAdditionalGongInstructions(individualContexts)
                + getAdditionalSalesforceInstructions(individualContexts)
                + getAdditionalZenDeskInstructions(individualContexts);
    }

    private List<RagDocumentContext<Void>> validateSufficientContext(final List<RagDocumentContext<Void>> ragContext, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs) {
        if (slackContextCount(ragContext)
                + teamsContextCount(ragContext)
                + zenDeskContextCount(ragContext)
                + planhatContextCount(ragContext)
                + gongContextCount(ragContext)
                + salesforceContextCount(ragContext)
                < parsedArgs.getMinTimeBasedContext()) {
            return List.of();
        }

        return ragContext;
    }

    /**
     * If there is no google doc to include in the prompt, make a note in the system prompt to ignore any reference to google docs.
     */
    private String getAdditionalGoogleDocsInstructions(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (googleDocsContextCount(ragContext) == 0) {
            return "No " + googleDocs.getContextLabel() + " are available. You will be penalized for referencing any " + googleDocs.getContextLabel() + " in the response.";
        }

        return "";
    }

    private long googleDocsContextCount(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (ragContext == null) {
            return 0;
        }

        return ragContext.stream().filter(ragDoc -> ragDoc.contextLabel().contains(googleDocs.getContextLabel())).count();
    }

    /**
     * If there is no zen desk tickets to include in the prompt, make a note in the system prompt to ignore any reference to zen desk.
     */
    private String getAdditionalZenDeskInstructions(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (zenDeskContextCount(ragContext) == 0) {
            return "No " + zenDeskOrganization.getContextLabel() + " are available. You will be penalized for referencing any " + zenDeskOrganization.getContextLabel() + " in the response.";
        }

        return "";
    }

    private long zenDeskContextCount(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (ragContext == null) {
            return 0;
        }

        return ragContext.stream().filter(ragDoc -> ragDoc.contextLabel().contains(zenDeskOrganization.getContextLabel())).count();
    }

    /**
     * If there are no slack messages to include in the prompt, make a note in the system prompt to ignore any reference to slack messages.
     */
    private String getAdditionalSlackInstructions(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (slackContextCount(ragContext) == 0) {
            return "No " + slackChannel.getContextLabel() + " are available. You will be penalized for referencing any " + slackChannel.getContextLabel() + " in the response.";
        }

        return "";
    }

    /**
     * If there are no Teams messages to include in the prompt, make a note in the system prompt to ignore any reference to Teams messages.
     */
    private String getAdditionalTeamsInstructions(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (teamsContextCount(ragContext) == 0) {
            return "No " + teamsChat.getContextLabel() + " are available. You will be penalized for referencing any " + teamsChat.getContextLabel() + " in the response.";
        }

        return "";
    }

    private long teamsContextCount(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (ragContext == null) {
            return 0;
        }

        return ragContext.stream().filter(ragDoc -> ragDoc.contextLabel().contains(teamsChat.getContextLabel())).count();
    }

    private long slackContextCount(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (ragContext == null) {
            return 0;
        }

        return ragContext.stream().filter(ragDoc -> ragDoc.contextLabel().contains(slackChannel.getContextLabel())).count();
    }

    /**
     * If there are no planhat activities to include in the prompt, make a note in the system prompt to ignore any reference to planhat activities.
     */
    private String getAdditionalPlanHatInstructions(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (planhatContextCount(ragContext) == 0) {
            return "No " + planHat.getContextLabel() + " are available. You will be penalized for referencing any " + planHat.getContextLabel() + " in the response.";
        }

        return "";
    }

    /**
     * If there are no gong calls to include in the prompt, make a note in the system prompt to ignore any reference to gong calls.
     */
    private String getAdditionalGongInstructions(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (gongContextCount(ragContext) == 0) {
            return "No " + gong.getContextLabel() + " are available. You will be penalized for referencing any " + gong.getContextLabel() + " in the response.";
        }

        return "";
    }

    /**
     * If there are no salesforce emails to include in the prompt, make a note in the system prompt to ignore any reference to salesforce activities.
     */
    private String getAdditionalSalesforceInstructions(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (salesforceContextCount(ragContext) == 0) {
            return "No " + salesforce.getContextLabel() + " are available. You will be penalized for referencing any " + salesforce.getContextLabel() + " in the response.";
        }

        return "";
    }

    private long planhatContextCount(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (ragContext == null) {
            return 0;
        }

        return ragContext.stream().filter(ragDoc -> ragDoc.contextLabel().contains(planHat.getContextLabel())).count();
    }

    private long gongContextCount(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (ragContext == null) {
            return 0;
        }

        return ragContext.stream().filter(ragDoc -> ragDoc.contextLabel().contains(gong.getContextLabel())).count();
    }

    private long salesforceContextCount(@Nullable final List<RagDocumentContext<Void>> ragContext) {
        if (ragContext == null) {
            return 0;
        }

        return ragContext.stream().filter(ragDoc -> ragDoc.contextLabel().contains(salesforce.getContextLabel())).count();
    }

    @Override
    public int contextHashCode(final Map<String, String> environmentSettings, final List<String> prompts, final List<ToolArgs> arguments) {
        final MultiSlackZenGoogleConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);
        return 31 * parsedArgs.hashCode() + prompts.hashCode();
    }

    @Override
    public String getContextLabel() {
        return "Unused";
    }

    /**
     * Try and get all the downstream context. Note that this tool is a long-running operation that attempts to access a lot
     * of data. We silently fail for any downstream context that could not be retrieved rather than fail the entire operation.
     */
    private List<RagDocumentContext<Void>> getEntityContext(
            final PositionalEntity positionalEntity,
            final Map<String, String> context,
            final String prompt,
            final MultiSlackZenGoogleConfig.LocalArguments parsedArgs) {
        logger.info("Getting context for " + positionalEntity.entity().name());

        final Entity entity = positionalEntity.entity();

        if (entity.disabled()) {
            return List.of();
        }

        final List<Callable<List<RagDocumentContext<Void>>>> contextCalls = List.of(
                () -> getGongContext(positionalEntity, parsedArgs, prompt, context),
                () -> getZenContext(positionalEntity, parsedArgs, prompt, context),
                () -> getSlackContext(positionalEntity, parsedArgs, prompt, context),
                () -> getTeamsChatContext(positionalEntity, parsedArgs, prompt, context),
                () -> getGoogleContext(positionalEntity, parsedArgs, prompt, context),
                () -> getPlanhatContext(positionalEntity, parsedArgs, prompt, context),
                () -> getSalesforceContext(positionalEntity, parsedArgs, prompt, context),
                () -> getSalesforceAccountDetailsContext(positionalEntity, prompt, context),
                () -> getPlanhatUsageContext(positionalEntity, parsedArgs, prompt, context),
                // Slack searches use AND logic. This means we need to search each of the IDs (i.e. salesforce and planhat) separately.
                () -> CollectionUtils.collate(positionalEntity.entity().getSalesforce(), positionalEntity.entity().getPlanHat())
                        .stream()
                        .flatMap(id -> getSlackKeywordContext(positionalEntity, parsedArgs, prompt, context, id).stream())
                        .toList()
        );

        final List<RagDocumentContext<Void>> retValue = contextCalls
                .stream()
                // This needs java 24 to be useful with HTTP clients like RESTEasy: https://github.com/orgs/resteasy/discussions/4300
                // We batch here to interleave API requests to the various external data sources
                .collect(parallelToStream(call -> Try.of(call::call)
                                .map(List::stream)
                                .onFailure(ex -> logger.warning("Failed to get context for " + positionalEntity.entity().name() + ": " + exceptionHandler.getExceptionMessage(ex)))
                                .get(),
                        c -> c.batching().executor(sharedExecutor.getExecutor()).parallelism(BATCH_SIZE)))
                .flatMap(stream -> stream)
                .toList();

        return validateSufficientContext(retValue, parsedArgs);
    }

    private MetaObjectResult getContextCount(final List<RagDocumentContext<Void>> ragContext) {
        return new MetaObjectResult(
                "ContextCount",
                ragContext.size(),
                null,
                getName());
    }

    private List<MetaObjectResult> getMetaResults(final List<RagDocumentContext<Void>> ragContext, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs) {
        final List<MetaObjectResult> results = new ArrayList<MetaObjectResult>();

        final List<Pair<String, String>> metaFields = List.of(
                Pair.of(parsedArgs.getMetaField1(), parsedArgs.getMetaPrompt1()),
                Pair.of(parsedArgs.getMetaField2(), parsedArgs.getMetaPrompt2()),
                Pair.of(parsedArgs.getMetaField3(), parsedArgs.getMetaPrompt3()),
                Pair.of(parsedArgs.getMetaField4(), parsedArgs.getMetaPrompt4()),
                Pair.of(parsedArgs.getMetaField5(), parsedArgs.getMetaPrompt5()),
                Pair.of(parsedArgs.getMetaField6(), parsedArgs.getMetaPrompt6()),
                Pair.of(parsedArgs.getMetaField7(), parsedArgs.getMetaPrompt7()),
                Pair.of(parsedArgs.getMetaField8(), parsedArgs.getMetaPrompt8()),
                Pair.of(parsedArgs.getMetaField9(), parsedArgs.getMetaPrompt9()),
                Pair.of(parsedArgs.getMetaField10(), parsedArgs.getMetaPrompt10()),
                Pair.of(parsedArgs.getMetaField11(), parsedArgs.getMetaPrompt11()),
                Pair.of(parsedArgs.getMetaField12(), parsedArgs.getMetaPrompt12()),
                Pair.of(parsedArgs.getMetaField13(), parsedArgs.getMetaPrompt13()),
                Pair.of(parsedArgs.getMetaField14(), parsedArgs.getMetaPrompt14()),
                Pair.of(parsedArgs.getMetaField15(), parsedArgs.getMetaPrompt15()),
                Pair.of(parsedArgs.getMetaField16(), parsedArgs.getMetaPrompt16()),
                Pair.of(parsedArgs.getMetaField17(), parsedArgs.getMetaPrompt17()),
                Pair.of(parsedArgs.getMetaField18(), parsedArgs.getMetaPrompt18()),
                Pair.of(parsedArgs.getMetaField19(), parsedArgs.getMetaPrompt19()),
                Pair.of(parsedArgs.getMetaField20(), parsedArgs.getMetaPrompt20())
        );

        for (final Pair<String, String> metaField : metaFields) {

            if (StringUtils.isNotBlank(metaField.getLeft()) && StringUtils.isNotBlank(metaField.getRight()) && !ragContext.isEmpty()) {
                final String content = ragContext.stream()
                        .map(RagDocumentContext::document)
                        .collect(Collectors.joining("\n"));

                final int value = Try.of(() -> ratingTool.call(
                                Map.of(RatingTool.RATING_DOCUMENT_CONTEXT_ARG, content),
                                List.of(metaField.getRight()),
                                List.of()).getResponses().get(0))
                        .map(rating -> Integer.parseInt(rating.trim()))
                        .onFailure(ex -> logger.warning("Rating tool failed for " + metaField.getLeft() + ": " + exceptionHandler.getExceptionMessage(ex)))
                        // Meta-fields are a best effort, and we default to 0
                        .recover(ex -> 0)
                        .get();

                results.add(new MetaObjectResult(metaField.getLeft(), value, null, getName()));
            }
        }

        return results;
    }

    /**
     * Search slack for any mention of the salesforce and planhat ids. This will pick up call summaries that are posted
     * to slack by the salesforce integration.
     */
    private List<RagDocumentContext<Void>> getSlackKeywordContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context, final String id) {
        logger.fine("Getting Slack keywords for " + positionalEntity.entity().name());

        // Add any specific keywords
        final List<String> keywords = new ArrayList<>(parsedArgs.getKeywords());

        // build the environment settings
        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .add(CommonArguments.ENTITY_NAME_CONTEXT_ARG, positionalEntity.entity().name())
                .addToolCall(getName(), positionalEntity.entity().name());

        return Try
                // Combine all the keywords we are going to search for
                .of(() -> List.of(
                        new ToolArgs(CommonArguments.MINIMUM_CONTENT_LENGTH, parsedArgs.getMinimumContentLength() + "", true),
                        new ToolArgs(CommonArguments.CONTENT_RATING_QUESTION_ARG, parsedArgs.getIndividualContextFilterQuestion(), true),
                        new ToolArgs(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, parsedArgs.getIndividualContextFilterMinimumRating() + "", true),
                        new ToolArgs(CommonArguments.DEFAULT_RATING_ARG, parsedArgs.getDefaultRating() + "", true),
                        new ToolArgs(SlackSearch.SLACK_SEARCH_KEYWORDS_ARG, id, true),
                        new ToolArgs(CommonArguments.KEYWORDS_ARG, String.join(",", keywords), true),
                        new ToolArgs(CommonArguments.SKIP_EMPTY_IN_LAST_DURATION, Boolean.toString(parsedArgs.isSkipEmptyInLastDuration()), true),
                        new ToolArgs(CommonArguments.START_DATE, parsedArgs.getStartDate(), true),
                        new ToolArgs(CommonArguments.END_DATE, parsedArgs.getEndDate(), true),
                        new ToolArgs(CommonArguments.DAYS_ARG, "" + parsedArgs.getDays(), true),
                        new ToolArgs(CommonArguments.REQUIRE_COMPANY, parsedArgs.isRequireCompany() + "", true)))
                // Search for the keywords
                .map(args -> slackSearch.getContext(envSettings, List.of(prompt), args))
                // We continue on even if one tool fails, so log and swallow the exception
                .onFailure(InternalFailure.class, ex -> logger.severe("Slack keyword search failed, ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                .onFailure(ExternalFailure.class, ex -> logger.warning("Slack keyword search failed, ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                // If anything fails, get an empty list
                .getOrElse(List::of)
                // Post-process the rag context
                .stream()
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private List<RagDocumentContext<Void>> getGongContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context) {
        logger.fine("Getting Gong transcripts for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        // build the environment settings
        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .add(CommonArguments.ENTITY_NAME_CONTEXT_ARG, positionalEntity.entity().name())
                .addToolCall(getName(), positionalEntity.entity().name());

        return Objects.requireNonNullElse(positionalEntity.entity().salesforce(), List.<String>of())
                .stream()
                .filter(StringUtils::isNotBlank)
                .map(id -> List.of(
                        new ToolArgs(CommonArguments.MINIMUM_CONTENT_LENGTH, parsedArgs.getMinimumContentLength() + "", true),
                        new ToolArgs(CommonArguments.CONTENT_RATING_QUESTION_ARG, parsedArgs.getIndividualContextFilterQuestion(), true),
                        new ToolArgs(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, parsedArgs.getIndividualContextFilterMinimumRating() + "", true),
                        new ToolArgs(CommonArguments.DEFAULT_RATING_ARG, parsedArgs.getDefaultRating() + "", true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_ARG, "" + !parsedArgs.getIndividualContextSummaryPrompt().isBlank(), true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG, parsedArgs.getIndividualContextSummaryPrompt(), true),
                        new ToolArgs(CommonArguments.KEYWORDS_ARG, String.join(",", parsedArgs.getKeywords()), true),
                        new ToolArgs(CommonArguments.KEYWORD_WINDOW_ARG, parsedArgs.getKeywordWindow().toString(), true),
                        new ToolArgs(Gong.COMPANY_ARG, id, true),
                        new ToolArgs(CommonArguments.SKIP_EMPTY_IN_LAST_DURATION, Boolean.toString(parsedArgs.isSkipEmptyInLastDuration()), true),
                        new ToolArgs(CommonArguments.START_DATE, parsedArgs.getStartDate(), true),
                        new ToolArgs(CommonArguments.END_DATE, parsedArgs.getEndDate(), true),
                        new ToolArgs(CommonArguments.DAYS_ARG, parsedArgs.getDays() + "", true),
                        new ToolArgs(CommonArguments.REQUIRE_COMPANY, parsedArgs.isRequireCompany() + "", true)))
                .flatMap(args -> Try.of(() -> gong.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(InternalFailure.class, ex -> logger.severe("Gong search failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .onFailure(ExternalFailure.class, ex -> logger.warning("Gong search failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private List<RagDocumentContext<Void>> getSalesforceContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context) {
        logger.fine("Getting Salesforce emails for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        // build the environment settings
        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .add(CommonArguments.ENTITY_NAME_CONTEXT_ARG, positionalEntity.entity().name())
                .addToolCall(getName(), positionalEntity.entity().name());

        return Objects.requireNonNullElse(positionalEntity.entity().salesforce(), List.<String>of())
                .stream()
                .filter(StringUtils::isNotBlank)
                .map(id -> List.of(
                        new ToolArgs(CommonArguments.MINIMUM_CONTENT_LENGTH, parsedArgs.getMinimumContentLength() + "", true),
                        new ToolArgs(CommonArguments.CONTENT_RATING_QUESTION_ARG, parsedArgs.getIndividualContextFilterQuestion(), true),
                        new ToolArgs(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, parsedArgs.getIndividualContextFilterMinimumRating() + "", true),
                        new ToolArgs(CommonArguments.DEFAULT_RATING_ARG, parsedArgs.getDefaultRating() + "", true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG, parsedArgs.getIndividualContextSummaryPrompt(), true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_ARG, "" + !parsedArgs.getIndividualContextSummaryPrompt().isBlank(), true),
                        new ToolArgs(CommonArguments.KEYWORDS_ARG, String.join(",", parsedArgs.getKeywords()), true),
                        new ToolArgs(CommonArguments.KEYWORD_WINDOW_ARG, parsedArgs.getKeywordWindow().toString(), true),
                        new ToolArgs(Salesforce.ACCOUNT_ID, id, true),
                        new ToolArgs(CommonArguments.SKIP_EMPTY_IN_LAST_DURATION, Boolean.toString(parsedArgs.isSkipEmptyInLastDuration()), true),
                        new ToolArgs(CommonArguments.START_DATE, parsedArgs.getStartDate(), true),
                        new ToolArgs(CommonArguments.END_DATE, parsedArgs.getEndDate(), true),
                        new ToolArgs(CommonArguments.DAYS_ARG, parsedArgs.getDays() + "", true),
                        new ToolArgs(CommonArguments.REQUIRE_COMPANY, parsedArgs.isRequireCompany() + "", true)))
                .flatMap(args -> Try.of(() -> salesforce.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(InternalFailure.class, ex -> logger.severe("Salesforce search failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .onFailure(ExternalFailure.class, ex -> logger.warning("Salesforce search failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private List<RagDocumentContext<Void>> getSalesforceAccountDetailsContext(final PositionalEntity positionalEntity, final String prompt, final Map<String, String> context) {
        logger.fine("Getting Salesforce account details for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .addToolCall(getName(), positionalEntity.entity().name());

        return Objects.requireNonNullElse(positionalEntity.entity().salesforce(), List.<String>of())
                .stream()
                .filter(StringUtils::isNotBlank)
                .map(id -> List.of(new ToolArgs(SalesforceAccountDetails.ACCOUNT_ID_ARG, id, true)))
                .flatMap(args -> Try.of(() -> salesforceAccountDetails.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(ex -> logger.warning("Salesforce account details failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private List<RagDocumentContext<Void>> getPlanhatContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context) {
        logger.fine("Getting PlanHat activities for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .add(CommonArguments.ENTITY_NAME_CONTEXT_ARG, positionalEntity.entity().name())
                .addToolCall(getName(), positionalEntity.entity().name());

        return Objects.requireNonNullElse(positionalEntity.entity().getPlanHat(), List.<String>of())
                .stream()
                .filter(StringUtils::isNotBlank)
                .map(id -> List.of(
                        new ToolArgs(CommonArguments.MINIMUM_CONTENT_LENGTH, parsedArgs.getMinimumContentLength() + "", true),
                        new ToolArgs(CommonArguments.CONTENT_RATING_QUESTION_ARG, parsedArgs.getIndividualContextFilterQuestion(), true),
                        new ToolArgs(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, parsedArgs.getIndividualContextFilterMinimumRating() + "", true),
                        new ToolArgs(CommonArguments.DEFAULT_RATING_ARG, parsedArgs.getDefaultRating() + "", true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_ARG, "" + !parsedArgs.getIndividualContextSummaryPrompt().isBlank(), true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG, parsedArgs.getIndividualContextSummaryPrompt(), true),
                        new ToolArgs(CommonArguments.KEYWORDS_ARG, String.join(",", parsedArgs.getKeywords()), true),
                        new ToolArgs(CommonArguments.KEYWORD_WINDOW_ARG, parsedArgs.getKeywordWindow().toString(), true),
                        new ToolArgs(PlanHat.COMPANY_ID_ARGS, id, true),
                        new ToolArgs(CommonArguments.SKIP_EMPTY_IN_LAST_DURATION, Boolean.toString(parsedArgs.isSkipEmptyInLastDuration()), true),
                        new ToolArgs(CommonArguments.START_DATE, parsedArgs.getStartDate(), true),
                        new ToolArgs(CommonArguments.END_DATE, parsedArgs.getEndDate(), true),
                        new ToolArgs(CommonArguments.DAYS_ARG, parsedArgs.getDays() + "", true),
                        new ToolArgs(CommonArguments.REQUIRE_COMPANY, parsedArgs.isRequireCompany() + "", true)))
                .flatMap(args -> Try.of(() -> planHat.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(InternalFailure.class, ex -> logger.severe("Planhat search failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .onFailure(ExternalFailure.class, ex -> logger.warning("Planhat search failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private List<RagDocumentContext<Void>> getPlanhatUsageContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context) {
        logger.fine("Getting PlanHat usage for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .addToolCall(getName(), positionalEntity.entity().name());

        return Objects.requireNonNullElse(positionalEntity.entity().getPlanHat(), List.<String>of())
                .stream()
                .filter(StringUtils::isNotBlank)
                .map(id -> List.of(
                        new ToolArgs(CommonArguments.MINIMUM_CONTENT_LENGTH, parsedArgs.getMinimumContentLength() + "", true),
                        new ToolArgs(PlanHatUsage.COMPANY_ID_ARGS, id, true),
                        new ToolArgs(CommonArguments.REQUIRE_COMPANY, parsedArgs.isRequireCompany() + "", true)))
                .flatMap(args -> Try.of(() -> planHatUsage.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(ex -> logger.warning("Planhat usage failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private List<RagDocumentContext<Void>> getGoogleContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context) {
        logger.fine("Getting Google Docs for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .add(CommonArguments.ENTITY_NAME_CONTEXT_ARG, positionalEntity.entity().name())
                .addToolCall(getName(), positionalEntity.entity().name());

        return Objects.requireNonNullElse(positionalEntity.entity().getGoogleDcos(), List.<String>of())
                .stream()
                .filter(StringUtils::isNotBlank)
                .map(id -> List.of(
                        new ToolArgs(CommonArguments.MINIMUM_CONTENT_LENGTH, parsedArgs.getMinimumContentLength() + "", true),
                        new ToolArgs(CommonArguments.CONTENT_RATING_QUESTION_ARG, parsedArgs.getIndividualContextFilterQuestion(), true),
                        new ToolArgs(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, parsedArgs.getIndividualContextFilterMinimumRating() + "", true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_ARG, "" + !parsedArgs.getIndividualContextSummaryPrompt().isBlank(), true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG, parsedArgs.getIndividualContextSummaryPrompt(), true),
                        new ToolArgs(GoogleDocs.GOOGLE_DOC_ID_ARG, id, true),
                        new ToolArgs(CommonArguments.KEYWORDS_ARG, String.join(",", parsedArgs.getKeywords()), true),
                        new ToolArgs(CommonArguments.KEYWORD_WINDOW_ARG, parsedArgs.getKeywordWindow().toString(), true),
                        new ToolArgs(CommonArguments.REQUIRE_COMPANY, parsedArgs.isRequireCompany() + "", true)))
                .flatMap(args -> Try.of(() -> googleDocs.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(InternalFailure.class, ex -> logger.info("Google doc failed, ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .onFailure(ExternalFailure.class, ex -> logger.warning("Google doc failed, ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .toList();
    }

    private List<RagDocumentContext<Void>> getSlackContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context) {
        logger.fine("Getting Slack channel for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .add(CommonArguments.ENTITY_NAME_CONTEXT_ARG, positionalEntity.entity().name())
                .addToolCall(getName(), positionalEntity.entity().name());

        return Objects.requireNonNullElse(positionalEntity.entity().getSlack(), List.<String>of())
                .stream()
                .filter(StringUtils::isNotBlank)
                .map(id -> List.of(
                        new ToolArgs(CommonArguments.MINIMUM_CONTENT_LENGTH, parsedArgs.getMinimumContentLength() + "", true),
                        new ToolArgs(CommonArguments.CONTENT_RATING_QUESTION_ARG, parsedArgs.getIndividualContextFilterQuestion(), true),
                        new ToolArgs(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, parsedArgs.getIndividualContextFilterMinimumRating() + "", true),
                        new ToolArgs(CommonArguments.DEFAULT_RATING_ARG, parsedArgs.getDefaultRating() + "", true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_ARG, "" + !parsedArgs.getIndividualContextSummaryPrompt().isBlank(), true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG, parsedArgs.getIndividualContextSummaryPrompt(), true),
                        new ToolArgs(SlackChannel.SLACK_CHANEL_ARG, id, true),
                        new ToolArgs(CommonArguments.KEYWORDS_ARG, String.join(",", parsedArgs.getKeywords()), true),
                        new ToolArgs(CommonArguments.KEYWORD_WINDOW_ARG, parsedArgs.getKeywordWindow().toString(), true),
                        new ToolArgs(CommonArguments.SKIP_EMPTY_IN_LAST_DURATION, Boolean.toString(parsedArgs.isSkipEmptyInLastDuration()), true),
                        new ToolArgs(CommonArguments.START_DATE, parsedArgs.getStartDate(), true),
                        new ToolArgs(CommonArguments.END_DATE, parsedArgs.getEndDate(), true),
                        new ToolArgs(CommonArguments.DAYS_ARG, "" + parsedArgs.getDays(), true),
                        new ToolArgs(CommonArguments.REQUIRE_COMPANY, parsedArgs.isRequireCompany() + "", true)))
                // Some arguments require the value to be defined in the prompt to be considered valid, so we have to modify the prompt
                .flatMap(args -> Try.of(() -> slackChannel.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(InternalFailure.class, ex -> logger.info("Slack channel failed, ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .onFailure(ExternalFailure.class, ex -> logger.warning("Slack channel failed, ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private List<RagDocumentContext<Void>> getTeamsChatContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context) {
        logger.fine("Getting Teams chat for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .add(CommonArguments.ENTITY_NAME_CONTEXT_ARG, positionalEntity.entity().name())
                .addToolCall(getName(), positionalEntity.entity().name());

        return positionalEntity.entity().getTeamsChat()
                .stream()
                .map(chatName -> List.of(
                        new ToolArgs(CommonArguments.CONTENT_RATING_QUESTION_ARG, parsedArgs.getIndividualContextFilterQuestion(), true),
                        new ToolArgs(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, parsedArgs.getIndividualContextFilterMinimumRating() + "", true),
                        new ToolArgs(CommonArguments.DEFAULT_RATING_ARG, parsedArgs.getDefaultRating() + "", true),
                        new ToolArgs(TeamsChat.TEAMS_CHAT_ARG, chatName, true),
                        new ToolArgs(CommonArguments.KEYWORDS_ARG, String.join(",", parsedArgs.getKeywords()), true),
                        new ToolArgs(CommonArguments.KEYWORD_WINDOW_ARG, parsedArgs.getKeywordWindow().toString(), true),
                        new ToolArgs(CommonArguments.DAYS_ARG, "" + parsedArgs.getDays(), true)))
                .flatMap(args -> Try.of(() -> teamsChat.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(InternalFailure.class, ex -> logger.info("Teams chat failed, ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .onFailure(ExternalFailure.class, ex -> logger.warning("Teams chat failed, ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private List<RagDocumentContext<Void>> getZenContext(final PositionalEntity positionalEntity, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs, final String prompt, final Map<String, String> context) {
        logger.fine("Getting ZenDesk tickets for " + positionalEntity.entity().name() + " " + positionalEntity.position + " of " + positionalEntity.total);

        final EnvironmentSettings envSettings = new HashMapEnvironmentSettings(context)
                .add(CommonArguments.ENTITY_NAME_CONTEXT_ARG, positionalEntity.entity().name())
                .addToolCall(getName(), positionalEntity.entity().name());

        return Objects.requireNonNullElse(positionalEntity.entity().getZenDesk(), List.<String>of())
                .stream()
                .filter(StringUtils::isNotBlank)
                .map(id -> List.of(
                        new ToolArgs(CommonArguments.MINIMUM_CONTENT_LENGTH, parsedArgs.getMinimumContentLength() + "", true),
                        new ToolArgs(CommonArguments.CONTENT_RATING_QUESTION_ARG, parsedArgs.getIndividualContextFilterQuestion(), true),
                        new ToolArgs(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, parsedArgs.getIndividualContextFilterMinimumRating().toString(), true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG, parsedArgs.getIndividualContextSummaryPrompt(), true),
                        new ToolArgs(CommonArguments.SUMMARIZE_DOCUMENT_ARG, "" + !parsedArgs.getIndividualContextSummaryPrompt().isBlank(), true),
                        new ToolArgs(ZenDeskOrganization.ZENDESK_ORGANIZATION_ARG, id, true),
                        new ToolArgs(CommonArguments.KEYWORDS_ARG, String.join(",", parsedArgs.getKeywords()), true),
                        new ToolArgs(CommonArguments.KEYWORD_WINDOW_ARG, parsedArgs.getKeywordWindow().toString(), true),
                        new ToolArgs(CommonArguments.START_DATE, parsedArgs.getStartDate(), true),
                        new ToolArgs(CommonArguments.SKIP_EMPTY_IN_LAST_DURATION, Boolean.toString(parsedArgs.isSkipEmptyInLastDuration()), true),
                        new ToolArgs(CommonArguments.END_DATE, parsedArgs.getEndDate(), true),
                        new ToolArgs(CommonArguments.DAYS_ARG, "" + parsedArgs.getDays(), true),
                        new ToolArgs(CommonArguments.REQUIRE_COMPANY, parsedArgs.isRequireCompany() + "", true)))
                .flatMap(args -> Try.of(() -> zenDeskOrganization.getContext(envSettings, List.of(prompt), args))
                        // We continue on even if one tool fails, so log and swallow the exception
                        .onFailure(InternalFailure.class, ex -> logger.info("ZenDesk search failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .onFailure(ExternalFailure.class, ex -> logger.warning("ZenDesk search failed ignoring: " + exceptionHandler.getExceptionMessage(ex)))
                        .getOrElse(List::of)
                        .stream())
                // The context label is updated to include the entity name
                .map(ragDoc -> ragDoc.updateContextLabel(positionalEntity.entity().name() + " " + ragDoc.contextLabel()))
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();
    }

    private RagMultiDocumentContext<Void> mergeContext(final List<String> prompts, final String instructions, final List<RagDocumentContext<Void>> context, final MultiSlackZenGoogleConfig.LocalArguments parsedArgs) {

        // Elevate the metadata extracted from the child documents to the top level
        final List<MetaObjectResult> metadata = context
                .stream()
                .flatMap(ragDoc -> ragDoc.getMetadata().stream())
                .toList();

        final List<MetaObjectResult> results = new ArrayList<MetaObjectResult>(metadata);

        // The count of the number of context documents is top-level metadata
        results.add(getContextCount(context));

        // The overall ratings are also top-level metadata
        results.addAll(getMetaResults(context, parsedArgs));

        return new RagMultiDocumentContext<Void>(prompts, instructions, context)
                .withAnnotationPrefix(parsedArgs.getAnnotationPrefix())
                .updateMetadata(new MetaObjectResults(results, parsedArgs.getMetaReport(), ""));
    }

    record PositionalEntity(Entity entity, int position, int total) {
    }

    record EntityDirectory(List<Entity> entities) {
        public List<Entity> getEntities() {
            return Objects.requireNonNullElse(entities, List.of());
        }

        public List<PositionalEntity> getPositionalEntities() {
            return getEntities()
                    .stream()
                    .map(entity -> new PositionalEntity(entity, getEntities().indexOf(entity) + 1, getEntities().size()))
                    .sorted((item1, item2) -> NumberUtils.compare(item1.position, item2.position))
                    .toList();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Entity(String name, List<String> zendesk, List<String> slack, List<String> googledocs, List<String> planhat,
                  List<String> salesforce,
                  // Accepts either a single chat name or a list of chat names
                  @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY) List<String> teamschat,
                  boolean disabled) {
        public List<String> getTeamsChat() {
            return Objects.requireNonNullElse(teamschat, List.<String>of())
                    .stream()
                    .filter(StringUtils::isNotBlank)
                    .toList();
        }

        public List<String> getSlack() {
            return Objects.requireNonNullElse(slack, List.<String>of())
                    .stream()
                    .filter(StringUtils::isNotBlank)
                    .toList();
        }

        public List<String> getGoogleDcos() {
            return Objects.requireNonNullElse(googledocs, List.<String>of())
                    .stream()
                    .filter(StringUtils::isNotBlank)
                    .toList();
        }

        public List<String> getZenDesk() {
            return Objects.requireNonNullElse(zendesk, List.<String>of())
                    .stream()
                    .filter(StringUtils::isNotBlank)
                    .toList();
        }

        public List<String> getPlanHat() {
            return Objects.requireNonNullElse(planhat, List.<String>of())
                    .stream()
                    .filter(StringUtils::isNotBlank)
                    .sorted()
                    .toList();
        }

        public List<String> getSalesforce() {
            return Objects.requireNonNullElse(salesforce, List.<String>of())
                    .stream()
                    .filter(StringUtils::isNotBlank)
                    .sorted()
                    .toList();
        }
    }
}

@ApplicationScoped
class MultiSlackZenGoogleConfig {

    private static final int DEFAULT_RATING = 10;
    private static final int DEFAULT_TTL_SECONDS = 60 * 60 * 24;

    @Inject
    private ToStringGenerator toStringGenerator;

    @Inject
    private ArgsAccessor argsAccessor;

    @Inject
    private Keywords keywords;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.ttlSeconds")
    private Optional<String> configTtlSeconds;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.url")
    private Optional<String> configUrl;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metareport")
    private Optional<String> configMetaReport;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.entity")
    private Optional<String> configEntity;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.excludecachegetters")
    private Optional<String> configExcludeConfigCacheGetters;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.maxentities")
    private Optional<String> configMaxEntities;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.days")
    private Optional<String> configDays;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.startDate")
    private Optional<String> configStartDate;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.endDate")
    private Optional<String> configEndDate;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.minTimeBasedContext")
    private Optional<String> configSlackZenGoogleMinTimeBasedContext;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.keywords")
    private Optional<String> configKeywords;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.autogeneratekeywords")
    private Optional<String> configAutoGenerateKeywords;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.keywordwindow")
    private Optional<String> configKeywordWindow;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.annotationPrefix")
    private Optional<String> configAnnotationPrefix;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.individualContextFilterQuestion")
    private Optional<String> configIndividualContextFilterQuestion;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.individualContextFilterMinimumRating")
    private Optional<String> configIndividualContextFilterMinimumRating;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.contextFilterQuestion")
    private Optional<String> configContextFilterQuestion;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.contextFilterMinimumRating")
    private Optional<String> configContextFilterMinimumRating;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.contextFilterDefaultRating")
    private Optional<String> configContextFilterDefaultRating;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.individualContextSummaryPrompt")
    private Optional<String> configIndividualContextSummaryPrompt;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt1")
    private Optional<String> configMetaPrompt1;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField1")
    private Optional<String> configMetaField1;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt2")
    private Optional<String> configMetaPrompt2;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField2")
    private Optional<String> configMetaField2;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt3")
    private Optional<String> configMetaPrompt3;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField3")
    private Optional<String> configMetaField3;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt4")
    private Optional<String> configMetaPrompt4;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField4")
    private Optional<String> configMetaField4;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt5")
    private Optional<String> configMetaPrompt5;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField5")
    private Optional<String> configMetaField5;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt6")
    private Optional<String> configMetaPrompt6;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField6")
    private Optional<String> configMetaField6;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt7")
    private Optional<String> configMetaPrompt7;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField7")
    private Optional<String> configMetaField7;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt8")
    private Optional<String> configMetaPrompt8;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField8")
    private Optional<String> configMetaField8;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt9")
    private Optional<String> configMetaPrompt9;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField9")
    private Optional<String> configMetaField9;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt10")
    private Optional<String> configMetaPrompt10;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField10")
    private Optional<String> configMetaField10;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt11")
    private Optional<String> configMetaPrompt11;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField11")
    private Optional<String> configMetaField11;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt12")
    private Optional<String> configMetaPrompt12;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField12")
    private Optional<String> configMetaField12;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt13")
    private Optional<String> configMetaPrompt13;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField13")
    private Optional<String> configMetaField13;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt14")
    private Optional<String> configMetaPrompt14;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField14")
    private Optional<String> configMetaField14;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt15")
    private Optional<String> configMetaPrompt15;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField15")
    private Optional<String> configMetaField15;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt16")
    private Optional<String> configMetaPrompt16;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField16")
    private Optional<String> configMetaField16;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt17")
    private Optional<String> configMetaPrompt17;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField17")
    private Optional<String> configMetaField17;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt18")
    private Optional<String> configMetaPrompt18;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField18")
    private Optional<String> configMetaField18;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt19")
    private Optional<String> configMetaPrompt19;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField19")
    private Optional<String> configMetaField19;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaPrompt20")
    private Optional<String> configMetaPrompt20;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.metaField20")
    private Optional<String> configMetaField20;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.additionalSystemPrompt")
    private Optional<String> configAdditionalSystemPrompt;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.stripMarkdownCodeBlock")
    private Optional<String> configStripMarkdownCodeBlock;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.skipEmptyInLastDuration", defaultValue = "")
    private Optional<String> configSkipEmptyInLastDuration;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.minimumContentLength", defaultValue = "0")
    private Optional<String> configMinimumContentLength;

    @Inject
    @ConfigProperty(name = "sb.multislackzengoogle.requireCompany")
    private Optional<String> configRequireCompany;

    public Optional<String> getConfigUrl() {
        return configUrl;
    }

    public Optional<String> getConfigEntity() {
        return configEntity;
    }

    public Optional<String> getConfigMaxEntities() {
        return configMaxEntities;
    }

    public Optional<String> getConfigDays() {
        return configDays;
    }

    public Optional<String> getConfigStartDate() {
        return configStartDate;
    }

    public Optional<String> getConfigEndDate() {
        return configEndDate;
    }

    public Optional<String> getConfigSlackZenGoogleMinTimeBasedContext() {
        return configSlackZenGoogleMinTimeBasedContext;
    }

    public Optional<String> getConfigKeywords() {
        return configKeywords;
    }

    public Optional<String> getConfigAutoGenerateKeywords() {
        return configAutoGenerateKeywords;
    }

    public ArgsAccessor getArgsAccessor() {
        return argsAccessor;
    }

    public Optional<String> getConfigKeywordWindow() {
        return configKeywordWindow;
    }

    public Optional<String> getConfigMetaReport() {
        return configMetaReport;
    }

    public Optional<String> getConfigMetaPrompt1() {
        return configMetaPrompt1;
    }

    public Optional<String> getConfigMetaField1() {
        return configMetaField1;
    }

    public Optional<String> getConfigMetaPrompt2() {
        return configMetaPrompt2;
    }

    public Optional<String> getConfigMetaField2() {
        return configMetaField2;
    }

    public Optional<String> getConfigMetaPrompt3() {
        return configMetaPrompt3;
    }

    public Optional<String> getConfigMetaField3() {
        return configMetaField3;
    }

    public Optional<String> getConfigMetaPrompt4() {
        return configMetaPrompt4;
    }

    public Optional<String> getConfigMetaField4() {
        return configMetaField4;
    }

    public Optional<String> getConfigMetaPrompt5() {
        return configMetaPrompt5;
    }

    public Optional<String> getConfigMetaField5() {
        return configMetaField5;
    }

    public Optional<String> getConfigMetaPrompt6() {
        return configMetaPrompt6;
    }

    public Optional<String> getConfigMetaField6() {
        return configMetaField6;
    }

    public Optional<String> getConfigMetaPrompt7() {
        return configMetaPrompt7;
    }

    public Optional<String> getConfigMetaField7() {
        return configMetaField7;
    }

    public Optional<String> getConfigMetaPrompt8() {
        return configMetaPrompt8;
    }

    public Optional<String> getConfigMetaField8() {
        return configMetaField8;
    }

    public Optional<String> getConfigMetaPrompt9() {
        return configMetaPrompt9;
    }

    public Optional<String> getConfigMetaField9() {
        return configMetaField9;
    }

    public Optional<String> getConfigMetaPrompt10() {
        return configMetaPrompt10;
    }

    public Optional<String> getConfigMetaField10() {
        return configMetaField10;
    }

    public Optional<String> getConfigMetaPrompt11() {
        return configMetaPrompt11;
    }

    public Optional<String> getConfigMetaField11() {
        return configMetaField11;
    }

    public Optional<String> getConfigMetaPrompt12() {
        return configMetaPrompt12;
    }

    public Optional<String> getConfigMetaField12() {
        return configMetaField12;
    }

    public Optional<String> getConfigMetaPrompt13() {
        return configMetaPrompt13;
    }

    public Optional<String> getConfigMetaField13() {
        return configMetaField13;
    }

    public Optional<String> getConfigMetaPrompt14() {
        return configMetaPrompt14;
    }

    public Optional<String> getConfigMetaField14() {
        return configMetaField14;
    }

    public Optional<String> getConfigMetaPrompt15() {
        return configMetaPrompt15;
    }

    public Optional<String> getConfigMetaField15() {
        return configMetaField15;
    }

    public Optional<String> getConfigMetaPrompt16() {
        return configMetaPrompt16;
    }

    public Optional<String> getConfigMetaField16() {
        return configMetaField16;
    }

    public Optional<String> getConfigMetaPrompt17() {
        return configMetaPrompt17;
    }

    public Optional<String> getConfigMetaField17() {
        return configMetaField17;
    }

    public Optional<String> getConfigMetaPrompt18() {
        return configMetaPrompt18;
    }

    public Optional<String> getConfigMetaField18() {
        return configMetaField18;
    }

    public Optional<String> getConfigMetaPrompt19() {
        return configMetaPrompt19;
    }

    public Optional<String> getConfigMetaField19() {
        return configMetaField19;
    }

    public Optional<String> getConfigMetaPrompt20() {
        return configMetaPrompt20;
    }

    public Optional<String> getConfigMetaField20() {
        return configMetaField20;
    }

    public Optional<String> additionalSystemPrompt() {
        return configAdditionalSystemPrompt;
    }

    public Optional<String> getConfigStripMarkdownCodeBlock() {
        return configStripMarkdownCodeBlock;
    }

    public Optional<String> getConfigContextFilterDefaultRating() {
        return configContextFilterDefaultRating;
    }

    public Optional<String> getConfigIndividualContextFilterQuestion() {
        return configIndividualContextFilterQuestion;
    }

    public Optional<String> getConfigIndividualContextFilterMinimumRating() {
        return configIndividualContextFilterMinimumRating;
    }

    public Optional<String> getConfigContextFilterMinimumRating() {
        return configContextFilterMinimumRating;
    }


    public Optional<String> getConfigContextFilterQuestion() {
        return configContextFilterQuestion;
    }

    public Optional<String> getConfigAnnotationPrefix() {
        return configAnnotationPrefix;
    }

    public Optional<String> getStartDate() {
        return configStartDate;
    }

    public Optional<String> getEndDate() {
        return configEndDate;
    }

    public Optional<String> getConfigIndividualContextSummaryPrompt() {
        return configIndividualContextSummaryPrompt;
    }

    public ToStringGenerator getToStringGenerator() {
        return toStringGenerator;
    }

    public Optional<String> getConfigTtlSeconds() {
        return configTtlSeconds;
    }

    public Optional<String> getConfigSkipEmptyInLastDuration() {
        return configSkipEmptyInLastDuration;
    }

    public Optional<String> getConfigExcludeConfigCacheGetters() {
        return configExcludeConfigCacheGetters;
    }

    public Optional<String> getConfigMinimumContentLength() {
        return configMinimumContentLength;
    }

    public Optional<String> getConfigRequireCompany() {
        return configRequireCompany;
    }

    public Keywords getKeywordsTool() {
        return keywords;
    }

    public class LocalArguments implements LocalSkipEmptyInLastDuration {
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

        public String getUrl() {
            return getArgsAccessor().getArgument(
                    getConfigUrl()::get,
                    arguments,
                    context,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_URL_ARG,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_URL_ARG,
                    "").getSafeValue();
        }

        public String getAnnotationPrefix() {
            return getArgsAccessor().getArgument(
                    getConfigAnnotationPrefix()::get,
                    arguments,
                    context,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_MAX_ANNOTATION_PREFIX_ARG,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_MAX_ANNOTATION_PREFIX_ARG,
                    "").getSafeValue();
        }

        public String getStartDate() {
            return getArgsAccessor().getArgument(
                    getConfigStartDate()::get,
                    arguments,
                    context,
                    CommonArguments.START_DATE,
                    CommonArguments.START_DATE,
                    "").getSafeValue();
        }

        public String getEndDate() {
            return getArgsAccessor().getArgument(
                    getConfigEndDate()::get,
                    arguments,
                    context,
                    CommonArguments.END_DATE,
                    CommonArguments.END_DATE,
                    "").getSafeValue();
        }

        public int getDays() {
            final String stringValue = getArgsAccessor().getArgument(
                    getConfigDays()::get,
                    arguments,
                    context,
                    CommonArguments.DAYS_ARG,
                    CommonArguments.DAYS_ARG,
                    "0").getSafeValue();

            return Try.of(() -> Integer.parseInt(stringValue))
                    .recover(throwable -> 0)
                    .map(i -> Math.max(0, i))
                    .get();
        }

        public List<String> getEntityName() {
            return getArgsAccessor().getArgumentList(
                            getConfigEntity()::get,
                            arguments,
                            context,
                            CommonArguments.ENTITY_NAME_CONTEXT_ARG,
                            CommonArguments.ENTITY_NAME_CONTEXT_ARG,
                            "")
                    .stream()
                    .map(Argument::value)
                    .map(String::toLowerCase)
                    .toList();
        }

        public List<String> getExcludeCacheGetters() {
            return getArgsAccessor().getArgumentList(
                            getConfigExcludeConfigCacheGetters()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_EXCLUDE_CACHE_GETTER_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_EXCLUDE_CACHE_GETTER_ARG,
                            "")
                    .stream()
                    .map(Argument::value)
                    .map(String::toLowerCase)
                    .toList();
        }

        public int getMaxEntities() {
            final String stringValue = getArgsAccessor().getArgument(
                    getConfigMaxEntities()::get,
                    arguments,
                    context,
                    CommonArguments.DAYS_ARG,
                    CommonArguments.DAYS_ARG,
                    "0").getSafeValue();

            return Try.of(() -> Integer.parseInt(stringValue))
                    .recover(throwable -> 0)
                    .map(i -> Math.max(0, i))
                    .get();
        }

        public int getMinTimeBasedContext() {
            final String stringValue = getArgsAccessor().getArgument(
                    getConfigSlackZenGoogleMinTimeBasedContext()::get,
                    arguments,
                    context,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_MIN_TIME_BASED_CONTENT_ARG,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_MIN_TIME_BASED_CONTENT_ARG,
                    "1").getSafeValue();

            return NumberUtils.toInt(stringValue, 1);
        }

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
                    getConfigAutoGenerateKeywords()::get,
                    arguments,
                    context,
                    CommonArguments.AUTO_GENERATE_KEYWORDS_ARG,
                    CommonArguments.AUTO_GENERATE_KEYWORDS_ARG,
                    "false").getSafeValue();

            return BooleanUtils.toBoolean(value);
        }

        public Integer getKeywordWindow() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigKeywordWindow()::get,
                    arguments,
                    context,
                    CommonArguments.KEYWORD_WINDOW_ARG,
                    CommonArguments.KEYWORD_WINDOW_ARG,
                    Constants.DEFAULT_DOCUMENT_TRIMMED_SECTION_LENGTH + "");

            return org.apache.commons.lang.math.NumberUtils.toInt(argument.getSafeValue(), Constants.DEFAULT_DOCUMENT_TRIMMED_SECTION_LENGTH);
        }

        public String getIndividualContextSummaryPrompt() {
            return getArgsAccessor().getArgument(
                            getConfigIndividualContextSummaryPrompt()::get,
                            arguments,
                            context,
                            CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG,
                            CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG,
                            "")
                    .getSafeValue();
        }

        public String getIndividualContextFilterQuestion() {
            return getArgsAccessor().getArgument(
                            getConfigIndividualContextFilterQuestion()::get,
                            arguments,
                            context,
                            CommonArguments.CONTENT_RATING_QUESTION_ARG,
                            CommonArguments.CONTENT_RATING_QUESTION_ARG,
                            "")
                    .getSafeValue();
        }

        public Integer getIndividualContextFilterMinimumRating() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigIndividualContextFilterMinimumRating()::get,
                    arguments,
                    context,
                    CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG,
                    CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG,
                    "0");

            return org.apache.commons.lang.math.NumberUtils.toInt(argument.getSafeValue(), 0);
        }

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

        public Integer getContextFilterMinimumRating() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigContextFilterMinimumRating()::get,
                    arguments,
                    context,
                    CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG,
                    CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG,
                    "0");

            return org.apache.commons.lang.math.NumberUtils.toInt(argument.getSafeValue(), 0);
        }

        public String getMetaReport() {
            return getArgsAccessor().getArgument(
                            getConfigMetaReport()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_REPORT_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_REPORT_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField1() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField1()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_1_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_1_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt1() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt1()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_1_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_1_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField2() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField2()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_2_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_2_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt2() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt2()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_2_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_2_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField3() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField3()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_3_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_3_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt3() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt3()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_3_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_3_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField4() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField4()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_4_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_4_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt4() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt4()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_4_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_4_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField5() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField5()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_5_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_5_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt5() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt5()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_5_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_5_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField6() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField6()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_6_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_6_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt6() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt6()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_6_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_6_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField7() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField7()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_7_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_7_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt7() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt7()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_7_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_7_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField8() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField8()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_8_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_8_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt8() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt8()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_8_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_8_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField9() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField9()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_9_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_9_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt9() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt9()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_9_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_9_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField10() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField10()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_10_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_10_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt10() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt10()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_10_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_10_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField11() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField11()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_11_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_13_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt11() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt11()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_11_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_11_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField12() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField12()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_12_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_12_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt12() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt12()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_12_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_12_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField13() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField13()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_13_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_13_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt13() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt13()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_13_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_13_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField14() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField14()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_14_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_14_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt14() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt14()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_14_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_14_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField15() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField15()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_15_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_15_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt15() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt15()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_15_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_15_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField16() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField16()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_16_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_16_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt16() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt16()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_16_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_16_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField17() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField17()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_17_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_17_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt17() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt17()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_17_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_17_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField18() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField18()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_18_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_18_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt18() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt18()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_18_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_18_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField19() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField19()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_19_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_19_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt19() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt19()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_19_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_19_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaField20() {
            return getArgsAccessor().getArgument(
                            getConfigMetaField20()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_20_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_FIELD_20_ARG,
                            "")
                    .getSafeValue();
        }

        public String getMetaPrompt20() {
            return getArgsAccessor().getArgument(
                            getConfigMetaPrompt20()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_20_ARG,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_META_PROMPT_20_ARG,
                            "")
                    .getSafeValue();
        }

        public String getAdditionalSystemPrompt() {
            return getArgsAccessor().getArgument(
                            additionalSystemPrompt()::get,
                            arguments,
                            context,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_ADDITIONAL_SYSTEM_PROMPT,
                            MultiSlackZenGoogle.MULTI_SLACK_ZEN_ADDITIONAL_SYSTEM_PROMPT,
                            "")
                    .getSafeValue();
        }

        public Boolean getStripMarkdownCodeBlock() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigStripMarkdownCodeBlock()::get,
                    arguments,
                    context,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_STRIP_MARKDOWN_CODE_BLOCK,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_STRIP_MARKDOWN_CODE_BLOCK,
                    "false");

            return BooleanUtils.toBoolean(argument.getSafeValue());
        }

        public int getDefaultRating() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigContextFilterDefaultRating()::get,
                    arguments,
                    context,
                    CommonArguments.DEFAULT_RATING_ARG,
                    CommonArguments.DEFAULT_RATING_ARG,
                    DEFAULT_RATING + "");

            return Math.max(0, org.apache.commons.lang3.math.NumberUtils.toInt(argument.getSafeValue(), DEFAULT_RATING));
        }

        public int getCacheTtl() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigTtlSeconds()::get,
                    arguments,
                    context,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_TTL_SECONDS_ARG,
                    MultiSlackZenGoogle.MULTI_SLACK_ZEN_TTL_SECONDS_ARG,
                    DEFAULT_TTL_SECONDS + "");

            return Math.max(0, org.apache.commons.lang3.math.NumberUtils.toInt(argument.getSafeValue(), DEFAULT_TTL_SECONDS));
        }

        public int getMinimumContentLength() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigMinimumContentLength()::get,
                    arguments,
                    context,
                    CommonArguments.MINIMUM_CONTENT_LENGTH,
                    CommonArguments.MINIMUM_CONTENT_LENGTH,
                    "0");

            return Math.max(0, NumberUtils.toInt(argument.getSafeValue(), 0));
        }

        @Override
        public boolean isSkipEmptyInLastDuration() {
            return Boolean.parseBoolean(getArgsAccessor().getArgument(
                    getConfigSkipEmptyInLastDuration()::get,
                    arguments,
                    context,
                    CommonArguments.SKIP_EMPTY_IN_LAST_DURATION,
                    CommonArguments.SKIP_EMPTY_IN_LAST_DURATION,
                    "false").getSafeValue());
        }

        /**
         * Whether to require a company name to be supplied before retrieving data from sub-tools.
         * When true, sub-tools that support this argument will skip retrieval if no company is specified.
         */
        public boolean isRequireCompany() {
            return Boolean.parseBoolean(getArgsAccessor().getArgument(
                    getConfigRequireCompany()::get,
                    arguments,
                    context,
                    CommonArguments.REQUIRE_COMPANY,
                    CommonArguments.REQUIRE_COMPANY,
                    "false").getSafeValue());
        }
    }
}


