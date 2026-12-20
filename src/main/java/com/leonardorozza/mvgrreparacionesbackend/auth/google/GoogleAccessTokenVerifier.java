package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leonardorozza.mvgrreparacionesbackend.shared.EmailNormalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;

/**
 * Verifies a Google OAuth access token without any client secret: tokeninfo must say it was issued to our client
 * (audience and authorized party), is alive and carries the {@code openid} and email scopes; userinfo must then
 * agree on the subject and give a verified email. A token Google rejects, or any failed check, is the same opaque
 * {@link GoogleCredentialInvalidException}; Google not answering is {@link GoogleUnavailableException}, which says
 * nothing about the token. The token travels only in a form body and a Bearer header and is never logged.
 */
@Component
public class GoogleAccessTokenVerifier implements GoogleTokenVerifier {

    private static final Logger LOG = LoggerFactory.getLogger(GoogleAccessTokenVerifier.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_TOKEN_LENGTH = 4096;
    private static final Set<String> EMAIL_SCOPES = Set.of("email", "https://www.googleapis.com/auth/userinfo.email");

    private final RestClient client;
    private final String tokeninfoUrl;
    private final String userinfoUrl;
    private final String clientId;
    private final Clock clock;

    @Autowired
    public GoogleAccessTokenVerifier(GoogleAuthProperties properties, Clock clock) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(properties.getConnectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.getReadTimeout());
        this.client = RestClient.builder().requestFactory(factory).build();
        this.tokeninfoUrl = properties.getTokeninfoUrl();
        this.userinfoUrl = properties.getUserinfoUrl();
        this.clientId = properties.getClientId();
        this.clock = clock;
    }

    @Override
    public GoogleIdentity verify(String accessToken) {
        if (accessToken == null || accessToken.isBlank() || accessToken.length() > MAX_TOKEN_LENGTH) {
            throw new GoogleCredentialInvalidException();
        }
        try {
            JsonNode info = tokeninfo(accessToken);
            Instant expiresAt = checkTokeninfo(info);
            JsonNode user = userinfo(accessToken);

            String sub = text(user, "sub");
            String tokeninfoSub = text(info, "sub");
            if (sub == null || (tokeninfoSub != null && !tokeninfoSub.equals(sub))) reject("subject");
            String email = EmailNormalizer.normalize(text(user, "email"));
            if (email == null || email.isBlank()) reject("email");
            JsonNode verified = user.get("email_verified");
            if (verified == null || !verified.isBoolean() || !verified.booleanValue()) reject("email_verified");
            return new GoogleIdentity(sub, email, text(user, "name"), expiresAt);
        } catch (GoogleCredentialInvalidException | GoogleUnavailableException known) {
            throw known;
        } catch (HttpClientErrorException clientError) {
            LOG.debug("Google rechazó la credencial ({}).", clientError.getStatusCode().value());
            throw new GoogleCredentialInvalidException();
        } catch (RestClientResponseException serverError) {
            LOG.warn("Google respondió {} al verificar la credencial.", serverError.getStatusCode().value());
            throw new GoogleUnavailableException();
        } catch (ResourceAccessException unreachable) {
            LOG.warn("Google no respondió al verificar la credencial ({}).", unreachable.getClass().getSimpleName());
            throw new GoogleUnavailableException();
        } catch (RestClientException | java.io.IOException malformed) {
            LOG.warn("Respuesta inesperada de Google al verificar la credencial ({}).", malformed.getClass().getSimpleName());
            throw new GoogleCredentialInvalidException();
        }
    }

    private JsonNode tokeninfo(String accessToken) throws java.io.IOException {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("access_token", accessToken);
        String body = client.post().uri(tokeninfoUrl)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve().body(String.class);
        return JSON.readTree(body);
    }

    private JsonNode userinfo(String accessToken) throws java.io.IOException {
        String body = client.get().uri(userinfoUrl)
                .header("Authorization", "Bearer " + accessToken)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve().body(String.class);
        return JSON.readTree(body);
    }

    /** Audience, authorized party, scopes and liveness; returns when the token expires. */
    private Instant checkTokeninfo(JsonNode info) {
        if (!clientId.equals(text(info, "aud"))) reject("aud");
        String azp = text(info, "azp");
        if (azp != null && !clientId.equals(azp)) reject("azp");

        String scope = text(info, "scope");
        Set<String> scopes = scope == null ? Set.of() : Set.copyOf(Arrays.asList(scope.trim().split("\\s+")));
        if (!scopes.contains("openid") || scopes.stream().noneMatch(EMAIL_SCOPES::contains)) reject("scope");

        Long expiresIn = number(info, "expires_in");
        if (expiresIn == null || expiresIn <= 0) reject("expires_in");
        Long exp = number(info, "exp");
        Instant expiresAt = exp != null ? Instant.ofEpochSecond(exp) : clock.instant().plusSeconds(expiresIn);
        if (!expiresAt.isAfter(clock.instant())) reject("exp");
        return expiresAt;
    }

    private static void reject(String check) {
        LOG.debug("Credencial de Google rechazada ({}).", check);
        throw new GoogleCredentialInvalidException();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() || !value.isValueNode() ? null : value.asText();
    }

    /** Google's tokeninfo sends numbers as strings; accept both. */
    private static Long number(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null) return null;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}
