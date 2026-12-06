package com.trustplatform.email;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import jakarta.mail.internet.MimeMessage;

import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;

    @org.springframework.beans.factory.annotation.Value("${spring.mail.username}")
    private String mailFrom;

    @org.springframework.beans.factory.annotation.Value("${app.mail.from.email:kvgshanmukhsaitrust@gmail.com}")
    private String fromEmail;

    @org.springframework.beans.factory.annotation.Value("${app.mail.from.name:KVG Sai Charitable Trust}")
    private String fromName;

    @org.springframework.beans.factory.annotation.Value("${spring.mail.password}")
    private String mailPassword;

    @org.springframework.beans.factory.annotation.Value("${spring.mail.port:587}")
    private int mailPort;

    @Async("mailExecutor")
    public CompletableFuture<Void> sendEmail(String to, String subject, String body) {
        try {
            sendEmailSync(to, subject, body);
            log.info("Async email delivered successfully to: {}", to);
            return CompletableFuture.completedFuture(null);
        } catch (Exception e) {
            log.error("Async email delivery failed to: {} | subject: '{}' | reason: {}", to, subject, e.getMessage(), e);
            return CompletableFuture.failedFuture(e);
        }
    }

    public void sendEmailSync(String to, String subject, String body) throws Exception {
        String resolvedHost = "unknown";
        if (mailSender instanceof JavaMailSenderImpl) {
            resolvedHost = ((JavaMailSenderImpl) mailSender).getHost();
        }
        if (to == null || to.isBlank()) {
            throw new IllegalArgumentException("Cannot send email: recipient address is empty");
        }
        boolean isBrevoApiKey = mailPassword != null && mailPassword.trim().startsWith("xkeysib-");

        // If password is a Brevo REST API key (starts with xkeysib-), bypass SMTP completely and send via HTTPS API (Port 443)
        if (isBrevoApiKey) {
            sendViaBrevoApi(to, subject, body);
            return;
        }

        log.info("[EmailService] Using provider: SMTP | Sender: {} | Recipient: {} | Subject: {}",
                mailFrom, to.trim(), subject);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            // Use the configured sender address (with display name); the SMTP username is not always an address
            String sender = (fromEmail != null && fromEmail.contains("@")) ? fromEmail.trim() : mailFrom;
            helper.setFrom(sender, fromName != null ? fromName.trim() : "KVG Sai Charitable Trust");
            helper.setTo(to.trim());
            helper.setSubject(subject);

            boolean isHtml = looksLikeHtml(body);
            helper.setText(body, isHtml);

            mailSender.send(message);
            log.info("Email successfully sent synchronously via SMTP to: {}", to);
        } catch (Exception e) {
            log.error("Failed to send email synchronously via SMTP to: {}", to, e);
            throw e;
        }
    }

    private void sendViaBrevoApi(String to, String subject, String body) throws Exception {
        try {
            java.net.URL url = new java.net.URL("https://api.brevo.com/v3/smtp/email");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("accept", "application/json");
            conn.setRequestProperty("api-key", mailPassword.trim());
            conn.setRequestProperty("content-type", "application/json");
            conn.setDoOutput(true);

            boolean isHtml = looksLikeHtml(body);

            // Construct JSON payload securely using centralized sender properties
            String escapedFromEmail = (fromEmail != null && fromEmail.contains("@")) ? fromEmail.trim() : "kvgshanmukhsaitrust@gmail.com";
            String escapedFromName = (fromName != null) ? fromName.trim() : "KVG Sai Charitable Trust";

            log.info("[EmailService] Using provider: BREVO_API | Sender: {} <{}> | Recipient: {} | Subject: {}",
                    escapedFromName, escapedFromEmail, to.trim(), subject);

            String escapedBody = escapeJson(body);
            String escapedSubject = escapeJson(subject);

            String jsonPayload = "{"
                + "\"sender\":{\"name\":\"" + escapeJson(escapedFromName) + "\",\"email\":\"" + escapeJson(escapedFromEmail) + "\"},"
                + "\"to\":[{\"email\":\"" + escapeJson(to.trim()) + "\"}],"
                + "\"subject\":\"" + escapedSubject + "\","
                + (isHtml ? "\"htmlContent\":\"" + escapedBody + "\"" : "\"textContent\":\"" + escapedBody + "\"")
                + "}";

            try (java.io.OutputStream os = conn.getOutputStream()) {
                byte[] input = jsonPayload.getBytes("utf-8");
                os.write(input, 0, input.length);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                java.io.InputStream es = conn.getErrorStream();
                String errorMsg = "";
                if (es != null) {
                    try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(es, "utf-8"))) {
                        StringBuilder response = new StringBuilder();
                        String responseLine;
                        while ((responseLine = br.readLine()) != null) {
                            response.append(responseLine.trim());
                        }
                        errorMsg = response.toString();
                    }
                }
                throw new RuntimeException("Brevo API returned HTTP " + code + ". Response: " + errorMsg);
            }
            log.info("Email successfully sent via Brevo HTTP API to: {}", to);
        } catch (Exception e) {
            log.error("Failed to send email synchronously via Brevo HTTP API to: {}", to, e);
            throw e;
        }
    }

    private static final java.util.regex.Pattern HTML_TAG =
            java.util.regex.Pattern.compile("<\\s*(html|body|div|p|table|h[1-6]|a|br|strong|span)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** True when the body is an HTML document/fragment (matches tags with attributes too, e.g. {@code <html lang="en">}). */
    private static boolean looksLikeHtml(String body) {
        return body != null && HTML_TAG.matcher(body).find();
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '\\': sb.append("\\\\"); break;
                case '"': sb.append("\\\""); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (ch < ' ') {
                        String t = "000" + Integer.toHexString(ch);
                        sb.append("\\u").append(t.substring(t.length() - 4));
                    } else {
                        sb.append(ch);
                    }
            }
        }
        return sb.toString();
    }
}