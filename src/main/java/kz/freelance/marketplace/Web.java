package kz.freelance.marketplace;

import jakarta.servlet.DispatcherType;
import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.boot.CommandLineRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Configuration class SecurityConfig {
 @Bean PasswordEncoder passwordEncoder(){return new BCryptPasswordEncoder();}
 @Bean SecurityFilterChain security(HttpSecurity http, AccountSuspension suspensions) throws Exception {
     return http.authorizeHttpRequests(access -> access
         .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
         .requestMatchers("/login", "/register", "/css/**", "/js/**").permitAll()
         .requestMatchers(HttpMethod.GET, "/").permitAll()
         .requestMatchers("/admin", "/admin/**").hasRole("ADMIN")
         .requestMatchers(HttpMethod.POST, "/orders").hasRole("CUSTOMER")
         .requestMatchers(HttpMethod.POST, "/orders/*/complaints", "/orders/*/bids/*/chat/complaints").hasAnyRole("CUSTOMER", "FREELANCER")
         .anyRequest().authenticated())
         .formLogin(login -> login.loginPage("/login").defaultSuccessUrl("/", true).permitAll())
         .logout(logout -> logout.logoutSuccessUrl("/"))
         .addFilterAfter(new SuspensionFilter(suspensions), AnonymousAuthenticationFilter.class)
         .build();
 }
 @Bean @Order(0) CommandLineRunner seed(CategoryRepo categories){return args->{for(String name:new String[]{"Веб-разработка","Дизайн","Переводы","Презентации","Маркетинг"})if(categories.findByName(name).isEmpty())categories.save(new Category(name));};}
}
@Controller class MarketplaceController {
 private final MarketplaceService service;
 private final ModerationService moderation;
 private final ProjectChatService chats;
 private final boolean demo;

 MarketplaceController(MarketplaceService service, ModerationService moderation, ProjectChatService chats,
                       @Value("${freelancekz.demo:false}") boolean demo) {
     this.service = service;
     this.moderation = moderation;
     this.chats = chats;
     this.demo = demo;
 }

 @ModelAttribute void common(Model model, Principal principal) {
     if (principal != null) model.addAttribute("me", service.current(principal.getName()));
     model.addAttribute("demo", demo);
 }
 @GetMapping("/") String home(Model model) {
     AppUser viewer = (AppUser) model.getAttribute("me");
     if (viewer == null) {
         model.addAttribute("page", "welcome");
         return "page";
     }
     if (viewer.role.equals("ADMIN")) return "redirect:/admin";
     return market(model);
 }

 @GetMapping("/market") String market(Model model) {
     model.addAttribute("page", "home");
     model.addAttribute("categories", service.categories());
     model.addAttribute("orders", service.openOrders().stream().limit(3).toList());
     return "page";
 }

 @GetMapping("/orders") String orders(@RequestParam(defaultValue = "") String q,
         @RequestParam(required = false) Long category, @RequestParam(required = false) BigDecimal maxBudget,
         Model model) {
     model.addAttribute("page", "orders");
     model.addAttribute("query", q);
     model.addAttribute("selectedCategory", category);
     model.addAttribute("maxBudget", maxBudget);
     model.addAttribute("categories", service.categories());
     model.addAttribute("orders", service.searchOrders(q, category, maxBudget));
     return "page";
 }

 @GetMapping("/talent") String talent(@RequestParam(defaultValue = "") String q,
         @RequestParam(defaultValue = "") String city, Model model) {
     model.addAttribute("page", "talent");
     model.addAttribute("query", q);
     model.addAttribute("selectedCity", city);
     model.addAttribute("cityOptions", MarketplaceService.KZ_CITIES);
     model.addAttribute("profiles", service.searchTalent(q, city));
     return "page";
 }

 @GetMapping("/talent/{id}") String talentProfile(@PathVariable Long id, Model model) {
     AppUser profile = service.talentProfile(id)
         .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
     model.addAttribute("page", "profile");
     model.addAttribute("profile", profile);
     model.addAttribute("profileReviews", service.talentReviews(id));
     return "page";
 }
 @GetMapping("/messages") String inbox(Model model) {
     AppUser viewer = (AppUser) model.getAttribute("me");
     if (viewer.getRole().equals("ADMIN")) return "redirect:/admin";
     model.addAttribute("page", "inbox");
     model.addAttribute("threads", chats.inbox(viewer));
     return "page";
 }
 @GetMapping("/orders/{id}") String order(@PathVariable Long id, Model model) {
     AppUser viewer = (AppUser) model.getAttribute("me");
     ProjectOrder order = service.visibleOrder(id, viewer);
     boolean owner = viewer != null && viewer.id.equals(order.customer.id);
     Bid viewerBid = viewer != null && viewer.role.equals("FREELANCER")
         ? service.myBid(id, viewer.id).orElse(null) : null;

     model.addAttribute("page", "order");
     model.addAttribute("order", order);
     model.addAttribute("owner", owner);
     model.addAttribute("viewerBid", viewerBid);
     model.addAttribute("bids", owner ? service.orderBids(id) : List.of());
     model.addAttribute("reviews", service.orderReviews(id));
     model.addAttribute("reportReasons", ComplaintReason.values());
     return "page";
 }
 @GetMapping("/register") String register(Model m){m.addAttribute("page","register");m.addAttribute("cityOptions", MarketplaceService.KZ_CITIES);return "page";}
 @PostMapping("/register") String registerPost(@RequestParam String fullName,@RequestParam String email,@RequestParam String password,@RequestParam String role,@RequestParam(defaultValue="") String skills,@RequestParam String city,RedirectAttributes f){try{service.register(fullName,email,password,role,skills,city);return "redirect:/login?registered";}catch(IllegalArgumentException e){f.addFlashAttribute("error",e.getMessage());return "redirect:/register";}}
 @GetMapping("/login") String login(Model m){m.addAttribute("page","login");return "page";}
 @GetMapping("/dashboard") String dashboard(Principal p,Model m){AppUser u=service.current(p.getName());if(u.role.equals("ADMIN"))return "redirect:/admin";m.addAttribute("page","dashboard");m.addAttribute("myOrders",service.myOrders(u.id));m.addAttribute("myBids",service.myBids(u.id));m.addAttribute("categories",service.categories());m.addAttribute("cityOptions", MarketplaceService.KZ_CITIES);m.addAttribute("myComplaints",moderation.myComplaints(u));return "page";}
 @PostMapping("/dashboard/profile") String updateProfile(Principal principal, @RequestParam String city,
         @RequestParam(defaultValue = "") String skills, RedirectAttributes flash) {
     try {
         service.updateProfile(principal.getName(), city, skills);
         flash.addFlashAttribute("success", "Профиль обновлён.");
     } catch (IllegalArgumentException e) {
         flash.addFlashAttribute("error", e.getMessage());
     }
     return "redirect:/dashboard#profile-settings";
 }
 @PostMapping("/orders") String create(Principal p,@RequestParam Long categoryId,@RequestParam String title,@RequestParam String description,@RequestParam BigDecimal budget,@RequestParam LocalDate deadline,RedirectAttributes f){try{return "redirect:/orders/"+service.create(service.current(p.getName()),categoryId,title,description,budget,deadline).id;}catch(RuntimeException e){f.addFlashAttribute("error",e.getMessage());return "redirect:/dashboard";}}
 @PostMapping("/orders/{id}/bids") String bid(Principal p,@PathVariable Long id,@RequestParam BigDecimal price,@RequestParam LocalDate deadline,@RequestParam String message,RedirectAttributes f){try{service.bid(service.current(p.getName()),id,price,deadline,message);}catch(RuntimeException e){f.addFlashAttribute("error",e.getMessage());}return "redirect:/orders/"+id;}
 @PostMapping("/orders/{id}/accept/{bidId}") String accept(Principal p,@PathVariable Long id,@PathVariable Long bidId,RedirectAttributes f){try{service.accept(service.current(p.getName()),id,bidId);}catch(RuntimeException e){f.addFlashAttribute("error",e.getMessage());}return "redirect:/orders/"+id;}
 @PostMapping("/orders/{id}/status") String status(Principal p,@PathVariable Long id,@RequestParam String status,RedirectAttributes f){try{service.status(service.current(p.getName()),id,status);}catch(RuntimeException e){f.addFlashAttribute("error",e.getMessage());}return "redirect:/orders/"+id;}
 @PostMapping("/orders/{id}/reviews") String review(Principal p,@PathVariable Long id,@RequestParam int rating,@RequestParam String comment,RedirectAttributes f){try{service.review(service.current(p.getName()),id,rating,comment);}catch(RuntimeException e){f.addFlashAttribute("error",e.getMessage());}return "redirect:/orders/"+id;}
}
