package com.example.babyinsightbackend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Security tests for the vaccine endpoints that carry no {userId} in the path.
 *
 * These are the routes left over after the child-scoped vaccine routes were gated:
 * the vaccine is created, read, rewritten or deleted through its own id or through
 * the child in the request body, so the owner has to be resolved from the record.
 * A parent must never reach a vaccine that hangs off another parent's child.
 */
@SpringBootTest(properties = "jwt-secret=testkey0testkey0testkey0testkey0testkey0testkey0")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class VaccineOwnershipTest {

    private static final String PARENT_A = "vaccine.owner.a@babyinsight.test";
    private static final String PARENT_B = "vaccine.owner.b@babyinsight.test";
    private static final String PASSWORD = "password123";

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String tokenA;
    private String tokenB;
    private long userA;
    private long userB;
    private long childOfA;
    private long vaccineOfA;

    private void register(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/users/register/")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailAddress\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andReturn();
        assertEquals(201, result.getResponse().getStatus(),
                "registration should succeed for " + email + " body=" + result.getResponse().getContentAsString());
    }

    private JsonNode login(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/users/login/")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailAddress\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andReturn();
        assertEquals(200, result.getResponse().getStatus(),
                "login should succeed for " + email + " body=" + result.getResponse().getContentAsString());
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private int status(String method, String path, String token, String body) throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder;
        switch (method) {
            case "GET":
                builder = get(path);
                break;
            case "POST":
                builder = post(path);
                break;
            case "PUT":
                builder = put(path);
                break;
            case "DELETE":
                builder = delete(path);
                break;
            default:
                throw new IllegalArgumentException("unsupported method " + method);
        }
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(builder).andReturn().getResponse().getStatus();
    }

    private String childVaccinesPath() {
        return "/api/vaccines/users/" + userA + "/children/" + childOfA + "/vaccines/";
    }

    private String administeredList(String token) throws Exception {
        MvcResult result = mockMvc.perform(get(childVaccinesPath() + "administered/")
                .header("Authorization", "Bearer " + token)).andReturn();
        assertEquals(200, result.getResponse().getStatus(),
                "the administered list should be readable, body=" + result.getResponse().getContentAsString());
        return result.getResponse().getContentAsString();
    }

    private String newVaccineBody(long childId, String name) {
        return "{\"name\":\"" + name + "\",\"recommendedAge\":12,\"dateAdministered\":\"2024-03-01\","
                + "\"child\":{\"id\":" + childId + "}}";
    }

    @BeforeAll
    void twoParentsWithOneChildEach() throws Exception {
        register(PARENT_A);
        register(PARENT_B);

        JsonNode a = login(PARENT_A);
        JsonNode b = login(PARENT_B);

        tokenA = a.get("jwt").asText();
        tokenB = b.get("jwt").asText();
        userA = a.get("user").get("id").asLong();
        userB = b.get("user").get("id").asLong();

        assertTrue(userA > 0 && userB > 0, "both parents should have an id");
        assertTrue(userA != userB, "the two parents must be different users");

        MvcResult created = mockMvc.perform(post("/api/users/" + userA + "/children/")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Baby A\",\"dateOfBirth\":\"2021-05-01\"}"))
                .andReturn();
        assertEquals(200, created.getResponse().getStatus(),
                "A should create a child, body=" + created.getResponse().getContentAsString());

        JsonNode child = objectMapper.readTree(created.getResponse().getContentAsString());
        assertNotNull(child.get("id"), "created child should carry an id");
        childOfA = child.get("id").asLong();
    }

    @Test
    @Order(1)
    void ownerCreatesAndReadsOwnVaccine() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/vaccines")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(newVaccineBody(childOfA, "MMR - 1st dose")))
                .andReturn();
        assertEquals(200, created.getResponse().getStatus(),
                "A should create a vaccine for its own child, body=" + created.getResponse().getContentAsString());

        JsonNode vaccine = objectMapper.readTree(created.getResponse().getContentAsString());
        assertNotNull(vaccine.get("vaccineId"), "created vaccine should carry an id");
        vaccineOfA = vaccine.get("vaccineId").asLong();

        MvcResult read = mockMvc.perform(get("/api/vaccines/" + vaccineOfA)
                .header("Authorization", "Bearer " + tokenA)).andReturn();
        assertEquals(200, read.getResponse().getStatus(), "A should read its own vaccine");

        assertTrue(administeredList(tokenA).contains("MMR - 1st dose"),
                "A's administered list should contain the vaccine");

        assertEquals(200, status("GET", childVaccinesPath() + vaccineOfA, tokenA, null),
                "A should read the vaccine through the child-scoped route");
    }

    @Test
    @Order(2)
    void foreignParentCannotReadRewriteOrDelete() throws Exception {
        MvcResult asA = mockMvc.perform(get("/api/vaccines/" + vaccineOfA)
                .header("Authorization", "Bearer " + tokenA)).andReturn();
        assertEquals(200, asA.getResponse().getStatus(), "A's vaccine should exist before B's attempts");
        String before = asA.getResponse().getContentAsString();

        assertEquals(404, status("GET", "/api/vaccines/" + vaccineOfA, tokenB, null),
                "B must not read A's vaccine");

        assertEquals(404, status("PUT", "/api/vaccines/" + vaccineOfA, tokenB,
                        newVaccineBody(childOfA, "REVIEWER INJECTED")),
                "B must not rewrite A's vaccine");

        assertEquals(404, status("DELETE", "/api/vaccines/" + vaccineOfA, tokenB, null),
                "B must not delete A's vaccine");

        MvcResult after = mockMvc.perform(get("/api/vaccines/" + vaccineOfA)
                .header("Authorization", "Bearer " + tokenA)).andReturn();
        assertEquals(200, after.getResponse().getStatus(), "A's vaccine must survive B's attempts");
        assertEquals(before, after.getResponse().getContentAsString(),
                "A's vaccine must be byte-identical after B's attempts");
        assertFalse(after.getResponse().getContentAsString().contains("REVIEWER INJECTED"),
                "B's payload must not have been written");
    }

    @Test
    @Order(3)
    void foreignParentCannotCreateInsideAnotherChild() throws Exception {
        String before = administeredList(tokenA);

        assertEquals(404, status("POST", "/api/vaccines", tokenB,
                        newVaccineBody(childOfA, "REVIEWER INJECTED")),
                "B must not create a vaccine inside A's child");

        String after = administeredList(tokenA);
        assertEquals(before, after, "A's administered list must be unchanged after B's attempt");
        assertFalse(after.contains("REVIEWER INJECTED"), "B's vaccine must not exist in A's child");
    }

    @Test
    @Order(4)
    void ownerUpdatesAndDeletesOwnVaccine() throws Exception {
        assertEquals(200, status("PUT", "/api/vaccines/" + vaccineOfA, tokenA,
                        newVaccineBody(childOfA, "MMR - 1st dose (done)")),
                "A should update its own vaccine");

        MvcResult updated = mockMvc.perform(get("/api/vaccines/" + vaccineOfA)
                .header("Authorization", "Bearer " + tokenA)).andReturn();
        assertEquals(200, updated.getResponse().getStatus(), "the updated vaccine should still be readable");
        JsonNode vaccine = objectMapper.readTree(updated.getResponse().getContentAsString());
        assertEquals("MMR - 1st dose (done)", vaccine.get("name").asText(), "the new name should be persisted");

        MvcResult scoped = mockMvc.perform(get(childVaccinesPath() + vaccineOfA)
                .header("Authorization", "Bearer " + tokenA)).andReturn();
        assertEquals(200, scoped.getResponse().getStatus(),
                "the vaccine must still be readable through A's child, body=" + scoped.getResponse().getContentAsString());
        JsonNode scopedVaccine = objectMapper.readTree(scoped.getResponse().getContentAsString());
        assertEquals("MMR - 1st dose (done)", scopedVaccine.get("name").asText(),
                "the update should be visible through the child-scoped route as well");

        assertEquals(204, status("DELETE", "/api/vaccines/" + vaccineOfA, tokenA, null),
                "A should delete its own vaccine");

        assertEquals(404, status("GET", "/api/vaccines/" + vaccineOfA, tokenA, null),
                "the deleted vaccine must be gone");
        assertEquals(404, status("GET", childVaccinesPath() + vaccineOfA, tokenA, null),
                "the deleted vaccine must be gone from the child-scoped route too");
    }

    @Test
    @Order(5)
    void noTokenIsRefusedEverywhere() throws Exception {
        int[] codes = {
                status("GET", "/api/vaccines/" + vaccineOfA, null, null),
                status("PUT", "/api/vaccines/" + vaccineOfA, null, newVaccineBody(childOfA, "x")),
                status("DELETE", "/api/vaccines/" + vaccineOfA, null, null),
                status("POST", "/api/vaccines", null, newVaccineBody(childOfA, "x")),
                status("GET", childVaccinesPath() + vaccineOfA, null, null)
        };
        for (int code : codes) {
            assertTrue(code == 401 || code == 403, "an anonymous request must be refused, got " + code);
        }
    }
}
