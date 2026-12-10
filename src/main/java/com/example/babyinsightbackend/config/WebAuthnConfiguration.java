package com.example.babyinsightbackend.config;

import com.example.babyinsightbackend.service.DatabaseCredentialRepository;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.data.RelyingPartyIdentity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Collections;

/**
 * Wires the Yubico {@link RelyingParty} used for WebAuthn ceremonies.
 *
 * The relying party ID must be a registrable domain suffix of the origin the browser
 * runs on. For local development the defaults ("localhost" / "http://localhost:4200",
 * the Angular dev server) are valid because WebAuthn treats http://localhost as a
 * secure context; every real deployment must override both values with its own HTTPS
 * origin through the WEBAUTHN_RP_ID / WEBAUTHN_RP_NAME / WEBAUTHN_ORIGIN env vars.
 */
@Configuration
public class WebAuthnConfiguration {

    @Value("${webauthn.rp-id:localhost}")
    private String rpId;

    @Value("${webauthn.rp-name:BabyInsight}")
    private String rpName;

    @Value("${webauthn.origin:http://localhost:4200}")
    private String origin;

    @Bean
    public RelyingParty relyingParty(DatabaseCredentialRepository credentialRepository) {
        RelyingPartyIdentity identity = RelyingPartyIdentity.builder()
                .id(rpId)
                .name(rpName)
                .build();

        return RelyingParty.builder()
                .identity(identity)
                .credentialRepository(credentialRepository)
                .origins(Collections.singleton(origin))
                // Signature counter regressions are rejected (library default), and a
                // non-increasing counter is persisted so a cloned authenticator surfaces.
                .validateSignatureCounter(true)
                .build();
    }
}
