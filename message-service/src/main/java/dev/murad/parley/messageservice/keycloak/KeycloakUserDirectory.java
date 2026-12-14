package dev.murad.parley.messageservice.keycloak;

import com.fasterxml.jackson.annotation.JsonProperty;
import dev.murad.parley.messageservice.web.UserSummary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Looks up usernames via Keycloak's admin API, authenticating as this
 * service's own service-account client (client credentials grant) rather
 * than the caller's token - a browser can't be trusted with admin-level
 * Keycloak access, so message-service holds that credential instead.
 */
@Component
public class KeycloakUserDirectory {

	private final RestClient restClient;
	private final String realm;
	private final String clientId;
	private final String clientSecret;

	private volatile String cachedToken;
	private volatile Instant tokenExpiresAt = Instant.EPOCH;

	public KeycloakUserDirectory(
			@Value("${app.keycloak.base-url}") String baseUrl,
			@Value("${app.keycloak.realm}") String realm,
			@Value("${app.keycloak.admin-client-id}") String clientId,
			@Value("${app.keycloak.admin-client-secret}") String clientSecret) {
		this.restClient = RestClient.create(baseUrl);
		this.realm = realm;
		this.clientId = clientId;
		this.clientSecret = clientSecret;
	}

	public List<UserSummary> search(String query) {
		KeycloakUserRepresentation[] users = restClient.get()
				.uri(uriBuilder -> uriBuilder
						.path("/admin/realms/{realm}/users")
						.queryParam("username", query)
						.queryParam("exact", false)
						.queryParam("max", 20)
						.build(realm))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + currentToken())
				.retrieve()
				.body(KeycloakUserRepresentation[].class);

		if (users == null) {
			return List.of();
		}
		return Arrays.stream(users)
				// Service accounts (like this one) aren't real people to message.
				.filter(user -> Boolean.TRUE.equals(user.enabled()) && user.serviceAccountClientId() == null)
				.map(user -> new UserSummary(user.id(), user.username()))
				.toList();
	}

	// Used to label a conversation with the other party's username, given only
	// the id a message's senderId/recipientId carries.
	public Optional<UserSummary> findById(String id) {
		try {
			KeycloakUserRepresentation user = restClient.get()
					.uri("/admin/realms/{realm}/users/{id}", realm, id)
					.header(HttpHeaders.AUTHORIZATION, "Bearer " + currentToken())
					.retrieve()
					.body(KeycloakUserRepresentation.class);
			return Optional.ofNullable(user).map(u -> new UserSummary(u.id(), u.username()));
		} catch (RestClientException e) {
			return Optional.empty();
		}
	}

	private synchronized String currentToken() {
		if (cachedToken == null || Instant.now().isAfter(tokenExpiresAt)) {
			MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
			form.add("grant_type", "client_credentials");
			form.add("client_id", clientId);
			form.add("client_secret", clientSecret);

			TokenResponse response = restClient.post()
					.uri("/realms/{realm}/protocol/openid-connect/token", realm)
					.contentType(MediaType.APPLICATION_FORM_URLENCODED)
					.body(form)
					.retrieve()
					.body(TokenResponse.class);

			cachedToken = response.accessToken();
			tokenExpiresAt = Instant.now().plusSeconds(Math.max(response.expiresIn() - 10, 5));
		}
		return cachedToken;
	}

	private record KeycloakUserRepresentation(String id, String username, Boolean enabled,
			String serviceAccountClientId) {
	}

	private record TokenResponse(@JsonProperty("access_token") String accessToken,
			@JsonProperty("expires_in") long expiresIn) {
	}
}
