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
 * Security tests for the child and child-scoped vaccine endpoints.
 *
 * The paths carry a {userId}; these tests prove that the user in the path is
 * ignored unless it matches the authenticated caller, so a parent can neither
 * read, rename, delete nor create children inside another parent's account.
 */
@SpringBootTest(properties = "jwt-secret=testkey0testkey0testkey0testkey0testkey0testkey0")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ChildOwnershipTest {

    private static final String PARENT_A = "parent.a@babyinsight.test";
    private static final String PARENT_B = "parent.b@babyinsight.test";
    private static final String PASSWORD = "password123";

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String tokenA;
    private String tokenB;
    private long userA;
    private long userB;
    private long childOfA;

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

    @BeforeAll
    void twoParentsWithOwnTokens() throws Exception {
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

    @Test
    @Order(1)
    void parentCreatesAndReadsOwnChild() throws Exception {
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

        assertEquals(200, status("GET", "/api/users/" + userA + "/children/" + childOfA + "/", tokenA, null),
                "A should read its own child");

        MvcResult list = mockMvc.perform(get("/api/users/" + userA + "/children/")
                        .header("Authorization", "Bearer " + tokenA))
                .andReturn();
        assertEquals(200, list.getResponse().getStatus(), "A should list its own children");
        assertTrue(list.getResponse().getContentAsString().contains("Baby A"),
                "A's list should contain A's child, body=" + list.getResponse().getContentAsString());
    }

    @Test
    @Order(2)
    void foreignParentCannotReadRenameOrDelete() throws Exception {
        String childPath = "/api/users/" + userA + "/children/" + childOfA + "/";

        assertEquals(404, status("GET", childPath, tokenB, null),
                "B must not read A's child");

        assertEquals(404, status("PUT", childPath, tokenB,
                        "{\"name\":\"HACKED\",\"dateOfBirth\":\"2021-05-01\"}"),
                "B must not rename A's child");

        assertEquals(404, status("DELETE", childPath, tokenB, null),
                "B must not delete A's child");

        MvcResult after = mockMvc.perform(get(childPath).header("Authorization", "Bearer " + tokenA))
                .andReturn();
        assertEquals(200, after.getResponse().getStatus(), "A's child must still exist after B's attempts");
        JsonNode child = objectMapper.readTree(after.getResponse().getContentAsString());
        assertEquals("Baby A", child.get("name").asText(), "A's child name must be unchanged");
    }

    @Test
    @Order(3)
    void foreignParentCannotListOrCreateInsideAnotherAccount() throws Exception {
        String collection = "/api/users/" + userA + "/children/";

        MvcResult listAsB = mockMvc.perform(get(collection).header("Authorization", "Bearer " + tokenB)).andReturn();
        assertEquals(404, listAsB.getResponse().getStatus(), "B must not list A's children");
        assertFalse(listAsB.getResponse().getContentAsString().contains("Baby A"),
                "B's refused list must not leak A's data, body=" + listAsB.getResponse().getContentAsString());

        assertEquals(404, status("POST", collection, tokenB,
                        "{\"name\":\"Intruder\",\"dateOfBirth\":\"2021-05-01\"}"),
                "B must not create a child inside A's account");

        MvcResult listAsA = mockMvc.perform(get(collection).header("Authorization", "Bearer " + tokenA)).andReturn();
        assertEquals(200, listAsA.getResponse().getStatus(), "A should still list its own children");
        assertFalse(listAsA.getResponse().getContentAsString().contains("Intruder"),
                "A's account must not contain B's child, body=" + listAsA.getResponse().getContentAsString());
    }

    @Test
    @Order(4)
    void foreignParentCannotReachChildVaccines() throws Exception {
        String base = "/api/vaccines/users/" + userA + "/children/" + childOfA + "/vaccines/";

        assertEquals(404, status("GET", base + "administered/", tokenB, null),
                "B must not read A's child administered vaccines");
        assertEquals(404, status("GET", base + "remaining/", tokenB, null),
                "B must not read A's child remaining vaccines");
        assertEquals(404, status("GET", base + "overdue/", tokenB, null),
                "B must not read A's child overdue vaccines");
        assertEquals(404, status("GET", base + "1", tokenB, null),
                "B must not read a single vaccine of A's child");
        int tampered = status("GET", base + "administered/", tokenA + "aaaa", null);
        assertTrue(tampered == 403 || tampered == 404,
                "a tampered token must not read A's child vaccines, got " + tampered);
    }

    @Test
    @Order(5)
    void ownerKeepsTheHappyPathAndDelete() throws Exception {
        String childPath = "/api/users/" + userA + "/children/" + childOfA + "/";

        assertEquals(200, status("PUT", childPath, tokenA,
                        "{\"name\":\"Baby A Renamed\",\"dateOfBirth\":\"2021-05-01\"}"),
                "A should update its own child");

        MvcResult updated = mockMvc.perform(get(childPath).header("Authorization", "Bearer " + tokenA)).andReturn();
        JsonNode child = objectMapper.readTree(updated.getResponse().getContentAsString());
        assertEquals("Baby A Renamed", child.get("name").asText(), "the new name should be persisted");

        assertEquals(200, status("GET",
                        "/api/vaccines/users/" + userA + "/children/" + childOfA + "/vaccines/administered/", tokenA, null),
                "A should read its child administered vaccines");
        assertEquals(200, status("GET",
                        "/api/vaccines/users/" + userA + "/children/" + childOfA + "/vaccines/remaining/", tokenA, null),
                "A should read its child remaining vaccines");
        assertEquals(200, status("GET",
                        "/api/vaccines/users/" + userA + "/children/" + childOfA + "/vaccines/overdue/", tokenA, null),
                "A should read its child overdue vaccines");

        assertEquals(200, status("DELETE", childPath, tokenA, null), "A should delete its own child");
        assertEquals(404, status("GET", childPath, tokenA, null), "the deleted child must be gone");
    }

    @Test
    @Order(6)
    void noTokenIsRefusedEverywhere() throws Exception {
        String childPath = "/api/users/" + userA + "/children/" + childOfA + "/";
        String collection = "/api/users/" + userA + "/children/";
        String vaccines = "/api/vaccines/users/" + userA + "/children/" + childOfA + "/vaccines/";

        int[] codes = {
                status("GET", childPath, null, null),
                status("PUT", childPath, null, "{\"name\":\"x\",\"dateOfBirth\":\"2021-05-01\"}"),
                status("DELETE", childPath, null, null),
                status("GET", collection, null, null),
                status("POST", collection, null, "{\"name\":\"x\",\"dateOfBirth\":\"2021-05-01\"}"),
                status("GET", vaccines + "administered/", null, null),
                status("GET", vaccines + "remaining/", null, null),
                status("GET", vaccines + "overdue/", null, null)
        };
        for (int code : codes) {
            assertTrue(code == 401 || code == 403, "an anonymous request must be refused, got " + code);
        }
    }
}
