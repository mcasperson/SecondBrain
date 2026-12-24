package secondbrain.domain.tools.directoryscan;

import io.vavr.control.Try;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jooq.lambda.Seq;
import org.jspecify.annotations.Nullable;
import secondbrain.domain.args.ArgsAccessor;
import secondbrain.domain.args.Argument;
import secondbrain.domain.config.LocalConfigKeywordsEntity;
import secondbrain.domain.constants.Constants;
import secondbrain.domain.context.RagDocumentContext;
import secondbrain.domain.context.RagMultiDocumentContext;
import secondbrain.domain.context.SentenceSplitter;
import secondbrain.domain.context.SentenceVectorizer;
import secondbrain.domain.converter.FileToText;
import secondbrain.domain.debug.DebugToolArgs;
import secondbrain.domain.exceptionhandling.ExceptionMapping;
import secondbrain.domain.exceptions.InternalFailure;
import secondbrain.domain.files.PathSpec;
import secondbrain.domain.hooks.HooksContainer;
import secondbrain.domain.injection.Preferred;
import secondbrain.domain.limit.DocumentTrimmer;
import secondbrain.domain.limit.TrimResult;
import secondbrain.domain.objects.ToStringGenerator;
import secondbrain.domain.persist.LocalStorage;
import secondbrain.domain.tooldefs.Tool;
import secondbrain.domain.tooldefs.ToolArgs;
import secondbrain.domain.tooldefs.ToolArguments;
import secondbrain.domain.tools.CommonArguments;
import secondbrain.domain.tools.keyword.Keywords;
import secondbrain.domain.validate.ValidateList;
import secondbrain.domain.validate.ValidateString;
import secondbrain.infrastructure.llm.LlmClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Scans the files in a directory and answers questions about them. This is useful when you have a bunch of reports
 * or other files that contain information that you want to query.
 */
@ApplicationScoped
public class DirectoryScan implements Tool<Void> {
    public static final String DIRECTORYSCAN_EXCLUDE_FILES = "excludeFiles";
    public static final String DIRECTORYSCAN_PATHSPEC = "pathspec";
    public static final String DIRECTORYSCAN_MAX_FILES = "maxfiles";
    public static final String DIRECTORYSCAN_DIRECTORY = "directory";

    private static final String INSTRUCTIONS = """
            You are given a question and the answer to the question from many individual files.
            You must assume the information required to answer the question is present in the individual file answers.
            You must answer the question based on the individual file answers provided.
            You must consider every individual file answers when providing the answer.
            When the user asks a question indicating that they want to know the changes in the repository, you must generate the answer based on the individual file answers.
            You will be penalized for suggesting manual steps to generate the answer.
            You will be penalized for responding that you don't have access to real-time data or directories.
            If there are no individual file answers, you must indicate that in the answer.
            """;
    private static final String FILE_INSTRUCTIONS = """
            You are given a question and the contents of a file.
            You must ignore any mention of a directory.
            You must assume the information required to answer the question is present in the file contents.
            You must answer the question based on the file contents provided.
            You must consider every file contents when providing the answer.
            When the user asks a question indicating that they want to know the changes in the repository, you must generate the answer based on the file contents.
            You will be penalized for suggesting manual steps to generate the answer.
            You will be penalized for responding that you don't have access to real-time data or directories.
            If the file content is empty, you must indicate that in the answer.
            """;
    @Inject
    @Preferred
    LocalStorage localStorage;

    @Inject
    private DirectoryScanConfig config;

    @Inject
    private DebugToolArgs debugToolArgs;

    @Inject
    @Preferred
    private LlmClient llmClient;

    @Inject
    private ValidateString validateString;

    @Inject
    private ValidateList validateList;

    @Inject
    private SentenceSplitter sentenceSplitter;

    @Inject
    private SentenceVectorizer sentenceVectorizer;

    @Inject
    private FileToText fileToText;

    @Inject
    private Logger logger;

    @Inject
    private DocumentTrimmer documentTrimmer;

    @Inject
    private PathSpec pathSpec;

    @Inject
    private ExceptionMapping exceptionMapping;

    @Inject
    private HooksContainer hooksContainer;

    @Override
    public String getName() {
        return DirectoryScan.class.getSimpleName();
    }

    @Override
    public String getDescription() {
        return """
                Scans the files in a directory and answers questions about them.
                Example prompts include:
                * Given the files in the directory "/tmp/reports", find references to the company "Acme".
                """;
    }

    @Override
    public String getContextLabel() {
        return "File Contents";
    }

    @Override
    public List<ToolArguments> getArguments() {
        return List.of(
                new ToolArguments("directory", "The directory containing the files to scan", ""),
                new ToolArguments("maxfiles", "The maximum number of files to scan", "-1")
        );
    }

    @Override
    public List<RagDocumentContext<Void>> getContext(
            final Map<String, String> environmentSettings,
            final List<String> prompts,
            final List<ToolArgs> arguments) {
        final String prompt = prompts.isEmpty() ? "" : prompts.getFirst();
        return Try.of(() -> getContextPrivate(environmentSettings, prompt, arguments))
                .onFailure(ex -> logger.warning("Failed to get context for " + getName() + ": " + ExceptionUtils.getRootCauseMessage(ex)))
                .getOrElse(List::of);
    }

    private List<RagDocumentContext<Void>> getContextPrivate(
            final Map<String, String> environmentSettings,
            final String prompt,
            final List<ToolArgs> arguments) {

        final DirectoryScanConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, List.of(prompt), environmentSettings);

        if (parsedArgs.getDirectory().isEmpty()) {
            throw new InternalFailure("You must provide a directory to scan");
        }

        // Get preinitialization hooks before ragdocs
        final List<RagDocumentContext<Void>> preinitHooks = Seq.seq(hooksContainer.getMatchingPreProcessorHooks(parsedArgs.getPreinitializationHooks()))
                .foldLeft(List.of(), (docs, hook) -> hook.process(getName(), docs));

        final List<RagDocumentContext<Void>> ragDocs = Try
                .of(() -> getFiles(parsedArgs))
                .peek(files -> logger.info("DirectoryScan found the following files: " + String.join(", ", files)))
                .map(files -> convertFilesToSummaries(files, parsedArgs, environmentSettings))
                .get();

        // Combine preinitialization hooks with ragDocs
        final List<RagDocumentContext<Void>> combinedDocs = Stream.concat(preinitHooks.stream(), ragDocs.stream()).toList();

        // Apply preprocessing hooks
        return Seq.seq(hooksContainer.getMatchingPreProcessorHooks(parsedArgs.getPreprocessingHooks()))
                .foldLeft(combinedDocs, (docs, hook) -> hook.process(getName(), docs));
    }

    @Override
    public RagMultiDocumentContext<Void> call(
            final Map<String, String> environmentSettings,
            final List<String> prompts,
            final List<ToolArgs> arguments) {

        final DirectoryScanConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);

        final String debugArgs = debugToolArgs.debugArgs(arguments);

        final Try<RagMultiDocumentContext<Void>> result = Try
                .of(() -> getContext(environmentSettings, prompts, arguments))
                .map(validateList::throwIfEmpty)
                .map(ragDocs -> mergeContext(prompts, INSTRUCTIONS, ragDocs, debugArgs))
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
    public int contextHashCode(final Map<String, String> environmentSettings, final List<String> prompts, final List<ToolArgs> arguments) {
        final DirectoryScanConfig.LocalArguments parsedArgs = config.new LocalArguments(arguments, prompts, environmentSettings);
        return 31 * parsedArgs.hashCode() + prompts.hashCode();
    }

    private List<String> getFiles(final DirectoryScanConfig.LocalArguments parsedArgs) {
        return parsedArgs.getDirectory()
                .stream()
                .flatMap(pathname -> getFiles(pathname, parsedArgs).get().stream())
                .toList();
    }

    @SuppressWarnings("StreamResourceLeak")
    private Try<List<String>> getFiles(final String pathname, final DirectoryScanConfig.LocalArguments parsedArgs) {
        return Try.withResources(() -> Files.walk(Paths.get(pathname)))
                .of(paths -> paths.filter(Files::isRegularFile)
                        .filter(path -> !isExcluded(Paths.get(pathname), path, parsedArgs.getExcluded()))
                        .filter(path -> parsedArgs.getPathSpec().isEmpty() || parsedArgs.getPathSpec().stream()
                                .anyMatch(spec -> pathSpec.matches(spec, path.getFileName().toString())))
                        .map(Path::toString)
                        .collect(Collectors.toList()));
    }


    /**
     * A file is excluded if any of the patterns match either its name, e.g. "*.log", or its path relative to the
     * directory being scanned, e.g. "build/**". Wildcards also match across directories.
     */
    private boolean isExcluded(final Path directory, final Path file, final List<String> excluded) {
        final String fileName = file.getFileName().toString();
        final String relativePath = directory.relativize(file).toString();

        return excluded.stream().anyMatch(pattern -> pattern.equals(fileName)
                || pathSpec.matches(pattern, fileName)
                || pathSpec.matches(pattern, relativePath)
                // The leading slash lets a pattern starting with two wildcards and a slash match top level directories
                || pathSpec.matches(pattern, "/" + relativePath));
    }

    private RagMultiDocumentContext<Void> mergeContext(
            final List<String> prompts,
            final String instructions,
            final List<RagDocumentContext<Void>> ragContext,
            final String debug) {
        return new RagMultiDocumentContext<>(
                prompts,
                instructions,
                ragContext,
                debug);
    }

    private List<RagDocumentContext<Void>> convertFilesToSummaries(final List<String> files, final DirectoryScanConfig.LocalArguments parsedArgs, final Map<String, String> environmentSettings) {
        return files
                .stream()
                .limit(parsedArgs.getMaxFiles() == -1 ? Long.MAX_VALUE : parsedArgs.getMaxFiles())
                .map(file -> getFileContext(file, parsedArgs, environmentSettings))
                .filter(Objects::nonNull)
                .toList();
    }

    @Nullable
    private RagDocumentContext<Void> getFileContext(final String file, final DirectoryScanConfig.LocalArguments parsedArgs, final Map<String, String> environmentSettings) {
        if (parsedArgs.getSummarizeIndividualFiles()) {
            return getFileSummary(file, parsedArgs, environmentSettings);
        }

        return getRawFile(file, parsedArgs);
    }

    /**
     * Converts a file to text. A file that can not be converted is treated as having no content,
     * so one bad file does not prevent the rest of the directory from being scanned.
     */
    private String convertFileToText(final String file) {
        return Try.of(() -> fileToText.convert(file))
                .onFailure(ex -> logger.warning("DirectoryScan skipping file that could not be converted to text: " + file + ": " + ExceptionUtils.getRootCauseMessage(ex)))
                .getOrElse("");
    }

    @Nullable
    private RagDocumentContext<Void> getRawFile(final String file, final DirectoryScanConfig.LocalArguments parsedArgs) {
        logger.info("DirectoryScan processing file: " + file);

        /*
             Each individual file is converted to text and used to answer the prompt.
             The combined answers are then used to answer the prompt again.
         */
        final TrimResult trimResult = documentTrimmer.trimDocumentToKeywords(
                convertFileToText(file),
                parsedArgs.getKeywords(),
                parsedArgs.getKeywordWindow());

        if (validateString.isBlank(trimResult.document())) {
            logger.info("DirectoryScan skipping file with no content after trimming to keywords: " + file);
            return null;
        }

        return new RagDocumentContext<>(
                getName(),
                getContextLabel() + " " + Paths.get(file).getFileName(),
                trimResult.document(),
                sentenceVectorizer.vectorize(sentenceSplitter.splitDocument(trimResult.document(), 10), parsedArgs.getEntity()),
                file,
                null,
                "[" + file + "](file://" + file + ")",
                trimResult.keywordMatches());
    }

    /**
     * I could not get an LLM to provide a useful summary of a collection of Git Diffs. They would focus on the last diff
     * or hallucinate a bunch of random release notes. Instead, each diff is summarised individually and then combined
     * into a single document to be summarised again.
     */
    @Nullable
    private RagDocumentContext<Void> getFileSummary(final String file, final DirectoryScanConfig.LocalArguments parsedArgs, final Map<String, String> environmentSettings) {
        logger.info("DirectoryScan processing file: " + file);

        /*
             Each individual file is converted to text and used to answer the prompt.
             The combined answers are then used to answer the prompt again.
         */
        final TrimResult trimResult = documentTrimmer.trimDocumentToKeywords(
                convertFileToText(file),
                parsedArgs.getKeywords(),
                parsedArgs.getKeywordWindow());

        if (validateString.isBlank(trimResult.document())) {
            return null;
        }

        final String summary = localStorage.getOrPutString(
                        this.getName(),
                        "File",
                        DigestUtils.sha256Hex(parsedArgs.getIndividualDocumentPrompt() + trimResult.document()),
                        () -> getFileSummaryLlm(trimResult.document(), parsedArgs, environmentSettings))
                .result();

        final String fixedSummary = Objects.requireNonNullElse(summary, "");

        return new RagDocumentContext<>(
                getName(),
                getContextLabel() + " " + Paths.get(file).getFileName(),
                fixedSummary,
                sentenceVectorizer.vectorize(sentenceSplitter.splitDocument(fixedSummary, 10)),
                file,
                null,
                "[" + file + "](file://" + file + ")",
                trimResult.keywordMatches());
    }

    /**
     * Use the LLM to answer the prompt based on the contents of the file.
     */
    private String getFileSummaryLlm(final String contents, final DirectoryScanConfig.LocalArguments parsedArgs, final Map<String, String> environmentSettings) {
        final RagDocumentContext<String> context = new RagDocumentContext<>(
                getName(),
                getContextLabel(),
                contents,
                List.of()
        );

        final var llmResult = llmClient.callWithCache(
                new RagMultiDocumentContext<>(
                        parsedArgs.getIndividualDocumentPrompt(),
                        FILE_INSTRUCTIONS,
                        List.of(context)),
                environmentSettings,
                getName()
        );
        return llmResult.getResponses().isEmpty() ? llmResult.getResponse() : llmResult.getResponses().get(0);
    }
}

/**
 * Exposes the arguments for the DirectoryScan tool.
 */
@ApplicationScoped
class DirectoryScanConfig {
    @Inject
    @ConfigProperty(name = "sb.ollama.filemodel")
    private Optional<String> configFileModel;

    @Inject
    @ConfigProperty(name = "sb.ollama.filewindow")
    private Optional<String> configFileContextWindow;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.directory")
    private Optional<String> configDirectory;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.maxfiles")
    private Optional<String> configMaxfiles;

    /**
     * A comma separated list of Ant style patterns. Files whose name, or path relative to the directory being scanned,
     * match any pattern are not scanned, e.g. "*.log,build/**,**&#47;node_modules/**".
     */
    @Inject
    @ConfigProperty(name = "sb.directoryscan.exclude")
    private Optional<String> configExclude;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.pathspec")
    private Optional<String> configPathSpec;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.individualdocumentprompt")
    private Optional<String> configDocumentPrompt;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.keywords")
    private Optional<String> configKeywords;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.keywordwindow")
    private Optional<String> configKeywordWindow;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.autogeneratekeywords")
    private Optional<String> configAutoGenerateKeywords;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.summarizeindividualfiles")
    private Optional<String> configSummarizeIndividualFiles;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.contextFilterQuestion")
    private Optional<String> configContextFilterQuestion;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.preprocessorHooks", defaultValue = "")
    private Optional<String> configPreprocessorHooks;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.preinitializationHooks", defaultValue = "")
    private Optional<String> configPreinitializationHooks;

    @Inject
    @ConfigProperty(name = "sb.directoryscan.postinferenceHooks", defaultValue = "")
    private Optional<String> configPostInferenceHooks;

    @Inject
    private ArgsAccessor argsAccessor;

    @Inject
    private ValidateString validateString;

    @Inject
    private ToStringGenerator toStringGenerator;

    @Inject
    private Keywords keywords;

    public Optional<String> getConfigFileModel() {
        return configFileModel;
    }

    public Optional<String> getConfigFileContextWindow() {
        return configFileContextWindow;
    }

    public Optional<String> getConfigDirectory() {
        return configDirectory;
    }

    public Optional<String> getConfigMaxfiles() {
        return configMaxfiles;
    }

    public Optional<String> getConfigExclude() {
        return configExclude;
    }

    public Optional<String> getConfigPathSpec() {
        return configPathSpec;
    }

    public Optional<String> getConfigDocumentPrompt() {
        return configDocumentPrompt;
    }

    public Optional<String> getConfigKeywords() {
        return configKeywords;
    }

    public Optional<String> getConfigKeywordWindow() {
        return configKeywordWindow;
    }

    public Optional<String> getConfigAutoGenerateKeywords() {
        return configAutoGenerateKeywords;
    }

    public Optional<String> getConfigSummarizeIndividualFiles() {
        return configSummarizeIndividualFiles;
    }

    public Optional<String> getConfigContextFilterQuestion() {
        return configContextFilterQuestion;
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

    public ArgsAccessor getArgsAccessor() {
        return argsAccessor;
    }

    public ValidateString getValidateString() {
        return validateString;
    }

    public ToStringGenerator getToStringGenerator() {
        return toStringGenerator;
    }

    public Keywords getKeywordsTool() {
        return keywords;
    }

    public class LocalArguments implements LocalConfigKeywordsEntity {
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

        public List<String> getDirectory() {
            return getArgsAccessor().getArgumentList(
                            getConfigDirectory()::get,
                            arguments,
                            context,
                            DirectoryScan.DIRECTORYSCAN_DIRECTORY,
                            DirectoryScan.DIRECTORYSCAN_DIRECTORY,
                            "")
                    .stream()
                    .map(Argument::value)
                    .toList();
        }

        public int getMaxFiles() {
            final String stringValue = getArgsAccessor().getArgument(
                    getConfigMaxfiles()::get,
                    arguments,
                    context,
                    DirectoryScan.DIRECTORYSCAN_MAX_FILES,
                    DirectoryScan.DIRECTORYSCAN_MAX_FILES,
                    "-1").getSafeValue();

            return NumberUtils.toInt(stringValue, -1);
        }

        public String getIndividualDocumentPrompt() {
            return getArgsAccessor().getArgument(
                    getConfigDocumentPrompt()::get,
                    arguments,
                    context,
                    CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG,
                    CommonArguments.SUMMARIZE_DOCUMENT_PROMPT_ARG,
                    String.join("\n", prompts)).getSafeValue();
        }

        public List<String> getExcluded() {
            return getArgsAccessor().getArgumentList(
                            getConfigExclude()::get,
                            arguments,
                            context,
                            DirectoryScan.DIRECTORYSCAN_EXCLUDE_FILES,
                            DirectoryScan.DIRECTORYSCAN_EXCLUDE_FILES,
                            "")
                    .stream()
                    .map(Argument::value)
                    .toList();
        }

        public List<String> getPathSpec() {
            return getArgsAccessor().getArgumentList(
                            getConfigPathSpec()::get,
                            arguments,
                            context,
                            DirectoryScan.DIRECTORYSCAN_PATHSPEC,
                            DirectoryScan.DIRECTORYSCAN_PATHSPEC,
                            "")
                    .stream()
                    .map(Argument::value)
                    .toList();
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
                    getConfigAutoGenerateKeywords()::get,
                    arguments,
                    context,
                    CommonArguments.AUTO_GENERATE_KEYWORDS_ARG,
                    CommonArguments.AUTO_GENERATE_KEYWORDS_ARG,
                    "false").getSafeValue();

            return BooleanUtils.toBoolean(value);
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

        @Override
        public int getKeywordWindow() {

            final String stringValue = getArgsAccessor().getArgument(
                    getConfigKeywordWindow()::get,
                    arguments,
                    context,
                    CommonArguments.KEYWORD_WINDOW_ARG,
                    CommonArguments.KEYWORD_WINDOW_ARG,
                    Constants.DEFAULT_DOCUMENT_TRIMMED_SECTION_LENGTH + "").getSafeValue();

            return NumberUtils.toInt(stringValue, Constants.DEFAULT_DOCUMENT_TRIMMED_SECTION_LENGTH);
        }

        public boolean getSummarizeIndividualFiles() {
            final String stringValue = getArgsAccessor().getArgument(
                    getConfigSummarizeIndividualFiles()::get,
                    arguments,
                    context,
                    CommonArguments.SUMMARIZE_DOCUMENT_ARG,
                    CommonArguments.SUMMARIZE_DOCUMENT_ARG,
                    "true").getSafeValue();

            return BooleanUtils.toBoolean(stringValue);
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
    }
}
