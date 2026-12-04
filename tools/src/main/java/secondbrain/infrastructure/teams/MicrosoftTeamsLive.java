package secondbrain.infrastructure.teams;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.util.concurrent.RateLimiter;
import io.vavr.control.Try;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.MediaType;
import org.apache.commons.codec.digest.DigestUtils;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import secondbrain.domain.constants.Constants;
import secondbrain.domain.httpclient.HttpClientCaller;
import secondbrain.domain.injection.Preferred;
import secondbrain.domain.persist.LocalStorage;
import secondbrain.domain.persist.TimedOperation;
import secondbrain.domain.response.ResponseValidation;
import secondbrain.domain.web.ClientConstructor;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsChats;
import secondbrain.infrastructure.teams.api.MicrosoftTeamsMessages;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

@ApplicationScoped
@Preferred
public class MicrosoftTeamsLive implements MicrosoftTeams {

    private static final int TTL = 60 * 60 * 24;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final RateLimiter RATE_LIMITER = RateLimiter.create(Constants.DEFAULT_RATE_LIMIT_PER_SECOND);

    @Inject
    @ConfigProperty(name = "sb.teams.url", defaultValue = "https://graph.microsoft.com")
    private String url;

    @Inject
    @Preferred
    private LocalStorage localStorage;

    @Inject
    private ResponseValidation responseValidation;

    @Inject
    private HttpClientCaller httpClientCaller;

    @Inject
    private ClientConstructor clientConstructor;

    @Override
    public MicrosoftTeamsChats getChats(final String accessToken) {
        final MicrosoftTeamsChats chats = localStorage.getOrPutObject(
                        MicrosoftTeamsLive.class.getSimpleName(),
                        "MicrosoftTeamsAPIChatsV1",
                        DigestUtils.sha256Hex(getUserKey(accessToken)),
                        TTL,
                        MicrosoftTeamsChats.class,
                        () -> getChatsTimed(accessToken))
                .result();

        return Objects.requireNonNullElseGet(chats, () -> new MicrosoftTeamsChats(null, 0, null, List.of()));
    }

    @Override
    public MicrosoftTeamsMessages getMessages(final String accessToken, final String chatId) {
        final MicrosoftTeamsMessages messages = localStorage.getOrPutObject(
                        MicrosoftTeamsLive.class.getSimpleName(),
                        "MicrosoftTeamsAPIMessagesV1",
                        DigestUtils.sha256Hex(getUserKey(accessToken) + ":" + chatId),
                        TTL,
                        MicrosoftTeamsMessages.class,
                        () -> getMessagesTimed(accessToken, chatId))
                .result();

        return Objects.requireNonNullElseGet(messages, () -> new MicrosoftTeamsMessages(null, 0, null, List.of()));
    }

    /**
     * Access tokens expire after about an hour, so hashing the token itself would make the cache
     * useless beyond the token lifetime. Instead, the cache is keyed on the tenant and user IDs
     * found in the token's JWT claims, falling back to the token itself if they can't be read.
     * Callers hash the returned key, so the raw token is never used as a cache key.
     */
    private String getUserKey(final String accessToken) {
        return Try.of(() -> accessToken.split("\\.")[1])
                .map(payload -> Base64.getUrlDecoder().decode(payload))
                .mapTry(OBJECT_MAPPER::readTree)
                .map(claims -> claims.path("tid").asText() + ":" + claims.path("oid").asText())
                .filter(key -> !key.startsWith(":") && !key.endsWith(":"))
                .getOrElse(accessToken);
    }

    private MicrosoftTeamsChats getChatsTimed(final String accessToken) {
        return Try.withResources(() -> new TimedOperation("Microsoft Graph API call for chats"))
                .of(t -> getChatsApi(accessToken))
                .get();
    }

    private MicrosoftTeamsChats getChatsApi(final String accessToken) {
        RATE_LIMITER.acquire();

        final String target = url + "/v1.0/me/chats";

        return httpClientCaller.call(
                clientConstructor::getClient,
                client -> client.target(target)
                        .request(MediaType.APPLICATION_JSON_TYPE)
                        .header("Authorization", "Bearer " + accessToken)
                        .get(),
                response -> Try.of(() -> responseValidation.validate(response, target))
                        .map(r -> r.readEntity(MicrosoftTeamsChats.class))
                        .get(),
                e -> new RuntimeException("Failed to get chats from Microsoft Graph API: " + e.toString(), e));
    }

    private MicrosoftTeamsMessages getMessagesTimed(final String accessToken, final String chatId) {
        return Try.withResources(() -> new TimedOperation("Microsoft Graph API call for messages in chat " + chatId))
                .of(t -> getMessagesApi(accessToken, chatId))
                .get();
    }

    private MicrosoftTeamsMessages getMessagesApi(final String accessToken, final String chatId) {
        RATE_LIMITER.acquire();

        final String target = url + "/v1.0/me/chats/" + URLEncoder.encode(chatId, StandardCharsets.UTF_8) + "/messages";

        return httpClientCaller.call(
                clientConstructor::getClient,
                client -> client.target(target)
                        .request(MediaType.APPLICATION_JSON_TYPE)
                        .header("Authorization", "Bearer " + accessToken)
                        .get(),
                response -> Try.of(() -> responseValidation.validate(response, target))
                        .map(r -> r.readEntity(MicrosoftTeamsMessages.class))
                        .get(),
                e -> new RuntimeException("Failed to get messages for chat " + chatId + " from Microsoft Graph API: " + e.toString(), e));
    }
}
