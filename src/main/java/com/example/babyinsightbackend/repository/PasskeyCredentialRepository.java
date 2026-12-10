package com.example.babyinsightbackend.repository;

import com.example.babyinsightbackend.models.PasskeyCredential;
import com.example.babyinsightbackend.models.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository for passkey credentials registered by users.
 */
@Repository
public interface PasskeyCredentialRepository extends JpaRepository<PasskeyCredential, Long> {

    /**
     * Finds a single passkey by its raw credential ID.
     *
     * @param credentialId the raw credential ID.
     * @return the matching credential, if any.
     */
    Optional<PasskeyCredential> findPasskeyCredentialByCredentialId(byte[] credentialId);

    /**
     * Lists every passkey registered by a user.
     *
     * @param user the owning user.
     * @return the passkeys of that user.
     */
    List<PasskeyCredential> findAllByUser(User user);
}
