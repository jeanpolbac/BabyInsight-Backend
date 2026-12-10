package com.example.babyinsightbackend.controller;

import com.example.babyinsightbackend.models.Child;
import com.example.babyinsightbackend.models.User;
import com.example.babyinsightbackend.models.Vaccine;
import com.example.babyinsightbackend.repository.ChildRepository;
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

    private final ChildRepository childRepository;

    @Autowired
    public VaccineController(VaccineService vaccineService, UserService userService, ChildRepository childRepository) {
        this.vaccineService = vaccineService;
        this.userService = userService;
        this.childRepository = childRepository;
    }

    // Endpoint to add a new vaccine
    @PostMapping
    public ResponseEntity<?> addVaccine(@RequestBody Vaccine vaccine) {
        Long callerId = currentUserId();
        Long childId = vaccine.getChild() == null ? null : vaccine.getChild().getId();

        // The child in the body has to belong to the logged-in parent, otherwise the
        // vaccine would land in somebody else's child.
        if (callerId == null || childId == null || childRepository.findByIdAndUserId(childId, callerId) == null) {
            return new ResponseEntity<>("Child not found with ID: " + childId, HttpStatus.NOT_FOUND);
        }

        return new ResponseEntity<>(vaccineService.addVaccine(vaccine, vaccine.getChild()), HttpStatus.OK);
    }


    // Endpoint to retrieve all vaccines
    @GetMapping("/api/vaccines")
    public List<Vaccine> getAllVaccines() {
        return vaccineService.getAllVaccines();
    }

    // Endpoint to retrieve a vaccine by ID
    @GetMapping("/{vaccineId}")
    public ResponseEntity<Vaccine> getVaccineById(@PathVariable Long vaccineId) {
        return findCallersVaccine(vaccineId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // Endpoint to update a vaccine
    @PutMapping("/{vaccineId}")
    public ResponseEntity<Vaccine> updateVaccine(@PathVariable Long vaccineId, @RequestBody Vaccine updatedVaccine) {
        Optional<Vaccine> owned = findCallersVaccine(vaccineId);

        if (!owned.isPresent()) {
            return ResponseEntity.notFound().build();
        }

        // Update the stored record in place: the child it hangs off is never taken from
        // the body, so a vaccine cannot be moved to another parent's child.
        Vaccine stored = owned.get();
        if (updatedVaccine.getName() != null) {
            stored.setName(updatedVaccine.getName());
        }
        if (updatedVaccine.getRecommendedAge() != 0) {
            stored.setRecommendedAge(String.valueOf(updatedVaccine.getRecommendedAge()));
        }
        if (updatedVaccine.getDateAdministered() != null) {
            stored.setDateAdministered(updatedVaccine.getDateAdministered());
        }

        return ResponseEntity.ok(vaccineService.updateVaccine(vaccineId, stored));
    }

    // Endpoint to delete a vaccine
    @DeleteMapping("/{vaccineId}")
    public ResponseEntity<?> deleteVaccine(@PathVariable Long vaccineId) {
        if (!findCallersVaccine(vaccineId).isPresent()) {
            return ResponseEntity.notFound().build();
        }

        vaccineService.deleteVaccine(vaccineId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Resolves the logged-in parent's ID.
     *
     * @return The caller's ID, or null when the caller cannot be identified.
     */
    private Long currentUserId() {
        try {
            User caller = userService.getCurrentLoggedInUser();
            return caller == null ? null : caller.getId();
        } catch (Exception e) {
            logger.warning("Could not resolve the logged in user: " + e.getMessage());
            return null;
        }
    }

    /**
     * Looks up a vaccine by ID and only returns it when the vaccine's child belongs to the caller.
     *
     * @param vaccineId The ID of the vaccine.
     * @return The vaccine when the caller owns its child, otherwise an empty Optional.
     */
    private Optional<Vaccine> findCallersVaccine(Long vaccineId) {
        Long callerId = currentUserId();

        if (callerId == null) {
            return Optional.empty();
        }

        Optional<Vaccine> vaccine = vaccineService.getVaccineById(vaccineId);

        if (!vaccine.isPresent()) {
            return Optional.empty();
        }

        Child child = vaccine.get().getChild();

        if (child == null || child.getId() == null) {
            return Optional.empty();
        }

        if (childRepository.findByIdAndUserId(child.getId(), callerId) == null) {
            return Optional.empty();
        }

        return vaccine;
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
