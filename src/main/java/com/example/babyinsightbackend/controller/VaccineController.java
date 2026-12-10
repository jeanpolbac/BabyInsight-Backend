package com.example.babyinsightbackend.controller;

import com.example.babyinsightbackend.models.Child;
import com.example.babyinsightbackend.models.User;
import com.example.babyinsightbackend.models.Vaccine;
import com.example.babyinsightbackend.service.UserService;
import com.example.babyinsightbackend.service.VaccineService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;

@RestController
@RequestMapping("/api/vaccines")
public class VaccineController {

    private static final Logger logger = Logger.getLogger(VaccineController.class.getName());

    private final VaccineService vaccineService;

    private final UserService userService;

    @Autowired
    public VaccineController(VaccineService vaccineService, UserService userService) {
        this.vaccineService = vaccineService;
        this.userService = userService;
    }

    // Endpoint to add a new vaccine
    @PostMapping
    public Vaccine addVaccine(@RequestBody Vaccine vaccine) {
        Child child = vaccine.getChild();
        return vaccineService.addVaccine(vaccine, child);
    }


    // Endpoint to retrieve all vaccines
    @GetMapping("/api/vaccines")
    public List<Vaccine> getAllVaccines() {
        return vaccineService.getAllVaccines();
    }

    // Endpoint to retrieve a vaccine by ID
    @GetMapping("/{vaccineId}")
    public Optional<Vaccine> getVaccineById(@PathVariable Long vaccineId) {
        return vaccineService.getVaccineById(vaccineId);
    }

    // Endpoint to update a vaccine
    @PutMapping("/{vaccineId}")
    public Vaccine updateVaccine(@PathVariable Long vaccineId, @RequestBody Vaccine updatedVaccine) {
        return vaccineService.updateVaccine(vaccineId, updatedVaccine);
    }

    // Endpoint to delete a vaccine
    @DeleteMapping("/{vaccineId}")
    public void deleteVaccine(@PathVariable Long vaccineId) {
        vaccineService.deleteVaccine(vaccineId);
    }

    /**
     * Tells whether the authenticated caller is the parent in the path.
     * A caller we cannot identify is treated as someone else's request.
     *
     * @param userId The parent ID taken from the path.
     * @return true only when the logged-in user's ID equals the path ID.
     */
    private boolean isCaller(Long userId) {
        try {
            User caller = userService.getCurrentLoggedInUser();
            return caller != null && caller.getId() != null && caller.getId().equals(userId);
        } catch (Exception e) {
            logger.warning("Could not resolve the logged in user: " + e.getMessage());
            return false;
        }
    }

    // Endpoint to retrieve vaccines for a specific child of a parent
    @GetMapping("/users/{userId}/children/{childId}/vaccines/administered/")
    public ResponseEntity<?> getChildVaccines(@PathVariable Long userId, @PathVariable Long childId) {
        if (!isCaller(userId)) {
            return new ResponseEntity<>("Child not found with ID: " + childId, HttpStatus.NOT_FOUND);
        }
        return new ResponseEntity<>(vaccineService.getChildVaccines(userId, childId), HttpStatus.OK);
    }

    // Endpoint to retrieve remaining vaccines for a specific child of a parent
    @GetMapping("/users/{userId}/children/{childId}/vaccines/remaining/")
    public ResponseEntity<?> getRemainingChildVaccines(@PathVariable Long userId, @PathVariable Long childId) {
        if (!isCaller(userId)) {
            return new ResponseEntity<>("Child not found with ID: " + childId, HttpStatus.NOT_FOUND);
        }
        return new ResponseEntity<>(vaccineService.getRemainingChildVaccines(userId, childId), HttpStatus.OK);
    }

    // Endpoint to retrieve a specific vaccine for a child of a parent
    @GetMapping("/users/{userId}/children/{childId}/vaccines/{vaccineId}")
    public ResponseEntity<Vaccine> getChildVaccine(@PathVariable Long userId, @PathVariable Long childId, @PathVariable Long vaccineId) {
        if (!isCaller(userId)) {
            return ResponseEntity.notFound().build();
        }
        Optional<Vaccine> vaccine = vaccineService.getChildVaccine(userId, childId, vaccineId);
        return vaccine.map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    // Endpoint to retrieve overdue vaccines for a specific child of a parent
    @GetMapping("/users/{userId}/children/{childId}/vaccines/overdue/")
    public ResponseEntity<?> getOverdueChildVaccines(@PathVariable Long userId, @PathVariable Long childId) {
        if (!isCaller(userId)) {
            return new ResponseEntity<>("Child not found with ID: " + childId, HttpStatus.NOT_FOUND);
        }
        return new ResponseEntity<>(vaccineService.getOverdueChildVaccines(userId, childId), HttpStatus.OK);
    }
}
