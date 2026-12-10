package com.example.babyinsightbackend.passkey;

import com.example.babyinsightbackend.config.WebAuthnConfiguration;
import com.example.babyinsightbackend.service.DatabaseCredentialRepository;
import com.yubico.webauthn.RelyingParty;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Checks that the relying party is really built from the webauthn.* properties, so a
 * deployment can point the same code at its own domain without touching Java.
 */
class WebAuthnConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(PropertySourcesPlaceholderConfigurer.class)
            .withBean(DatabaseCredentialRepository.class, () -> mock(DatabaseCredentialRepository.class))
            .withUserConfiguration(WebAuthnConfiguration.class);

    @Test
    void devDefaultsPointAtLocalhost() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            RelyingParty relyingParty = context.getBean(RelyingParty.class);
            assertThat(relyingParty.getIdentity().getId()).isEqualTo("localhost");
            assertThat(relyingParty.getIdentity().getName()).isEqualTo("BabyInsight");
            assertThat(relyingParty.getOrigins()).containsExactly("http://localhost:4200");
        });
    }

    @Test
    void propertiesOverrideTheDefaults() {
        runner.withPropertyValues(
                "webauthn.rp-id=passkeys.example.test",
                "webauthn.rp-name=BabyInsight Prod",
                "webauthn.origin=https://passkeys.example.test")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    RelyingParty relyingParty = context.getBean(RelyingParty.class);
                    assertThat(relyingParty.getIdentity().getId()).isEqualTo("passkeys.example.test");
                    assertThat(relyingParty.getIdentity().getName()).isEqualTo("BabyInsight Prod");
                    assertThat(relyingParty.getOrigins()).containsExactly("https://passkeys.example.test");
                });
    }
}
