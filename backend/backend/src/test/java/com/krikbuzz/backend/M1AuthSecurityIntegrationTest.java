package com.krikbuzz.backend;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class M1AuthSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void signupLoginMultiSessionAndRoleEnforcement() throws Exception {
        String email = "fan-" + UUID.randomUUID() + "@test.com";

        String signupBody = """
                {
                  "email": "%s",
                  "password": "Password123",
                  "name": "Virat Fan"
                }
                """.formatted(email);

        MvcResult signupRes = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.role").value("FAN"))
                .andReturn();

        String firstToken = objectMapper
                .readTree(signupRes.getResponse().getContentAsString())
                .get("token").asText();

        // Duplicate email must be rejected.
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupBody))
                .andExpect(status().isConflict());

        // Invalid credentials must return 401.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"WrongPassword"}
                                """.formatted(email)))
                .andExpect(status().isUnauthorized());

        // Valid login issues second active session without revoking the first.
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();

        String secondToken = objectMapper
                .readTree(loginRes.getResponse().getContentAsString())
                .get("token").asText();

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + secondToken))
                .andExpect(status().isOk());

        // Missing or invalid Bearer token rejected with 401 on protected routes.
        mockMvc.perform(post("/api/matches/demo/predictions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"0-5\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer invalid-token-value")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Hello\"}"))
                .andExpect(status().isUnauthorized());

        // FAN must receive 403 on ADMIN endpoints.
        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + secondToken))
                .andExpect(status().isForbidden());

        // ADMIN login succeeds on ADMIN endpoint.
        MvcResult adminLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin@krikbuzz.test","password":"AdminPass123!"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"))
                .andReturn();

        JsonNode adminNode = objectMapper.readTree(
                adminLogin.getResponse().getContentAsString());
        String adminToken = adminNode.get("token").asText();

        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("success"));
    }
}
