package com.dishaclinic.security;

import com.dishaclinic.entity.Admin;
import com.dishaclinic.repository.AdminRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Reads the login cookie, checks the JWT, that the admin still exists and is active, and that the token was issued under the current password version.
 * Created with "new" in SecurityConfig (not a @Component) so it runs only inside the security filter chain.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final AdminRepository adminRepository;

    public JwtAuthenticationFilter(JwtService jwtService, AdminRepository adminRepository) {
        this.jwtService = jwtService;
        this.adminRepository = adminRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie c : cookies) {
                if (!JwtService.COOKIE_NAME.equals(c.getName())) continue;
                JwtService.Claims claims = jwtService.claims(c.getValue());
                Admin admin = claims == null ? null : adminRepository.findById(claims.adminId()).orElse(null);
                if (admin != null && admin.isActive() && admin.getTokenVersion() == claims.version()) {
                    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                            admin.getId(), null, List.of(new SimpleGrantedAuthority("ROLE_" + admin.getRole()))));
                }
                break;
            }
        }
        chain.doFilter(request, response);
    }
}