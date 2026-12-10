package com.example.babyinsightbackend.models.response;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Body returned by the passkey "begin" endpoints.
 *
 * ceremonyId ties the browser response back to the server-side challenge;
 * publicKey is the options object the browser hands to navigator.credentials.
 */
public class PasskeyOptionsResponse {

    private String ceremonyId;

    private JsonNode publicKey;

    public PasskeyOptionsResponse(String ceremonyId, JsonNode publicKey) {
        this.ceremonyId = ceremonyId;
        this.publicKey = publicKey;
    }

    public String getCeremonyId() {
        return ceremonyId;
    }

    public void setCeremonyId(String ceremonyId) {
        this.ceremonyId = ceremonyId;
    }

    public JsonNode getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(JsonNode publicKey) {
        this.publicKey = publicKey;
    }
}
