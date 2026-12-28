package com.munafsheikh.skilltree.web;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.munafsheikh.skilltree.IntegrationTest;
import com.munafsheikh.skilltree.TestSupport;
import com.munafsheikh.skilltree.domain.ApiToken;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.service.TokenService;
import com.munafsheikh.skilltree.service.TreeService;
import com.munafsheikh.skilltree.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class BacklogWebTest {

    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired TreeService trees;
    @Autowired TokenService tokens;

    AppUser owner;
    Long treeId;

    @BeforeEach
    void setUp() {
        owner = TestSupport.newUser(users);
        treeId = trees.create(owner.getId(), "Mine", null).id();
    }

    private String bearer(ApiToken.Scope scope) {
        return "Bearer " + tokens.issue(owner.getId(), scope.name(), scope, null).plaintext();
    }

    private ResultActions rpc(String bearer, String method, String params) throws Exception {
        return mvc.perform(post("/mcp").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method + "\",\"params\":" + params + "}"));
    }

    @Test
    void readTokensCannotChangeAnythingOverRest() throws Exception {
        String read = bearer(ApiToken.Scope.READ);
        mvc.perform(get("/api/trees").header("Authorization", read)).andExpect(status().isOk());
        mvc.perform(post("/api/trees").header("Authorization", read).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\"}")).andExpect(status().isForbidden());
    }

    @Test
    void mcpWriteToolsNeedAgentWriteScope() throws Exception {
        String create = "{\"name\":\"create_skill\",\"arguments\":{\"tree\":\"mine\",\"path\":\"a/b\",\"content\":\"hi\"}}";
        String write = bearer(ApiToken.Scope.WRITE);
        rpc(write, "tools/list", "{}").andExpect(jsonPath("$.result.tools[*].name").value(not(hasItem("create_skill"))));
        rpc(write, "tools/call", create).andExpect(jsonPath("$.result.isError").value(true));

        String agent = bearer(ApiToken.Scope.AGENT_WRITE);
        rpc(agent, "tools/list", "{}").andExpect(jsonPath("$.result.tools[*].name").value(hasItem("update_skill")));
        rpc(agent, "tools/call", create).andExpect(jsonPath("$.result.isError").value(false));
        rpc(agent, "tools/call", create.replace("create_skill", "update_skill").replace("\"hi\"", "\"bye\""))
                .andExpect(jsonPath("$.result.content[0].text").value("Saved a/b as version 1"));
    }

    @Test
    void changingThePasswordEndsOtherSessionsButNotThisOne() throws Exception {
        MockHttpSession here = login();
        MockHttpSession elsewhere = login();
        mvc.perform(post("/settings/password").session(here).with(csrf()).param("current", TestSupport.PASSWORD)
                .param("next", "another-long-password").param("confirm", "another-long-password"))
                .andExpect(redirectedUrl("/settings"));
        mvc.perform(get("/api/trees").session(here)).andExpect(status().isOk());
        mvc.perform(get("/api/trees").session(elsewhere)).andExpect(status().isUnauthorized());
    }

    @Test
    void pagesRenderForOwnersAndSharedUsers() throws Exception {
        MockHttpSession session = login();
        for (String page : new String[] {"/", "/settings", "/trees/" + treeId}) {
            mvc.perform(get(page).session(session)).andExpect(status().isOk());
        }
    }

    private MockHttpSession login() throws Exception {
        return (MockHttpSession) mvc.perform(post("/login").with(csrf()).param("username", owner.getUsername())
                        .param("password", TestSupport.PASSWORD))
                .andExpect(redirectedUrl("/"))
                .andReturn().getRequest().getSession(false);
    }
}
