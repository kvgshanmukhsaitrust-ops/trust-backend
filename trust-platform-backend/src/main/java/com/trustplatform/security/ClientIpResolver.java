package com.trustplatform.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The visitor's real IP. The API sits behind Cloudflare, which always sets CF-Connecting-IP itself, overwriting
 * anything the visitor sent. X-Forwarded-For must not be read directly: its first entry is visitor-controlled, and
 * the last one is a Cloudflare edge server that changes between connections.
 */
public final class ClientIpResolver {

    private ClientIpResolver() {}

    public static String resolve(HttpServletRequest request) {
        String cloudflareIp = request.getHeader("CF-Connecting-IP");
        if (cloudflareIp != null && !cloudflareIp.isBlank()) return cloudflareIp.trim();
        return request.getRemoteAddr();
    }
}
