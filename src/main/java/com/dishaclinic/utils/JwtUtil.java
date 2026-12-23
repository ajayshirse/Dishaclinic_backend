package com.dishaclinic.utils;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small HS256 token + cookie helper (JDK only, no extra dependency).
 * The token holds just the admin id and the expiry, and travels in an HttpOnly cookie.
 */
@Component
public class JwtUtil {

    public static final String COOKIE_NAME = "disha_token";

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();
    private static final String HEADER = B64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private static final Pattern SUB = Pattern.compile("\"sub\":\"(\\d+)\"");
    private static final Pattern EXP = Pattern.compile("\"exp\":(\\d+)");

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expiration}")
    private long expirationMs;

    @Value("${jwt.remember-expiration}")
    private long rememberMs;

    @Value("${app.cookie.secure}")
    private boolean secureCookie;

    @Value("${app.cookie.same-site}")
    private String sameSite;

    /** Builds the Set-Cookie header value that logs the admin in. "Remember me" makes it a long-lived cookie. */
    public String loginCookie(Long adminId, boolean remember) {
        long ms = remember ? rememberMs : expirationMs;
        String token = create(adminId, Instant.now().plusMillis(ms).getEpochSecond());
        ResponseCookie.ResponseCookieBuilder b = ResponseCookie.from(COOKIE_NAME, token)
                .httpOnly(true).secure(secureCookie).sameSite(sameSite).path("/");
        if (remember) b.maxAge(Duration.ofMillis(ms));   // otherwise a browser-session cookie
        return b.build().toString();
    }

    /** Set-Cookie header value that removes the login cookie. */
    public String logoutCookie() {
        return ResponseCookie.from(COOKIE_NAME, "")
                .httpOnly(true).secure(secureCookie).sameSite(sameSite).path("/").maxAge(Duration.ZERO).build().toString();
    }

    /** The admin id inside a valid, unexpired token, or null for anything else. */
    public Long adminId(String token) {
        try {
            if (token == null || token.length() > 2048) return null;
            String[] p = token.split("\\.", -1);
            if (p.length != 3 || !HEADER.equals(p[0])) return null;
            byte[] given = p[2].getBytes(StandardCharsets.UTF_8);
            byte[] expected = sign(p[0] + "." + p[1]).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(given, expected)) return null;

            String payload = new String(B64D.decode(p[1]), StandardCharsets.UTF_8);
            Matcher sub = SUB.matcher(payload);
            Matcher exp = EXP.matcher(payload);
            if (!sub.find() || !exp.find()) return null;
            if (Instant.now().getEpochSecond() >= Long.parseLong(exp.group(1))) return null;
            return Long.valueOf(sub.group(1));
        } catch (Exception e) {
            return null;
        }
    }

    private String create(Long adminId, long expEpochSeconds) {
        String payload = B64.encodeToString(("{\"sub\":\"" + adminId + "\",\"exp\":" + expEpochSeconds + "}").getBytes(StandardCharsets.UTF_8));
        String unsigned = HEADER + "." + payload;
        return unsigned + "." + sign(unsigned);
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return B64.encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Could not sign token", e);
        }
    }
}
