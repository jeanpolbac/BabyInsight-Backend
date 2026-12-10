package com.example.babyinsightbackend.controller;

import com.example.babyinsightbackend.models.request.PasskeyFinishRequest;
import com.example.babyinsightbackend.models.request.PasskeyLoginBeginRequest;
import com.example.babyinsightbackend.models.response.LoginResponse;
import com.example.babyinsightbackend.models.response.PasskeyOptionsResponse;
import com.example.babyinsightbackend.service.PasskeyException;
import com.example.babyinsightbackend.service.PasskeyService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

/**
 * Passkey (WebAuthn) endpoints. Additive to password login: password login is untouched.
 */
@RestController
@RequestMapping(path = "/auth/passkey/")
public class PasskeyController {

    private final PasskeyService passkeyService;

    public PasskeyController(PasskeyService passkeyService) {
        this.passkeyService = passkeyService;
    }

    /**
     * Starts registering a passkey for the logged-in user.
     *
     * @return the ceremony id plus the options for navigator.credentials.create().
     */
    @PostMapping(path = "register/begin")
    public ResponseEntity<PasskeyOptionsResponse> beginRegistration() {
        return ResponseEntity.ok(passkeyService.startRegistration());
    }

    /**
     * Completes passkey registration.
     *
     * @param request the browser response.
     * @return 200 with the ceremony id, or the failure response below.
     */
    @PostMapping(path = "register/finish")
    public ResponseEntity<Map<String, Object>> finishRegistration(@RequestBody PasskeyFinishRequest request) {
        passkeyService.finishRegistration(request);
        return ResponseEntity.ok(Collections.singletonMap("ceremonyId", request.getCeremonyId()));
    }

    /**
     * Starts a passkey sign-in for an account.
     *
     * @param request body carrying the account email address.
     * @return the ceremony id plus the options for navigator.credentials.get().
     */
    @PostMapping(path = "login/begin")
    public ResponseEntity<PasskeyOptionsResponse> beginLogin(@RequestBody PasskeyLoginBeginRequest request) {
        return ResponseEntity.ok(passkeyService.startLogin(request));
    }

    /**
     * Completes passkey sign-in and returns the same payload as password login.
     *
     * @param request the browser response.
     * @return {"jwt": "...", "user": {...}} on success.
     */
    @PostMapping(path = "login/finish")
    public ResponseEntity<LoginResponse> finishLogin(@RequestBody PasskeyFinishRequest request) {
        return ResponseEntity.ok(passkeyService.finishLogin(request));
    }

    @ExceptionHandler(PasskeyException.class)
    public ResponseEntity<Map<String, String>> handlePasskeyException(PasskeyException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Collections.singletonMap("message", exception.getMessage()));
    }
}
