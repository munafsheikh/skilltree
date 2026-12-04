package com.munafsheikh.skilltree.web.ui;

import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.security.SkilltreeUser;
import com.munafsheikh.skilltree.service.BadRequestException;
import com.munafsheikh.skilltree.service.ConflictException;
import com.munafsheikh.skilltree.service.TokenService;
import com.munafsheikh.skilltree.service.TreeService;
import com.munafsheikh.skilltree.service.UserService;
import java.util.function.Supplier;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class PageController {

    private final TreeService trees;
    private final TokenService tokens;
    private final UserService users;

    public PageController(TreeService trees, TokenService tokens, UserService users) {
        this.trees = trees;
        this.tokens = tokens;
        this.users = users;
    }

    @GetMapping("/login")
    String login(Authentication auth) {
        return auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof SkilltreeUser
                ? "redirect:/" : "login";
    }

    @GetMapping("/")
    String home(@AuthenticationPrincipal SkilltreeUser user, Model model) {
        model.addAttribute("trees", trees.list(user.id()));
        return "trees";
    }

    @PostMapping("/trees")
    String createTree(@AuthenticationPrincipal SkilltreeUser user, @RequestParam String name,
                      @RequestParam(required = false) String description, RedirectAttributes flash) {
        return attempt(flash, "redirect:/", () ->
                "redirect:/trees/" + trees.create(user.id(), name, description).getId());
    }

    @PostMapping("/trees/{treeId}/delete")
    String deleteTree(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                      RedirectAttributes flash) {
        String name = trees.require(user.id(), treeId).getName();
        trees.delete(user.id(), treeId);
        flash.addFlashAttribute("notice", "Deleted tree '" + name + "'");
        return "redirect:/";
    }

    @GetMapping("/trees/{treeId}")
    String workspace(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId, Model model) {
        model.addAttribute("tree", trees.require(user.id(), treeId));
        return "workspace";
    }

    @GetMapping("/settings")
    String settings(@AuthenticationPrincipal SkilltreeUser user, Model model) {
        model.addAttribute("tokens", tokens.active(user.id()));
        return "settings";
    }

    @PostMapping("/settings/password")
    String changePassword(@AuthenticationPrincipal SkilltreeUser user, @RequestParam String current,
                          @RequestParam String next, @RequestParam String confirm, RedirectAttributes flash) {
        if (!next.equals(confirm)) {
            flash.addFlashAttribute("error", "The new passwords do not match");
            return "redirect:/settings";
        }
        return attempt(flash, "redirect:/settings", () -> {
            users.changePassword(user.id(), current, next);
            flash.addFlashAttribute("notice", "Password changed");
            return "redirect:/settings";
        });
    }

    @PostMapping("/settings/tokens")
    String issueToken(@AuthenticationPrincipal SkilltreeUser user, @RequestParam String name,
                      RedirectAttributes flash) {
        return attempt(flash, "redirect:/settings", () -> {
            var issued = tokens.issue(user.id(), name);
            flash.addFlashAttribute("newToken", issued.plaintext());
            flash.addFlashAttribute("newTokenName", issued.token().getName());
            return "redirect:/settings";
        });
    }

    @PostMapping("/settings/tokens/{tokenId}/revoke")
    String revokeToken(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long tokenId,
                       RedirectAttributes flash) {
        tokens.revoke(user.id(), tokenId);
        flash.addFlashAttribute("notice", "Token revoked");
        return "redirect:/settings";
    }

    @GetMapping("/admin/users")
    String adminUsers(Model model) {
        model.addAttribute("users", users.all());
        return "users";
    }

    @PostMapping("/admin/users")
    String createUser(@RequestParam String username, @RequestParam String password,
                      @RequestParam(defaultValue = "USER") AppUser.Role role, RedirectAttributes flash) {
        return attempt(flash, "redirect:/admin/users", () -> {
            users.create(username, password, role);
            flash.addFlashAttribute("notice", "Created user '" + username.strip() + "'");
            return "redirect:/admin/users";
        });
    }

    @PostMapping("/admin/users/{userId}/enabled")
    String setEnabled(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long userId,
                      @RequestParam boolean enabled, RedirectAttributes flash) {
        return attempt(flash, "redirect:/admin/users", () -> {
            users.setEnabled(user.id(), userId, enabled);
            return "redirect:/admin/users";
        });
    }

    private static String attempt(RedirectAttributes flash, String onError, Supplier<String> action) {
        try {
            return action.get();
        } catch (BadRequestException | ConflictException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return onError;
        }
    }
}
