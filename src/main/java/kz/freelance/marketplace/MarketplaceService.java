package kz.freelance.marketplace;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service class MarketplaceService implements UserDetailsService {
 static final List<String> KZ_CITIES = List.of(
     "Алматы", "Астана", "Шымкент", "Актау", "Актобе", "Атырау", "Караганда",
     "Кокшетау", "Конаев", "Костанай", "Кызылорда", "Павлодар", "Петропавловск",
     "Семей", "Талдыкорган", "Тараз", "Туркестан", "Уральск", "Усть-Каменогорск",
     "Жезказган", "Другой город Казахстана"
 );
 private final UserRepo users; private final CategoryRepo categories; private final OrderRepo orders; private final BidRepo bids; private final ReviewRepo reviews; private final PasswordEncoder encoder;
 private final String reservedAdminEmail;
 MarketplaceService(UserRepo users,CategoryRepo categories,OrderRepo orders,BidRepo bids,ReviewRepo reviews,
         PasswordEncoder encoder,@Value("${FREELANCEKZ_ADMIN_EMAIL:}") String adminEmail) {
     this.users=users;this.categories=categories;this.orders=orders;this.bids=bids;this.reviews=reviews;this.encoder=encoder;
     reservedAdminEmail = adminEmail.strip().toLowerCase(Locale.ROOT);
 }
 @Override public org.springframework.security.core.userdetails.UserDetails loadUserByUsername(String email){AppUser u=users.findByEmailIgnoreCase(email).orElseThrow(()->new UsernameNotFoundException(email));return org.springframework.security.core.userdetails.User.withUsername(u.email).password(u.passwordHash).roles(u.role).build();}
 AppUser current(String email){return users.findByEmailIgnoreCase(email).orElseThrow();}
 List<Category> categories(){return categories.findAll();}
 List<ProjectOrder> openOrders(){return orders.findByStatusAndModerationStatusOrderByIdDesc("OPEN", "APPROVED");}
 List<ProjectOrder> searchOrders(String query, Long categoryId, BigDecimal maxBudget) {
     return openOrders().stream()
         .filter(order -> matches(query, order.title, order.description, order.category.name))
         .filter(order -> categoryId == null || order.category.id.equals(categoryId))
         .filter(order -> maxBudget == null || order.budget.compareTo(maxBudget) <= 0)
         .toList();
 }

 List<AppUser> searchTalent(String query, String city) {
     Instant now = Instant.now();
     return users.findByRoleOrderByFullNameAsc("FREELANCER").stream()
         .filter(person -> person.getSuspendedUntil() == null || !person.getSuspendedUntil().isAfter(now))
         .filter(person -> city.isBlank() || city.equals(person.getCity()))
         .filter(person -> matches(query, person.fullName, person.skills))
         .toList();
 }

 Optional<AppUser> talentProfile(Long id) {
     return users.findByIdAndRole(id, "FREELANCER")
         .filter(person -> person.getSuspendedUntil() == null || !person.getSuspendedUntil().isAfter(Instant.now()));
 }
 List<Review> talentReviews(Long id) { return reviews.findByReceiverIdOrderByIdDesc(id); }

 private static boolean matches(String query, String... values) {
     String term = query.strip().toLowerCase(Locale.ROOT);
     if (term.isEmpty()) return true;
     for (String value : values) {
         if (value != null && value.toLowerCase(Locale.ROOT).contains(term)) return true;
     }
     return false;
 }
 List<ProjectOrder> myOrders(Long id){return orders.findByCustomerIdOrderByIdDesc(id);}
 List<Bid> myBids(Long id){return bids.findByFreelancerIdOrderByIdDesc(id);}
 Optional<Bid> myBid(Long orderId, Long freelancerId) {
     return bids.findByOrderIdAndFreelancerId(orderId, freelancerId);
 }
 List<Bid> orderBids(Long id){return bids.findByOrderIdOrderByIdDesc(id);}
 List<Review> orderReviews(Long id){return reviews.findByOrderId(id);}
 ProjectOrder visibleOrder(Long id, AppUser viewer) {
     ProjectOrder order = orders.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
     if (!order.getModerationStatus().equals("APPROVED") && !viewer.role.equals("ADMIN")
         && !order.getCustomer().getId().equals(viewer.id) && !bids.existsByOrderIdAndFreelancerId(id, viewer.id)) {
         throw new ResponseStatusException(HttpStatus.NOT_FOUND);
     }
     return order;
 }

 private ProjectOrder orderForUpdate(Long id) {
     return orders.findForUpdate(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
 }
 @Transactional AppUser register(String name, String email, String password, String role, String skills, String city) {
     email = email.strip().toLowerCase(Locale.ROOT);
     require(KZ_CITIES.contains(city), "Выберите город Казахстана.");
     require(!name.isBlank() && name.length() <= 255 && email.contains("@") && email.length() <= 255
         && password.length() >= 8 && password.getBytes(StandardCharsets.UTF_8).length <= 72
         && List.of("CUSTOMER", "FREELANCER").contains(role) && skills.length() <= 255 && !email.equals(reservedAdminEmail)
         && users.findByEmailIgnoreCase(email).isEmpty(), "Проверьте данные регистрации.");
     AppUser user = new AppUser(name.strip(), email, encoder.encode(password), role, skills.strip());
     user.city = city;
     return users.save(user);
 }

 @Transactional void updateProfile(String email, String city, String skills) {
     require(KZ_CITIES.contains(city) && skills.length() <= 255, "Проверьте город и навыки.");
     AppUser user = current(email);
     user.city = city;
     if (user.role.equals("FREELANCER")) user.skills = skills.strip();
 }
 @Transactional ProjectOrder create(AppUser u,Long categoryId,String title,String description,BigDecimal budget,LocalDate deadline){require(u.role.equals("CUSTOMER")&&!title.isBlank()&&title.length()<=255&&!description.isBlank()&&description.length()<=5000&&budget.signum()>0&&!deadline.isBefore(LocalDate.now()),"Проверьте поля заказа.");return orders.save(new ProjectOrder(u,categories.findById(categoryId).orElseThrow(),title,description,budget,deadline));}
 @Transactional void bid(AppUser u,Long id,BigDecimal price,LocalDate deadline,String message){ProjectOrder o=orderForUpdate(id);require(u.role.equals("FREELANCER")&&!o.customer.id.equals(u.id)&&o.status.equals("OPEN")&&o.getModerationStatus().equals("APPROVED")&&!bids.existsByOrderIdAndFreelancerId(id,u.id),"Отклик доступен только на одобренный открытый заказ.");require(price.signum()>0&&!deadline.isBefore(LocalDate.now())&&!message.isBlank()&&message.length()<=2000,"Проверьте поля отклика.");bids.save(new Bid(o,u,price,deadline,message));}
 @Transactional void accept(AppUser u,Long id,Long bidId){ProjectOrder o=orderForUpdate(id);Bid b=bids.findById(bidId).orElseThrow();require(o.customer.id.equals(u.id)&&o.status.equals("OPEN")&&o.getModerationStatus().equals("APPROVED")&&b.order.id.equals(id),"Выбор исполнителя недоступен.");o.acceptedBid=b;o.status="IN_PROGRESS";b.status="ACCEPTED";for(Bid other:orderBids(id))if(!other.id.equals(bidId))other.status="REJECTED";}
 @Transactional void status(AppUser u,Long id,String next){ProjectOrder o=orderForUpdate(id);boolean owner=o.customer.id.equals(u.id);boolean worker=o.acceptedBid!=null&&o.acceptedBid.freelancer.id.equals(u.id);require((owner||worker)&&next.equals("COMPLETED")&&o.status.equals("IN_PROGRESS")||owner&&next.equals("CANCELLED")&&o.status.equals("OPEN"),"Изменение статуса недоступно.");o.status=next;}
 @Transactional void review(AppUser u,Long id,int rating,String comment){ProjectOrder o=orderForUpdate(id);boolean owner=o.customer.id.equals(u.id);boolean worker=o.acceptedBid!=null&&o.acceptedBid.freelancer.id.equals(u.id);require(o.status.equals("COMPLETED")&&(owner||worker)&&!reviews.existsByOrderIdAndReviewerId(id,u.id)&&rating>=1&&rating<=5&&!comment.isBlank()&&comment.length()<=2000,"Отзыв недоступен.");reviews.save(new Review(o,u,owner?o.acceptedBid.freelancer:o.customer,rating,comment));}
 static void require(boolean ok,String message){if(!ok)throw new IllegalArgumentException(message);}
}
