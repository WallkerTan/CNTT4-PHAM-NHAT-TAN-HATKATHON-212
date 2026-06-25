// ============================================================================
// PHẦN 2: JWT AUTHENTICATION FILTER - COMPLETE CODE
// ============================================================================

// ============================================================================
// 1. CUSTOM JWT EXCEPTIONS
// ============================================================================

package com.rikkei.security.exception;

import org.springframework.security.core.AuthenticationException;

/**
 * Base class cho tất cả JWT-related exceptions
 * Extends AuthenticationException để ExceptionTranslationFilter có thể catch
 */
public class JwtAuthenticationException extends AuthenticationException {
    
    private String errorCode;
    private String details;
    
    public JwtAuthenticationException(String message) {
        super(message);
        this.errorCode = "INVALID_TOKEN";
    }
    
    public JwtAuthenticationException(String message, String errorCode) {
        super(message);
        this.errorCode = errorCode;
    }
    
    public JwtAuthenticationException(String message, String errorCode, String details) {
        super(message);
        this.errorCode = errorCode;
        this.details = details;
    }
    
    public JwtAuthenticationException(String message, Throwable cause) {
        super(message, cause);
        this.errorCode = "INVALID_TOKEN";
    }
    
    public JwtAuthenticationException(String message, String errorCode, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }
    
    public String getErrorCode() {
        return errorCode;
    }
    
    public String getDetails() {
        return details;
    }
}

/**
 * JWT signature invalid
 */
public class JwtSignatureInvalidException extends JwtAuthenticationException {
    public JwtSignatureInvalidException(String message) {
        super(message, "SIGNATURE_INVALID");
    }
    
    public JwtSignatureInvalidException(String message, Throwable cause) {
        super(message, "SIGNATURE_INVALID", cause);
    }
}

/**
 * JWT token expired
 */
public class JwtExpiredException extends JwtAuthenticationException {
    public JwtExpiredException(String message) {
        super(message, "TOKEN_EXPIRED");
    }
    
    public JwtExpiredException(String message, Throwable cause) {
        super(message, "TOKEN_EXPIRED", cause);
    }
}

/**
 * JWT malformed
 */
public class JwtMalformedException extends JwtAuthenticationException {
    public JwtMalformedException(String message) {
        super(message, "MALFORMED_JWT");
    }
    
    public JwtMalformedException(String message, Throwable cause) {
        super(message, "MALFORMED_JWT", cause);
    }
}

/**
 * JWT claims invalid
 */
public class JwtClaimsInvalidException extends JwtAuthenticationException {
    public JwtClaimsInvalidException(String message) {
        super(message, "INVALID_CLAIMS");
    }
}

/**
 * JWT missing
 */
public class JwtMissingException extends JwtAuthenticationException {
    public JwtMissingException(String message) {
        super(message, "MISSING_TOKEN");
    }
}

/**
 * JWT unsupported
 */
public class JwtUnsupportedException extends JwtAuthenticationException {
    public JwtUnsupportedException(String message) {
        super(message, "UNSUPPORTED_JWT");
    }
}

// ============================================================================
// 2. JWT TOKEN VALIDATOR
// ============================================================================

package com.rikkei.security.validator;

import com.rikkei.security.exception.*;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.SecurityException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.util.Map;

/**
 * JwtTokenValidator
 * 
 * Trách nhiệm:
 * - Parse JWT token
 * - Validate signature
 * - Extract claims
 * - Handle tất cả JWT exceptions
 * - Throw custom JwtAuthenticationException
 * 
 * Single Responsibility: Chỉ validate JWT
 * Dependency Inversion: Được inject vào Filter
 */
@Slf4j
@Component
public class JwtTokenValidator {
    
    @Value("${jwt.secret:rikkei_secret_key_super_secure_do_not_share}")
    private String secretKey;
    
    @Value("${jwt.expiration:86400000}") // 24 hours
    private long expirationTime;
    
    /**
     * Validate JWT token và trích xuất username
     * 
     * @param token JWT token (không bao gồm "Bearer " prefix)
     * @return Username từ JWT claims
     * @throws JwtAuthenticationException nếu token invalid
     */
    public String validateTokenAndGetUsername(String token) {
        if (token == null || token.trim().isEmpty()) {
            throw new JwtMissingException("JWT token is missing");
        }
        
        try {
            // Parse JWT and extract claims
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(secretKey)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            
            // Extract username from subject
            String username = claims.getSubject();
            
            if (username == null || username.isEmpty()) {
                throw new JwtClaimsInvalidException(
                    "Username (subject) is missing from JWT claims"
                );
            }
            
            log.debug("JWT token validated successfully for user: {}", username);
            return username;
            
        } catch (SecurityException | MalformedJwtException e) {
            log.warn("Invalid JWT signature or format: {}", e.getMessage());
            throw new JwtSignatureInvalidException(
                "JWT signature does not match locally computed signature",
                e
            );
        } catch (ExpiredJwtException e) {
            log.warn("JWT token has expired: {}", e.getMessage());
            throw new JwtExpiredException(
                "JWT token has expired at " + e.getExpiration(),
                e
            );
        } catch (UnsupportedJwtException e) {
            log.warn("JWT token is unsupported: {}", e.getMessage());
            throw new JwtUnsupportedException(
                "JWT token format is not supported",
                e
            );
        } catch (IllegalArgumentException e) {
            log.warn("JWT claims string is empty: {}", e.getMessage());
            throw new JwtMalformedException(
                "JWT token claims string is empty or invalid",
                e
            );
        } catch (JwtException e) {
            log.error("Unexpected JWT validation error: {}", e.getMessage());
            throw new JwtAuthenticationException(
                "JWT validation failed: " + e.getMessage(),
                "JWT_VALIDATION_FAILED",
                e
            );
        } catch (Exception e) {
            log.error("Unexpected error during JWT processing: {}", e.getMessage());
            throw new JwtAuthenticationException(
                "Unexpected error during JWT token processing",
                "INTERNAL_ERROR",
                e
            );
        }
    }
    
    /**
     * Extract all claims từ token
     */
    public Claims extractAllClaims(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(secretKey)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }
    
    /**
     * Extract specific claim
     */
    public <T> T extractClaim(String token, String claimName, Class<T> claimType) {
        Claims claims = extractAllClaims(token);
        Object claim = claims.get(claimName);
        
        if (claim == null) {
            return null;
        }
        
        return claimType.cast(claim);
    }
    
    /**
     * Check if token is valid (không throw exception)
     */
    public boolean isTokenValid(String token) {
        try {
            validateTokenAndGetUsername(token);
            return true;
        } catch (JwtAuthenticationException e) {
            return false;
        }
    }
    
    /**
     * Extract username từ token (safe method)
     */
    public String extractUsername(String token) {
        try {
            return validateTokenAndGetUsername(token);
        } catch (JwtAuthenticationException e) {
            log.debug("Failed to extract username from token: {}", e.getMessage());
            return null;
        }
    }
    
    /**
     * Extract issuer
     */
    public String extractIssuer(String token) {
        try {
            Claims claims = extractAllClaims(token);
            return claims.getIssuer();
        } catch (Exception e) {
            return null;
        }
    }
    
    /**
     * Extract audience
     */
    public String extractAudience(String token) {
        try {
            Claims claims = extractAllClaims(token);
            return claims.getAudience();
        } catch (Exception e) {
            return null;
        }
    }
}

// ============================================================================
// 3. JWT AUTHENTICATION FILTER (UPDATED)
// ============================================================================

package com.rikkei.security;

import com.rikkei.security.validator.JwtTokenValidator;
import com.rikkei.security.exception.JwtAuthenticationException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * JwtAuthenticationFilter (REFACTORED)
 * 
 * Trách nhiệm:
 * ✓ Extract JWT từ Authorization header
 * ✓ Validate JWT (delegate to JwtTokenValidator)
 * ✓ THROW JwtAuthenticationException nếu invalid
 * ✓ Set Authentication vào SecurityContext nếu valid
 * 
 * KHÔNG:
 * ✗ Try-catch exception (Let ExceptionTranslationFilter handle)
 * ✗ Format JSON response
 * ✗ Set HTTP status code
 * 
 * Design Pattern:
 * - Single Responsibility: Chỉ handle JWT authentication
 * - Dependency Inversion: Phụ thuộc vào JwtTokenValidator interface
 * - Separation of Concerns: Delegate error handling to EntryPoint
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    
    private final JwtTokenValidator jwtTokenValidator;
    
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {
        
        try {
            // Extract token từ Authorization header
            String token = extractTokenFromRequest(request);
            
            if (token != null) {
                // ✅ Validate token and get username
                // Nếu invalid: throws JwtAuthenticationException
                // ExceptionTranslationFilter sẽ catch
                String username = jwtTokenValidator.validateTokenAndGetUsername(token);
                
                log.info("JWT token validated for user: {}", username);
                
                // ✅ Create Authentication object
                List<GrantedAuthority> authorities = extractAuthorities(token);
                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(
                            username,
                            null, // password (null cho token-based auth)
                            authorities
                        );
                
                // ✅ Set authentication in SecurityContext
                SecurityContextHolder.getContext().setAuthentication(authentication);
                log.debug("Authentication set for user: {} with authorities: {}",
                          username, authorities);
            } else {
                log.debug("No JWT token found in Authorization header");
            }
        } catch (JwtAuthenticationException ex) {
            // ✅ THROW exception - ExceptionTranslationFilter sẽ catch
            // ✅ ExceptionTranslationFilter sẽ call AuthenticationEntryPoint
            log.warn("JWT authentication failed: {}", ex.getMessage());
            throw ex;
        } catch (Exception ex) {
            // Catch unexpected exceptions
            log.error("Unexpected error in JwtAuthenticationFilter: {}", ex.getMessage());
            throw new ServletException("Authentication processing failed", ex);
        }
        
        // ✅ Continue filter chain
        filterChain.doFilter(request, response);
    }
    
    /**
     * Extract JWT token từ Authorization header
     * Format: Authorization: Bearer <token>
     */
    private String extractTokenFromRequest(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7); // Remove "Bearer " prefix
        }
        
        return null;
    }
    
    /**
     * Extract authorities từ JWT token
     * Có thể customize dựa trên claims trong token
     */
    private List<GrantedAuthority> extractAuthorities(String token) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        
        try {
            // Nếu token chứa roles/permissions claim
            // Có thể extract và convert thành GrantedAuthority
            
            // Example: Nếu token có "roles": ["ROLE_USER", "ROLE_ADMIN"]
            // authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
            // authorities.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
            
            // Với implementation hiện tại, chỉ thêm ROLE_USER mặc định
            authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
            
        } catch (Exception e) {
            log.warn("Failed to extract authorities from token: {}", e.getMessage());
            authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
        }
        
        return authorities;
    }
    
    /**
     * Override shouldNotFilter để skip filter cho unprotected endpoints
     * 
     * Những endpoint này không cần authentication
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        String path = request.getRequestURI();
        
        // Public endpoints (không cần JWT)
        return path.startsWith("/api/public/") ||
               path.equals("/auth/login") ||
               path.equals("/auth/register") ||
               path.equals("/health") ||
               path.equals("/health/live") ||
               path.equals("/health/ready") ||
               path.equals("/metrics") ||
               path.equals("/swagger-ui") ||
               path.startsWith("/v3/api-docs");
    }
}

// ============================================================================
// 4. ERROR RESPONSE DTO
// ============================================================================

package com.rikkei.security.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Error Response DTO
 * 
 * Định nghĩa format JSON response khi có error
 * Sử dụng trong CustomAuthenticationEntryPoint và CustomAccessDeniedHandler
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ErrorResponse {
    
    // ISO 8601 format: "2024-01-15T10:30:45.123456Z"
    private String timestamp;
    
    // HTTP status code: 401, 403, 500, etc.
    private int status;
    
    // HTTP error name: "Unauthorized", "Forbidden", "Internal Server Error"
    private String error;
    
    // User-friendly error message
    private String message;
    
    // Application-specific error code
    private String errorCode;
    
    // Request path
    private String path;
    
    // Additional details (optional)
    private String details;
    
    // Request ID (for tracing)
    private String requestId;
    
    // Exception class name (chỉ include khi debugging)
    private String exceptionClass;
}

// ============================================================================
// 5. CUSTOM AUTHENTICATION ENTRY POINT
// ============================================================================

package com.rikkei.security.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rikkei.security.dto.ErrorResponse;
import com.rikkei.security.exception.JwtAuthenticationException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * CustomAuthenticationEntryPoint
 * 
 * Xử lý 401 Unauthorized errors
 * 
 * Được gọi bởi ExceptionTranslationFilter khi:
 * - JwtAuthenticationException được throw
 * - AuthenticationException được throw
 * - User chưa authenticated nhưng request protected resource
 * 
 * Trách nhiệm:
 * ✓ Format JSON response chuẩn
 * ✓ Set HTTP status = 401
 * ✓ Log error details
 * ✓ Include error code và message
 * 
 * Lợi ích:
 * ✓ Centralized error handling
 * ✓ Consistent response format
 * ✓ Easy to maintain
 * ✓ SOLID compliant (SRP, DIP)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CustomAuthenticationEntryPoint implements AuthenticationEntryPoint {
    
    private final ObjectMapper objectMapper;
    
    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException)
            throws IOException, ServletException {
        
        log.error("Authentication failed - Status 401 Unauthorized: {}", 
                  authException.getMessage());
        log.debug("Request path: {}, Method: {}", 
                  request.getRequestURI(), request.getMethod());
        
        // Set response headers
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        
        // Build error response DTO
        ErrorResponse errorResponse = buildErrorResponse(request, authException);
        
        // Write JSON response
        String jsonResponse = objectMapper.writeValueAsString(errorResponse);
        response.getWriter().write(jsonResponse);
        response.getWriter().flush();
    }
    
    /**
     * Build standardized error response
     */
    private ErrorResponse buildErrorResponse(
            HttpServletRequest request,
            AuthenticationException exception) {
        
        String timestamp = LocalDateTime.now()
                .format(DateTimeFormatter.ISO_DATE_TIME);
        String requestId = UUID.randomUUID().toString();
        
        // Default values
        String errorCode = "AUTHENTICATION_FAILED";
        String message = "Authentication failed";
        String details = exception.getMessage();
        
        // Extract specific error info từ custom exceptions
        if (exception instanceof JwtAuthenticationException jwtEx) {
            errorCode = jwtEx.getErrorCode();
            message = getMessageForErrorCode(errorCode);
            details = jwtEx.getMessage();
        }
        
        return ErrorResponse.builder()
                .timestamp(timestamp)
                .status(HttpServletResponse.SC_UNAUTHORIZED)
                .error("Unauthorized")
                .message(message)
                .errorCode(errorCode)
                .path(request.getRequestURI())
                .details(details)
                .requestId(requestId)
                .build();
    }
    
    /**
     * Get user-friendly message based on error code
     */
    private String getMessageForErrorCode(String errorCode) {
        return switch (errorCode) {
            case "MISSING_TOKEN" -> 
                "JWT token is missing. Please provide Authorization header with Bearer token";
            case "MALFORMED_JWT" -> 
                "JWT token format is invalid or malformed";
            case "SIGNATURE_INVALID" -> 
                "JWT signature is invalid. Token may be tampered or signature key mismatch";
            case "TOKEN_EXPIRED" -> 
                "JWT token has expired. Please refresh your token";
            case "INVALID_CLAIMS" -> 
                "JWT claims are invalid or incomplete";
            case "UNSUPPORTED_JWT" -> 
                "JWT token format is not supported";
            case "JWT_VALIDATION_FAILED" -> 
                "JWT validation failed";
            default -> 
                "Authentication failed. Please verify your credentials";
        };
    }
}

// ============================================================================
// 6. CUSTOM ACCESS DENIED HANDLER
// ============================================================================

package com.rikkei.security.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rikkei.security.dto.ErrorResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * CustomAccessDeniedHandler
 * 
 * Xử lý 403 Forbidden errors
 * 
 * Được gọi bởi ExceptionTranslationFilter khi:
 * - User đã authenticated nhưng không có quyền
 * - AccessDeniedException được throw
 * 
 * Khác với AuthenticationEntryPoint (401):
 * - AuthenticationEntryPoint: User chưa authenticated
 * - AccessDeniedHandler: User authenticated nhưng không có quyền
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CustomAccessDeniedHandler implements AccessDeniedHandler {
    
    private final ObjectMapper objectMapper;
    
    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException)
            throws IOException, ServletException {
        
        log.warn("Access denied - Status 403 Forbidden: {} - Path: {}",
                 accessDeniedException.getMessage(), request.getRequestURI());
        
        // Set response headers
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        
        // Build error response
        String timestamp = LocalDateTime.now()
                .format(DateTimeFormatter.ISO_DATE_TIME);
        String requestId = UUID.randomUUID().toString();
        
        ErrorResponse errorResponse = ErrorResponse.builder()
                .timestamp(timestamp)
                .status(HttpServletResponse.SC_FORBIDDEN)
                .error("Forbidden")
                .message("You don't have permission to access this resource")
                .errorCode("ACCESS_DENIED")
                .path(request.getRequestURI())
                .details(accessDeniedException.getMessage())
                .requestId(requestId)
                .build();
        
        // Write JSON response
        String jsonResponse = objectMapper.writeValueAsString(errorResponse);
        response.getWriter().write(jsonResponse);
        response.getWriter().flush();
    }
}

// ============================================================================
// 7. SPRING SECURITY CONFIGURATION
// ============================================================================

package com.rikkei.security.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rikkei.security.JwtAuthenticationFilter;
import com.rikkei.security.handler.CustomAuthenticationEntryPoint;
import com.rikkei.security.handler.CustomAccessDeniedHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;

/**
 * Spring Security Configuration
 * 
 * Cấu hình:
 * ✓ JWT Authentication Filter
 * ✓ AuthenticationEntryPoint (401 handler)
 * ✓ AccessDeniedHandler (403 handler)
 * ✓ CORS
 * ✓ CSRF (disabled vì dùng JWT)
 * ✓ Session policy (stateless)
 * ✓ Authorization rules
 * 
 * Flow:
 * Request → JwtAuthenticationFilter
 *   (Throw exception nếu JWT invalid)
 *   ↓
 * ExceptionTranslationFilter
 *   (Catch AuthenticationException)
 *   ↓
 * CustomAuthenticationEntryPoint
 *   (Format 401 response)
 */
@Slf4j
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableGlobalMethodSecurity(prePostEnabled = true)
public class SecurityConfig {
    
    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final CustomAuthenticationEntryPoint authenticationEntryPoint;
    private final CustomAccessDeniedHandler accessDeniedHandler;
    
    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper();
    }
    
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            // ============ CORS Configuration ============
            .cors()
                .configurationSource(corsConfigurationSource())
                .and()
            
            // ============ CSRF Configuration ============
            // Disable CSRF vì dùng JWT token (stateless authentication)
            .csrf()
                .disable()
            
            // ============ Session Configuration ============
            // JWT không cần session - stateless
            .sessionManagement()
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                .and()
            
            // ============ Exception Handling ============
            // ✅ Centralized error handling
            .exceptionHandling()
                // 401 handler - khi JWT invalid
                .authenticationEntryPoint(authenticationEntryPoint)
                // 403 handler - khi user không có quyền
                .accessDeniedHandler(accessDeniedHandler)
                .and()
            
            // ============ Authorization Rules ============
            .authorizeHttpRequests(authz -> authz
                // Public endpoints
                .requestMatchers("/api/public/**").permitAll()
                .requestMatchers("/auth/login").permitAll()
                .requestMatchers("/auth/register").permitAll()
                .requestMatchers("/health", "/health/live", "/health/ready").permitAll()
                .requestMatchers("/metrics").permitAll()
                .requestMatchers("/swagger-ui/**").permitAll()
                .requestMatchers("/v3/api-docs/**").permitAll()
                
                // Admin endpoints
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                
                // Booking endpoints - authenticated users
                .requestMatchers(HttpMethod.POST, "/api/tickets/**").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/tickets/**").authenticated()
                .requestMatchers(HttpMethod.PUT, "/api/tickets/**").authenticated()
                .requestMatchers(HttpMethod.DELETE, "/api/tickets/**").authenticated()
                
                // Default: require authentication
                .anyRequest().authenticated()
            )
            
            // ============ JWT Filter Configuration ============
            // ✅ Add JWT filter BEFORE UsernamePasswordAuthenticationFilter
            // Vì JWT authentication phải xảy ra trước password-based auth
            .addFilterBefore(
                jwtAuthenticationFilter,
                UsernamePasswordAuthenticationFilter.class
            );
        
        log.info("Security filter chain configured successfully");
        return http.build();
    }
    
    /**
     * CORS Configuration
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        
        // Allow credentials
        configuration.setAllowCredentials(true);
        
        // Allowed origins
        configuration.setAllowedOrigins(Arrays.asList(
            "http://localhost:3000",
            "http://localhost:5000",
            "https://example.com"
        ));
        
        // Allowed methods
        configuration.setAllowedMethods(Arrays.asList(
            "GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"
        ));
        
        // Allowed headers
        configuration.setAllowedHeaders(Arrays.asList(
            "Content-Type",
            "Authorization",
            "X-Requested-With",
            "Accept",
            "Origin"
        ));
        
        // Exposed headers
        configuration.setExposedHeaders(Arrays.asList(
            "Content-Length",
            "Content-Type",
            "Authorization"
        ));
        
        // Max age
        configuration.setMaxAge(3600L);
        
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        
        return source;
    }
}

// ============================================================================
// 8. APPLICATION PROPERTIES
// ============================================================================

// application.yml hoặc application.properties

/*
jwt:
  secret: ${JWT_SECRET:rikkei_secret_key_super_secure_do_not_share}
  expiration: ${JWT_EXPIRATION:86400000}  # 24 hours in milliseconds
  header: Authorization
  prefix: Bearer 

spring:
  security:
    filter:
      order: 5
  
  application:
    name: ticketing-service
  
  jackson:
    serialization:
      write-dates-as-timestamps: false
      indent-output: true

logging:
  level:
    root: INFO
    com.rikkei.security: DEBUG
    org.springframework.security: DEBUG
*/

// ============================================================================
// 9. UNIT TEST EXAMPLES
// ============================================================================

package com.rikkei.security.test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rikkei.security.JwtAuthenticationFilter;
import com.rikkei.security.validator.JwtTokenValidator;
import com.rikkei.security.exception.*;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * JwtAuthenticationFilter Unit Tests
 */
@DisplayName("JwtAuthenticationFilter Tests")
public class JwtAuthenticationFilterTest {
    
    @Mock
    private JwtTokenValidator tokenValidator;
    
    @Mock
    private HttpServletRequest request;
    
    @Mock
    private HttpServletResponse response;
    
    @Mock
    private FilterChain filterChain;
    
    private JwtAuthenticationFilter jwtAuthenticationFilter;
    
    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        jwtAuthenticationFilter = new JwtAuthenticationFilter(tokenValidator);
    }
    
    @Test
    @DisplayName("Should set authentication when valid JWT provided")
    public void testValidJwt() throws Exception {
        // Arrange
        String validToken = "valid.jwt.token";
        when(request.getHeader("Authorization"))
            .thenReturn("Bearer " + validToken);
        when(tokenValidator.validateTokenAndGetUsername(validToken))
            .thenReturn("testuser");
        
        // Act
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);
        
        // Assert
        verify(tokenValidator, times(1))
            .validateTokenAndGetUsername(validToken);
        verify(filterChain, times(1))
            .doFilter(request, response);
    }
    
    @Test
    @DisplayName("Should throw JwtSignatureInvalidException when signature invalid")
    public void testInvalidSignature() throws Exception {
        // Arrange
        String invalidToken = "invalid.signature.token";
        when(request.getHeader("Authorization"))
            .thenReturn("Bearer " + invalidToken);
        when(tokenValidator.validateTokenAndGetUsername(invalidToken))
            .thenThrow(new JwtSignatureInvalidException("Invalid signature"));
        
        // Act & Assert
        assertThrows(JwtSignatureInvalidException.class, () -> {
            jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);
        });
    }
    
    @Test
    @DisplayName("Should throw JwtExpiredException when token expired")
    public void testExpiredToken() throws Exception {
        // Arrange
        String expiredToken = "expired.token";
        when(request.getHeader("Authorization"))
            .thenReturn("Bearer " + expiredToken);
        when(tokenValidator.validateTokenAndGetUsername(expiredToken))
            .thenThrow(new JwtExpiredException("Token expired"));
        
        // Act & Assert
        assertThrows(JwtExpiredException.class, () -> {
            jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);
        });
    }
    
    @Test
    @DisplayName("Should continue filter chain when no JWT provided")
    public void testNoJwt() throws Exception {
        // Arrange
        when(request.getHeader("Authorization"))
            .thenReturn(null);
        
        // Act
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);
        
        // Assert
        verify(tokenValidator, never())
            .validateTokenAndGetUsername(anyString());
        verify(filterChain, times(1))
            .doFilter(request, response);
    }
}

/**
 * JwtTokenValidator Unit Tests
 */
@DisplayName("JwtTokenValidator Tests")
public class JwtTokenValidatorTest {
    
    private JwtTokenValidator tokenValidator;
    
    @BeforeEach
    public void setUp() {
        tokenValidator = new JwtTokenValidator();
        ReflectionTestUtils.setField(tokenValidator, "secretKey", 
            "rikkei_secret_key_super_secure_do_not_share");
    }
    
    @Test
    @DisplayName("Should throw JwtMissingException when token is null")
    public void testNullToken() {
        assertThrows(JwtMissingException.class, () -> {
            tokenValidator.validateTokenAndGetUsername(null);
        });
    }
    
    @Test
    @DisplayName("Should throw JwtMissingException when token is empty")
    public void testEmptyToken() {
        assertThrows(JwtMissingException.class, () -> {
            tokenValidator.validateTokenAndGetUsername("");
        });
    }
    
    @Test
    @DisplayName("Should throw JwtSignatureInvalidException for invalid signature")
    public void testInvalidSignature() {
        String invalidToken = "header.payload.invalidsignature";
        
        assertThrows(JwtSignatureInvalidException.class, () -> {
            tokenValidator.validateTokenAndGetUsername(invalidToken);
        });
    }
}
