package com.example.babyinsightbackend.models.request;

/**
 * Body of POST /auth/passkey/login/begin.
 */
public class PasskeyLoginBeginRequest {

    private String emailAddress;

    public String getEmailAddress() {
        return emailAddress;
    }

    public void setEmailAddress(String emailAddress) {
        this.emailAddress = emailAddress;
    }
}
