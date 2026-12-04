package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsIdentitySet(
        @Nullable MicrosoftTeamsIdentity application,
        @Nullable MicrosoftTeamsIdentity device,
        @Nullable MicrosoftTeamsUserIdentity user
) {
}
