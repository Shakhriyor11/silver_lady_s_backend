package com.portfolio.silver_lady_s.config;

import com.portfolio.silver_lady_s.security.JwtAuthFilter;
import com.portfolio.silver_lady_s.security.RateLimitFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") String allowedOrigins) {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOrigins(
                Arrays.stream(allowedOrigins.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isBlank())
                        .toList()
        );
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/**", cfg);
        return src;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                             JwtAuthFilter jwtAuthFilter,
                                             RateLimitFilter rateLimitFilter) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // public
                        .requestMatchers("/api/admin/auth/logout-all").authenticated()
                        .requestMatchers("/api/admin/auth/**").permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/uploads/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/sitemap.xml").permitAll()
                        .requestMatchers(HttpMethod.GET, "/robots.txt").permitAll()

                        .requestMatchers(HttpMethod.GET, "/api/about").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/contact-info").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/site-settings").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/categories/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/products/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/products/*/similar").permitAll()
                        .requestMatchers(HttpMethod.GET,  "/api/carousel").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/stats/visit").permitAll()

                        // authenticated users
                        .requestMatchers("/api/cart/**").authenticated()
                        .requestMatchers("/api/users/me").authenticated()
                        .requestMatchers("/api/recommendations/**").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/contact").authenticated()
                        .requestMatchers(HttpMethod.GET,  "/api/contact/mine").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/orders").authenticated()
                        .requestMatchers("/api/orders/my/**").authenticated()

                        // POS kassa xodimlari (pos_users): kirish ochiq; qolgan /api/pos/auth/** — faqat shu rollar.
                        // Eski "POS" qurilma roli bilan aralashmasligi uchun /api/pos/** qoidasidan OLDIN turishi shart.
                        .requestMatchers(HttpMethod.POST, "/api/pos/auth/login", "/api/pos/auth/refresh", "/api/pos/auth/logout").permitAll()
                        .requestMatchers("/api/pos/auth/**").hasAnyRole("POS_ADMIN", "POS_CASHIER")

                        // Sozlamalar: o'qish — ikkala rol, o'zgartirish — faqat super-admin; mijozlar — ikkala rol
                        .requestMatchers(HttpMethod.GET, "/api/pos/settings").hasAnyRole("POS_ADMIN", "POS_CASHIER")
                        .requestMatchers(HttpMethod.PUT, "/api/pos/settings/**").hasRole("POS_ADMIN")
                        .requestMatchers("/api/pos/customers/**").hasAnyRole("POS_ADMIN", "POS_CASHIER")
                        .requestMatchers("/api/pos/sales/**").hasAnyRole("POS_ADMIN", "POS_CASHIER")
                        .requestMatchers(HttpMethod.GET, "/api/pos/catalog", "/api/pos/catalog/changes", "/api/pos/catalog/ids")
                        .hasAnyRole("POS", "POS_ADMIN", "POS_CASHIER")
                        .requestMatchers("/api/pos/shifts/**", "/api/pos/shifts").hasAnyRole("POS_ADMIN", "POS_CASHIER")
                        .requestMatchers(HttpMethod.PUT, "/api/pos/users/me/password").hasAnyRole("POS_ADMIN", "POS_CASHIER")
                        .requestMatchers("/api/pos/users/**", "/api/pos/users", "/api/pos/audit", "/api/pos/reports/**").hasRole("POS_ADMIN")
                        // Bir martalik import: sayt ADMIN akkaunti (POS xodimlari emas)
                        .requestMatchers("/api/pos/admin/**").hasRole("ADMIN")

                        // POS kassa: low-stock va conflicts — ADMIN yoki POS; qolgan /api/pos/** — faqat POS.
                        // Aniqroq qoida oldin turishi shart (birinchi mos kelgani ishlaydi).
                        .requestMatchers(HttpMethod.GET, "/api/pos/low-stock", "/api/pos/conflicts").hasAnyRole("ADMIN", "POS")
                        .requestMatchers("/api/pos/**").hasRole("POS")

                        // admin only
                        .requestMatchers(HttpMethod.GET,   "/api/users").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET,   "/api/orders").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET,   "/api/orders/*").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/orders/*/status").hasRole("ADMIN")

                        .requestMatchers(HttpMethod.PUT,  "/api/about").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT,  "/api/contact-info").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT,  "/api/site-settings").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET,  "/api/contact").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET,  "/api/contact/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH,"/api/contact/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/contact/admin/send").hasRole("ADMIN")

                        .requestMatchers(HttpMethod.POST, "/api/categories").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/categories/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/categories/**").hasRole("ADMIN")

                        .requestMatchers(HttpMethod.POST, "/api/products/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/products/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/products/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/products/**").hasRole("ADMIN")

                        .anyRequest().authenticated()
                )
                // Autentifikatsiya talab qilingan endpointlarga token bo'lmasa 401 qaytaradi
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                )
                // Rate limiting auth endpointlardan oldin ishlashi kerak
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}
