package kz.freelance.marketplace;

import java.security.Principal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Service
class ProjectChatService {
    private static final DateTimeFormatter KZ_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        .withZone(ZoneId.of("Asia/Almaty"));

    private final BidRepo bids;
    private final ProjectMessageRepo messages;

    ProjectChatService(BidRepo bids, ProjectMessageRepo messages) {
        this.bids = bids;
        this.messages = messages;
    }

    @Transactional(readOnly = true)
    List<ThreadView> inbox(AppUser viewer) {
        boolean customer = viewer.getRole().equals("CUSTOMER");
        List<Bid> threads = customer ? bids.findByOrderCustomerIdOrderByIdDesc(viewer.getId())
            : bids.findByFreelancerIdOrderByIdDesc(viewer.getId());
        return threads.stream().map(bid -> new ThreadView(bid.getOrder().getId(), bid.getId(),
            bid.getOrder().getTitle(), customer ? bid.getFreelancer().getFullName() : bid.getOrder().getCustomer().getFullName(),
            bid.getStatus())).toList();
    }

    @Transactional(readOnly = true)
    Conversation conversation(AppUser viewer, Long orderId, Long bidId) {
        Bid bid = authorizedBid(viewer, orderId, bidId);
        boolean customer = bid.getOrder().getCustomer().getId().equals(viewer.getId());
        String contact = customer ? bid.getFreelancer().getFullName() : bid.getOrder().getCustomer().getFullName();
        List<MessageView> history = messages.findTop100ByBidIdOrderByIdDesc(bidId).reversed().stream()
            .map(message -> view(message, viewer)).toList();
        return new Conversation(bid.getOrder().getTitle(), contact, history);
    }

    @Transactional(readOnly = true)
    List<MessageView> since(AppUser viewer, Long orderId, Long bidId, Long after) {
        authorizedBid(viewer, orderId, bidId);
        return messages.findTop100ByBidIdAndIdGreaterThanOrderByIdAsc(bidId, after).stream()
            .map(message -> view(message, viewer)).toList();
    }

    @Transactional
    void send(AppUser sender, Long orderId, Long bidId, String body) {
        Bid bid = authorizedBid(sender, orderId, bidId);
        String text = body.strip();
        if (text.isEmpty() || text.length() > 2000) {
            throw new IllegalArgumentException("Введите сообщение от 1 до 2000 символов.");
        }
        messages.save(new ProjectMessage(bid, sender, text));
    }

    private Bid authorizedBid(AppUser viewer, Long orderId, Long bidId) {
        return bids.findById(bidId)
            .filter(bid -> bid.getOrder().getId().equals(orderId))
            .filter(bid -> bid.getOrder().getCustomer().getId().equals(viewer.getId()) || bid.getFreelancer().getId().equals(viewer.getId()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static MessageView view(ProjectMessage message, AppUser viewer) {
        AppUser sender = message.sender();
        return new MessageView(message.id(), sender.getFullName(), sender.getId().equals(viewer.getId()),
            message.body(), KZ_TIME.format(message.sentAt()));
    }

    record Conversation(String title, String contact, List<MessageView> messages) {}
    record ThreadView(Long orderId, Long bidId, String title, String contact, String state) {}
    record MessageView(Long id, String author, boolean mine, String text, String time) {}
}

@Controller
@RequestMapping("/orders/{orderId}/bids/{bidId}/chat")
class ProjectChatController {
    private final ProjectChatService chat;
    private final MarketplaceService marketplace;

    ProjectChatController(ProjectChatService chat, MarketplaceService marketplace) {
        this.chat = chat;
        this.marketplace = marketplace;
    }

    @ModelAttribute("viewer")
    AppUser viewer(Principal principal) {
        return marketplace.current(principal.getName());
    }

    @GetMapping
    String show(@ModelAttribute(value = "viewer", binding = false) AppUser viewer, @PathVariable Long orderId, @PathVariable Long bidId,
                Model model) {
        model.addAttribute("conversation", chat.conversation(viewer, orderId, bidId));
        model.addAttribute("orderId", orderId);
        model.addAttribute("bidId", bidId);
        model.addAttribute("reportReasons", ComplaintReason.values());
        return "chat";
    }

    @GetMapping("/messages")
    @ResponseBody
    List<ProjectChatService.MessageView> messages(@ModelAttribute(value = "viewer", binding = false) AppUser viewer,
            @PathVariable Long orderId, @PathVariable Long bidId, @RequestParam(defaultValue = "0") Long after) {
        return chat.since(viewer, orderId, bidId, after);
    }

    @PostMapping
    String send(@ModelAttribute(value = "viewer", binding = false) AppUser viewer, @PathVariable Long orderId, @PathVariable Long bidId,
                @RequestParam String message, RedirectAttributes flash) {
        try {
            chat.send(viewer, orderId, bidId, message);
        } catch (IllegalArgumentException invalid) {
            flash.addFlashAttribute("error", invalid.getMessage());
            flash.addFlashAttribute("draft", message.length() <= 2000 ? message : "");
        }
        return "redirect:/orders/" + orderId + "/bids/" + bidId + "/chat#messages";
    }
}
