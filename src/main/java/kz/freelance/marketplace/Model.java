package kz.freelance.marketplace;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

@Entity class AppUser {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(nullable=false) String fullName;
 @Column(nullable=false,unique=true) String email;
 @Column(nullable=false) String passwordHash;
 @Column(nullable=false) String role;
 String skills;
 String city;
 Instant suspendedUntil;
 @Column(length=1000) String suspensionReason;
 protected AppUser(){} AppUser(String name,String email,String hash,String role,String skills){this.fullName=name;this.email=email;this.passwordHash=hash;this.role=role;this.skills=skills;}
 public Long getId(){return id;} public String getFullName(){return fullName;} public String getEmail(){return email;} public String getRole(){return role;} public String getSkills(){return skills;}
 public String getCity() {
     return city == null ? "Казахстан" : city;
 }
 public String getSuspensionReason() { return suspensionReason; }
 public Instant getSuspendedUntil() { return suspendedUntil; }
}
@Entity class Category {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @Column(nullable=false,unique=true) String name;
 protected Category(){} Category(String name){this.name=name;}
 public Long getId(){return id;} public String getName(){return name;}
}
@Entity class ProjectOrder {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne(optional=false) AppUser customer;
 @ManyToOne(optional=false) Category category;
 @Column(nullable=false) String title;
 @Column(nullable=false,length=5000) String description;
 @Column(nullable=false,precision=12,scale=2) BigDecimal budget;
 @Column(nullable=false) LocalDate deadline;
 @Column(nullable=false) String status="OPEN";
 String moderationStatus;
 @Column(length=1000) String moderationNote;
 @ManyToOne Bid acceptedBid;
 protected ProjectOrder(){} ProjectOrder(AppUser customer,Category category,String title,String description,BigDecimal budget,LocalDate deadline){this.customer=customer;this.category=category;this.title=title;this.description=description;this.budget=budget;this.deadline=deadline;}
 public Long getId(){return id;} public AppUser getCustomer(){return customer;} public Category getCategory(){return category;} public String getTitle(){return title;} public String getDescription(){return description;} public BigDecimal getBudget(){return budget;} public LocalDate getDeadline(){return deadline;} public String getStatus(){return status;} public Bid getAcceptedBid(){return acceptedBid;}
 public String getModerationStatus() { return moderationStatus == null ? "PENDING" : moderationStatus; }
 public String getModerationNote() { return moderationNote; }
}
@Entity @Table(uniqueConstraints=@UniqueConstraint(columnNames={"order_id","freelancer_id"})) class Bid {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne(optional=false) @JoinColumn(name="order_id") ProjectOrder order;
 @ManyToOne(optional=false) @JoinColumn(name="freelancer_id") AppUser freelancer;
 @Column(nullable=false,precision=12,scale=2) BigDecimal price;
 @Column(nullable=false) LocalDate deadline;
 @Column(nullable=false,length=2000) String message;
 @Column(nullable=false) String status="PENDING";
 protected Bid(){} Bid(ProjectOrder order,AppUser freelancer,BigDecimal price,LocalDate deadline,String message){this.order=order;this.freelancer=freelancer;this.price=price;this.deadline=deadline;this.message=message;}
 public Long getId(){return id;} public ProjectOrder getOrder(){return order;} public AppUser getFreelancer(){return freelancer;} public BigDecimal getPrice(){return price;} public LocalDate getDeadline(){return deadline;} public String getMessage(){return message;} public String getStatus(){return status;}
}
@Entity @Table(uniqueConstraints=@UniqueConstraint(columnNames={"order_id","reviewer_id"})) class Review {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 @ManyToOne(optional=false) @JoinColumn(name="order_id") ProjectOrder order;
 @ManyToOne(optional=false) @JoinColumn(name="reviewer_id") AppUser reviewer;
 @ManyToOne(optional=false) AppUser receiver;
 @Column(nullable=false) int rating;
 @Column(nullable=false,length=2000) String comment;
 protected Review(){} Review(ProjectOrder order,AppUser reviewer,AppUser receiver,int rating,String comment){this.order=order;this.reviewer=reviewer;this.receiver=receiver;this.rating=rating;this.comment=comment;}
 public Long getId(){return id;} public AppUser getReviewer(){return reviewer;} public AppUser getReceiver(){return receiver;} public int getRating(){return rating;} public String getComment(){return comment;}
}
interface UserRepo extends JpaRepository<AppUser,Long> {
    Optional<AppUser> findByEmailIgnoreCase(String email);
    List<AppUser> findByRoleOrderByFullNameAsc(String role);
    Optional<AppUser> findByIdAndRole(Long id, String role);
    List<AppUser> findAllByOrderByIdDesc();
    Optional<AppUser> findByEmailIgnoreCaseAndRoleInAndSuspendedUntilAfter(String email, List<String> roles, Instant now);
    List<AppUser> findByRoleInAndSuspendedUntilAfterOrderBySuspendedUntilAsc(List<String> roles, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from AppUser u where u.id = :id and u.role in ('CUSTOMER', 'FREELANCER')")
    Optional<AppUser> findModeratableForUpdate(@Param("id") Long id);
}
interface CategoryRepo extends JpaRepository<Category,Long>{Optional<Category> findByName(String name);}
interface OrderRepo extends JpaRepository<ProjectOrder, Long> {
    List<ProjectOrder> findByCustomerIdOrderByIdDesc(Long id);
    List<ProjectOrder> findByStatusAndModerationStatusOrderByIdDesc(String status, String moderationStatus);
    List<ProjectOrder> findAllByOrderByIdDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ProjectOrder o where o.id = :id")
    Optional<ProjectOrder> findForUpdate(@Param("id") Long id);
}
interface BidRepo extends JpaRepository<Bid, Long> {
    List<Bid> findByOrderIdOrderByIdDesc(Long id);
    List<Bid> findByFreelancerIdOrderByIdDesc(Long id);
    List<Bid> findByOrderCustomerIdOrderByIdDesc(Long id);
    Optional<Bid> findByOrderIdAndFreelancerId(Long orderId, Long freelancerId);
    boolean existsByOrderIdAndFreelancerId(Long orderId, Long freelancerId);
}
interface ReviewRepo extends JpaRepository<Review,Long> {
    List<Review> findByOrderId(Long id);
    List<Review> findByReceiverIdOrderByIdDesc(Long receiverId);
    boolean existsByOrderIdAndReviewerId(Long orderId, Long reviewerId);
}
