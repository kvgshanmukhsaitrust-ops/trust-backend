package com.trustplatform.donation;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DonationRepository extends JpaRepository<Donation, Long> {

    @org.springframework.data.jpa.repository.Query("SELECT d FROM Donation d LEFT JOIN FETCH d.user WHERE d.id = :id")
    Optional<Donation> findByIdWithUser(@org.springframework.data.repository.query.Param("id") Long id);

    /** Loads the campaign too: the receipt prints its title after the session has closed. */
    @org.springframework.data.jpa.repository.Query("SELECT d FROM Donation d LEFT JOIN FETCH d.event WHERE d.id = :id")
    Optional<Donation> findByIdWithEvent(@org.springframework.data.repository.query.Param("id") Long id);

    List<Donation> findByUser_Id(Long userId);

    Page<Donation> findByStatus(DonationStatus status, Pageable pageable);

    List<Donation> findByStatusOrderByCreatedAtDesc(DonationStatus status, Pageable pageable);

    Optional<Donation> findByGatewayOrderId(String gatewayOrderId);

    boolean existsByTransactionId(String transactionId);

    /** Row-locked reads: the browser callback, the webhook and the reconciliation job may confirm one payment at the same moment. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT d FROM Donation d WHERE d.id = :id")
    Optional<Donation> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT d FROM Donation d WHERE d.gatewayOrderId = :orderId")
    Optional<Donation> findByGatewayOrderIdForUpdate(@org.springframework.data.repository.query.Param("orderId") String orderId);

    /** Checkouts closed as unpaid (used to catch a payment that arrived late). */
    List<Donation> findByStatusAndErrorDetailsAndGatewayOrderIdIsNotNullAndCreatedAtAfter(
            DonationStatus status, String errorDetails, java.time.LocalDateTime after);

    Optional<Donation> findByReceiptUuid(String receiptUuid);

    /** Donations still waiting on a gateway outcome (used by the payment reconciliation job). */
    List<Donation> findByStatusAndGatewayOrderIdIsNotNullAndCreatedAtBefore(DonationStatus status, java.time.LocalDateTime before);
}