package com.munafsheikh.skilltree.web;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import com.munafsheikh.skilltree.IntegrationTest;
import com.munafsheikh.skilltree.TestSupport;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.security.SkilltreeUser;
import com.munafsheikh.skilltree.service.SecretService;
import com.munafsheikh.skilltree.service.TokenService;
import com.munafsheikh.skilltree.service.TreeService;
import com.munafsheikh.skilltree.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class SecurityTest {

    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired TreeService trees;
    @Autowired TokenService tokens;
    @Autowired SecretService secrets;

    AppUser owner;
    SkilltreeUser principal;
    Long treeId;

    @BeforeEach
    void setUp() {
        owner = TestSupport.newUser(users);
        principal = SkilltreeUser.forToken(owner);
        treeId = trees.create(owner.getId(), "Mine", null).getId();
    }

    @Test
    void pagesRedirectToLoginAndApiAnswers401() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/api/trees")).andExpect(status().isUnauthorized());
        mvc.perform(get("/login")).andExpect(status().isOk());
    }

    @Test
    void formLoginWorksAndWrongPasswordFails() throws Exception {
        mvc.perform(post("/login").with(csrf()).param("username", owner.getUsername())
                        .param("password", TestSupport.PASSWORD))
                .andExpect(redirectedUrl("/"));
        mvc.perform(post("/login").with(csrf()).param("username", owner.getUsername()).param("password", "nope"))
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void locksOutAfterRepeatedFailures() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/login").with(csrf()).param("username", owner.getUsername()).param("password", "bad"));
        }
        mvc.perform(post("/login").with(csrf()).param("username", owner.getUsername())
                        .param("password", TestSupport.PASSWORD))
                .andExpect(redirectedUrl("/login?locked"));
    }

    @Test
    void sessionWritesNeedCsrf() throws Exception {
        String body = "{\"kind\":\"SKILL\",\"name\":\"x\"}";
        mvc.perform(post("/api/trees/" + treeId + "/nodes").with(user(principal))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/trees/" + treeId + "/nodes").with(user(principal)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void otherUsersGet404() throws Exception {
        var stranger = SkilltreeUser.forToken(TestSupport.newUser(users));
        mvc.perform(get("/api/trees/" + treeId + "/nodes").with(user(stranger))).andExpect(status().isNotFound());
        mvc.perform(get("/trees/" + treeId).with(user(stranger))).andExpect(status().isNotFound());
    }

    @Test
    void bearerTokensWorkStatelesslyAndRevocationIsImmediate() throws Exception {
        var issued = tokens.issue(owner.getId(), "cli");
        mvc.perform(get("/api/trees").header("Authorization", "Bearer " + issued.plaintext()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Mine"))
                .andExpect(header().doesNotExist("Set-Cookie"));
        mvc.perform(put("/api/trees/" + treeId + "/secrets/K").header("Authorization", "Bearer " + issued.plaintext())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":\"v\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/trees").header("Authorization", "Bearer st_wrong")).andExpect(status().isUnauthorized());
        tokens.revoke(owner.getId(), issued.token().getId());
        mvc.perform(get("/api/trees").header("Authorization", "Bearer " + issued.plaintext()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void mcpRequiresABearerTokenNotASession() throws Exception {
        String ping = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}";
        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON).content(ping))
                .andExpect(status().isUnauthorized());
        MockHttpSession session = (MockHttpSession) mvc.perform(post("/login").with(csrf())
                        .param("username", owner.getUsername()).param("password", TestSupport.PASSWORD))
                .andExpect(redirectedUrl("/"))
                .andReturn().getRequest().getSession(false);
        mvc.perform(get("/api/trees").session(session)).andExpect(status().isOk());
        mvc.perform(post("/mcp").session(session).contentType(MediaType.APPLICATION_JSON).content(ping))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void secretValuesNeverAppearInListingsOrPages() throws Exception {
        secrets.put(owner.getId(), treeId, "API_KEY", "super-secret-value");
        mvc.perform(get("/api/trees/" + treeId + "/secrets").with(user(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("API_KEY"))
                .andExpect(content().string(not(containsString("super-secret-value"))));
        mvc.perform(get("/trees/" + treeId).with(user(principal)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("super-secret-value"))));
    }

    @Test
    void pagesSendAStrictContentSecurityPolicy() throws Exception {
        mvc.perform(get("/trees/" + treeId).with(user(principal)))
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self'")))
                .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    void signOutFormCarriesTheCsrfToken() throws Exception {
        // The workspace has no other server-rendered form, so any _csrf input belongs to sign-out.
        mvc.perform(get("/trees/" + treeId).with(user(principal)))
                .andExpect(content().string(containsString("type=\"hidden\" name=\"_csrf\"")));
    }

    @Test
    void adminPagesNeedTheAdminRole()throws Exception {
        mvc.perform(get("/admin/users").with(user(principal))).andExpect(status().isForbidden());
        var admin = SkilltreeUser.forToken(users.create("adm-" + System.nanoTime(), TestSupport.PASSWORD,
                AppUser.Role.ADMIN));
        mvc.perform(get("/admin/users").with(user(admin))).andExpect(status().isOk());
    }
}
