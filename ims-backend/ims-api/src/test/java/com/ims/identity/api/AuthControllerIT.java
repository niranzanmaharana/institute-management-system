package com.ims.identity.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ims.identity.domain.UserAccount;
import com.ims.identity.infrastructure.UserAccountRepository;
import com.ims.identity.security.JwtService;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AuthControllerIT {

  @Container
  static final MySQLContainer<?> MYSQL =
      new MySQLContainer<>("mysql:8.4")
          .withDatabaseName("ims")
          .withUsername("ims")
          .withPassword("ims");

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
    registry.add("spring.datasource.username", MYSQL::getUsername);
    registry.add("spring.datasource.password", MYSQL::getPassword);
    registry.add("ims.security.jwt-secret", () -> "ims-test-jwt-secret-change-me-32chars-min!");
    registry.add("ims.security.max-failed-logins", () -> "3");
    registry.add("ims.security.lock-minutes", () -> "15");
  }

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private JwtService jwtService;
  @Autowired private UserAccountRepository userAccountRepository;

  @Test
  void shouldLoginInstituteAdminWithoutInstituteCode() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"username":"admin-a","password":"Password@123"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").isNotEmpty())
        .andExpect(jsonPath("$.user.roles[0]").value("ADMIN"))
        .andExpect(jsonPath("$.user.instituteId").isNumber())
        .andExpect(jsonPath("$.user.instituteCode").value("DEMO_A"));
  }

  @Test
  void shouldLoginWithEmail() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"username":"admin.a@demo.local","password":"Password@123"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.username").value("admin-a"))
        .andExpect(jsonPath("$.user.instituteCode").value("DEMO_A"));
  }

  @Test
  void shouldRejectBadPassword() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"username":"admin-a","password":"wrong"}
                    """))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void shouldLoginPlatformAdmin() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"username":"platform","password":"Password@123"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.roles[0]").value("PLATFORM_ADMIN"));
  }

  @Test
  void shouldIncludeInstituteIdClaimForInstituteUser() throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"username":"admin-a","password":"Password@123"}
                        """))
            .andExpect(status().isOk())
            .andReturn();

    String accessToken =
        objectMapper.readTree(result.getResponse().getContentAsString()).path("accessToken").asText();
    Claims claims = jwtService.parse(accessToken);
    assertThat(claims.getSubject()).isNotBlank();
    assertThat(claims.get("institute_id", Long.class)).isPositive();
  }

  @Test
  void shouldRefreshAndLogout() throws Exception {
    MvcResult login =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"username":"admin-b","password":"Password@123"}
                        """))
            .andExpect(status().isOk())
            .andReturn();

    JsonNode body = objectMapper.readTree(login.getResponse().getContentAsString());
    String refreshToken = body.path("refreshToken").asText();
    String accessToken = body.path("accessToken").asText();

    MvcResult refreshed =
        mockMvc
            .perform(
                post("/api/v1/auth/refresh")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andReturn();

    String newRefresh =
        objectMapper
            .readTree(refreshed.getResponse().getContentAsString())
            .path("refreshToken")
            .asText();

    mockMvc
        .perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + accessToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("admin-b"));

    mockMvc
        .perform(
            post("/api/v1/auth/logout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + newRefresh + "\"}"))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(
            post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + newRefresh + "\"}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void shouldLockAccountAfterMaxFailedLogins() throws Exception {
    String bad =
        """
        {"username":"admin-a","password":"wrong"}
        """;
    for (int i = 0; i < 3; i++) {
      mockMvc
          .perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(bad))
          .andExpect(status().isUnauthorized());
    }
    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"username":"admin-a","password":"Password@123"}
                    """))
        .andExpect(status().isUnauthorized());

    UserAccount user =
        userAccountRepository.findByUsernameAndDeletedAtIsNull("admin-a").orElseThrow();
    assertThat(user.isLocked()).isTrue();
    // Clear lock so other tests in this class remain usable if order changes.
    user.markLogin();
    userAccountRepository.save(user);
  }

  @Test
  void shouldChangePasswordForSignedInUser() throws Exception {
    MvcResult login =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"username":"admin-b","password":"Password@123"}
                        """))
            .andExpect(status().isOk())
            .andReturn();
    String accessToken =
        objectMapper
            .readTree(login.getResponse().getContentAsString())
            .path("accessToken")
            .asText();

    mockMvc
        .perform(
            post("/api/v1/auth/change-password")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"currentPassword":"wrong","newPassword":"Password@456"}
                    """))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(
            post("/api/v1/auth/change-password")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"currentPassword":"Password@123","newPassword":"Password@456"}
                    """))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"username":"admin-b","password":"Password@123"}
                    """))
        .andExpect(status().isUnauthorized());

    MvcResult relogin =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"username":"admin-b","password":"Password@456"}
                        """))
            .andExpect(status().isOk())
            .andReturn();
    String newAccess =
        objectMapper
            .readTree(relogin.getResponse().getContentAsString())
            .path("accessToken")
            .asText();

    // Restore demo password so other tests stay stable.
    mockMvc
        .perform(
            post("/api/v1/auth/change-password")
                .header("Authorization", "Bearer " + newAccess)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"currentPassword":"Password@456","newPassword":"Password@123"}
                    """))
        .andExpect(status().isNoContent());
  }

  @Test
  void shouldGetAndUpdateOwnProfile() throws Exception {
    MvcResult login =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"username":"admin-a","password":"Password@123"}
                        """))
            .andExpect(status().isOk())
            .andReturn();
    String accessToken =
        objectMapper
            .readTree(login.getResponse().getContentAsString())
            .path("accessToken")
            .asText();

    mockMvc
        .perform(get("/api/v1/auth/profile").header("Authorization", "Bearer " + accessToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("admin-a"))
        .andExpect(jsonPath("$.email").value("admin.a@demo.local"));

    mockMvc
        .perform(
            put("/api/v1/auth/profile")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "firstName":"Ada",
                      "lastName":"Admin",
                      "email":"admin.a@demo.local",
                      "phone":"9876543210",
                      "addressLine1":"12 MG Road",
                      "addressLine2":"Near park",
                      "city":"Pune",
                      "state":"MH",
                      "postalCode":"411001",
                      "country":"India"
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.firstName").value("Ada"))
        .andExpect(jsonPath("$.lastName").value("Admin"))
        .andExpect(jsonPath("$.phone").value("9876543210"))
        .andExpect(jsonPath("$.city").value("Pune"))
        .andExpect(jsonPath("$.username").value("admin-a"));

    mockMvc
        .perform(
            put("/api/v1/auth/profile")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "email":"admin.b@demo.local",
                      "phone":"111"
                    }
                    """))
        .andExpect(status().isConflict());
  }

  @Test
  void shouldRejectInactiveUser() throws Exception {
    UserAccount user =
        userAccountRepository.findByUsernameAndDeletedAtIsNull("admin-a").orElseThrow();
    user.deactivate();
    userAccountRepository.save(user);
    try {
      mockMvc
          .perform(
              post("/api/v1/auth/login")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      """
                      {"username":"admin-a","password":"Password@123"}
                      """))
          .andExpect(status().isUnauthorized());
    } finally {
      UserAccount restored = userAccountRepository.findById(user.getId()).orElseThrow();
      restored.activate();
      userAccountRepository.save(restored);
    }
  }
}
