package com.trustplatform.payment;

import com.razorpay.Payment;
import com.trustplatform.donation.*;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentReconciliationServiceTest {

    private final DonationService donationService = mock(DonationService.class);

    private void reconcile(DonationStatus status, String razorpayStatus) throws Exception {
        PaymentReconciliationService service = spy(new PaymentReconciliationService(
                mock(DonationRepository.class), donationService, mock(RazorpayClientService.class)));
        doReturn(razorpayStatus == null ? List.of()
                : List.of(new Payment(new JSONObject().put("id", "pay_1").put("status", razorpayStatus))))
                .when(service).fetchPayments("order_1");
        Donation d = spy(new Donation());
        d.setId(7L);
        d.setAmount(BigDecimal.TEN);
        d.setDonorEmail("a@example.com");
        d.setGatewayOrderId("order_1");
        d.setStatus(status);
        doReturn(LocalDateTime.now().minusDays(2)).when(d).getCreatedAt();
        service.reconcile(d);
    }

    @Test
    void paidDonationsAreConfirmedEvenAfterBeingClosed() throws Exception {
        reconcile(DonationStatus.PROCESSING, "captured");
        reconcile(DonationStatus.FAILED, "captured");
        verify(donationService, times(2)).processVerifiedDonation(any(), any(), eq("pay_1"), eq("order_1"), any());
    }

    @Test
    void authorizedMoneyIsNeverMarkedFailed() throws Exception {
        reconcile(DonationStatus.PROCESSING, "authorized");
        verifyNoInteractions(donationService);
    }

    @Test
    void unpaidCheckoutIsClosed() throws Exception {
        reconcile(DonationStatus.PROCESSING, null);
        verify(donationService).markAbandoned(7L);
    }
}
