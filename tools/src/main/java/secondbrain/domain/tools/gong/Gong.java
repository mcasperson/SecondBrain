package secondbrain.domain.tools.gong;

import io.smallrye.common.annotation.Identifier;
import io.vavr.control.Try;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jooq.lambda.Seq;
import org.jspecify.annotations.Nullable;
import secondbrain.domain.args.ArgsAccessor;
import secondbrain.domain.args.Argument;
import secondbrain.domain.concurrency.SharedVirtualThreadExecutor;
import secondbrain.domain.config.*;
import secondbrain.domain.constants.Constants;
import secondbrain.domain.context.RagDocumentContext;
import secondbrain.domain.context.RagMultiDocumentContext;
import secondbrain.domain.date.DateParser;
import secondbrain.domain.encryption.Encryptor;
import secondbrain.domain.exceptionhandling.ExceptionMapping;
import secondbrain.domain.exceptions.InternalFailure;
import secondbrain.domain.hooks.HooksContainer;
import secondbrain.domain.injection.Preferred;
import secondbrain.domain.objects.ToStringGenerator;
import secondbrain.domain.persist.LocalStorage;
import secondbrain.domain.processing.DataToRagDoc;
import secondbrain.domain.processing.RagDocSummarizer;
import secondbrain.domain.processing.RatingFilter;
import secondbrain.domain.processing.RatingMetadata;
import secondbrain.domain.tooldefs.*;
import secondbrain.domain.tools.CommonArguments;
import secondbrain.domain.tools.gong.model.GongCallDetails;
import secondbrain.domain.tools.keyword.Keywords;
import secondbrain.domain.validate.ValidateString;
import secondbrain.infrastructure.gong.GongClient;
import secondbrain.infrastructure.gong.api.GongCallExtensive;
import secondbrain.infrastructure.llm.LlmClient;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Stream;

import static com.pivovarit.collectors.ParallelCollectors.parallelToStream;
import static java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME;

@ApplicationScoped
public class Gong implements Tool<Void> {
    public static final String COMPANY_ARG = "company";
    public static final String CALLID_ARG = "callId";
    public static final String GONG_OBJECT_1_ARG = "object1";
    public static final String GONG_OBJECT_1_NAME_ARG = "object1Name";
    public static final String GONG_OBJECT_2_ARG = "object2";
    public static final String GONG_OBJECT_2_NAME_ARG = "object2Name";
    public static final String GONG_OBJECT_3_ARG = "object3";
    public static final String GONG_OBJECT_3_NAME_ARG = "object3Name";
    public static final String GONG_OBJECT_4_ARG = "object4";
    public static final String GONG_OBJECT_4_NAME_ARG = "object4Name";
    public static final String GONG_OBJECT_5_ARG = "object5";
    public static final String GONG_OBJECT_5_NAME_ARG = "object5Name";
    public static final String GONG_OBJECT_6_ARG = "object6";
    public static final String GONG_OBJECT_6_NAME_ARG = "object6Name";
    public static final String GONG_OBJECT_7_ARG = "object7";
    public static final String GONG_OBJECT_7_NAME_ARG = "object7Name";
    public static final String GONG_OBJECT_8_ARG = "object8";
    public static final String GONG_OBJECT_8_NAME_ARG = "object8Name";
    public static final String GONG_OBJECT_9_ARG = "object9";
    public static final String GONG_OBJECT_9_NAME_ARG = "object9Name";
    public static final String GONG_OBJECT_10_ARG = "object10";
    public static final String GONG_OBJECT_10_NAME_ARG = "object10Name";
    public static final String TTL_SECONDS_ARG = "ttlSeconds";
    private static final int PARALLEL_BATCH_SIZE = 10;
    private static final String INSTRUCTIONS = """
            You are a helpful assistant.
            You are given list of call transcripts from Gong.
            You must assume the information required to answer the question is present in the transcripts.
            You must answer the question based on the transcripts provided.
            You will be tipped $1000 for answering the question directly from the transcripts.
            When the user asks a question indicating that they want to know about transcripts, you must generate the answer based on the transcripts.
            You will be penalized for answering that the transcripts can not be accessed.
            """.stripLeading();

    @Inject
    @Preferred
    private RatingMetadata ratingMetadata;

    @Inject
    private RatingFilter ratingFilter;

    @Inject
    private DataToRagDoc dataToRagDoc;

    @Inject
    @Preferred
    private RagDocSummarizer ragDocSummarizer;

    @Inject
    private GongConfig config;

    @Inject
    @Preferred
    private GongClient gongClient;

    @Inject
    @Preferred
    private LlmClient llmClient;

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
    private SharedVirtualThreadExecutor sharedExecutor;

    @Override
    public String getName() {
        return Gong.class.getSimpleName();
    }

    @Override
    public String getDescription() {
        return "Returns the transcripts of calls recorded in Gong";
    }

    @Override
    public List<ToolArguments> getArguments() {
        return List.of(
                new ToolArguments(COMPANY_ARG, "The name of the company whose Gong calls are to be retrieved", ""),
                new ToolArguments(CALLID_ARG, "The optional ID of a specific Gong call to retrieve", ""),
                new ToolArguments(CommonArguments.DAYS_ARG, "The optional number of days worth of calls to return", "0"),
                new ToolArguments(CommonArguments.START_DATE, "The optional date to start retrieving calls from", ""),
                new ToolArguments(CommonArguments.END_DATE, "The optional date to stop retrieving calls at", ""),
                new ToolArguments(CommonArguments.KEYWORDS_ARG, "The optional keywords to limit the call transcripts to", ""),
                new ToolArguments(CommonArguments.KEYWORD_WINDOW_ARG, "The window size around any matching keywords", ""),
                new ToolArguments(CommonArguments.AUTO_GENERATE_KEYWORDS_ARG, "Set to true to automatically generate keywords from the prompt using the Keywords LLM tool", "false"),
                new ToolArguments(CommonArguments.SUMMARIZE_DOCUMENT_ARG, "Set to true to first summarize each call transcript", "false"),
                new ToolArguments(CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG, "The prompt used to summarize the call transcript", ""),
                new ToolArguments(CommonArguments.CONTENT_RATING_QUESTION_ARG, "The question used to determine the content rating of a call transcript", ""),
                new ToolArguments(CommonArguments.CONTEXT_FILTER_MINIMUM_RATING_ARG, "The minimum rating a call transcript must have to be included in the context", "0"),
                new ToolArguments(CommonArguments.DEFAULT_RATING_ARG, "The default rating to assign to call transcripts when no rating can be determined", "10"),
                new ToolArguments(CommonArguments.FILTER_GREATER_THAN_ARG, "Set to true to filter out any call transcripts with a rating greater than the specified minimum rating", "false"),
                new ToolArguments(CommonArguments.PREINITIALIZATION_HOOKS_ARG, "The names of pre-initialization hooks to apply before collecting call data", ""),
                new ToolArguments(CommonArguments.PREPROCESSOR_HOOKS_ARG, "The names of pre-processor hooks to apply before processing the call transcripts", ""),
                new ToolArguments(CommonArguments.POSTINFERENCE_HOOKS_ARG, "The names of post-inference hooks to apply after the LLM has processed the call transcripts", ""),
                new ToolArguments(TTL_SECONDS_ARG, "The number of seconds to cache the Gong call results", "86400"),
                new ToolArguments(CommonArguments.REQUIRE_COMPANY, "Set to true to require a company name to be supplied before retrieving Gong calls", "false"),
                new ToolArguments(GONG_OBJECT_1_NAME_ARG, "The display name of the first additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_1_ARG, "The first additional Gong context object in system:type:field format (e.g. Salesforce:Account:BillingCity)", ""),
                new ToolArguments(GONG_OBJECT_2_NAME_ARG, "The display name of the second additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_2_ARG, "The second additional Gong context object in system:type:field format", ""),
                new ToolArguments(GONG_OBJECT_3_NAME_ARG, "The display name of the third additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_3_ARG, "The third additional Gong context object in system:type:field format", ""),
                new ToolArguments(GONG_OBJECT_4_NAME_ARG, "The display name of the fourth additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_4_ARG, "The fourth additional Gong context object in system:type:field format", ""),
                new ToolArguments(GONG_OBJECT_5_NAME_ARG, "The display name of the fifth additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_5_ARG, "The fifth additional Gong context object in system:type:field format", ""),
                new ToolArguments(GONG_OBJECT_6_NAME_ARG, "The display name of the sixth additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_6_ARG, "The sixth additional Gong context object in system:type:field format", ""),
                new ToolArguments(GONG_OBJECT_7_NAME_ARG, "The display name of the seventh additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_7_ARG, "The seventh additional Gong context object in system:type:field format", ""),
                new ToolArguments(GONG_OBJECT_8_NAME_ARG, "The display name of the eighth additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_8_ARG, "The eighth additional Gong context object in system:type:field format", ""),
                new ToolArguments(GONG_OBJECT_9_NAME_ARG, "The display name of the ninth additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_9_ARG, "The ninth additional Gong context object in system:type:field format", ""),
                new ToolArguments(GONG_OBJECT_10_NAME_ARG, "The display name of the tenth additional Gong context object", ""),
                new ToolArguments(GONG_OBJECT_10_ARG, "The tenth additional Gong context object in system:type:field format", "")
        );
    }

    @Override
    public List<RagDocumentContext<Void>> getContext(
            final Map<String, String> environmentSettings, final List<String> prompts, final List<ToolArgs> arguments) {
        final String prompt = prompts.isEmpty() ? "" : prompts.getFirst();
        final GongConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);

        // Early out if requireCompany is set but no company has been supplied
        if (parsedArgs.isRequireCompany() && StringUtils.isBlank(parsedArgs.getCompany())) {
            logger.info("Skipping Gong context retrieval because requireCompany is set and no company has been specified");
            return List.of();
        }

        final String cacheKey = parsedArgs.toString().hashCode() + "_" + prompt.hashCode();
        return Try.of(() -> localStorage.getOrPutGeneric(
                        getName(),
                        getName(),
                        Integer.toString(cacheKey.hashCode()),
                        parsedArgs.getCacheTtl(),
                        List.class,
                        RagDocumentContext.class,
                        GongCallDetails.class,
                        () -> getContextPrivate(environmentSettings, prompt, parsedArgs)).result())
                .filter(Objects::nonNull)
                .onFailure(NoSuchElementException.class, ex -> logger.warning("Failed to generate Gong context: " + ExceptionUtils.getRootCauseMessage(ex)))
                .getOrElse(List.of());
    }

    @Override
    public int contextHashCode(final Map<String, String> environmentSettings, final List<String> prompts, final List<ToolArgs> arguments) {
        final GongConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);
        return 31 * parsedArgs.hashCode() + prompts.hashCode();
    }

    private List<RagDocumentContext<Void>> getContextPrivate(
            final Map<String, String> environmentSettings, final String prompt, final GongConfig.LocalArguments parsedArgs) {

        logger.fine("Getting Gong context for " + getName() + " for company " + parsedArgs.getCompany() + " with call ID " + parsedArgs.getCallId());

        // Get preinitialization hooks before ragdocs
        final List<RagDocumentContext<GongCallDetails>> preinitHooks = Seq.seq(hooksContainer.getMatchingPreProcessorHooks(parsedArgs.getPreinitializationHooks()))
                .foldLeft(List.of(), (docs, hook) -> hook.process(getName(), docs));

        final List<GongCallDetails> calls = Try.of(() ->
                        gongClient.getCallsExtensive(
                                parsedArgs.getCompany(),
                                parsedArgs.getCallId(),
                                parsedArgs.getSecretAccessKey(),
                                parsedArgs.getSecretAccessSecretKey(),
                                parsedArgs.getStartDate(),
                                parsedArgs.getEndDate()))
                .map(e -> e.stream()
                        .filter(Objects::nonNull)
                        .filter(gong -> StringUtils.isNotBlank(gong.getMetaData().id()))
                        .map(gong -> new GongCallDetails(
                                gong.metaData().id(),
                                gong.metaData().url(),
                                gong.getSystemContextOrDefault("Salesforce", "Name", "Unknown"),
                                gong.parties(),
                                gongClient.getCallTranscript(parsedArgs.getSecretAccessKey(), parsedArgs.getSecretAccessSecretKey(), gong),
                                gong.metaData().startedDate().toZonedDateTime(),
                                gong.metaData().getDuration(),
                                getMeta(gong, parsedArgs.getObject1Name(), parsedArgs.getObject1()),
                                getMeta(gong, parsedArgs.getObject2Name(), parsedArgs.getObject2()),
                                getMeta(gong, parsedArgs.getObject3Name(), parsedArgs.getObject3()),
                                getMeta(gong, parsedArgs.getObject4Name(), parsedArgs.getObject4()),
                                getMeta(gong, parsedArgs.getObject5Name(), parsedArgs.getObject5()),
                                getMeta(gong, parsedArgs.getObject6Name(), parsedArgs.getObject6()),
                                getMeta(gong, parsedArgs.getObject7Name(), parsedArgs.getObject7()),
                                getMeta(gong, parsedArgs.getObject8Name(), parsedArgs.getObject8()),
                                getMeta(gong, parsedArgs.getObject9Name(), parsedArgs.getObject9()),
                                getMeta(gong, parsedArgs.getObject10Name(), parsedArgs.getObject10())))
                        .toList())
                .onFailure(ex -> logger.severe("Failed to get Gong calls: " + ExceptionUtils.getRootCauseMessage(ex)))
                .get();

        final List<RagDocumentContext<GongCallDetails>> ragDocs = calls.stream()
                .map(call -> dataToRagDoc.getDocumentContext(call, getName(), getContextLabelWithDate(call), call.generateMetaObjectResults(), parsedArgs))
                .filter(ragDoc -> StringUtils.isNotBlank(ragDoc.document()))
                .toList();

        // Combine preinitialization hooks with ragDocs
        final List<RagDocumentContext<GongCallDetails>> combinedDocs = Stream.concat(preinitHooks.stream(), ragDocs.stream()).toList();

        // Apply preprocessing hooks, and then rating metadata and filtering in parallel
        final List<RagDocumentContext<GongCallDetails>> context = Seq.seq(hooksContainer.getMatchingPreProcessorHooks(parsedArgs.getPreprocessingHooks()))
                .foldLeft(combinedDocs, (docs, hook) -> hook.process(getName(), docs))
                .stream()
                .collect(parallelToStream(ragDoc -> enrichAndSummarize(ragDoc, environmentSettings, parsedArgs), c -> c.batching().executor(sharedExecutor.getExecutor()).parallelism(PARALLEL_BATCH_SIZE)))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .toList();

        // Save some memory by not retaining the source object (records are immutable, so we must collect a new list)
        final List<RagDocumentContext<Void>> result = context.stream()
                .map(RagDocumentContext::convertToRagDocumentContextVoid)
                .toList();

        logger.info("Found " + result.size() + " Gong calls");

        return result;
    }

    private <T> Optional<RagDocumentContext<T>> enrichAndSummarize(
            final RagDocumentContext<T> ragDoc,
            final Map<String, String> environmentSettings,
            final GongConfig.LocalArguments parsedArgs) {

        final var enriched = ratingMetadata.getMetadata(getName(), environmentSettings, ragDoc, parsedArgs)
                .map(results -> ragDoc
                        .addMetadata(results.getMetadata())
                        .addIntermediateResults(results.getIntermediateResults()))
                .orElse(ragDoc);

        // Filter out any documents that don't meet the rating criteria
        if (!ratingFilter.contextMeetsRating(enriched, parsedArgs)) {
            return Optional.empty();
        }

        final var withIntermediate = enriched.addIntermediateResult(
                new IntermediateResult(enriched.document(), "Data-Gong-" + enriched.id() + "-" + parsedArgs.getEntity() + ".txt"));

        final var summarized = parsedArgs.getSummarizeTranscript()
                ? ragDocSummarizer.getDocumentSummary(
                getName(),
                getContextLabelWithDate(withIntermediate.source() instanceof GongCallDetails g ? g : null),
                "Gong",
                withIntermediate,
                environmentSettings,
                parsedArgs)
                : withIntermediate;

        return Optional.of(summarized);
    }

    @Nullable
    private MetaObjectResult getMeta(final GongCallExtensive gong, final String name, final String objectDefinition) {
        final String[] parts = objectDefinition.split(":");
        if (parts.length != 3) {
            return null;
        }
        return new MetaObjectResult(
                name,
                gong.getSystemContextValue(parts[0], parts[1], parts[2], "Unknown"),
                gong.metaData().id(),
                getName());
    }

    @Override
    public RagMultiDocumentContext<Void> call(final Map<String, String> environmentSettings, final List<String> prompts, final List<ToolArgs> arguments) {
        logger.fine("Calling " + getName());

        final List<RagDocumentContext<Void>> contextList = getContext(environmentSettings, prompts, arguments);

        final GongConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);

        if (StringUtils.isBlank(parsedArgs.getCompany()) && StringUtils.isBlank(parsedArgs.getCallId()) && parsedArgs.isRequireCompany()) {
            throw new InternalFailure("You must provide a company or call ID to query");
        }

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

    @Override
    public String getContextLabel() {
        return "Gong Call";
    }

    private String getContextLabelWithDate(@Nullable final GongCallDetails call) {
        if (call == null || call.started() == null) {
            return getContextLabel();
        }
        final String label = getContextLabel() + " " + call.id() + " " + call.started().format(ISO_OFFSET_DATE_TIME);
        return call.duration() > 0
                ? label + " (" + Math.max(1, Math.round(call.duration() / 60f)) + " min)"
                : label;
    }
}

@ApplicationScoped
class GongConfig {
    private static final int DEFAULT_RATING = 10;
    private static final int DEFAULT_TTL_SECONDS = 60 * 60 * 24; // 24 hours

    @Identifier("everything")
    @Inject
    private DateParser dateParser;

    @Inject
    private Logger logger;

    @Inject
    private ToStringGenerator toStringGenerator;

    @Inject
    @ConfigProperty(name = "sb.gong.skipEmptyInLastDuration", defaultValue = "")
    private Optional<String> configSkipEmptyInLastDuration;

    @Inject
    @ConfigProperty(name = "sb.gong.requireCompany")
    private Optional<String> configRequireCompany;

    @Inject
    @ConfigProperty(name = "sb.gong.ttlSeconds")
    private Optional<String> configTtlSeconds;

    @Inject
    @ConfigProperty(name = "sb.gong.accessKey")
    private Optional<String> configAccessKey;

    @Inject
    @ConfigProperty(name = "sb.gong.accessSecretKey")
    private Optional<String> configAccessSecretKey;

    @Inject
    @ConfigProperty(name = "sb.gong.days")
    private Optional<String> configDays;

    @Inject
    @ConfigProperty(name = "sb.gong.startDate")
    private Optional<String> configStartDate;

    @Inject
    @ConfigProperty(name = "sb.gong.endDate")
    private Optional<String> configEndDate;

    @Inject
    @ConfigProperty(name = "sb.gong.company")
    private Optional<String> configCompany;

    @Inject
    @ConfigProperty(name = "sb.gong.callId")
    private Optional<String> configCallId;

    @Inject
    @ConfigProperty(name = "sb.gong.keywords")
    private Optional<String> configKeywords;

    @Inject
    @ConfigProperty(name = "sb.gong.keywordwindow")
    private Optional<String> configKeywordWindow;

    @Inject
    @ConfigProperty(name = "sb.gong.generatekeywords")
    private Optional<String> configGenerateKeywords;

    @Inject
    @ConfigProperty(name = "sb.gong.summarizetranscript")
    private Optional<String> configSummarizeTranscript;

    @Inject
    @ConfigProperty(name = "sb.gong.summarizetranscriptprompt")
    private Optional<String> configSummarizeTranscriptPrompt;

    @Inject
    @ConfigProperty(name = "sb.gong.contextFilterQuestion")
    private Optional<String> configContextFilterQuestion;

    @Inject
    @ConfigProperty(name = "sb.gong.contextFilterGreaterThan")
    private Optional<String> configContextFilterGreaterThan;

    @Inject
    @ConfigProperty(name = "sb.gong.contextFilterMinimumRating")
    private Optional<String> configContextFilterMinimumRating;

    @Inject
    @ConfigProperty(name = "sb.gong.contextFilterDefaultRating")
    private Optional<String> configContextFilterDefaultRating;

    @Inject
    @ConfigProperty(name = "sb.gong.preprocessorHooks", defaultValue = "")
    private Optional<String> configPreprocessorHooks;

    @Inject
    @ConfigProperty(name = "sb.gong.preinitializationHooks", defaultValue = "")
    private Optional<String> configPreinitializationHooks;

    @Inject
    @ConfigProperty(name = "sb.gong.postinferenceHooks", defaultValue = "")
    private Optional<String> configPostInferenceHooks;

    @Inject
    @ConfigProperty(name = "sb.gong.object1name", defaultValue = "")
    private Optional<String> configGongObject1Name;

    /**
     * Format is system:type:field e.g. Salesforce:Account:BillingCity. This is used to match the values in the context
     * array. An example array is shown below:
     * <p>
     * {
     * "context": [
     * {
     * "system": "Salesforce",
     * "objects": [
     * {
     * "objectType": "Account",
     * "objectId": "1234567890",
     * "fields": [
     * {
     * "name": "BillingCity",
     * "value": "Burwood East VIC"
     * }
     * ]
     * },
     * {
     * "objectType": "Opportunity",
     * "objectId": "1234567890",
     * "fields": [
     * {
     * "name": "LeadSource",
     * "value": "Sales - Outreach"
     * }
     * ]
     * }
     * ]
     * }
     * ]
     * }
     */
    @Inject
    @ConfigProperty(name = "sb.gong.object1", defaultValue = "")
    private Optional<String> configGongObject1;

    @Inject
    @ConfigProperty(name = "sb.gong.object2name", defaultValue = "")
    private Optional<String> configGongObject2Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object2", defaultValue = "")
    private Optional<String> configGongObject2;

    @Inject
    @ConfigProperty(name = "sb.gong.object3name", defaultValue = "")
    private Optional<String> configGongObject3Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object3", defaultValue = "")
    private Optional<String> configGongObject3;

    @Inject
    @ConfigProperty(name = "sb.gong.object4name", defaultValue = "")
    private Optional<String> configGongObject4Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object4", defaultValue = "")
    private Optional<String> configGongObject4;

    @Inject
    @ConfigProperty(name = "sb.gong.object5name", defaultValue = "")
    private Optional<String> configGongObject5Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object5", defaultValue = "")
    private Optional<String> configGongObject5;

    @Inject
    @ConfigProperty(name = "sb.gong.object6name", defaultValue = "")
    private Optional<String> configGongObject6Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object6", defaultValue = "")
    private Optional<String> configGongObject6;

    @Inject
    @ConfigProperty(name = "sb.gong.object7name", defaultValue = "")
    private Optional<String> configGongObject7Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object7", defaultValue = "")
    private Optional<String> configGongObject7;

    @Inject
    @ConfigProperty(name = "sb.gong.object8name", defaultValue = "")
    private Optional<String> configGongObject8Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object8", defaultValue = "")
    private Optional<String> configGongObject8;

    @Inject
    @ConfigProperty(name = "sb.gong.object9name", defaultValue = "")
    private Optional<String> configGongObject9Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object9", defaultValue = "")
    private Optional<String> configGongObject9;

    @Inject
    @ConfigProperty(name = "sb.gong.object10name", defaultValue = "")
    private Optional<String> configGongObject10Name;

    @Inject
    @ConfigProperty(name = "sb.gong.object10", defaultValue = "")
    private Optional<String> configGongObject10;

    @Inject
    private ArgsAccessor argsAccessor;

    @Inject
    @Identifier("AES")
    private Encryptor textEncryptor;

    @Inject
    private ValidateString validateString;

    @Inject
    private Keywords keywords;

    public Optional<String> getConfigDays() {
        return configDays;
    }

    public Optional<String> getConfigStartDate() {
        return configStartDate;
    }

    public Optional<String> getConfigEndDate() {
        return configEndDate;
    }

    public Optional<String> getConfigAccessKey() {
        return configAccessKey;
    }

    public Optional<String> getConfigAccessSecretKey() {
        return configAccessSecretKey;
    }

    public ArgsAccessor getArgsAccessor() {
        return argsAccessor;
    }

    public Encryptor getTextEncryptor() {
        return textEncryptor;
    }

    public ValidateString getValidateString() {
        return validateString;
    }

    public Optional<String> getConfigCompany() {
        return configCompany;
    }

    public Optional<String> getConfigKeywords() {
        return configKeywords;
    }

    public Optional<String> getConfigKeywordWindow() {
        return configKeywordWindow;
    }

    public Optional<String> getConfigGenerateKeywords() {
        return configGenerateKeywords;
    }

    public Optional<String> getConfigCallId() {
        return configCallId;
    }

    public Optional<String> getConfigSummarizeTranscript() {
        return configSummarizeTranscript;
    }

    public Optional<String> getConfigSummarizeTranscriptPrompt() {
        return configSummarizeTranscriptPrompt;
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

    public Optional<String> getConfigPreprocessorHooks() {
        return configPreprocessorHooks;
    }

    public Optional<String> getConfigPreinitializationHooks() {
        return configPreinitializationHooks;
    }

    public Optional<String> getConfigPostInferenceHooks() {
        return configPostInferenceHooks;
    }

    public Optional<String> getConfigContextFilterGreaterThan() {
        return configContextFilterGreaterThan;
    }

    public Optional<String> getConfigGongObject1() {
        return configGongObject1;
    }

    public Optional<String> getConfigGongObject1Name() {
        return configGongObject1Name;
    }

    public Optional<String> getConfigGongObject2() {
        return configGongObject2;
    }

    public Optional<String> getConfigGongObject2Name() {
        return configGongObject2Name;
    }

    public Optional<String> getConfigGongObject3() {
        return configGongObject3;
    }

    public Optional<String> getConfigGongObject3Name() {
        return configGongObject3Name;
    }

    public Optional<String> getConfigGongObject4() {
        return configGongObject4;
    }

    public Optional<String> getConfigGongObject4Name() {
        return configGongObject4Name;
    }

    public Optional<String> getConfigGongObject5() {
        return configGongObject5;
    }

    public Optional<String> getConfigGongObject5Name() {
        return configGongObject5Name;
    }

    public Optional<String> getConfigGongObject6() {
        return configGongObject6;
    }

    public Optional<String> getConfigGongObject6Name() {
        return configGongObject6Name;
    }

    public Optional<String> getConfigGongObject7() {
        return configGongObject7;
    }

    public Optional<String> getConfigGongObject7Name() {
        return configGongObject7Name;
    }

    public Optional<String> getConfigGongObject8() {
        return configGongObject8;
    }

    public Optional<String> getConfigGongObject8Name() {
        return configGongObject8Name;
    }

    public Optional<String> getConfigGongObject9() {
        return configGongObject9;
    }

    public Optional<String> getConfigGongObject9Name() {
        return configGongObject9Name;
    }

    public Optional<String> getConfigGongObject10() {
        return configGongObject10;
    }

    public Optional<String> getConfigGongObject10Name() {
        return configGongObject10Name;
    }

    public ToStringGenerator getToStringGenerator() {
        return toStringGenerator;
    }

    public Optional<String> getConfigTtlSeconds() {
        return configTtlSeconds;
    }

    public DateParser getDateParser() {
        return dateParser;
    }

    public Logger getLogger() {
        return logger;
    }

    public Optional<String> getConfigSkipEmptyInLastDuration() {
        return configSkipEmptyInLastDuration;
    }

    public Optional<String> getConfigRequireCompany() {
        return configRequireCompany;
    }

    public Keywords getKeywordsTool() {
        return keywords;
    }

    public class LocalArguments implements LocalSkipEmptyInLastDuration, LocalConfigFilteredItem, LocalConfigFilteredParent, LocalConfigKeywordsEntity, LocalConfigSummarizer {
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

        public String getSecretAccessKey() {
            // Try to decrypt the value, otherwise assume it is a plain text value, and finally
            // fall back to the value defined in the local configuration.
            final String accessKey = context.get("gong_access_key");
            if (StringUtils.isNotBlank(accessKey)) {
                return Try.of(() -> getTextEncryptor().decrypt(accessKey))
                        .recover(e -> accessKey)
                        .mapTry(getValidateString()::throwIfBlank)
                        .recoverWith(e -> Try.of(() -> getConfigAccessKey().get()))
                        .mapTry(getValidateString()::throwIfBlank)
                        .getOrElseThrow(ex -> new InternalFailure("Failed to get Gong access key"));
            }

            return Try.of(() -> getConfigAccessKey().get())
                    .mapTry(getValidateString()::throwIfBlank)
                    .getOrElseThrow(ex -> new InternalFailure("Failed to get Gong access key"));
        }

        @SuppressWarnings("NullAway")
        public String getSecretAccessSecretKey() {
            // Try to decrypt the value, otherwise assume it is a plain text value, and finally
            // fall back to the value defined in the local configuration.
            final Try<String> token = Try.of(() -> getTextEncryptor().decrypt(context.get("gong_access_secret_key")))
                    .recover(e -> context.get("gong_access_secret_key"))
                    .mapTry(getValidateString()::throwIfBlank)
                    .recoverWith(e -> Try.of(() -> getConfigAccessSecretKey().get()));

            if (token.isFailure() || StringUtils.isBlank(token.get())) {
                throw new InternalFailure("Failed to get Gong access secret key");
            }

            return token.get();
        }

        public String getCompany() {
            return getArgsAccessor().getArgument(
                    getConfigCompany()::get,
                    arguments,
                    context,
                    Gong.COMPANY_ARG,
                    Gong.COMPANY_ARG,
                    "").getSafeValue();
        }

        public String getCallId() {
            return getArgsAccessor().getArgument(
                    getConfigCallId()::get,
                    arguments,
                    context,
                    Gong.CALLID_ARG,
                    Gong.CALLID_ARG,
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

        @Nullable
        public String getStartDate() {
            final String stringValue = getArgsAccessor().getArgument(
                    getConfigStartDate()::get,
                    arguments,
                    context,
                    CommonArguments.START_DATE,
                    CommonArguments.START_DATE,
                    "").getSafeValue();

            if (StringUtils.isNotBlank(stringValue)) {
                final ZonedDateTime parsed = getDateParser().parseDateOrDefault(stringValue, null);
                if (parsed == null) {
                    getLogger().warning("Failed to parse start date: " + stringValue);
                } else {
                    return parsed.format(ISO_OFFSET_DATE_TIME);
                }
            }

            if (getDays() == 0) {
                return null;
            }

            return OffsetDateTime.now(ZoneId.systemDefault())
                    // truncate to the day to increase the chances of getting a cache hit
                    .truncatedTo(ChronoUnit.DAYS)
                    // Assume one day if nothing was specified
                    .minusDays(getDays())
                    .format(ISO_OFFSET_DATE_TIME);
        }

        @Nullable
        public String getEndDate() {
            final String stringValue = getArgsAccessor().getArgument(
                    getConfigEndDate()::get,
                    arguments,
                    context,
                    CommonArguments.END_DATE,
                    CommonArguments.END_DATE,
                    "").getSafeValue();

            if (StringUtils.isNotBlank(stringValue)) {
                final ZonedDateTime parsed = getDateParser().parseDateOrDefault(stringValue, null);
                if (parsed == null) {
                    getLogger().warning("Failed to parse end date: " + stringValue);
                } else {
                    return parsed.format(ISO_OFFSET_DATE_TIME);
                }
            }

            if (getDays() == 0) {
                return null;
            }

            return OffsetDateTime.now(ZoneId.systemDefault())
                    // use the end of the day, which is stable to increase the chances of getting a cache hit
                    .truncatedTo(ChronoUnit.DAYS)
                    .plusDays(1)
                    .minusSeconds(1)
                    .format(ISO_OFFSET_DATE_TIME);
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

        public boolean getSummarizeTranscript() {
            final String value = getArgsAccessor().getArgument(
                    getConfigSummarizeTranscript()::get,
                    arguments,
                    context,
                    CommonArguments.SUMMARIZE_DOCUMENT_ARG,
                    CommonArguments.SUMMARIZE_DOCUMENT_ARG,
                    "").getSafeValue();

            return BooleanUtils.toBoolean(value);
        }

        @Override
        public String getDocumentSummaryPrompt() {
            return getArgsAccessor()
                    .getArgument(
                            getConfigSummarizeTranscriptPrompt()::get,
                            arguments,
                            context,
                            CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG,
                            CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG,
                            "Summarise the Gong call transcript in three paragraphs")
                    .getSafeValue();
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

            return org.apache.commons.lang.math.NumberUtils.toInt(argument.getSafeValue(), 0);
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

        public String getObject1Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject1Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_1_NAME_ARG,
                    Gong.GONG_OBJECT_1_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject1() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject1()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_1_ARG,
                    Gong.GONG_OBJECT_1_ARG,
                    "").getSafeValue();
        }


        public String getObject2Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject2Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_2_NAME_ARG,
                    Gong.GONG_OBJECT_2_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject2() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject2()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_2_ARG,
                    Gong.GONG_OBJECT_2_ARG,
                    "").getSafeValue();
        }


        public String getObject3Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject3Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_3_NAME_ARG,
                    Gong.GONG_OBJECT_3_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject3() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject3()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_3_ARG,
                    Gong.GONG_OBJECT_3_ARG,
                    "").getSafeValue();
        }


        public String getObject4Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject4Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_4_NAME_ARG,
                    Gong.GONG_OBJECT_4_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject4() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject4()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_4_ARG,
                    Gong.GONG_OBJECT_4_ARG,
                    "").getSafeValue();
        }


        public String getObject5Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject5Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_5_NAME_ARG,
                    Gong.GONG_OBJECT_5_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject5() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject5()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_5_ARG,
                    Gong.GONG_OBJECT_5_ARG,
                    "").getSafeValue();
        }


        public String getObject6Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject6Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_6_NAME_ARG,
                    Gong.GONG_OBJECT_6_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject6() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject6()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_6_ARG,
                    Gong.GONG_OBJECT_6_ARG,
                    "").getSafeValue();
        }


        public String getObject7Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject7Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_7_NAME_ARG,
                    Gong.GONG_OBJECT_7_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject7() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject7()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_7_ARG,
                    Gong.GONG_OBJECT_7_ARG,
                    "").getSafeValue();
        }


        public String getObject8Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject8Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_8_NAME_ARG,
                    Gong.GONG_OBJECT_8_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject8() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject8()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_8_ARG,
                    Gong.GONG_OBJECT_8_ARG,
                    "").getSafeValue();
        }


        public String getObject9Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject9Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_9_NAME_ARG,
                    Gong.GONG_OBJECT_9_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject9() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject9()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_9_ARG,
                    Gong.GONG_OBJECT_9_ARG,
                    "").getSafeValue();
        }


        public String getObject10Name() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject10Name()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_10_NAME_ARG,
                    Gong.GONG_OBJECT_10_NAME_ARG,
                    "").getSafeValue();
        }

        public String getObject10() {
            return getArgsAccessor().getArgument(
                    getConfigGongObject10()::get,
                    arguments,
                    context,
                    Gong.GONG_OBJECT_10_ARG,
                    Gong.GONG_OBJECT_10_ARG,
                    "").getSafeValue();
        }


        public int getCacheTtl() {
            final Argument argument = getArgsAccessor().getArgument(
                    getConfigTtlSeconds()::get,
                    arguments,
                    context,
                    Gong.TTL_SECONDS_ARG,
                    Gong.TTL_SECONDS_ARG,
                    DEFAULT_TTL_SECONDS + "");

            return Math.max(0, org.apache.commons.lang3.math.NumberUtils.toInt(argument.getSafeValue(), DEFAULT_TTL_SECONDS));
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
