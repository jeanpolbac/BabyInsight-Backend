package com.example.babyinsightbackend.controller;

import com.example.babyinsightbackend.exception.InformationExistException;
import com.example.babyinsightbackend.exception.InformationNotFoundException;
import com.example.babyinsightbackend.models.Child;
import com.example.babyinsightbackend.models.User;
import com.example.babyinsightbackend.service.ChildService;
import com.example.babyinsightbackend.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;


/**
 * Controller class for managing Child entities.
 *
 * Every mapping here is scoped to the parent in the path. The caller must be
 * that parent; anything else is answered with 404 so foreign ids are not
 * confirmed to exist.
 */
@RestController
@RequestMapping("/api/users/{userId}")
public class ChildController {

    HashMap<String, Object> message = new HashMap<>();

    private static final Logger logger = Logger.getLogger(ChildController.class.getName());

    @Autowired
    private ChildService childService;

    @Autowired
    private UserService userService;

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

    /**
     * Create a new child for a specific parent.
     *
     * @param userId The ID of the parent.
     * @param child The child details to be added.
     * @return The added child.
     */
    @PostMapping("/children/")
    public ResponseEntity<?> createChild(@PathVariable Long userId, @RequestBody Child child) {
        if (!isCaller(userId)) {
            return new ResponseEntity<>("User not found with ID: " + userId, HttpStatus.NOT_FOUND);
        }
        return new ResponseEntity<>(childService.addChild(userId, child), HttpStatus.OK);
    }

    /**
     * Retrieve all children for a specific parent.
     *
     * @param userId The ID of the parent.
     * @return A list of children.
     *  @throws InformationExistException if the User entity is not found.
     *  @throws Exception for any other unexpected errors.
     */
    @GetMapping("/children/")
    public ResponseEntity<?> getAllChildrenByParent(@PathVariable Long userId) {
        if (!isCaller(userId)) {
            return new ResponseEntity<>("No children found for the given user ID: " + userId, HttpStatus.NOT_FOUND);
        }
        try {
            List<Child> children = childService.getAllChildrenByParentId(userId);
            if (children.isEmpty()) {
                return new ResponseEntity<>("No children found for the given user ID: " + userId, HttpStatus.NOT_FOUND);
            }
            return new ResponseEntity<>(children, HttpStatus.OK);
        } catch (InformationExistException e) {
            return new ResponseEntity<>("User not found with ID: " + userId, HttpStatus.NOT_FOUND);
        } catch (Exception e) {
        return new ResponseEntity<>("An unexpected error occurred: " + e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Retrieve a specific child for a specific parent.
     *
     * @param userId  The ID of the parent.
     * @param childId The ID of the child.
     * @return The child details.
     */
    @GetMapping("/children/{childId}/")
    public ResponseEntity<Child> getChildByParent(@PathVariable Long userId, @PathVariable Long childId) {
        if (!isCaller(userId)) {
            return ResponseEntity.notFound().build();
        }
        Optional<Child> child = childService.getChildById(childId, userId);
        return child.map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    /**
     * Update child details for a specific parent.
     *
     * @param userId  The ID of the parent.
     * @param childId The ID of the child.
     * @param child   The child details to be updated.
     * @return The updated child.
     */
    @PutMapping("/children/{childId}/")
    public ResponseEntity<?> updateChild(@PathVariable Long userId, @PathVariable Long childId, @RequestBody Child child) {
        if (!isCaller(userId)) {
            return new ResponseEntity<>("Child not found with ID: " + childId, HttpStatus.NOT_FOUND);
        }
        try {
            return ResponseEntity.ok(childService.updateChild(childId, userId, child));
        } catch (InformationNotFoundException e) {
            return new ResponseEntity<>("Child not found with ID: " + childId, HttpStatus.NOT_FOUND);
        }
    }

    /**
     * Delete a child for a specific parent.
     *
     * @param userId  The ID of the parent.
     * @param childId The ID of the child.
     * @return A response indicating success or failure.
     */
    @DeleteMapping("/children/{childId}/")
    public ResponseEntity<?> deleteChild(@PathVariable Long userId, @PathVariable Long childId) {
        if (!isCaller(userId)) {
            return new ResponseEntity<>("Child not found with ID: " + childId, HttpStatus.NOT_FOUND);
        }
        try {
            childService.deleteChild(childId, userId);
            return ResponseEntity.ok().build();
        } catch (InformationNotFoundException e) {
            return new ResponseEntity<>("Child not found with ID: " + childId, HttpStatus.NOT_FOUND);
        } catch (Exception e) {
            return new ResponseEntity<>("An unexpected error occurred: " + e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

}
