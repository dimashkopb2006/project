package kz.freelance.marketplace;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

@Entity
@Table(indexes = @Index(name = "ix_message_bid_id", columnList = "bid_id,id"))
class ProjectMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "bid_id", nullable = false)
    private Bid bid;

    @ManyToOne(optional = false)
    private AppUser sender;

    @Column(nullable = false, length = 2000)
    private String body;

    @Column(nullable = false)
    private Instant sentAt;

    protected ProjectMessage() {}

    ProjectMessage(Bid bid, AppUser sender, String body) {
        this.bid = bid;
        this.sender = sender;
        this.body = body;
        sentAt = Instant.now();
    }

    Long id() { return id; }
    AppUser sender() { return sender; }
    String body() { return body; }
    Instant sentAt() { return sentAt; }
}

interface ProjectMessageRepo extends JpaRepository<ProjectMessage, Long> {
    List<ProjectMessage> findTop100ByBidIdOrderByIdDesc(Long bidId);
    List<ProjectMessage> findTop100ByBidIdAndIdGreaterThanOrderByIdAsc(Long bidId, Long after);
}
