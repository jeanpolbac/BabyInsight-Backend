package com.example.babyinsightbackend.passkey;

import com.example.babyinsightbackend.models.PasskeyCredential;
import com.example.babyinsightbackend.models.User;
import com.example.babyinsightbackend.repository.PasskeyCredentialRepository;
import com.example.babyinsightbackend.repository.UserRepository;
import com.example.babyinsightbackend.support.TestJwtSecret;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drives the passkey endpoints over real HTTP against a running application.
 *
 * <p>This is the end-to-end check the card asks for: create an account, log in with
 * the password (unchanged behaviour), register a passkey while authenticated, then
 * sign in with the passkey alone and use the JWT it returns on a business route.
 * The browser half (navigator.credentials) is stood in for by
 * {@link SoftAuthenticator}, which performs real ECDSA signatures, so the server runs
 * the same verification code it would run for a platform passkey.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.jpa.show-sql=false"
        })
class PasskeyHttpFlowTest {

    /**
     * A fresh key per run, so no key material is ever committed.
     */
    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        String secret = TestJwtSecret.randomBase64Key();
        registry.add("JWT_SECRET", () -> secret);
    }

    private static final String EMAIL = "passkey.flow@example.com";
    private static final String PASSWORD = "correct horse battery staple";

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasskeyCredentialRepository passkeyCredentialRepository;

    @Test
    void passkeySignInReturnsTheSameJwtAsPasswordLogin() throws Exception {
        // 1. Create the account the ordinary way.
        JsonNode registered = post("/auth/users/register/", user("create"), null);
        assertEquals(201, registered.get("status").asInt(),
                () -> "register/ should create the user: " + registered);
        User user = userRepository.findUserByEmailAddress(EMAIL);
        assertNotNull(user, "the account should exist in the database");
        System.out.println("[flow] account created, id=" + user.getId());

        // 2. Password login still works and still returns {jwt, user}.
        JsonNode passwordLogin = post("/auth/users/login/", login(), null);
        assertEquals(200, passwordLogin.get("status").asInt(),
                () -> "password login should still work: " + passwordLogin);
        String passwordJwt = passwordLogin.get("body").path("jwt").asText();
        assertFalse(passwordJwt.isEmpty(), "password login must return a jwt");
        assertEquals(EMAIL, passwordLogin.get("body").path("user").path("emailAddress").asText());
        System.out.println("[flow] password login returned a jwt of " + passwordJwt.length() + " chars");

        // The password JWT authorises a business route; without it the same route is closed.
        JsonNode child = json.createObjectNode()
                .put("name", "Ada")
                .put("dateOfBirth", "2024-05-01");
        JsonNode createdChild = post("/api/users/" + user.getId() + "/children/", child, passwordJwt);
        assertEquals(200, createdChild.get("status").asInt(),
                () -> "creating a child with the password jwt should work: " + createdChild);
        assertEquals(403, get("/api/users/" + user.getId() + "/children/", null).get("status").asInt(),
                "a business route must reject a request without a jwt");

        // 3. Register a passkey for the logged-in user. The caller is taken from the JWT.
        JsonNode registerBegin = post("/auth/passkey/register/begin", json.createObjectNode(), passwordJwt);
        assertEquals(200, registerBegin.get("status").asInt(),
                () -> "register/begin should return options: " + registerBegin);
        JsonNode registerOptions = registerBegin.get("body");
        assertEquals(EMAIL, registerOptions.path("publicKey").path("user").path("name").asText(),
                "the options must be for the logged-in user, not for a username in the body");

        SoftAuthenticator authenticator = new SoftAuthenticator("localhost", "http://localhost:4200");
        JsonNode credential = json.readTree(
                authenticator.registrationResponse(registerOptions.path("publicKey")));

        JsonNode registerFinish = post("/auth/passkey/register/finish",
                finishRequest(registerBegin.get("body").path("ceremonyId").asText(), credential), passwordJwt);
        assertEquals(200, registerFinish.get("status").asInt(),
                () -> "register/finish should verify the attestation: " + registerFinish);

        // 4. The credential row exists.
        List<PasskeyCredential> credentials = passkeyCredentialRepository.findAllByUser(user);
        assertEquals(1, credentials.size(), "exactly one credential row should be stored");
        PasskeyCredential stored = credentials.get(0);
        assertEquals(authenticator.credentialId().length, stored.getCredentialId().length);
        assertEquals(0L, stored.getSignatureCount(), "a fresh credential starts at counter 0");
        System.out.println("[flow] credential stored, counter " + stored.getSignatureCount());

        // 5. Sign in with the passkey alone (no password, no JWT on the request).
        JsonNode loginBegin = post("/auth/passkey/login/begin", emailOnly(), null);
        assertEquals(200, loginBegin.get("status").asInt(),
                () -> "login/begin should offer the registered credential: " + loginBegin);
        JsonNode loginOptions = loginBegin.get("body");
        assertEquals(1, loginOptions.path("publicKey").path("allowCredentials").size(),
                "the login options must list the registered credential");

        JsonNode assertion = json.readTree(
                authenticator.assertionResponse(loginOptions.path("publicKey")));
        JsonNode loginFinish = post("/auth/passkey/login/finish",
                finishRequest(loginOptions.path("ceremonyId").asText(), assertion), null);
        assertEquals(200, loginFinish.get("status").asInt(),
                () -> "login/finish should verify the assertion: " + loginFinish);
        String passkeyJwt = loginFinish.get("body").path("jwt").asText();
        assertFalse(passkeyJwt.isEmpty(), "passkey login must return a jwt");
        assertEquals(EMAIL, loginFinish.get("body").path("user").path("emailAddress").asText(),
                "passkey login must return the same user payload as password login");
        System.out.println("[flow] passkey login returned a jwt of " + passkeyJwt.length() + " chars");

        // 6. That JWT authorises the same business route as the password JWT.
        JsonNode childrenWithPasskeyJwt = get("/api/users/" + user.getId() + "/children/", passkeyJwt);
        assertEquals(200, childrenWithPasskeyJwt.get("status").asInt(),
                () -> "the passkey jwt should authorise /api/users/{id}/children/: " + childrenWithPasskeyJwt);
        assertEquals("Ada", childrenWithPasskeyJwt.get("body").get(0).path("name").asText(),
                "the passkey jwt should read the same data the password jwt created");
        System.out.println("[flow] passkey jwt read the child created under the password session");

        // 7. The signature counter advanced and was persisted.
        long updatedCounter = passkeyCredentialRepository.findAllByUser(user).get(0).getSignatureCount();
        assertEquals(1L, updatedCounter, "the stored signature counter should advance on each assertion");
        System.out.println("[flow] stored signatureCount after assertion=" + updatedCounter);

        // 8. A ceremony id is single use: replaying the finished login must fail.
        JsonNode replay = post("/auth/passkey/login/finish",
                finishRequest(loginOptions.path("ceremonyId").asText(), assertion), null);
        assertEquals(400, replay.get("status").asInt(),
                () -> "a consumed ceremony must not be reusable: " + replay);
        System.out.println("[flow] replay of a consumed ceremony rejected with 400");
    }

    private ObjectNode user(String ignored) {
        ObjectNode body = json.createObjectNode();
        body.put("emailAddress", EMAIL);
        body.put("password", PASSWORD);
        return body;
    }

    private ObjectNode login() {
        ObjectNode body = json.createObjectNode();
        body.put("emailAddress", EMAIL);
        body.put("password", PASSWORD);
        return body;
    }

    private ObjectNode emailOnly() {
        ObjectNode body = json.createObjectNode();
        body.put("emailAddress", EMAIL);
        return body;
    }

    private ObjectNode finishRequest(String ceremonyId, JsonNode credential) {
        ObjectNode body = json.createObjectNode();
        body.put("ceremonyId", ceremonyId);
        body.set("credential", credential);
        return body;
    }

    private JsonNode post(String path, JsonNode body, String jwt) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (jwt != null) {
            builder.header("Authorization", "Bearer " + jwt);
        }
        return read(http.send(builder.build(), HttpResponse.BodyHandlers.ofString()));
    }

    private JsonNode get(String path, String jwt) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).GET();
        if (jwt != null) {
            builder.header("Authorization", "Bearer " + jwt);
        }
        return read(http.send(builder.build(), HttpResponse.BodyHandlers.ofString()));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private JsonNode read(HttpResponse<String> response) throws Exception {
        ObjectNode result = json.createObjectNode();
        result.put("status", response.statusCode());
        String body = response.body();
        if (body != null && (body.startsWith("{") || body.startsWith("["))) {
            result.set("body", json.readTree(body));
        } else {
            result.put("body", body == null ? "" : body);
        }
        return result;
    }
}
