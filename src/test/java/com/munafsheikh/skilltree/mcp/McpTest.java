package com.munafsheikh.skilltree.mcp;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.hasItems;

import com.munafsheikh.skilltree.IntegrationTest;
import com.munafsheikh.skilltree.TestSupport;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.domain.TreeNode;
import com.munafsheikh.skilltree.service.NodeService;
import com.munafsheikh.skilltree.service.SecretService;
import com.munafsheikh.skilltree.service.TokenService;
import com.munafsheikh.skilltree.service.TreeService;
import com.munafsheikh.skilltree.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class McpTest {

    @Autowired MockMvc mvc;
    @Autowired UserService users;
    @Autowired TreeService trees;
    @Autowired NodeService nodes;
    @Autowired SecretService secrets;
    @Autowired TokenService tokens;

    String bearer;
    String slug;

    @BeforeEach
    void setUp() {
        AppUser owner = TestSupport.newUser(users);
        var tree = trees.create(owner.getId(), "Platform Ops", "Ops skills");
        slug = tree.getSlug();
        var folder = nodes.create(owner.getId(), owner.getUsername(), tree.getId(), null, TreeNode.Kind.FOLDER,
                "cloud", null);
        nodes.create(owner.getId(), owner.getUsername(), tree.getId(), folder.id(), TreeNode.Kind.SKILL, "aws cli",
                "---\ndescription: Talk to AWS\n---\nkey=${{ secrets.AWS_KEY }}");
        secrets.put(owner.getId(), tree.getId(), "AWS_KEY", "AKIA-test");
        bearer = "Bearer " + tokens.issue(owner.getId(), "mcp").plaintext();
    }

    private ResultActions rpc(String method, String params) throws Exception {
        return mvc.perform(post("/mcp").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                .content("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"" + method + "\",\"params\":" + params + "}"));
    }

    @Test
    void initializeNegotiatesTheProtocol() throws Exception {
        rpc("initialize", "{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.result.protocolVersion").value("2025-03-26"))
                .andExpect(jsonPath("$.result.serverInfo.name").value("skilltree"));
        rpc("initialize", "{\"protocolVersion\":\"1999-01-01\"}")
                .andExpect(jsonPath("$.result.protocolVersion").value("2025-06-18"));
    }

    @Test
    void notificationsAreAcceptedWithoutABody() throws Exception {
        mvc.perform(post("/mcp").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"))
                .andExpect(status().isAccepted());
        mvc.perform(get("/mcp").header("Authorization", bearer)).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void listsTools() throws Exception {
        rpc("tools/list", "{}").andExpect(jsonPath("$.result.tools[*].name")
                .value(hasItems("list_trees", "list_skills", "search_skills", "get_skill")));
    }

    @Test
    void getSkillFillsInSecrets() throws Exception {
        rpc("tools/call", "{\"name\":\"get_skill\",\"arguments\":{\"tree\":\"" + slug + "\",\"path\":\"cloud/aws cli\"}}")
                .andExpect(jsonPath("$.result.isError").value(false))
                .andExpect(jsonPath("$.result.content[0].text").value("---\ndescription: Talk to AWS\n---\nkey=AKIA-test"));
    }

    @Test
    void listSkillsShowsPathsAndDescriptions() throws Exception {
        rpc("tools/call", "{\"name\":\"list_skills\",\"arguments\":{\"tree\":\"" + slug + "\"}}")
                .andExpect(jsonPath("$.result.content[0].text").value("- cloud/aws cli — Talk to AWS\n"));
    }

    @Test
    void toolFailuresAreReportedAsToolErrors() throws Exception {
        rpc("tools/call", "{\"name\":\"get_skill\",\"arguments\":{\"tree\":\"" + slug + "\",\"path\":\"nope\"}}")
                .andExpect(jsonPath("$.result.isError").value(true));
        rpc("tools/call", "{\"name\":\"get_skill\",\"arguments\":{\"tree\":\"someone-elses\",\"path\":\"x\"}}")
                .andExpect(jsonPath("$.result.isError").value(true));
        rpc("bogus/method", "{}").andExpect(jsonPath("$.error.code").value(-32601));
    }

    @Test
    void resourcesListAndRead() throws Exception {
        String uri = "skilltree://" + slug + "/cloud/aws%20cli";
        rpc("resources/list", "{}").andExpect(jsonPath("$.result.resources[0].uri").value(uri));
        rpc("resources/read", "{\"uri\":\"" + uri + "\"}")
                .andExpect(jsonPath("$.result.contents[0].text").value("---\ndescription: Talk to AWS\n---\nkey=AKIA-test"));
    }

    @Test
    void rejectsNonJsonRpcBodies() throws Exception {
        mvc.perform(post("/mcp").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":1,\"method\":\"ping\"}"))
                .andExpect(status().isBadRequest());
    }
}
