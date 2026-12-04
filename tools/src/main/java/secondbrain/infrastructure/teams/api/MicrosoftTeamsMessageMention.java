package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsMessageMention(
        int id,
        @Nullable String mentionText,
        @Nullable MicrosoftTeamsIdentitySet mentioned
) {
}
