package com.example.demo.config;

import com.example.demo.entity.User;
import com.example.demo.entity.UserRole;
import com.example.demo.security.JwtProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:security-role-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
class SecurityRoleAuthorizationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtProvider jwtProvider;

    @Test
    void onlyStaffCanUseStaffNamespace() throws Exception {
        mockMvc.perform(get("/v1/staff/test")
                        .header("Authorization", bearerToken(UserRole.student)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/v1/staff/test")
                        .header("Authorization", bearerToken(UserRole.staff)))
                .andExpect(status().isNotFound());
    }

    @Test
    void scannerStatusIsStaffOnly() throws Exception {
        mockMvc.perform(get("/v1/staff/review-scanner/status")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/v1/staff/review-scanner/status")
                        .header("Authorization", bearerToken(UserRole.student)))
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyAdminsCanUseAdminNamespace() throws Exception {
        mockMvc.perform(get("/v1/admin/test")
                        .header("Authorization", bearerToken(UserRole.staff)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/v1/admin/test")
                        .header("Authorization", bearerToken(UserRole.admin)))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyStudentsCanUseExistingStudentEndpoints() throws Exception {
        mockMvc.perform(get("/v1/plans")
                        .header("Authorization", bearerToken(UserRole.staff)))
                .andExpect(status().isForbidden());
    }

    @Test
    void guestCanReadPublicCatalogTracksAndReviews() throws Exception {
        mockMvc.perform(get("/v1/categories")).andExpect(status().isOk());
        mockMvc.perform(get("/v1/courses/UNKNOWN")).andExpect(status().isNotFound());
        mockMvc.perform(get("/v1/tracks")).andExpect(status().isOk());
        mockMvc.perform(get("/v1/courses/UNKNOWN/reviews")).andExpect(status().isNotFound());
    }

    @Test
    void guestCannotCreatePlansOrReviews() throws Exception {
        mockMvc.perform(post("/v1/plans")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/v1/courses/UNKNOWN/reviews")).andExpect(status().isUnauthorized());
    }

    @Test
    void staffAndAdminCannotReadStudentPages() throws Exception {
        mockMvc.perform(get("/v1/categories")
                        .header("Authorization", bearerToken(UserRole.staff)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/v1/tracks")
                        .header("Authorization", bearerToken(UserRole.admin)))
                .andExpect(status().isForbidden());
    }

    @Test
    void guestCannotUseUnversionedSpringDataRestEndpoints() throws Exception {
        mockMvc.perform(get("/courses")).andExpect(status().isForbidden());
    }

    private String bearerToken(UserRole role) {
        User user = new User();
        user.setId(1);
        user.setEmail("test@ad.sit.kmutt.ac.th");
        user.setRole(role);
        return "Bearer " + jwtProvider.generateToken(user);
    }
}
