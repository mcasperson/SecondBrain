package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import secondbrain.domain.data.IdData;
import secondbrain.domain.data.TextData;
import secondbrain.domain.data.UrlData;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * A Teams chat and the text of its messages.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TeamsChatResource(String chatId, String topic, @Nullable String webUrl,
                                @Nullable String conversation) implements UrlData, IdData, TextData {
    public TeamsChatResource(final MicrosoftTeamsChat chat) {
        this(chat.id(), Objects.requireNonNullElse(chat.topic(), ""), chat.webUrl(), null);
    }

    @Override
    public String generateLinkText() {
        return "Teams " + topic();
    }

    @Override
    public String generateUrl() {
        return StringUtils.isNotBlank(webUrl)
                ? webUrl
                : "https://teams.microsoft.com/l/chat/" + URLEncoder.encode(chatId, StandardCharsets.UTF_8) + "/0";
    }

    @Override
    public String generateId() {
        return chatId;
    }

    @Override
    public String generateText() {
        return Objects.requireNonNullElse(conversation, "");
    }

    public TeamsChatResource updateConversation(final String conversation) {
        return new TeamsChatResource(chatId, topic, webUrl, conversation);
    }
}
