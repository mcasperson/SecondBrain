package secondbrain.infrastructure.teams.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MicrosoftTeamsMessage(
        String id,
        @Nullable String replyToId,
        @Nullable String etag,
        @Nullable String messageType,
        @Nullable String createdDateTime,
        @Nullable String lastModifiedDateTime,
        @Nullable String lastEditedDateTime,
        @Nullable String deletedDateTime,
        @Nullable String subject,
        @Nullable String summary,
        @Nullable String chatId,
        @Nullable String importance,
        @Nullable String locale,
        @Nullable String webUrl,
        @Nullable MicrosoftTeamsIdentitySet from,
        @Nullable MicrosoftTeamsMessageBody body,
        @Nullable List<MicrosoftTeamsMessageAttachment> attachments,
        @Nullable List<MicrosoftTeamsMessageMention> mentions,
        @Nullable List<MicrosoftTeamsMessageReaction> reactions
) {
    public List<MicrosoftTeamsMessageAttachment> getAttachments() {
        return Objects.requireNonNullElse(attachments, List.of());
    }

    public List<MicrosoftTeamsMessageMention> getMentions() {
        return Objects.requireNonNullElse(mentions, List.of());
    }

    public List<MicrosoftTeamsMessageReaction> getReactions() {
        return Objects.requireNonNullElse(reactions, List.of());
    }
}
