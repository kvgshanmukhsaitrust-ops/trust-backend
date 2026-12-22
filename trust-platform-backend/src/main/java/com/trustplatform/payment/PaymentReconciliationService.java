package com.trustplatform.payment;

import com.razorpay.Payment;
import com.trustplatform.donation.Donation;
import com.trustplatform.donation.DonationRepository;
import com.trustplatform.donation.DonationService;
import com.trustplatform.donation.DonationStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Safety net for donations stuck on PROCESSING.
 *
 * A donation is PROCESSING from the moment checkout opens. It normally becomes SUCCESS through the
 * browser callback (/payments/verify) or the Razorpay webhook. If both are lost (tab closed after a UPI
 * app switch, network drop, webhook misconfiguration) the money is taken but the record never updates.
 * This job asks Razorpay directly for the real outcome of every such order.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentReconciliationService {

    private static final int MIN_AGE_MINUTES = 2;      // give the normal flows time to finish first
    private static final int ABANDON_AFTER_HOURS = 24; // no payment after this long = checkout abandoned
    private static final int RECHECK_ABANDONED_DAYS = 180;

    private final DonationRepository donationRepository;
    private final DonationService donationService;
    private final RazorpayClientService razorpayClientService;

    @Scheduled(fixedDelay = 2 * 60 * 1000L, initialDelay = 60 * 1000L)
    public void reconcileStuckDonations() {
        donationRepository.findByStatusAndGatewayOrderIdIsNotNullAndCreatedAtBefore(
                DonationStatus.PROCESSING, LocalDateTime.now().minusMinutes(MIN_AGE_MINUTES))
                .forEach(this::reconcile);
    }

    /** Once a day, look again at checkouts we closed as unpaid: UPI payments can complete late. */
    @Scheduled(fixedDelay = 24 * 60 * 60 * 1000L, initialDelay = 3 * 60 * 1000L)
    public void recheckAbandonedDonations() {
        donationRepository.findByStatusAndErrorDetailsAndGatewayOrderIdIsNotNullAndCreatedAtAfter(
                DonationStatus.FAILED, DonationService.ABANDONED_CHECKOUT,
                LocalDateTime.now().minusDays(RECHECK_ABANDONED_DAYS))
                .forEach(this::reconcile);
    }

    void reconcile(Donation d) {
        String orderId = d.getGatewayOrderId();
        if (orderId == null || orderId.startsWith("order_mock_")) return;
        try {
            Payment captured = null;
            boolean authorized = false;
            for (Payment p : fetchPayments(orderId)) {
                String status = String.valueOf((Object) p.get("status"));
                if ("captured".equals(status)) { captured = p; break; }
                if ("authorized".equals(status)) authorized = true;
            }
            if (captured != null) {
                donationService.processVerifiedDonation(d.getDonorEmail(), d.getAmount(),
                        String.valueOf((Object) captured.get("id")), orderId, "{}");
                log.warn("[Reconcile] Donation id={} was paid on Razorpay but recorded as {}: marked SUCCESS", d.getId(), d.getStatus());
            } else if (authorized) {
                log.warn("[Reconcile] Donation id={} is authorized but not captured on Razorpay: capture it in the Razorpay dashboard", d.getId());
            } else if (d.getStatus() == DonationStatus.PROCESSING && d.getCreatedAt() != null
                    && d.getCreatedAt().isBefore(LocalDateTime.now().minusHours(ABANDON_AFTER_HOURS))) {
                donationService.markAbandoned(d.getId());
                log.info("[Reconcile] Donation id={} had no payment after {}h: marked FAILED (abandoned)", d.getId(), ABANDON_AFTER_HOURS);
            }
        } catch (Exception e) {
            log.error("[Reconcile] Could not reconcile donation id={} order={}: {}", d.getId(), orderId, e.getMessage());
        }
    }

    List<Payment> fetchPayments(String orderId) throws Exception {
        return razorpayClientService.getRazorpayClient().orders.fetchPayments(orderId);
    }
}
