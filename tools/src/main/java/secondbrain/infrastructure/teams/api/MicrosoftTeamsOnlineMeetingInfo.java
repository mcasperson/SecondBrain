package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsOnlineMeetingInfo(
        @Nullable String calendarEventId,
        @Nullable String joinWebUrl,
        @Nullable MicrosoftTeamsIdentity organizer
) {
}
