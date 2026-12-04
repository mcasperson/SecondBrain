package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsIdentity(
        @Nullable String id,
        @Nullable String displayName,
        @Nullable String userIdentityType
) {
}
