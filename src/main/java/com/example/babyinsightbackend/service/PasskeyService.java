package com.example.babyinsightbackend.service;

import com.example.babyinsightbackend.models.PasskeyCredential;
import com.example.babyinsightbackend.models.User;
import com.example.babyinsightbackend.models.request.PasskeyFinishRequest;
import com.example.babyinsightbackend.models.request.PasskeyLoginBeginRequest;
import com.example.babyinsightbackend.models.response.LoginResponse;
import com.example.babyinsightbackend.models.response.PasskeyOptionsResponse;
import com.example.babyinsightbackend.repository.PasskeyCredentialRepository;
import com.example.babyinsightbackend.security.JWTUtils;
import com.example.babyinsightbackend.security.MyUserDetails;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubico.webauthn.AssertionRequest;
import com.yubico.webauthn.AssertionResult;
import com.yubico.webauthn.FinishAssertionOptions;
import com.yubico.webauthn.FinishRegistrationOptions;
import com.yubico.webauthn.RegistrationResult;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.StartAssertionOptions;
import com.yubico.webauthn.StartRegistrationOptions;
import com.yubico.webauthn.data.AuthenticatorSelectionCriteria;
import com.yubico.webauthn.data.AuthenticatorAttestationResponse;
import com.yubico.webauthn.data.PublicKeyCredential;
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions;
import com.yubico.webauthn.data.UserIdentity;
import com.yubico.webauthn.data.UserVerificationRequirement;
import com.yubico.webauthn.exception.AssertionFailedException;
import com.yubico.webauthn.exception.RegistrationFailedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.yubico.webauthn.data.AuthenticatorTransport;

/**
 * Runs the WebAuthn ceremonies and turns a successful assertion into the same JWT that
 * password login already issues.
 */
@Service
public class PasskeyService {

    private final RelyingParty relyingParty;
    private final PasskeyCeremonyStore ceremonyStore;
    private final PasskeyCredentialRepository passkeyCredentialRepository;
    private final UserService userService;
    private final JWTUtils jwtUtils;
    private final ObjectMapper objectMapper;

    public PasskeyService(RelyingParty relyingParty,
                          PasskeyCeremonyStore ceremonyStore,
                          PasskeyCredentialRepository passkeyCredentialRepository,
                          UserService userService,
                          JWTUtils jwtUtils,
                          ObjectMapper objectMapper) {
        this.relyingParty = relyingParty;
        this.ceremonyStore = ceremonyStore;
        this.passkeyCredentialRepository = passkeyCredentialRepository;
        this.userService = userService;
        this.jwtUtils = jwtUtils;
        this.objectMapper = objectMapper;
    }

    /**
     * Starts registering a new passkey for the authenticated caller.
     *
     * @return the ceremony id and the options to hand to the browser.
     */
    public PasskeyOptionsResponse startRegistration() {
        User user = userService.getCurrentLoggedInUser();
        UserIdentity identity = UserIdentity.builder()
                .name(user.getEmailAddress())
                .displayName(user.getEmailAddress())
                .id(DatabaseCredentialRepository.userHandleOf(user))
                .build();

        PublicKeyCredentialCreationOptions options = relyingParty.startRegistration(
                StartRegistrationOptions.builder()
                        .user(identity)
                        .authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                                .userVerification(UserVerificationRequirement.PREFERRED)
                                .build())
                        .build());

        String optionsJson;
        try {
            optionsJson = options.toJson();
        } catch (JsonProcessingException exception) {
            throw new PasskeyException("Could not serialise the registration options.", exception);
        }
        String ceremonyId = ceremonyStore.create(PasskeyCeremonyStore.CeremonyType.REGISTRATION,
                user.getEmailAddress(), optionsJson);
        return new PasskeyOptionsResponse(ceremonyId, toPublicKeyNode(optionsJson));
    }

    /**
     * Completes passkey registration for the authenticated caller.
     *
     * @param request the browser response plus the ceremony id from startRegistration.
     */
    @Transactional
    public void finishRegistration(PasskeyFinishRequest request) {
        PasskeyCeremonyStore.PendingCeremony ceremony = consume(request, PasskeyCeremonyStore.CeremonyType.REGISTRATION);
        User user = userService.getCurrentLoggedInUser();
        if (ceremony.getUsername() != null && !ceremony.getUsername().equals(user.getEmailAddress())) {
            throw new PasskeyException("Registration ceremony belongs to another user.");
        }

        try {
            PublicKeyCredentialCreationOptions creationOptions =
                    PublicKeyCredentialCreationOptions.fromJson(ceremony.getOptions());
            PublicKeyCredential<?, ?> credential = PublicKeyCredential.parseRegistrationResponseJson(
                    objectMapper.writeValueAsString(request.getCredential()));

            RegistrationResult result = relyingParty.finishRegistration(FinishRegistrationOptions.builder()
                    .request(creationOptions)
                    .response((PublicKeyCredential<com.yubico.webauthn.data.AuthenticatorAttestationResponse,
                            com.yubico.webauthn.data.ClientRegistrationExtensionOutputs>) credential)
                    .build());

            byte[] credentialId = result.getKeyId().getId().getBytes();
            if (passkeyCredentialRepository.findPasskeyCredentialByCredentialId(credentialId).isPresent()) {
                throw new PasskeyException("This passkey is already registered.");
            }

            PasskeyCredential entity = new PasskeyCredential(user, credentialId,
                    result.getPublicKeyCose().getBytes(), result.getSignatureCount());
            entity.setTransports(describeTransports(credential));
            entity.setBackupEligible(result.isBackupEligible());
            entity.setBackupState(result.isBackedUp());
            entity.setAaguid(result.getAaguid().getHex());
            passkeyCredentialRepository.save(entity);
        } catch (RegistrationFailedException e) {
            throw new PasskeyException("Passkey registration could not be verified: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new PasskeyException("The passkey response could not be parsed.", e);
        }
    }

    /**
     * Starts a passkey sign-in for the given account.
     *
     * @param request body carrying the account email address.
     * @return the ceremony id and the options to hand to the browser.
     */
    public PasskeyOptionsResponse startLogin(PasskeyLoginBeginRequest request) {
        String emailAddress = request == null ? null : request.getEmailAddress();
        if (emailAddress == null || emailAddress.isBlank()) {
            throw new PasskeyException("An email address is required to start passkey login.");
        }

        User user = userService.findByUserEmailAddress(emailAddress);
        if (user == null) {
            throw new PasskeyException("No account found for this email address.");
        }

        AssertionRequest assertionRequest = relyingParty.startAssertion(StartAssertionOptions.builder()
                .username(user.getEmailAddress())
                .build());

        String optionsJson;
        try {
            optionsJson = assertionRequest.toJson();
        } catch (JsonProcessingException exception) {
            throw new PasskeyException("Could not serialise the assertion options.", exception);
        }
        String ceremonyId = ceremonyStore.create(PasskeyCeremonyStore.CeremonyType.ASSERTION,
                user.getEmailAddress(), optionsJson);
        return new PasskeyOptionsResponse(ceremonyId, toPublicKeyNode(optionsJson));
    }

    /**
     * Completes passkey sign-in and issues the same JWT payload as password login.
     *
     * @param request the browser response plus the ceremony id from startLogin.
     * @return the JWT and the authenticated user.
     */
    @Transactional
    public LoginResponse finishLogin(PasskeyFinishRequest request) {
        PasskeyCeremonyStore.PendingCeremony ceremony = consume(request, PasskeyCeremonyStore.CeremonyType.ASSERTION);

        try {
            User ceremonyUser = userService.findByUserEmailAddress(ceremony.getUsername());
            if (ceremonyUser == null) {
                throw new PasskeyException("The credential no longer belongs to an account.");
            }

            // The serialised request carries the challenge and the allow-list, but not the
            // user handle, so bind it back to the account that started the ceremony.
            AssertionRequest storedRequest = AssertionRequest.fromJson(ceremony.getOptions());
            AssertionRequest assertionRequest = AssertionRequest.builder()
                    .publicKeyCredentialRequestOptions(storedRequest.getPublicKeyCredentialRequestOptions())
                    .username(storedRequest.getUsername())
                    .userHandle(DatabaseCredentialRepository.userHandleOf(ceremonyUser))
                    .build();
            PublicKeyCredential<?, ?> credential = PublicKeyCredential.parseAssertionResponseJson(
                    objectMapper.writeValueAsString(request.getCredential()));

            AssertionResult result = relyingParty.finishAssertion(FinishAssertionOptions.builder()
                    .request(assertionRequest)
                    .response((PublicKeyCredential<com.yubico.webauthn.data.AuthenticatorAssertionResponse,
                            com.yubico.webauthn.data.ClientAssertionExtensionOutputs>) credential)
                    .build());

            if (!result.isSuccess()) {
                throw new PasskeyException("Passkey assertion was not accepted.");
            }

            User user = userService.findByUserEmailAddress(result.getUsername());
            if (user == null) {
                throw new PasskeyException("The credential no longer belongs to an account.");
            }

            PasskeyCredential stored = passkeyCredentialRepository
                    .findPasskeyCredentialByCredentialId(result.getCredential().getCredentialId().getBytes())
                    .orElseThrow(() -> new PasskeyException("The credential is not registered."));
            stored.setSignatureCount(result.getSignatureCount());
            stored.setBackupEligible(result.isBackupEligible());
            stored.setBackupState(result.isBackedUp());
            passkeyCredentialRepository.save(stored);

            String jwt = jwtUtils.generateJwtToken(new MyUserDetails(user));
            return new LoginResponse(jwt, user);
        } catch (AssertionFailedException e) {
            throw new PasskeyException("Passkey sign-in could not be verified: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new PasskeyException("The passkey response could not be parsed.", e);
        }
    }

    private PasskeyCeremonyStore.PendingCeremony consume(PasskeyFinishRequest request,
                                                         PasskeyCeremonyStore.CeremonyType type) {
        if (request == null || request.getCeremonyId() == null || request.getCredential() == null) {
            throw new PasskeyException("A ceremony id and a credential are required.");
        }
        Optional<PasskeyCeremonyStore.PendingCeremony> ceremony = ceremonyStore.consume(request.getCeremonyId(), type);
        return ceremony.orElseThrow(
                () -> new PasskeyException("This passkey ceremony is unknown or has expired. Start again."));
    }

    private JsonNode toPublicKeyNode(String optionsJson) {
        try {
            JsonNode node = objectMapper.readTree(optionsJson);
            JsonNode publicKey = node.get("publicKey");
            if (publicKey == null) {
                publicKey = node.get("publicKeyCredentialRequestOptions");
            }
            return publicKey != null ? publicKey : node;
        } catch (IOException e) {
            throw new PasskeyException("The generated options could not be serialized.", e);
        }
    }

    private String describeTransports(PublicKeyCredential<?, ?> credential) {
        if (!(credential.getResponse() instanceof AuthenticatorAttestationResponse)) {
            return null;
        }
        Set<AuthenticatorTransport> transports =
                ((AuthenticatorAttestationResponse) credential.getResponse()).getTransports();
        if (transports == null || transports.isEmpty()) {
            return null;
        }
        return transports.stream()
                .map(AuthenticatorTransport::getId)
                .collect(Collectors.joining(","));
    }
}
