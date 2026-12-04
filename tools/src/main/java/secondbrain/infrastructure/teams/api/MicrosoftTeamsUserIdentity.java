package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsUserIdentity(
        @Nullable @JsonProperty("@odata.type") String odataType,
        @Nullable String id,
        @Nullable String displayName,
        @Nullable String userIdentityType,
        @Nullable String tenantId
) {
}
