package com.example.babyinsightbackend.service;

import com.example.babyinsightbackend.models.PasskeyCredential;
import com.example.babyinsightbackend.models.User;
import com.example.babyinsightbackend.repository.PasskeyCredentialRepository;
import com.example.babyinsightbackend.repository.UserRepository;
import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.RegisteredCredential;
import com.yubico.webauthn.data.AuthenticatorTransport;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.PublicKeyCredentialDescriptor;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Adapts the passkey table to the Yubico {@link CredentialRepository} interface.
 *
 * The user handle is the database id of the user rendered as UTF-8 bytes. It is stable
 * for the lifetime of the account and leaks no personal data, which is what WebAuthn
 * asks of a user handle.
 */
@Service
public class DatabaseCredentialRepository implements CredentialRepository {

    private final PasskeyCredentialRepository passkeyCredentialRepository;
    private final UserRepository userRepository;

    public DatabaseCredentialRepository(PasskeyCredentialRepository passkeyCredentialRepository,
                                        UserRepository userRepository) {
        this.passkeyCredentialRepository = passkeyCredentialRepository;
        this.userRepository = userRepository;
    }

    /**
     * Renders the WebAuthn user handle for a user.
     *
     * @param user the user.
     * @return the user handle bytes.
     */
    public static ByteArray userHandleOf(User user) {
        return new ByteArray(String.valueOf(user.getId()).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Set<PublicKeyCredentialDescriptor> getCredentialIdsForUsername(String username) {
        User user = userRepository.findUserByEmailAddress(username);
        if (user == null) {
            return Collections.emptySet();
        }
        Set<PublicKeyCredentialDescriptor> descriptors = new HashSet<>();
        for (PasskeyCredential credential : passkeyCredentialRepository.findAllByUser(user)) {
            descriptors.add(PublicKeyCredentialDescriptor.builder()
                    .id(new ByteArray(credential.getCredentialId()))
                    .transports(parseTransports(credential.getTransports()))
                    .build());
        }
        return descriptors;
    }

    @Override
    public Optional<ByteArray> getUserHandleForUsername(String username) {
        User user = userRepository.findUserByEmailAddress(username);
        return user == null ? Optional.empty() : Optional.of(userHandleOf(user));
    }

    @Override
    public Optional<String> getUsernameForUserHandle(ByteArray userHandle) {
        Long userId;
        try {
            userId = Long.valueOf(new String(userHandle.getBytes(), StandardCharsets.UTF_8));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        return userRepository.findById(userId).map(User::getEmailAddress);
    }

    @Override
    public Optional<RegisteredCredential> lookup(ByteArray credentialId, ByteArray userHandle) {
        // An empty user handle means "look up by credential id alone" — that is what the
        // library passes for a username-less (discoverable) assertion.
        return passkeyCredentialRepository.findPasskeyCredentialByCredentialId(credentialId.getBytes())
                .filter(credential -> userHandle.isEmpty()
                        || userHandleOf(credential.getUser()).equals(userHandle))
                .map(this::toRegisteredCredential);
    }

    @Override
    public Set<RegisteredCredential> lookupAll(ByteArray credentialId) {
        return passkeyCredentialRepository.findPasskeyCredentialByCredentialId(credentialId.getBytes())
                .map(credential -> Collections.singleton(toRegisteredCredential(credential)))
                .orElseGet(Collections::emptySet);
    }

    private RegisteredCredential toRegisteredCredential(PasskeyCredential credential) {
        return RegisteredCredential.builder()
                .credentialId(new ByteArray(credential.getCredentialId()))
                .userHandle(userHandleOf(credential.getUser()))
                .publicKeyCose(new ByteArray(credential.getPublicKey()))
                .signatureCount(credential.getSignatureCount())
                .build();
    }

    private Set<AuthenticatorTransport> parseTransports(String transports) {
        Set<AuthenticatorTransport> result = new HashSet<>();
        if (transports == null || transports.isBlank()) {
            return result;
        }
        for (String transport : transports.split(",")) {
            String trimmed = transport.trim();
            if (!trimmed.isEmpty()) {
                try {
                    result.add(AuthenticatorTransport.of(trimmed));
                } catch (IllegalArgumentException ignored) {
                    // Unknown transport identifiers are forward compatible; skip them.
                }
            }
        }
        return result;
    }
}
