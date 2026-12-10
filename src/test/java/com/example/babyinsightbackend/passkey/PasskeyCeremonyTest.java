package com.example.babyinsightbackend.passkey;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubico.webauthn.AssertionRequest;
import com.yubico.webauthn.AssertionResult;
import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.FinishAssertionOptions;
import com.yubico.webauthn.FinishRegistrationOptions;
import com.yubico.webauthn.RegisteredCredential;
import com.yubico.webauthn.RegistrationResult;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.StartAssertionOptions;
import com.yubico.webauthn.StartRegistrationOptions;
import com.yubico.webauthn.data.AssertionExtensionInputs;
import com.yubico.webauthn.data.AuthenticatorAssertionResponse;
import com.yubico.webauthn.data.AuthenticatorAttestationResponse;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.ClientAssertionExtensionOutputs;
import com.yubico.webauthn.data.ClientRegistrationExtensionOutputs;
import com.yubico.webauthn.data.PublicKeyCredential;
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions;
import com.yubico.webauthn.data.PublicKeyCredentialDescriptor;
import com.yubico.webauthn.data.UserIdentity;
import com.yubico.webauthn.exception.InvalidSignatureCountException;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drives the WebAuthn ceremonies the server performs for a passkey, using a
 * software authenticator with a real EC key. This proves that the options we
 * generate are accepted by the verifier we depend on, and that a signature
 * counter that goes backwards is rejected.
 */
class PasskeyCeremonyTest {

    private static final String RP_ID = "localhost";
    private static final String ORIGIN = "http://localhost:4200";
    private static final String USERNAME = "coolparent@email.com";
    private static final ByteArray USER_HANDLE = new ByteArray(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});

    private final ObjectMapper json = new ObjectMapper();
    private final InMemoryCredentials credentials = new InMemoryCredentials();
    private final RelyingParty relyingParty = RelyingParty.builder()
            .identity(com.yubico.webauthn.data.RelyingPartyIdentity.builder()
                    .id(RP_ID)
                    .name("BabyInsight")
                    .build())
            .credentialRepository(credentials)
            .origins(Collections.singleton(ORIGIN))
            .build();

    @Test
    void registersAndAuthenticatesWithASoftwareAuthenticator() throws Exception {
        SoftAuthenticator authenticator = new SoftAuthenticator(RP_ID, ORIGIN);

        PublicKeyCredentialCreationOptions creationOptions = relyingParty.startRegistration(
                StartRegistrationOptions.builder()
                        .user(UserIdentity.builder()
                                .name(USERNAME)
                                .displayName("Cool Parent")
                                .id(USER_HANDLE)
                                .build())
                        .build());
        JsonNode creationJson = json.readTree(creationOptions.toJson());

        PublicKeyCredential<AuthenticatorAttestationResponse, ClientRegistrationExtensionOutputs> registration =
                PublicKeyCredential.parseRegistrationResponseJson(
                        authenticator.registrationResponse(creationJson));
        RegistrationResult registrationResult = relyingParty.finishRegistration(FinishRegistrationOptions.builder()
                .request(creationOptions)
                .response(registration)
                .build());

        assertEquals(ByteArray.fromBase64Url(creationJson.get("user").get("id").asText()).getBase64Url(),
                USER_HANDLE.getBase64Url(), "the options carry the user handle the repository expects");
        assertEquals(new ByteArray(authenticator.credentialId()), registrationResult.getKeyId().getId());
        assertEquals(0L, registrationResult.getSignatureCount());

        credentials.save(RegisteredCredential.builder()
                .credentialId(registrationResult.getKeyId().getId())
                .userHandle(USER_HANDLE)
                .publicKeyCose(registrationResult.getPublicKeyCose())
                .signatureCount(registrationResult.getSignatureCount())
                .build());

        AssertionRequest assertionRequest = relyingParty.startAssertion(StartAssertionOptions.builder()
                .username(USERNAME)
                .build());
        JsonNode assertionJson = json.readTree(assertionRequest.toJson())
                .get("publicKeyCredentialRequestOptions");

        PublicKeyCredential<AuthenticatorAssertionResponse, ClientAssertionExtensionOutputs> assertion =
                PublicKeyCredential.parseAssertionResponseJson(
                        authenticator.assertionResponse(assertionJson));
        AssertionResult assertionResult = relyingParty.finishAssertion(FinishAssertionOptions.builder()
                .request(assertionRequest)
                .response(assertion)
                .build());

        assertTrue(assertionResult.isSuccess(), "a correctly signed assertion is accepted");
        assertEquals(USERNAME, assertionResult.getUsername());
        assertEquals(1L, assertionResult.getSignatureCount());
        assertTrue(assertionResult.isUserVerified());
    }

    @Test
    void rejectsAnAssertionWhoseCounterWentBackwards() throws Exception {
        SoftAuthenticator authenticator = new SoftAuthenticator(RP_ID, ORIGIN);

        PublicKeyCredentialCreationOptions creationOptions = relyingParty.startRegistration(
                StartRegistrationOptions.builder()
                        .user(UserIdentity.builder()
                                .name(USERNAME)
                                .displayName("Cool Parent")
                                .id(USER_HANDLE)
                                .build())
                        .build());
        RegistrationResult registrationResult = relyingParty.finishRegistration(FinishRegistrationOptions.builder()
                .request(creationOptions)
                .response(PublicKeyCredential.parseRegistrationResponseJson(
                        authenticator.registrationResponse(json.readTree(creationOptions.toJson()))))
                .build());

        // Pretend this credential has already been used five times.
        credentials.save(RegisteredCredential.builder()
                .credentialId(registrationResult.getKeyId().getId())
                .userHandle(USER_HANDLE)
                .publicKeyCose(registrationResult.getPublicKeyCose())
                .signatureCount(5)
                .build());

        AssertionRequest assertionRequest = relyingParty.startAssertion(StartAssertionOptions.builder()
                .username(USERNAME)
                .build());
        PublicKeyCredential<AuthenticatorAssertionResponse, ClientAssertionExtensionOutputs> assertion =
                PublicKeyCredential.parseAssertionResponseJson(
                        authenticator.assertionResponse(
                                json.readTree(assertionRequest.toJson()).get("publicKeyCredentialRequestOptions")));

        assertThrows(InvalidSignatureCountException.class, () -> relyingParty.finishAssertion(
                FinishAssertionOptions.builder()
                        .request(assertionRequest)
                        .response(assertion)
                        .build()));
    }

    /**
     * Smallest credential repository that satisfies the interface, keyed by user handle.
     */
    private static final class InMemoryCredentials implements CredentialRepository {

        private final Map<ByteArray, RegisteredCredential> byUserHandle = new LinkedHashMap<>();
        private final Map<ByteArray, String> usernames = new LinkedHashMap<>();

        void save(RegisteredCredential credential) {
            byUserHandle.put(credential.getUserHandle(), credential);
            usernames.put(credential.getUserHandle(), USERNAME);
        }

        @Override
        public Set<PublicKeyCredentialDescriptor> getCredentialIdsForUsername(String username) {
            return getCredentialsForUserHandle()
                    .map(credential -> Collections.singleton(
                            PublicKeyCredentialDescriptor.builder().id(credential.getCredentialId()).build()))
                    .orElseGet(Collections::emptySet);
        }

        @Override
        public Optional<ByteArray> getUserHandleForUsername(String username) {
            return usernames.entrySet().stream()
                    .filter(entry -> entry.getValue().equals(username))
                    .map(Map.Entry::getKey)
                    .findFirst();
        }

        @Override
        public Optional<String> getUsernameForUserHandle(ByteArray userHandle) {
            return Optional.ofNullable(usernames.get(userHandle));
        }

        @Override
        public Optional<RegisteredCredential> lookup(ByteArray credentialId, ByteArray userHandle) {
            return byUserHandle.values().stream()
                    .filter(credential -> credential.getCredentialId().equals(credentialId))
                    .filter(credential -> userHandle.isEmpty()
                            || credential.getUserHandle().equals(userHandle))
                    .findFirst();
        }

        @Override
        public Set<RegisteredCredential> lookupAll(ByteArray credentialId) {
            return byUserHandle.values().stream()
                    .filter(credential -> credential.getCredentialId().equals(credentialId))
                    .collect(java.util.stream.Collectors.toSet());
        }

        private Optional<RegisteredCredential> getCredentialsForUserHandle() {
            return byUserHandle.values().stream().findFirst();
        }

        private Optional<RegisteredCredential> getCredentialsForUserHandle(ByteArray userHandle) {
            return Optional.ofNullable(byUserHandle.get(userHandle));
        }
    }
}
