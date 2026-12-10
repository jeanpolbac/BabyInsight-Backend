package com.example.babyinsightbackend.models;

import com.fasterxml.jackson.annotation.JsonBackReference;

import javax.persistence.*;
import java.time.Instant;

/**
 * Represents a WebAuthn (passkey) credential registered to a user.
 *
 * A user may register several passkeys, one per device. The credential ID and the
 * COSE-encoded public key are what the server keeps; the private key never leaves
 * the authenticator.
 */
@Entity
@Table(name = "passkey_credentials", uniqueConstraints = @UniqueConstraint(
        name = "uk_passkey_credentials_credential_id", columnNames = "credential_id"))
public class PasskeyCredential {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * The user that owns this passkey.
     */
    @JsonBackReference
    @ManyToOne(optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /**
     * The raw credential ID handed out by the authenticator.
     */
    @Column(name = "credential_id", nullable = false, length = 1024)
    private byte[] credentialId;

    /**
     * The credential public key in COSE_Key format (RFC 8152).
     */
    @Column(name = "public_key", nullable = false, length = 2048)
    private byte[] publicKey;

    /**
     * The last signature counter seen from this authenticator.
     */
    @Column(name = "signature_count", nullable = false)
    private long signatureCount;

    /**
     * Comma separated transports reported at registration, e.g. "internal,hybrid".
     */
    @Column(name = "transports", length = 255)
    private String transports;

    /**
     * Whether this credential can be backed up (synced passkey) as reported by the authenticator.
     */
    @Column(name = "backup_eligible")
    private Boolean backupEligible;

    /**
     * Whether this credential is currently backed up.
     */
    @Column(name = "backup_state")
    private Boolean backupState;

    /**
     * AAGUID of the authenticator that created this credential.
     */
    @Column(name = "aaguid", length = 36)
    private String aaguid;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public PasskeyCredential() {
    }

    public PasskeyCredential(User user, byte[] credentialId, byte[] publicKey, long signatureCount) {
        this.user = user;
        this.credentialId = credentialId;
        this.publicKey = publicKey;
        this.signatureCount = signatureCount;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public byte[] getCredentialId() {
        return credentialId;
    }

    public void setCredentialId(byte[] credentialId) {
        this.credentialId = credentialId;
    }

    public byte[] getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(byte[] publicKey) {
        this.publicKey = publicKey;
    }

    public long getSignatureCount() {
        return signatureCount;
    }

    public void setSignatureCount(long signatureCount) {
        this.signatureCount = signatureCount;
    }

    public String getTransports() {
        return transports;
    }

    public void setTransports(String transports) {
        this.transports = transports;
    }

    public Boolean getBackupEligible() {
        return backupEligible;
    }

    public void setBackupEligible(Boolean backupEligible) {
        this.backupEligible = backupEligible;
    }

    public Boolean getBackupState() {
        return backupState;
    }

    public void setBackupState(Boolean backupState) {
        this.backupState = backupState;
    }

    public String getAaguid() {
        return aaguid;
    }

    public void setAaguid(String aaguid) {
        this.aaguid = aaguid;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
