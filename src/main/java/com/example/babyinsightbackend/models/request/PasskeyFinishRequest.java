package com.example.babyinsightbackend.models.request;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Body of POST /auth/passkey/register/finish and POST /auth/passkey/login/finish.
 *
 * The credential is passed through untouched: it is the JSON produced by
 * navigator.credentials.create() / .get() on the client.
 */
public class PasskeyFinishRequest {

    private String ceremonyId;

    private JsonNode credential;

    public String getCeremonyId() {
        return ceremonyId;
    }

    public void setCeremonyId(String ceremonyId) {
        this.ceremonyId = ceremonyId;
    }

    public JsonNode getCredential() {
        return credential;
    }

    public void setCredential(JsonNode credential) {
        this.credential = credential;
    }
}
