package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsChat(
        String id,
        @Nullable String topic,
        @Nullable String createdDateTime,
        @Nullable String lastUpdatedDateTime,
        @Nullable String chatType,
        @Nullable String webUrl,
        @Nullable String tenantId,
        boolean isHiddenForAllMembers,
        @Nullable MicrosoftTeamsChatViewpoint viewpoint,
        @Nullable MicrosoftTeamsOnlineMeetingInfo onlineMeetingInfo
) {
}
