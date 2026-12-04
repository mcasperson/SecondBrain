package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The response from https://graph.microsoft.com/v1.0/me/chats/{chat-id}/messages
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsMessages(
        @Nullable @JsonProperty("@odata.context") String odataContext,
        @Nullable @JsonProperty("@odata.count") Integer odataCount,
        @Nullable @JsonProperty("@odata.nextLink") String odataNextLink,
        @Nullable List<MicrosoftTeamsMessage> value
) {
    public List<MicrosoftTeamsMessage> getValue() {
        return Objects.requireNonNullElse(value, List.of());
    }

    /**
     * @return the body.content of each message, in the order returned by the API, separated by new lines.
     * Messages without a body or content are skipped.
     */
    @JsonIgnore
    public String getMessages() {
        return getValue().stream()
                .map(MicrosoftTeamsMessage::body)
                .filter(Objects::nonNull)
                .map(MicrosoftTeamsMessageBody::content)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("\n"));
    }
}
