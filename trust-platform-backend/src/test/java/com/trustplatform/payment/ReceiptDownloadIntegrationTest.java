package com.trustplatform.payment;

import com.trustplatform.donation.*;
import com.trustplatform.event.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Deliberately not @Transactional: a surrounding transaction hides lazy-loading failures that happen in production. */
@SpringBootTest(properties = "app.receipts.storage-path=./target/test-receipts")
@AutoConfigureMockMvc
class ReceiptDownloadIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired DonationRepository donations;
    @Autowired EventRepository events;
    private Event event;
    private Donation donation;

    @BeforeEach
    void paidDonationForACampaign() {
        event = new Event();
        event.setTitle("Free medical camp");
        event.setEventDate(LocalDateTime.now());
        event = events.save(event);
        donation = new Donation();
        donation.setAmount(BigDecimal.valueOf(500));
        donation.setDonorName("Asha");
        donation.setDonorEmail("asha@example.com");
        donation.setStatus(DonationStatus.SUCCESS);
        donation.setReceiptUuid(UUID.randomUUID().toString());
        donation.setEvent(event);
        donation = donations.save(donation);
    }

    @AfterEach
    void cleanUp() {
        donations.deleteById(donation.getId());
        events.deleteById(event.getId());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanDownloadReceiptOfCampaignDonation() throws Exception {
        mockMvc.perform(get("/api/donations/" + donation.getId() + "/receipt"))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }

    @Test
    void donorLinkWorksForCampaignDonation() throws Exception {
        mockMvc.perform(get("/api/donations/receipt/uuid/" + donation.getReceiptUuid()))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF));
    }
}
