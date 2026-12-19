package kz.freelance.marketplace;

import java.security.Principal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Service
class ModerationService {
    private final OrderRepo orders;
    private final BidRepo bids;
    private final ComplaintRepo complaints;
    private final MarketplaceService marketplace;
    private final UserRepo users;

    ModerationService(OrderRepo orders, BidRepo bids, ComplaintRepo complaints, MarketplaceService marketplace, UserRepo users) {
        this.orders = orders;
        this.bids = bids;
        this.complaints = complaints;
        this.marketplace = marketplace;
        this.users = users;
    }

    List<ProjectOrder> ordersForAdmin() {
        return orders.findAllByOrderByIdDesc().stream()
            .sorted(Comparator.comparing(order -> !order.getModerationStatus().equals("PENDING")))
            .toList();
    }

    List<Complaint> complaintsForAdmin() {
        return complaints.findAllByOrderByIdDesc().stream().sorted(Comparator.comparing(Complaint::isClosed)).toList();
    }

    List<Complaint> myComplaints(AppUser viewer) { return complaints.findByReporterIdOrderByIdDesc(viewer.id); }

    long accountCount() { return users.count(); }

    List<AccountRow> directory(String query, String role) {
        String term = query.strip().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();
        return users.findAllByOrderByIdDesc().stream()
            .filter(user -> role.isEmpty() || user.getRole().equals(role))
            .filter(user -> matches(user.getFullName(), term) || matches(user.getEmail(), term) || matches(user.getCity(), term))
            .map(user -> {
                Instant end = user.getSuspendedUntil();
                String blockedUntil = end != null && end.isAfter(now) ? AccountSuspension.format(end) : null;
                String reason = blockedUntil != null ? user.getSuspensionReason() : null;
                return new AccountRow(user.getId(), user.getFullName(), user.getEmail(), user.getRole(), user.getCity(), blockedUntil, reason);
            })
            .toList();
    }

    private static boolean matches(String value, String term) { return value.toLowerCase(Locale.ROOT).contains(term); }

    record AccountRow(Long id, String name, String email, String role, String city, String blockedUntil, String reason) {}

    @Transactional
    void moderate(Long id, String decision, String note) {
        ProjectOrder order = orders.findForUpdate(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String explanation = note.strip();
        if (decision.equals("APPROVE")) {
            if (order.getStatus().equals("CANCELLED")) throw new IllegalArgumentException("Заказ отменён заказчиком.");
            order.moderationStatus = "APPROVED";
            order.moderationNote = null;
        } else if (decision.equals("REJECT")) {
            checkText(explanation, 1000, "Укажи причину отклонения, до 1000 символов.");
            order.moderationStatus = "REJECTED";
            order.moderationNote = explanation;
        } else {
            throw new IllegalArgumentException("Выбери решение по заказу.");
        }
    }

    @Transactional
    void report(AppUser reporter, Long orderId, Long bidId, ComplaintReason reason, String details) {
        ProjectOrder order = marketplace.visibleOrder(orderId, reporter);
        Bid conversation = null;
        if (bidId != null) {
            conversation = bids.findById(bidId)
                .filter(bid -> bid.getOrder().getId().equals(orderId))
                .filter(bid -> bid.getOrder().getCustomer().getId().equals(reporter.id) || bid.getFreelancer().getId().equals(reporter.id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        } else {
            if (!order.getModerationStatus().equals("APPROVED") || order.getCustomer().getId().equals(reporter.id)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        }
        String description = details.strip();
        checkText(description, 2000, "Опиши, что произошло, до 2000 символов.");
        complaints.save(new Complaint(order, reporter, conversation, reason, description));
    }

    @Transactional
    void resolve(Long id, String resolution, String action, Integer days) {
        Complaint complaint = complaints.findForUpdate(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (complaint.isClosed()) throw new IllegalArgumentException("Жалоба уже рассмотрена.");
        String outcome = resolution.strip();
        checkText(outcome, 850, "Укажи решение по жалобе, до 850 символов.");
        String result = switch (action) {
            case "CLOSE" -> outcome;
            case "SUSPEND" -> suspend(complaint, days, outcome);
            case "HIDE_ORDER" -> hideOrder(complaint, outcome);
            default -> throw new IllegalArgumentException("Выбери действие по жалобе.");
        };
        complaint.resolve(result);
    }

    private String suspend(Complaint complaint, Integer days, String outcome) {
        AppUser reported = complaint.getReportedFreelancer();
        if (reported == null) {
            throw new IllegalArgumentException("Эта жалоба не относится к исполнителю.");
        }
        Instant until = suspendAccount(reported.getId(), days, outcome);
        return "Исполнитель заблокирован до " + AccountSuspension.format(until) + ". " + outcome;
    }

    private String hideOrder(Complaint complaint, String outcome) {
        if (complaint.getReportedFreelancer() != null) {
            throw new IllegalArgumentException("Для этой жалобы доступно решение по исполнителю.");
        }
        moderate(complaint.getProject().getId(), "REJECT", outcome);
        return "Заказ снят с биржи. " + outcome;
    }

    @Transactional
    Instant suspendAccount(Long userId, Integer days, String reason) {
        if (days == null || !List.of(1, 3, 7, 30).contains(days)) {
            throw new IllegalArgumentException("Выбери срок блокировки: 1, 3, 7 или 30 дней.");
        }
        String explanation = reason.strip();
        checkText(explanation, 1000, "Укажи причину блокировки, до 1000 символов.");
        AppUser target = moderatableAccount(userId);
        Instant until = Instant.now().plus(days, ChronoUnit.DAYS);
        if (target.suspendedUntil == null || until.isAfter(target.suspendedUntil)) target.suspendedUntil = until;
        target.suspensionReason = explanation;
        return target.suspendedUntil;
    }

    @Transactional
    void reinstate(Long userId) {
        AppUser target = moderatableAccount(userId);
        target.suspendedUntil = null;
        target.suspensionReason = null;
    }

    private AppUser moderatableAccount(Long userId) {
        return users.findModeratableForUpdate(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static void checkText(String value, int maximum, String error) {
        if (value.isEmpty() || value.length() > maximum) throw new IllegalArgumentException(error);
    }
}

@Controller
class ModerationController {
    private final ModerationService moderation;
    private final MarketplaceService marketplace;
    private final AccountSuspension suspensions;

    ModerationController(ModerationService moderation, MarketplaceService marketplace, AccountSuspension suspensions) {
        this.moderation = moderation;
        this.marketplace = marketplace;
        this.suspensions = suspensions;
    }

    @GetMapping("/admin")
    String admin(@RequestParam(defaultValue = "orders") String tab, @RequestParam(defaultValue = "") String q,
                 @RequestParam(defaultValue = "") String role, Model model) {
        List<ProjectOrder> orders = moderation.ordersForAdmin();
        List<Complaint> complaints = moderation.complaintsForAdmin();
        model.addAttribute("orders", orders);
        model.addAttribute("complaints", complaints);
        model.addAttribute("pendingOrders", orders.stream().filter(order -> order.getModerationStatus().equals("PENDING")).count());
        model.addAttribute("openComplaints", complaints.stream().filter(complaint -> !complaint.isClosed()).count());
        model.addAttribute("suspensions", suspensions.activeAccounts());
        model.addAttribute("tab", List.of("orders", "complaints", "accounts", "users").contains(tab) ? tab : "orders");
        model.addAttribute("accountCount", moderation.accountCount());
        if (tab.equals("users")) {
            String selectedRole = List.of("CUSTOMER", "FREELANCER", "ADMIN").contains(role) ? role : "";
            model.addAttribute("users", moderation.directory(q, selectedRole));
            model.addAttribute("query", q);
            model.addAttribute("selectedRole", selectedRole);
        }
        return "admin";
    }

    @PostMapping("/admin/orders/{id}")
    String moderate(@PathVariable Long id, @RequestParam String decision, @RequestParam(defaultValue = "") String note,
                    RedirectAttributes flash) {
        try {
            moderation.moderate(id, decision, note);
            flash.addFlashAttribute("success", decision.equals("APPROVE") ? "Заказ одобрен." : "Заказ отклонён и скрыт с биржи.");
        } catch (IllegalArgumentException error) {
            flash.addFlashAttribute("error", error.getMessage());
        }
        return "redirect:/admin#order-" + id;
    }

    @PostMapping("/admin/complaints/{id}")
    String resolve(@PathVariable Long id, @RequestParam String resolution, @RequestParam String action,
                   @RequestParam(required = false) Integer days, RedirectAttributes flash) {
        try {
            moderation.resolve(id, resolution, action, days);
            flash.addFlashAttribute("success", "Решение по жалобе сохранено.");
        } catch (IllegalArgumentException error) {
            flash.addFlashAttribute("error", error.getMessage());
        }
        return "redirect:/admin?tab=complaints#complaint-" + id;
    }

    @PostMapping("/admin/users/{id}/suspend")
    String suspendAccount(@PathVariable Long id, @RequestParam Integer days, @RequestParam String reason,
                          RedirectAttributes flash) {
        try {
            Instant until = moderation.suspendAccount(id, days, reason);
            flash.addFlashAttribute("success", "Аккаунт заблокирован до " + AccountSuspension.format(until) + ".");
        } catch (IllegalArgumentException error) {
            flash.addFlashAttribute("error", error.getMessage());
            flash.addFlashAttribute("openAccount", id);
        }
        return "redirect:/admin?tab=users#user-" + id;
    }

    @PostMapping("/admin/users/{id}/reinstate")
    String reinstate(@PathVariable Long id, @RequestParam(defaultValue = "users") String from, RedirectAttributes flash) {
        moderation.reinstate(id);
        flash.addFlashAttribute("success", "Доступ пользователя восстановлен.");
        return from.equals("accounts") ? "redirect:/admin?tab=accounts" : "redirect:/admin?tab=users#user-" + id;
    }

    @PostMapping("/orders/{id}/complaints")
    String complainAboutOrder(@PathVariable Long id, @RequestParam ComplaintReason reason, @RequestParam String details,
                              Principal principal, RedirectAttributes flash) {
        report(principal, id, null, reason, details, flash);
        return "redirect:/orders/" + id + "#report";
    }

    @PostMapping("/orders/{id}/bids/{bidId}/chat/complaints")
    String complainAboutChat(@PathVariable Long id, @PathVariable Long bidId, @RequestParam ComplaintReason reason,
                             @RequestParam String details, Principal principal, RedirectAttributes flash) {
        report(principal, id, bidId, reason, details, flash);
        return "redirect:/orders/" + id + "/bids/" + bidId + "/chat#report";
    }

    private void report(Principal principal, Long id, Long bidId, ComplaintReason reason, String details, RedirectAttributes flash) {
        try {
            moderation.report(marketplace.current(principal.getName()), id, bidId, reason, details);
            flash.addFlashAttribute("success", "Жалоба отправлена администратору.");
        } catch (IllegalArgumentException error) {
            flash.addFlashAttribute("error", error.getMessage());
        }
    }
}
