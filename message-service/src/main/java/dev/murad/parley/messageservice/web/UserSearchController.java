package dev.murad.parley.messageservice.web;

import dev.murad.parley.messageservice.keycloak.KeycloakUserDirectory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserSearchController {

	private final KeycloakUserDirectory userDirectory;

	public UserSearchController(KeycloakUserDirectory userDirectory) {
		this.userDirectory = userDirectory;
	}

	@GetMapping("/search")
	public List<UserSummary> search(@RequestParam String q, @AuthenticationPrincipal Jwt jwt) {
		String query = q.trim();
		if (query.isEmpty()) {
			return List.of();
		}

		String callerId = jwt.getSubject();
		return userDirectory.search(query).stream()
				.filter(user -> !user.id().equals(callerId))
				.toList();
	}
}
