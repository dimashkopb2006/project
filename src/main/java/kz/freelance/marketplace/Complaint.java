package kz.freelance.marketplace;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.LockModeType;
import jakarta.persistence.ManyToOne;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

@Entity
class Complaint {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) private ProjectOrder project;
    @ManyToOne(optional = false) private AppUser reporter;
    @ManyToOne private Bid conversation;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private ComplaintReason reason;
    @Column(nullable = false, length = 2000) private String details;
    @Column(nullable = false) private Instant submittedAt = Instant.now();
    @Column(length = 1000) private String resolution;

    protected Complaint() {}

    Complaint(ProjectOrder project, AppUser reporter, Bid conversation, ComplaintReason reason, String details) {
        this.project = project;
        this.reporter = reporter;
        this.conversation = conversation;
        this.reason = reason;
        this.details = details;
    }

    public Long getId() { return id; }
    public ProjectOrder getProject() { return project; }
    public AppUser getReporter() { return reporter; }
    public Bid getConversation() { return conversation; }
    public ComplaintReason getReason() { return reason; }
    public String getDetails() { return details; }
    public String getResolution() { return resolution; }
    public boolean isClosed() { return resolution != null; }
    public AppUser getReportedFreelancer() {
        return conversation != null && reporter.getId().equals(project.getCustomer().getId())
            ? conversation.getFreelancer() : null;
    }
    void resolve(String note) { resolution = note; }
}

enum ComplaintReason {
    FRAUD("Мошенничество или подозрительная оплата"),
    ABUSE("Оскорбления или угрозы"),
    SPAM("Спам или реклама"),
    MISLEADING("Недостоверные условия"),
    OTHER("Другая причина");

    private final String label;
    ComplaintReason(String label) { this.label = label; }
    public String getLabel() { return label; }
}

interface ComplaintRepo extends JpaRepository<Complaint, Long> {
    List<Complaint> findAllByOrderByIdDesc();
    List<Complaint> findByReporterIdOrderByIdDesc(Long reporterId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Complaint c where c.id = :id")
    Optional<Complaint> findForUpdate(@Param("id") Long id);
}
