package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsMessageReaction(
        @Nullable String reactionType,
        @Nullable String displayName,
        @Nullable String reactionContentUrl,
        @Nullable String createdDateTime,
        @Nullable MicrosoftTeamsIdentitySet user
) {
}
