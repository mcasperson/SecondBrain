package secondbrain.infrastructure.teams;

import secondbrain.infrastructure.teams.api.MicrosoftTeamsChats;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsMessages;

public interface MicrosoftTeams {

    /**
     * Lists the chats the signed in user is a member of.
     * https://graph.microsoft.com/v1.0/me/chats
     *
     * @param accessToken a Microsoft Graph delegated access token for the user, requiring the Chat.Read scope
     * @return the first page of chats returned by the API
     */
    MicrosoftTeamsChats getChats(String accessToken);

    /**
     * Lists the messages in a chat.
     * https://graph.microsoft.com/v1.0/me/chats/{chat-id}/messages
     *
     * @param accessToken a Microsoft Graph delegated access token for the user, requiring the Chat.Read scope
     * @param chatId      the chat ID, e.g. 19:af128c998b854ad1b49d5df1d75997d6@thread.v2. This is URL encoded by the implementation.
     * @return the first page of messages returned by the API
     */
    MicrosoftTeamsMessages getMessages(String accessToken, String chatId);
}
