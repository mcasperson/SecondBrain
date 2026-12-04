package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsMessageAttachment(
        @Nullable String id,
        @Nullable String contentType,
        @Nullable String contentUrl,
        @Nullable String content,
        @Nullable String name,
        @Nullable String thumbnailUrl,
        @Nullable String teamsAppId
) {
}
