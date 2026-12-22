package com.trustplatform.payment;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import lombok.RequiredArgsConstructor;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
public class RazorpayClientService {

    private final RazorpayClient razorpayClient;

    public Order createOrder(BigDecimal amount) throws Exception {

        JSONObject options = new JSONObject();
        options.put("amount", amount.multiply(BigDecimal.valueOf(100))); // convert to paise
        options.put("currency", "INR");
        // Take the money as soon as the donor pays; otherwise a payment can sit "authorized" and never complete
        options.put("payment_capture", 1);
        options.put("receipt", "txn_" + System.currentTimeMillis());

        return razorpayClient.orders.create(options);
    }

    public RazorpayClient getRazorpayClient() {
        return razorpayClient;
    }
}