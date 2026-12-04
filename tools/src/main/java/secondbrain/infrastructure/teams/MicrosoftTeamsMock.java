package secondbrain.infrastructure.teams;

import jakarta.enterprise.context.ApplicationScoped;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsChat;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsChatViewpoint;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsChats;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsIdentity;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsIdentitySet;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsMessage;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsMessageBody;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsMessageMention;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsMessages;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsOnlineMeetingInfo;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsUserIdentity;

import java.util.List;

/**
 * A mock implementation of the {@link MicrosoftTeams} interface for use in tests or when mocking is enabled.
 */
@ApplicationScoped
public class MicrosoftTeamsMock implements MicrosoftTeams {

    public static final MicrosoftTeamsChat MOCK_MEETING_CHAT = new MicrosoftTeamsChat(
            "19:meeting_mock@thread.v2",
            "Mock meeting chat",
            "2026-11-25T01:10:16.724Z",
            "2026-12-03T23:07:03.912Z",
            "meeting",
            "https://teams.microsoft.com/l/chat/19%3Ameeting_mock%40thread.v2/0",
            "00000000-0000-0000-0000-000000000000",
            false,
            new MicrosoftTeamsChatViewpoint(false, "0001-01-01T00:00:00Z"),
            new MicrosoftTeamsOnlineMeetingInfo(
                    null,
                    "https://teams.microsoft.com/l/meetup-join/19%3ameeting_mock%40thread.v2/0",
                    new MicrosoftTeamsIdentity("00000000-0000-0000-0000-000000000001", null, "aadUser")));

    public static final MicrosoftTeamsChat MOCK_GROUP_CHAT = new MicrosoftTeamsChat(
            "19:mockgroup@thread.v2",
            "Mock group chat",
            "2026-10-06T00:35:45.122Z",
            "2026-12-01T09:57:25.347Z",
            "group",
            "https://teams.microsoft.com/l/chat/19%3Amockgroup%40thread.v2/0",
            "00000000-0000-0000-0000-000000000000",
            false,
            new MicrosoftTeamsChatViewpoint(false, "2026-12-01T10:06:06.668Z"),
            null);

    public static final MicrosoftTeamsUserIdentity MOCK_USER_ALICE = new MicrosoftTeamsUserIdentity(
            "#microsoft.graph.teamworkUserIdentity",
            "00000000-0000-0000-0000-000000000002",
            "Alice",
            "aadUser",
            "00000000-0000-0000-0000-000000000000");

    public static final MicrosoftTeamsUserIdentity MOCK_USER_BOB = new MicrosoftTeamsUserIdentity(
            "#microsoft.graph.teamworkUserIdentity",
            "00000000-0000-0000-0000-000000000003",
            "Bob",
            "aadUser",
            "00000000-0000-0000-0000-000000000000");

    @Override
    public MicrosoftTeamsChats getChats(final String accessToken) {
        return new MicrosoftTeamsChats(
                "https://graph.microsoft.com/v1.0/$metadata#chats",
                2,
                null,
                List.of(MOCK_MEETING_CHAT, MOCK_GROUP_CHAT));
    }

    @Override
    public MicrosoftTeamsMessages getMessages(final String accessToken, final String chatId) {
        return new MicrosoftTeamsMessages(
                "https://graph.microsoft.com/v1.0/$metadata#chats('" + chatId + "')/messages",
                2,
                null,
                List.of(
                        mockMessage(
                                "1795637915423",
                                chatId,
                                "2026-11-25T20:18:35.423Z",
                                MOCK_USER_BOB,
                                "<p>Thanks&nbsp;<at id=\"0\">Alice</at>, is there something that needs to happen to make it work again?</p>",
                                List.of(new MicrosoftTeamsMessageMention(
                                        0,
                                        "Alice",
                                        new MicrosoftTeamsIdentitySet(null, null, MOCK_USER_ALICE)))),
                        mockMessage(
                                "1795553712976",
                                chatId,
                                "2026-11-24T20:55:12.976Z",
                                MOCK_USER_ALICE,
                                "<p>I'll pass that along</p>",
                                List.of())));
    }

    private MicrosoftTeamsMessage mockMessage(
            final String id,
            final String chatId,
            final String createdDateTime,
            final MicrosoftTeamsUserIdentity from,
            final String content,
            final List<MicrosoftTeamsMessageMention> mentions) {
        return new MicrosoftTeamsMessage(
                id,
                null,
                id,
                "message",
                createdDateTime,
                createdDateTime,
                null,
                null,
                null,
                null,
                chatId,
                "normal",
                "en-us",
                null,
                new MicrosoftTeamsIdentitySet(null, null, from),
                new MicrosoftTeamsMessageBody("html", content),
                List.of(),
                mentions,
                List.of());
    }
}
