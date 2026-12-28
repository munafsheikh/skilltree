package com.munafsheikh.skilltree.web.ui;

import com.munafsheikh.skilltree.domain.ApiToken;
import com.munafsheikh.skilltree.domain.AppUser;
import com.munafsheikh.skilltree.security.OidcLoginSuccessHandler;
import com.munafsheikh.skilltree.service.Access;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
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

    private final ObjectProvider<ClientRegistrationRepository> sso;

    public PageController(TreeService trees, TokenService tokens, UserService users,
                          ObjectProvider<ClientRegistrationRepository> sso) {
        this.sso = sso;
        this.trees = trees;
        this.tokens = tokens;
        this.users = users;
    }

    @GetMapping("/login")
    String login(Authentication auth, Model model) {
        model.addAttribute("ssoEnabled", sso.getIfAvailable() != null);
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
                "redirect:/trees/" + trees.create(user.id(), name, description).id());
    }

    @PostMapping("/trees/{treeId}/delete")
    String deleteTree(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId,
                      RedirectAttributes flash) {
        String name = trees.require(user.id(), treeId, Access.OWNER).getName();
        trees.delete(user.id(), treeId);
        flash.addFlashAttribute("notice", "Deleted tree '" + name + "'");
        return "redirect:/";
    }

    @GetMapping("/trees/{treeId}")
    String workspace(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long treeId, Model model) {
        model.addAttribute("tree", trees.view(user.id(), treeId));
        return "workspace";
    }

    @GetMapping("/settings")
    String settings(@AuthenticationPrincipal SkilltreeUser user, Model model) {
        model.addAttribute("tokens", tokens.active(user.id()));
        model.addAttribute("ssoEnabled", sso.getIfAvailable() != null);
        model.addAttribute("ssoLinked", users.require(user.id()).hasOidcIdentity());
        return "settings";
    }

    @PostMapping("/settings/password")
    String changePassword(@AuthenticationPrincipal SkilltreeUser user, @RequestParam String current,
                          @RequestParam String next, @RequestParam String confirm, RedirectAttributes flash,
                          HttpServletRequest request, HttpServletResponse response) {
        if (!next.equals(confirm)) {
            flash.addFlashAttribute("error", "The new passwords do not match");
            return "redirect:/settings";
        }
        return attempt(flash, "redirect:/settings", () -> {
            users.changePassword(user.id(), current, next);
            // Other sessions end; this one continues with the new epoch.
            SkilltreeUser renewed = SkilltreeUser.forToken(users.require(user.id()));
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(renewed, null,
                    renewed.getAuthorities()));
            SecurityContextHolder.setContext(context);
            new HttpSessionSecurityContextRepository().saveContext(context, request, response);
            flash.addFlashAttribute("notice", "Password changed");
            return "redirect:/settings";
        });
    }

    @PostMapping("/settings/tokens")
    String issueToken(@AuthenticationPrincipal SkilltreeUser user, @RequestParam String name,
                      @RequestParam(defaultValue = "READ") ApiToken.Scope scope,
                      @RequestParam(required = false) Integer expiresInDays, RedirectAttributes flash) {
        return attempt(flash, "redirect:/settings", () -> {
            var issued = tokens.issue(user.id(), name, scope, expiresInDays);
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

    @PostMapping("/settings/sso/link")
    String linkSso(@AuthenticationPrincipal SkilltreeUser user, HttpSession session, RedirectAttributes flash) {
        // A redirect straight to the provider would be blocked by the form-action policy, so show a link instead.
        session.setAttribute(OidcLoginSuccessHandler.LINK_USER, user.id());
        flash.addFlashAttribute("ssoContinue", true);
        return "redirect:/settings";
    }

    @PostMapping("/admin/users/{userId}/password")
    String resetPassword(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long userId,
                         @RequestParam String password, RedirectAttributes flash) {
        return attempt(flash, "redirect:/admin/users", () -> {
            users.resetPassword(user.id(), userId, password);
            flash.addFlashAttribute("notice", "Password reset; their sessions and tokens were revoked");
            return "redirect:/admin/users";
        });
    }

    @PostMapping("/admin/users/{userId}/delete")
    String deleteUser(@AuthenticationPrincipal SkilltreeUser user, @PathVariable Long userId,
                      RedirectAttributes flash) {
        return attempt(flash, "redirect:/admin/users", () -> {
            users.delete(user.id(), userId);
            flash.addFlashAttribute("notice", "User deleted");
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
