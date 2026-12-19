package kz.freelance.marketplace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.filter.OncePerRequestFilter;

@Service
class AccountSuspension {
    private static final List<String> ROLES = List.of("CUSTOMER", "FREELANCER");
    private static final DateTimeFormatter KZ_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm")
        .withZone(ZoneId.of("Asia/Almaty"));
    private final UserRepo users;

    AccountSuspension(UserRepo users) { this.users = users; }

    Optional<AppUser> active(String email) {
        return users.findByEmailIgnoreCaseAndRoleInAndSuspendedUntilAfter(email, ROLES, Instant.now());
    }

    List<ActiveSuspension> activeAccounts() {
        return users.findByRoleInAndSuspendedUntilAfterOrderBySuspendedUntilAsc(ROLES, Instant.now())
            .stream().map(user -> new ActiveSuspension(user, format(user.getSuspendedUntil()))).toList();
    }

    static String format(Instant until) { return KZ_DATE.format(until); }

    record ActiveSuspension(AppUser account, String until) {}
}

final class SuspensionFilter extends OncePerRequestFilter {
    private final AccountSuspension suspensions;

    SuspensionFilter(AccountSuspension suspensions) { this.suspensions = suspensions; }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return path.equals("/suspended") || path.equals("/logout") || path.startsWith("/css/") || path.startsWith("/js/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean participant = authentication != null && authentication.getAuthorities().stream()
            .anyMatch(authority -> authority.getAuthority().equals("ROLE_FREELANCER") || authority.getAuthority().equals("ROLE_CUSTOMER"));
        if (participant && suspensions.active(authentication.getName()).isPresent()) {
            response.sendRedirect(request.getContextPath() + "/suspended");
            return;
        }
        chain.doFilter(request, response);
    }
}

@Controller
class SuspensionPage {
    private final AccountSuspension suspensions;

    SuspensionPage(AccountSuspension suspensions) { this.suspensions = suspensions; }

    @GetMapping("/suspended")
    String show(Authentication viewer, Model model) {
        return suspensions.active(viewer.getName()).map(user -> {
            model.addAttribute("until", AccountSuspension.format(user.getSuspendedUntil()));
            model.addAttribute("reason", user.getSuspensionReason());
            return "suspended";
        }).orElse("redirect:/");
    }
}
