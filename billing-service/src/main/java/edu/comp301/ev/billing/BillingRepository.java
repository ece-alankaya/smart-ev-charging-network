package edu.comp301.ev.billing;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;

interface BillingRepository extends CrudRepository<Bill, Long> {
    Optional<Bill> findBySessionId(long sessionId);
    List<Bill> findByUserIdOrderByCreatedAtDescIdDesc(long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bill b where b.id = :id")
    Optional<Bill> findForUpdate(long id);
}

@Entity
@Table(name = "bills")
class Bill {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    long sessionId;
    long reservationId;
    long userId;
    @Column(precision = 18, scale = 3)
    BigDecimal energyKwh;
    @Column(precision = 18, scale = 4)
    BigDecimal pricePerKwh;
    @Column(precision = 32, scale = 2)
    BigDecimal amount;
    String currency;
    String status;
    Instant createdAt;
    Instant paidAt;
    @Version
    long version;
    String businessHash;

    protected Bill() {}

    BillDto dto() {
        return new BillDto(id, sessionId, reservationId, userId, energyKwh, pricePerKwh, amount,
                currency, status, createdAt, paidAt);
    }
}
