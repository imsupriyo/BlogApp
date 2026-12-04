package com.springboot.blog.integration;

import com.springboot.blog.entity.Role;
import com.springboot.blog.repository.RoleRepository;
import com.springboot.blog.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RegistrationITests {
    @Autowired private MockMvc mvc;
    @Autowired private RoleRepository roles;
    @Autowired private UserRepository users;
    @Autowired private DataSource dataSource;

    @Test
    void registrationUsesStartupRolesAndReseedingPreservesThem() throws Exception {
        long adminRoleId = roleId("ROLE_ADMIN");
        long userRoleId = roleId("ROLE_USER");

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"new-reader","email":"reader@example.test","password":"test-password"}
                                """))
                .andExpect(status().isCreated());

        new ResourceDatabasePopulator(new ClassPathResource("db/seed-roles.sql")).execute(dataSource);
        assertThat(roleId("ROLE_ADMIN")).isEqualTo(adminRoleId);
        assertThat(roleId("ROLE_USER")).isEqualTo(userRoleId);
        assertThat(users.findByUsername("new-reader").orElseThrow().getRoles())
                .extracting(Role::getId).containsExactly(userRoleId);
    }

    private long roleId(String name) {
        return roles.findByName(name).orElseThrow().getId();
    }
}
