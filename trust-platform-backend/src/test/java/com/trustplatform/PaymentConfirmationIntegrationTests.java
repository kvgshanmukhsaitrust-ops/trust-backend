package com.trustplatform;

import com.trustplatform.auth.AuthService;
import com.trustplatform.donation.*;
import com.trustplatform.email.EmailService;
import com.trustplatform.user.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "razorpay.webhook-secret=test_webhook_secret")
@AutoConfigureMockMvc
@Transactional
class PaymentConfirmationIntegrationTests {

    @Autowired MockMvc mockMvc;
    @Autowired DonationRepository donations;
    @Autowired UserRepository users;
    @Autowired AuthService authService;
    @Autowired PasswordEncoder encoder;
    @MockBean EmailService emailService;

    private Donation donation(DonationStatus status) {
        Donation d = new Donation();
        d.setAmount(BigDecimal.valueOf(500));
        d.setDonorName("Asha");
        d.setDonorEmail("asha@example.com");
        d.setStatus(status);
        d.setGatewayOrderId("order_" + UUID.randomUUID());
        d.setReceiptUuid(UUID.randomUUID().toString());
        return donations.saveAndFlush(d);
    }

    /** Same top-level shape Razorpay documents: there is no "id" in the body. */
    private void sendCaptured(Donation d, String eventId) throws Exception {
        String body = """
            {"entity":"event","account_id":"acc_1","event":"payment.captured","contains":["payment"],
             "payload":{"payment":{"entity":{"id":"pay_%s","amount":50000,"order_id":"%s","email":null}}},"created_at":1}
            """.formatted(d.getId(), d.getGatewayOrderId());
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test_webhook_secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        mockMvc.perform(post("/api/payments/webhook").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Razorpay-Signature", signature).header("X-Razorpay-Event-Id", eventId))
                .andExpect(status().isOk());
    }

    @Test
    void razorpayWebhookConfirmsAStuckDonationAndEmailsOneReceipt() throws Exception {
        Donation d = donation(DonationStatus.PROCESSING);
        sendCaptured(d, "evt_" + UUID.randomUUID());
        sendCaptured(d, "evt_" + UUID.randomUUID());
        assertEquals(DonationStatus.SUCCESS, donations.findById(d.getId()).orElseThrow().getStatus());
        verify(emailService, times(1)).sendEmail(eq("asha@example.com"), contains("Donation Receipt"), anyString());
    }

    @Test
    void repeatedWebhookDoesNotUndoARefund() throws Exception {
        Donation d = donation(DonationStatus.REFUNDED);
        sendCaptured(d, "evt_" + UUID.randomUUID());
        assertEquals(DonationStatus.REFUNDED, donations.findById(d.getId()).orElseThrow().getStatus());
    }

    @Test
    void noReceiptUntilPaid() throws Exception {
        for (DonationStatus s : new DonationStatus[]{DonationStatus.PENDING, DonationStatus.PROCESSING, DonationStatus.FAILED}) {
            mockMvc.perform(get("/api/donations/receipt/uuid/" + donation(s).getReceiptUuid())).andExpect(status().isBadRequest());
        }
    }

    @Test
    @WithMockUser(username = "v@example.com", authorities = {"READ_CONTENT", "SUBMIT_VOLUNTEER"})
    void volunteersCannotCheckInOrOut() throws Exception {
        mockMvc.perform(post("/api/volunteers/999999999/check-in")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/volunteers/999999999/check-out")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "a@example.com", authorities = "MANAGE_MEMBERS")
    void adminsCanReachCheckIn() throws Exception {
        mockMvc.perform(post("/api/volunteers/999999999/check-in")).andExpect(status().isNotFound());
    }

    @Test
    void loginIsBlockedAfterTenAttemptsPerVisitor() throws Exception {
        String visitor = "198.51.100.7";
        for (int i = 0; i < 10; i++) login(visitor, "10.0.0." + i).andExpect(status().isBadRequest());
        login(visitor, "10.0.0.99").andExpect(status().isTooManyRequests());
        login("198.51.100.8", "10.0.0.99").andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/auth/me").header("CF-Connecting-IP", visitor)).andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions login(String ip, String forwarded) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{")
                .header("CF-Connecting-IP", ip).header("X-Forwarded-For", forwarded));
    }

    @Test
    void googleSignInTakesOverAnUnverifiedPasswordAccount() {
        User u = users.saveAndFlush(User.builder().fullName("X").email("own@example.com").role(Role.USER)
                .password(encoder.encode("Someone3lse!")).build());
        User signedIn = authService.oauthProvision("own@example.com", "Owner");
        assertEquals(u.getId(), signedIn.getId());
        assertEquals(AuthProvider.GOOGLE, signedIn.getAuthProvider());
        assertFalse(encoder.matches("Someone3lse!", signedIn.getPassword()));
        String afterFirst = signedIn.getPassword();
        assertEquals(afterFirst, authService.oauthProvision("own@example.com", "Owner").getPassword());
    }

    @Test
    void forgotPasswordContactAndSignupSendEmail() throws Exception {
        String ip = "198.51.100.9";
        mockMvc.perform(post("/api/auth/register").header("CF-Connecting-IP", ip).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"N\",\"email\":\"new@example.com\",\"password\":\"Passw0rd!\"}")).andExpect(status().isOk());
        verify(emailService).sendEmail(eq("new@example.com"), contains("Welcome"), anyString());
        mockMvc.perform(post("/api/auth/forgot-password").header("CF-Connecting-IP", ip).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"new@example.com\"}")).andExpect(status().isOk());
        verify(emailService).sendEmail(eq("new@example.com"), contains("Password Reset"), contains("/forgot-password?token="));
        mockMvc.perform(post("/api/messages").header("CF-Connecting-IP", ip).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"C\",\"email\":\"c@example.com\",\"message\":\"Hi\"}")).andExpect(status().isOk());
        verify(emailService).sendEmail(eq("c@example.com"), contains("Thank you"), anyString());
    }

    @Test
    void wrongInputGivesClientErrorsWithMatchingBodies() throws Exception {
        mockMvc.perform(get("/api/events/abc")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/auth/verify")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/success-stories/999999999")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.status").value(404));
    }
}
