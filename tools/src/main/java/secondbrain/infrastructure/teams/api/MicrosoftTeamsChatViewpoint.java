package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsChatViewpoint(
        boolean isHidden,
        @Nullable String lastMessageReadDateTime
) {
}
