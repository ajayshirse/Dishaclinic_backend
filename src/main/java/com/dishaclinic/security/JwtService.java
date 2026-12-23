package com.dishaclinic.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small HS256 token + cookie helper (JDK only, no extra dependency).
 *
 * Two kinds of token, both sent only in HttpOnly cookies:
 *  - ACCESS token  (cookie "disha_token", short life, default 15 minutes) - sent with every API call.
 *  - REFRESH token (cookie "disha_refresh", long life, default 7 days / 30 days with "Remember me") - sent only to /api/auth/*,
 *    and used only by POST /api/auth/refresh to get a new access token.
 * A refresh token can never be used as an access token and the other way round (the "use" claim is checked).
 */
@Service
public class JwtService {

    public static final String COOKIE_NAME = "disha_token";            // access token
    public static final String REFRESH_COOKIE_NAME = "disha_refresh";  // refresh token
    private static final String REFRESH_COOKIE_PATH = "/api/auth";

    private static final String USE_ACCESS = "access";
    private static final String USE_REFRESH = "refresh";

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();
    private static final String HEADER = B64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private static final Pattern SUB = Pattern.compile("\"sub\":\"(\\d+)\"");
    private static final Pattern EXP = Pattern.compile("\"exp\":(\\d+)");
    private static final Pattern VER = Pattern.compile("\"ver\":(\\d+)");
    private static final Pattern USE = Pattern.compile("\"use\":\"(access|refresh)\"");

    /** What a valid token says: who, which password-version it was issued under, and when it expires. */
    public record Claims(Long adminId, int version, long exp) { }

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.access-expiration}")
    private long accessMs;

    @Value("${jwt.refresh-expiration}")
    private long refreshMs;

    @Value("${jwt.remember-expiration}")
    private long rememberMs;

    @Value("${app.cookie.secure}")
    private boolean secureCookie;

    @Value("${app.cookie.same-site}")
    private String sameSite;

    // ---------------------------------------------------------------- cookies

    /** Set-Cookie header values for a fresh login: the access cookie and the refresh cookie. "Remember me" makes the refresh cookie long-lived. */
    public List<String> loginCookies(Long adminId, int version, boolean remember) {
        long refreshExp = Instant.now().plusMillis(remember ? rememberMs : refreshMs).getEpochSecond();
        return List.of(accessCookie(adminId, version), refreshCookie(adminId, version, refreshExp, remember));
    }

    /** A new access cookie (used by /api/auth/refresh). The access cookie is always a short-lived cookie. */
    public String accessCookie(Long adminId, int version) {
        String token = create(adminId, version, Instant.now().plusMillis(accessMs).getEpochSecond(), USE_ACCESS);
        return ResponseCookie.from(COOKIE_NAME, token)
                .httpOnly(true).secure(secureCookie).sameSite(sameSite).path("/").maxAge(Duration.ofMillis(accessMs)).build().toString();
    }

    /**
     * New cookies for the device that just changed its password: a new access token and a new refresh token that keep the old refresh
     * expiry (a "Remember me" login stays long-lived), both with the new version number so every other device is signed out.
     */
    public List<String> reissueCookies(String oldRefreshToken, Long adminId, int version) {
        Claims old = refreshClaims(oldRefreshToken);
        long exp = old != null ? old.exp() : Instant.now().plusMillis(refreshMs).getEpochSecond();
        long remaining = exp - Instant.now().getEpochSecond();
        boolean remember = remaining * 1000 > refreshMs;   // it was a "Remember me" login
        return List.of(accessCookie(adminId, version), refreshCookie(adminId, version, exp, remember));
    }

    /** Set-Cookie header values that remove both login cookies. */
    public List<String> logoutCookies() {
        return List.of(
                ResponseCookie.from(COOKIE_NAME, "")
                        .httpOnly(true).secure(secureCookie).sameSite(sameSite).path("/").maxAge(Duration.ZERO).build().toString(),
                ResponseCookie.from(REFRESH_COOKIE_NAME, "")
                        .httpOnly(true).secure(secureCookie).sameSite(sameSite).path(REFRESH_COOKIE_PATH).maxAge(Duration.ZERO).build().toString());
    }

    private String refreshCookie(Long adminId, int version, long expEpochSeconds, boolean remember) {
        ResponseCookie.ResponseCookieBuilder b = ResponseCookie.from(REFRESH_COOKIE_NAME, create(adminId, version, expEpochSeconds, USE_REFRESH))
                .httpOnly(true).secure(secureCookie).sameSite(sameSite).path(REFRESH_COOKIE_PATH);
        if (remember) b.maxAge(Duration.ofSeconds(Math.max(0, expEpochSeconds - Instant.now().getEpochSecond())));   // otherwise a browser-session cookie
        return b.build().toString();
    }

    // ---------------------------------------------------------------- reading tokens

    /** The admin id inside a valid, unexpired ACCESS token, or null for anything else. */
    public Long adminId(String token) {
        Claims c = claims(token);
        return c == null ? null : c.adminId();
    }

    /** The claims of a valid, unexpired ACCESS token, or null for anything else (a refresh token is rejected here). */
    public Claims claims(String token) {
        return parse(token, USE_ACCESS);
    }

    /** The claims of a valid, unexpired REFRESH token, or null for anything else (an access token is rejected here). */
    public Claims refreshClaims(String token) {
        return parse(token, USE_REFRESH);
    }

    /** Tokens from before this change have no "use" claim and count as access tokens, with version 0 if they have no version either. */
    private Claims parse(String token, String expectedUse) {
        try {
            if (token == null || token.length() > 2048) return null;
            String[] p = token.split("\\.", -1);
            if (p.length != 3 || !HEADER.equals(p[0])) return null;
            byte[] given = p[2].getBytes(StandardCharsets.UTF_8);
            byte[] expected = sign(p[0] + "." + p[1]).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(given, expected)) return null;

            String payload = new String(B64D.decode(p[1]), StandardCharsets.UTF_8);
            Matcher use = USE.matcher(payload);
            String actualUse = use.find() ? use.group(1) : USE_ACCESS;
            if (!expectedUse.equals(actualUse)) return null;

            Matcher sub = SUB.matcher(payload);
            Matcher exp = EXP.matcher(payload);
            if (!sub.find() || !exp.find()) return null;
            long expiry = Long.parseLong(exp.group(1));
            if (Instant.now().getEpochSecond() >= expiry) return null;
            Matcher ver = VER.matcher(payload);
            return new Claims(Long.valueOf(sub.group(1)), ver.find() ? Integer.parseInt(ver.group(1)) : 0, expiry);
        } catch (Exception e) {
            return null;
        }
    }

    private String create(Long adminId, int version, long expEpochSeconds, String use) {
        String payload = B64.encodeToString(("{\"sub\":\"" + adminId + "\",\"ver\":" + version + ",\"use\":\"" + use + "\",\"exp\":" + expEpochSeconds + "}")
                .getBytes(StandardCharsets.UTF_8));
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