package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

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
}
