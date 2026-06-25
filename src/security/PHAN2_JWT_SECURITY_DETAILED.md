# PHẦN 2: JWT AUTHENTICATION FILTER - ROOT CAUSE ANALYSIS & SOLUTION

---

## 1️⃣ PHÂN TÍCH LUỒNG HOẠT ĐỘNG SPRING SECURITY FILTER CHAIN

### 1.1 Luồng HTTP Request trong Spring Security

```
                        HTTP Request
                             ↓
        ┌────────────────────────────────────────┐
        │     Spring Security Filter Chain       │
        └────────────────────────────────────────┘
                             ↓
        ┌─────────────────────────────────────────────────────┐
        │ 1. SecurityContextPersistenceFilter                  │
        │    (Tải security context từ session)                │
        └─────────────────────────────────────────────────────┘
                             ↓
        ┌─────────────────────────────────────────────────────┐
        │ 2. LogoutFilter                                      │
        │    (Xử lý logout request)                           │
        └─────────────────────────────────────────────────────┘
                             ↓
        ┌─────────────────────────────────────────────────────┐
        │ 3. JwtAuthenticationFilter ⚠️ ← ISSUE HERE          │
        │    (Xác thực JWT - CÓ THỂ THROW EXCEPTION)         │
        └─────────────────────────────────────────────────────┘
                             ↓
        ┌─────────────────────────────────────────────────────┐
        │ 4. ExceptionTranslationFilter ⚠️ ← CATCHER          │
        │    (Bắt exception từ authentication filters)       │
        │    - AuthenticationException → 401                  │
        │    - AccessDeniedException → 403                   │
        └─────────────────────────────────────────────────────┘
                             ↓
        ┌─────────────────────────────────────────────────────┐
        │ 5. FilterSecurityInterceptor                        │
        │    (Authorization - kiểm tra quyền)                │
        └─────────────────────────────────────────────────────┘
                             ↓
        ┌─────────────────────────────────────────────────────┐
        │ 6. Dispatcher Servlet → Controller                  │
        └─────────────────────────────────────────────────────┘
```

---

## 2️⃣ ROOT CAUSE: TẠI SAO LỖI TRỞ THÀNH HTTP 500?

### 2.1 Trình tự sự kiện

```
┌─ REQUEST FLOW ─────────────────────────────────────┐
│                                                    │
│ Client gửi: Authorization: Bearer (invalid_token) │
│                             ↓                      │
│ JwtAuthenticationFilter.doFilterInternal()        │
│   ↓                                               │
│ Jwts.parser()                                     │
│   .setSigningKey(SECRET_KEY)                     │
│   .parseClaimsJws(token)  ❌ THROWS EXCEPTION!   │
│                             ↓                      │
│ io.jsonwebtoken.security.SignatureException      │
│   └─ "JWT signature does not match..."           │
│                             ↓                      │
│ ⚠️ EXCEPTION NOT CAUGHT!                         │
│                             ↓                      │
│ Exception propagates up to Servlet Container     │
│                             ↓                      │
│ Servlet Container không biết cách xử lý          │
│   → Trả về HTTP 500 Internal Server Error        │
│                             ↓                      │
│ Client nhận: 500 + HTML error page               │
│                                                    │
└────────────────────────────────────────────────────┘
```

### 2.2 Vấn đề Chính

#### ❌ **Vấn đề 1: Không bắt Exception trong Filter**

```java
// ❌ HIỆN TẠI - Không bắt exception
public void doFilterInternal(...) {
    String authHeader = request.getHeader("Authorization");
    
    if (authHeader != null && authHeader.startsWith("Bearer ")) {
        String token = authHeader.substring(7);
        
        // ❌ Nếu token sai chữ ký → SignatureException được throw ra
        // ❌ Exception không được catch ở đây
        String username = Jwts.parser()
                .setSigningKey(SECRET_KEY)
                .parseClaimsJws(token)
                .getBody()
                .getSubject();
    }
    
    filterChain.doFilter(request, response);
}
```

#### ❌ **Vấn đề 2: Exception không phải AuthenticationException**

```
SignatureException (từ JJWT library)
    ↓ (NOT a subclass of AuthenticationException)
    ↓ ExceptionTranslationFilter không catch được
    ↓
ServletException
    ↓
Servlet Container → HTTP 500
```

#### ❌ **Vấn đề 3: ExceptionTranslationFilter không kích hoạt**

ExceptionTranslationFilter chỉ catch:
- `AuthenticationException`
- `AccessDeniedException`

Nhưng `SignatureException` là `RuntimeException`, không phải `AuthenticationException`!

---

## 3️⃣ TRY-CATCH TRỰC TIẾP: VẬN ĐỀ CỦA GIẢI PHÁP CỤC BỘ

### 3.1 Giải pháp sai: Try-Catch trong Filter

```java
// ❌ LOCAL TRY-CATCH SOLUTION
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    
    @Override
    protected void doFilterInternal(...) throws ServletException, IOException {
        try {
            String authHeader = request.getHeader("Authorization");
            
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7);
                String username = Jwts.parser()
                        .setSigningKey(SECRET_KEY)
                        .parseClaimsJws(token)
                        .getBody()
                        .getSubject();
                
                // Set authentication
            }
        } catch (SignatureException e) {
            // ❌ Xử lý ở đây - TẠI SAO LẠI SAI?
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\": \"Invalid token\"}");
            return; // ❌ Dừng filter chain
        }
        
        filterChain.doFilter(request, response);
    }
}
```

### 3.2 Tại sao Try-Catch cục bộ là SAI?

#### ❌ **Vấn đề 1: Không DRY (Don't Repeat Yourself)**

```
Nếu có 10 filters cần xử lý JWT exception
→ Phải viết try-catch 10 lần
→ Code trùng lặp ở mọi nơi
```

#### ❌ **Vấn đề 2: Không Consistent**

```
Filter A xử lý:
{
  "status": 401,
  "message": "Invalid token"
}

Filter B xử lý:
{
  "error": "Unauthorized",
  "description": "JWT signature..."
}

Filter C không xử lý, let it crash
→ Inconsistent error responses
```

#### ❌ **Vấn đề 3: Khó Maintain**

```
Khi muốn thay đổi format response
→ Phải sửa ở 10 nơi
→ Dễ miss một số chỗ
→ Rủi ro bugs cao
```

#### ❌ **Vấn đề 4: Vi phạm Separation of Concerns**

```
Filter không nên biết:
- Cách format JSON error response
- HTTP status code
- Error message details

Mà nên delegate cho:
- AuthenticationEntryPoint → 401 errors
- AccessDeniedHandler → 403 errors
```

#### ❌ **Vấn đề 5: Khó Test**

```
Phải mock HttpServletResponse để test error handling
→ Làm test phức tạp
→ Khó maintain test cases
```

---

## 4️⃣ PHÂN BIỆT TRÁCH NHIỆM CỦA CÁC COMPONENT

### 4.1 Kiến trúc Spring Security Error Handling

```
┌─────────────────────────────────────────────────────────────┐
│                  Authentication Error Flow                  │
└─────────────────────────────────────────────────────────────┘

1. JwtAuthenticationFilter
   ↓ (Bắt JWT error, throw AuthenticationException)
   ↓

2. ExceptionTranslationFilter
   ↓ (Bắt AuthenticationException)
   ↓ Gọi

3. AuthenticationEntryPoint
   ↓ (Xử lý 401 - Unauthorized)
   ├─ Format JSON response
   ├─ Set HTTP status = 401
   └─ Send response to client

───────────────────────────────────────────────────────────────

┌─────────────────────────────────────────────────────────────┐
│                 Authorization Error Flow                    │
└─────────────────────────────────────────────────────────────┘

1. FilterSecurityInterceptor
   ↓ (Check permissions)
   ↓

2. ExceptionTranslationFilter
   ↓ (Bắt AccessDeniedException)
   ↓ Gọi

3. AccessDeniedHandler
   ↓ (Xử lý 403 - Forbidden)
   ├─ Format JSON response
   ├─ Set HTTP status = 403
   └─ Send response to client
```

### 4.2 Chi tiết từng Component

#### **JwtAuthenticationFilter**

```
Trách nhiệm:
✓ Trích xuất JWT từ Authorization header
✓ Parse và validate JWT signature
✓ Nếu valid: Set Authentication vào SecurityContext
✓ Nếu invalid: THROW AuthenticationException (KHÔNG try-catch!)

Không nên:
✗ Xử lý error response
✗ Set HTTP status code
✗ Format JSON
```

#### **ExceptionTranslationFilter**

```
Trách nhiệm:
✓ Bắt AuthenticationException từ filters
✓ Bắt AccessDeniedException từ filters
✓ Delegate cho AuthenticationEntryPoint hoặc AccessDeniedHandler
✓ Chuyển response về client

Cách hoạt động:
try {
    filterChain.doFilter(request, response);
} catch (AuthenticationException ex) {
    authenticationEntryPoint.commence(request, response, ex);
} catch (AccessDeniedException ex) {
    accessDeniedHandler.handle(request, response, ex);
}
```

#### **AuthenticationEntryPoint**

```
Trách nhiệm:
✓ Xử lý 401 Unauthorized errors
✓ Format JSON response
✓ Set HTTP status = 401
✓ Log error details

Không handle:
✗ 403 Forbidden (cái đó là AccessDeniedHandler)
✗ 500 Internal Server Error

Khi được gọi:
- Token expired → 401
- Token sai chữ ký → 401
- Token malformed → 401
- Token bị thiếu → 401
```

#### **AccessDeniedHandler**

```
Trách nhiệm:
✓ Xử lý 403 Forbidden errors
✓ Format JSON response
✓ Set HTTP status = 403
✓ Log error details

Khi được gọi:
- User authenticated nhưng không có quyền → 403
- User không có role cần thiết → 403
```

---

## 5️⃣ GIẢI PHÁP TẬP TRUNG: CENTRALIZED ERROR HANDLING

### 5.1 Kiến trúc Giải pháp

```
                        HTTP Request
                             ↓
        ┌──────────────────────────────────────┐
        │  JwtAuthenticationFilter              │
        │  - Parse JWT                         │
        │  - THROW AuthenticationException     │
        │    (Wrapping JwtException)          │
        └──────────────────────────────────────┘
                             ↓ ❌ Exception
        ┌──────────────────────────────────────┐
        │  ExceptionTranslationFilter           │
        │  - Catch AuthenticationException     │
        │  - Delegate to...                    │
        └──────────────────────────────────────┘
                             ↓
        ┌──────────────────────────────────────┐
        │  CustomAuthenticationEntryPoint       │
        │  - Format JSON response              │
        │  - Set HTTP 401                      │
        │  - Send to client                    │
        └──────────────────────────────────────┘
                             ↓
                    ✅ JSON Response
                      HTTP 401
```

### 5.2 Components Cần Tạo

1. **Custom AuthenticationException**
   - Wrap các JWT exceptions (SignatureException, ExpiredJwtException, etc.)

2. **Custom AuthenticationEntryPoint**
   - Xử lý tất cả 401 errors
   - Format JSON response chuẩn

3. **JwtAuthenticationFilter (Updated)**
   - Catch JWT exceptions
   - Throw Custom AuthenticationException

4. **JwtTokenValidator**
   - Centralize JWT parsing logic
   - Throw meaningful exceptions

5. **ErrorResponse DTO**
   - Định nghĩa format response

6. **SecurityConfig**
   - Cấu hình EntryPoint

---

## 6️⃣ FULL IMPLEMENTATION CODE

### 6.1 Custom Exceptions

```java
package com.rikkei.security.exception;

import org.springframework.security.core.AuthenticationException;

/**
 * Custom AuthenticationException cho JWT errors
 * Wrap tất cả JWT-related exceptions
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
    
    public String getErrorCode() {
        return errorCode;
    }
    
    public String getDetails() {
        return details;
    }
}

/**
 * Exception cho JWT malformed
 */
public class JwtMalformedException extends JwtAuthenticationException {
    public JwtMalformedException(String message) {
        super(message, "MALFORMED_JWT");
    }
}

/**
 * Exception cho JWT signature invalid
 */
public class JwtSignatureInvalidException extends JwtAuthenticationException {
    public JwtSignatureInvalidException(String message) {
        super(message, "SIGNATURE_INVALID");
    }
}

/**
 * Exception cho JWT expired
 */
public class JwtExpiredException extends JwtAuthenticationException {
    public JwtExpiredException(String message) {
        super(message, "TOKEN_EXPIRED");
    }
}

/**
 * Exception cho JWT claims invalid
 */
public class JwtClaimsInvalidException extends JwtAuthenticationException {
    public JwtClaimsInvalidException(String message) {
        super(message, "INVALID_CLAIMS");
    }
}

/**
 * Exception cho JWT bị thiếu
 */
public class JwtMissingException extends JwtAuthenticationException {
    public JwtMissingException(String message) {
        super(message, "MISSING_TOKEN");
    }
}
```

### 6.2 JWT Token Validator

```java
package com.rikkei.security.validator;

import com.rikkei.security.exception.*;
import io.jsonwebtoken.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * JwtTokenValidator
 * Centralize JWT parsing logic
 * Throw meaningful custom exceptions
 * 
 * Single Responsibility: Chỉ validate JWT
 * Separation of Concerns: Filter không cần biết details
 */
@Slf4j
@Component
public class JwtTokenValidator {
    
    @Value("${jwt.secret:rikkei_secret_key_super_secure_do_not_share}")
    private String secretKey;
    
    /**
     * Validate JWT và trích xuất username
     * 
     * @throws JwtAuthenticationException nếu token không valid
     */
    public String validateTokenAndGetUsername(String token) {
        if (token == null || token.isEmpty()) {
            throw new JwtMissingException("JWT token is missing");
        }
        
        try {
            // Parse JWT
            Claims claims = Jwts.parser()
                    .setSigningKey(secretKey)
                    .parseClaimsJws(token)
                    .getBody();
            
            // Trích xuất username
            String username = claims.getSubject();
            
            if (username == null || username.isEmpty()) {
                throw new JwtClaimsInvalidException("Username claim is missing");
            }
            
            return username;
            
        } catch (SecurityException | MalformedJwtException e) {
            log.error("Invalid JWT signature: {}", e.getMessage());
            throw new JwtSignatureInvalidException(
                "JWT signature does not match locally computed signature"
            );
        } catch (ExpiredJwtException e) {
            log.error("JWT token is expired: {}", e.getMessage());
            throw new JwtExpiredException("JWT token has expired");
        } catch (UnsupportedJwtException e) {
            log.error("JWT token is unsupported: {}", e.getMessage());
            throw new JwtMalformedException("JWT token is unsupported");
        } catch (IllegalArgumentException e) {
            log.error("JWT claims string is empty: {}", e.getMessage());
            throw new JwtMalformedException("JWT claims string is empty");
        } catch (JwtException e) {
            log.error("JWT validation failed: {}", e.getMessage());
            throw new JwtAuthenticationException(
                "JWT validation failed: " + e.getMessage()
            );
        } catch (Exception e) {
            log.error("Unexpected error during JWT validation: {}", e.getMessage());
            throw new JwtAuthenticationException(
                "Unexpected error during JWT validation"
            );
        }
    }
    
    /**
     * Kiểm tra token có valid không (không throw exception)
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
     * Trích xuất username từ token (nếu valid)
     */
    public String extractUsername(String token) {
        return validateTokenAndGetUsername(token);
    }
}
```

### 6.3 Updated JwtAuthenticationFilter

```java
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
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;

/**
 * JwtAuthenticationFilter (REFACTORED)
 * 
 * Trách nhiệm:
 * ✓ Trích xuất JWT từ Authorization header
 * ✓ Validate JWT (delegate to JwtTokenValidator)
 * ✓ THROW JwtAuthenticationException nếu invalid
 *   (ExceptionTranslationFilter sẽ catch)
 * ✓ Nếu valid: Set Authentication vào SecurityContext
 * 
 * KHÔNG:
 * ✗ Try-catch exception
 * ✗ Format JSON response
 * ✗ Set HTTP status code
 * 
 * Lợi ích:
 * - Filter chỉ focus vào authentication logic
 * - Error handling được centralize
 * - Dễ test
 * - SOLID compliant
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
            String authHeader = request.getHeader("Authorization");
            
            // Kiểm tra Authorization header
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7);
                
                // ✅ Validate token (throws JwtAuthenticationException nếu invalid)
                // ExceptionTranslationFilter sẽ catch exception này
                String username = jwtTokenValidator.validateTokenAndGetUsername(token);
                
                log.info("JWT token validated for user: {}", username);
                
                // Nếu valid: Set authentication
                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(
                            username,
                            null,
                            new ArrayList<>() // authorities (empty for now)
                        );
                
                SecurityContextHolder.getContext().setAuthentication(authentication);
                log.debug("Authentication set for user: {}", username);
            } else {
                log.debug("No JWT token found in Authorization header");
            }
        } catch (JwtAuthenticationException ex) {
            // ✅ THROW exception - ExceptionTranslationFilter sẽ catch
            // DO NOT try-catch here!
            log.warn("JWT authentication failed: {}", ex.getMessage());
            throw ex;
        }
        
        // Continue filter chain
        filterChain.doFilter(request, response);
    }
    
    /**
     * Override shouldNotFilter để skip filter cho unprotected endpoints
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        String path = request.getRequestURI();
        
        // Skip authentication filter cho public endpoints
        return path.startsWith("/api/public/") ||
               path.startsWith("/auth/login") ||
               path.startsWith("/auth/register");
    }
}
```

### 6.4 Custom AuthenticationEntryPoint

```java
package com.rikkei.security.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rikkei.security.exception.JwtAuthenticationException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * CustomAuthenticationEntryPoint
 * 
 * Trách nhiệm:
 * ✓ Xử lý tất cả AuthenticationException (bao gồm JwtAuthenticationException)
 * ✓ Format JSON response chuẩn
 * ✓ Set HTTP status = 401
 * ✓ Log error details
 * 
 * Spring Security flow:
 * 1. JwtAuthenticationFilter throw JwtAuthenticationException
 * 2. ExceptionTranslationFilter catch exception
 * 3. Gọi authenticationEntryPoint.commence()
 * 4. CustomAuthenticationEntryPoint format response
 * 5. Send JSON 401 response to client
 */
@Slf4j
@Component
public class CustomAuthenticationEntryPoint implements AuthenticationEntryPoint {
    
    private final ObjectMapper objectMapper = new ObjectMapper();
    
    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException)
            throws IOException, ServletException {
        
        log.error("Authentication failed: {}", authException.getMessage());
        
        // Set response properties
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        
        // Build error response
        ErrorResponse errorResponse = buildErrorResponse(request, authException);
        
        // Write JSON response
        response.getWriter().write(
            objectMapper.writeValueAsString(errorResponse)
        );
    }
    
    /**
     * Build standardized error response
     */
    private ErrorResponse buildErrorResponse(
            HttpServletRequest request,
            AuthenticationException exception) {
        
        String errorCode = "AUTHENTICATION_FAILED";
        String message = "Authentication failed: " + exception.getMessage();
        
        // Extract error code từ custom exception nếu có
        if (exception instanceof JwtAuthenticationException jwtEx) {
            errorCode = jwtEx.getErrorCode();
            message = formatMessageForErrorCode(errorCode);
        }
        
        return ErrorResponse.builder()
                .timestamp(LocalDateTime.now().format(DateTimeFormatter.ISO_DATE_TIME))
                .status(HttpServletResponse.SC_UNAUTHORIZED)
                .error("Unauthorized")
                .message(message)
                .errorCode(errorCode)
                .path(request.getRequestURI())
                .build();
    }
    
    /**
     * Format user-friendly message based on error code
     */
    private String formatMessageForErrorCode(String errorCode) {
        return switch (errorCode) {
            case "MISSING_TOKEN" -> "JWT token is missing in Authorization header";
            case "MALFORMED_JWT" -> "JWT token is malformed or invalid format";
            case "SIGNATURE_INVALID" -> "JWT signature is invalid or expired";
            case "TOKEN_EXPIRED" -> "JWT token has expired";
            case "INVALID_CLAIMS" -> "JWT claims are invalid";
            default -> "Authentication failed due to invalid credentials";
        };
    }
}

/**
 * Error Response DTO
 */
public class ErrorResponse {
    private String timestamp;
    private int status;
    private String error;
    private String message;
    private String errorCode;
    private String path;
    
    // Constructor
    public ErrorResponse(String timestamp, int status, String error, 
                        String message, String errorCode, String path) {
        this.timestamp = timestamp;
        this.status = status;
        this.error = error;
        this.message = message;
        this.errorCode = errorCode;
        this.path = path;
    }
    
    // Builder
    public static ErrorResponseBuilder builder() {
        return new ErrorResponseBuilder();
    }
    
    public static class ErrorResponseBuilder {
        private String timestamp;
        private int status;
        private String error;
        private String message;
        private String errorCode;
        private String path;
        
        public ErrorResponseBuilder timestamp(String timestamp) {
            this.timestamp = timestamp;
            return this;
        }
        
        public ErrorResponseBuilder status(int status) {
            this.status = status;
            return this;
        }
        
        public ErrorResponseBuilder error(String error) {
            this.error = error;
            return this;
        }
        
        public ErrorResponseBuilder message(String message) {
            this.message = message;
            return this;
        }
        
        public ErrorResponseBuilder errorCode(String errorCode) {
            this.errorCode = errorCode;
            return this;
        }
        
        public ErrorResponseBuilder path(String path) {
            this.path = path;
            return this;
        }
        
        public ErrorResponse build() {
            return new ErrorResponse(timestamp, status, error, message, errorCode, path);
        }
    }
    
    // Getters
    public String getTimestamp() { return timestamp; }
    public int getStatus() { return status; }
    public String getError() { return error; }
    public String getMessage() { return message; }
    public String getErrorCode() { return errorCode; }
    public String getPath() { return path; }
}
```

### 6.5 Custom AccessDeniedHandler

```java
package com.rikkei.security.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * CustomAccessDeniedHandler
 * 
 * Xử lý 403 Forbidden
 * Khi user authenticated nhưng không có quyền
 */
@Slf4j
@Component
public class CustomAccessDeniedHandler implements AccessDeniedHandler {
    
    private final ObjectMapper objectMapper = new ObjectMapper();
    
    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException)
            throws IOException, ServletException {
        
        log.error("Access denied: {}", accessDeniedException.getMessage());
        
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        
        ErrorResponse errorResponse = ErrorResponse.builder()
                .timestamp(LocalDateTime.now().format(DateTimeFormatter.ISO_DATE_TIME))
                .status(HttpServletResponse.SC_FORBIDDEN)
                .error("Forbidden")
                .message("You don't have permission to access this resource")
                .errorCode("ACCESS_DENIED")
                .path(request.getRequestURI())
                .build();
        
        response.getWriter().write(
            objectMapper.writeValueAsString(errorResponse)
        );
    }
}
```

### 6.6 Spring Security Configuration

```java
package com.rikkei.security.config;

import com.rikkei.security.JwtAuthenticationFilter;
import com.rikkei.security.handler.CustomAuthenticationEntryPoint;
import com.rikkei.security.handler.CustomAccessDeniedHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Spring Security Configuration
 * 
 * Cấu hình:
 * ✓ JWT Authentication Filter
 * ✓ AuthenticationEntryPoint (401 handler)
 * ✓ AccessDeniedHandler (403 handler)
 * ✓ CORS
 * ✓ CSRF
 * ✓ Session policy (stateless vì dùng JWT)
 */
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {
    
    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final CustomAuthenticationEntryPoint authenticationEntryPoint;
    private final CustomAccessDeniedHandler accessDeniedHandler;
    
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            // CORS configuration
            .cors()
                .and()
            
            // CSRF disable (dùng JWT, không cần CSRF)
            .csrf().disable()
            
            // Session: stateless (JWT không cần session)
            .sessionManagement()
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                .and()
            
            // Exception handling
            .exceptionHandling()
                .authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler)
                .and()
            
            // Authorization rules
            .authorizeHttpRequests(authz -> authz
                // Public endpoints
                .requestMatchers("/api/public/**").permitAll()
                .requestMatchers("/auth/login").permitAll()
                .requestMatchers("/auth/register").permitAll()
                .requestMatchers("/health").permitAll()
                
                // Protected endpoints
                .requestMatchers(HttpMethod.POST, "/api/tickets/**").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/tickets/**").authenticated()
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                
                // Default: require authentication
                .anyRequest().authenticated()
            )
            
            // Add JWT filter BEFORE UsernamePasswordAuthenticationFilter
            .addFilterBefore(
                jwtAuthenticationFilter,
                UsernamePasswordAuthenticationFilter.class
            );
        
        return http.build();
    }
}
```

---

## 7️⃣ LUỒNG XỬ LÝ TỪNG TRƯỜNG HỢP

### 7.1 Case 1: Token Sai Chữ Ký

```
Request:
  Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...INVALID_SIGNATURE
  
Flow:
  1. JwtAuthenticationFilter.doFilterInternal()
  2. JwtTokenValidator.validateTokenAndGetUsername()
  3. Jwts.parser().parseClaimsJws() → Throws SecurityException
  4. Catch in JwtTokenValidator → throw JwtSignatureInvalidException
  5. ExceptionTranslationFilter bắt JwtSignatureInvalidException
  6. Call CustomAuthenticationEntryPoint.commence()
  7. Return:
     {
       "timestamp": "2024-01-15T10:30:45",
       "status": 401,
       "error": "Unauthorized",
       "message": "JWT signature is invalid or expired",
       "errorCode": "SIGNATURE_INVALID",
       "path": "/api/tickets"
     }
```

### 7.2 Case 2: Token Hết Hạn

```
Request:
  Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...EXPIRED
  
Flow:
  1. JwtAuthenticationFilter.doFilterInternal()
  2. JwtTokenValidator.validateTokenAndGetUsername()
  3. Jwts.parser().parseClaimsJws() → Throws ExpiredJwtException
  4. Catch in JwtTokenValidator → throw JwtExpiredException
  5. ExceptionTranslationFilter bắt JwtExpiredException
  6. Call CustomAuthenticationEntryPoint.commence()
  7. Return:
     {
       "timestamp": "2024-01-15T10:30:45",
       "status": 401,
       "error": "Unauthorized",
       "message": "JWT token has expired",
       "errorCode": "TOKEN_EXPIRED",
       "path": "/api/tickets"
     }
```

### 7.3 Case 3: Token Malformed

```
Request:
  Authorization: Bearer invalid.token.here
  
Flow:
  1. JwtAuthenticationFilter.doFilterInternal()
  2. JwtTokenValidator.validateTokenAndGetUsername()
  3. Jwts.parser().parseClaimsJws() → Throws MalformedJwtException
  4. Catch in JwtTokenValidator → throw JwtMalformedException
  5. ExceptionTranslationFilter bắt JwtMalformedException
  6. Call CustomAuthenticationEntryPoint.commence()
  7. Return:
     {
       "timestamp": "2024-01-15T10:30:45",
       "status": 401,
       "error": "Unauthorized",
       "message": "JWT token is malformed or invalid format",
       "errorCode": "MALFORMED_JWT",
       "path": "/api/tickets"
     }
```

### 7.4 Case 4: Token Bị Thiếu

```
Request:
  GET /api/tickets
  (No Authorization header)
  
Flow:
  1. JwtAuthenticationFilter.doFilterInternal()
  2. authHeader == null → Skip JWT validation
  3. SecurityContext.getAuthentication() == null
  4. Continue filter chain
  5. FilterSecurityInterceptor check authorization
  6. No authentication found → throw AccessDeniedException
  7. ExceptionTranslationFilter catch AccessDeniedException
  8. Call CustomAuthenticationEntryPoint.commence()
     (hoặc có thể throw JwtMissingException)
  9. Return:
     {
       "timestamp": "2024-01-15T10:30:45",
       "status": 401,
       "error": "Unauthorized",
       "message": "JWT token is missing in Authorization header",
       "errorCode": "MISSING_TOKEN",
       "path": "/api/tickets"
     }
```

---

## 8️⃣ SO SÁNH CÁC APPROACH

| Tiêu chí | Try-Catch trong Filter | AuthenticationEntryPoint | ExceptionTranslationFilter |
|----------|------------------------|--------------------------|----------------------------|
| **Mục đích** | Local error handling | Centralized 401 handling | Catch & delegate |
| **Scope** | Chỉ 1 filter | Tất cả authentication errors | Tất cả security exceptions |
| **Code Reuse** | Không, phải duplicate | ✅ Tái sử dụng | ✅ Tái sử dụng |
| **Consistency** | ❌ Khác nhau | ✅ Một format | ✅ Một format |
| **Maintainability** | ❌ Khó | ✅ Dễ | ✅ Dễ |
| **Testing** | ❌ Khó mock | ✅ Dễ mock | ✅ Dễ mock |
| **SOLID** | ❌ Vi phạm SRP | ✅ SRP, DIP | ✅ SRP, DIP |
| **Spring Security way** | ❌ Anti-pattern | ✅ Official way | ✅ Official way |
| **Khi nào dùng** | Không nên dùng | ✅ Luôn dùng | ✅ Luôn dùng |

---

## 9️⃣ BEST PRACTICES

### ✅ 1. Throw Exception trong Filter, Không Try-Catch

```java
// ✅ ĐÚNG
public void doFilterInternal(...) throws ServletException, IOException {
    String username = jwtTokenValidator.validateTokenAndGetUsername(token);
    // JwtTokenValidator throws JwtAuthenticationException nếu invalid
    // ExceptionTranslationFilter sẽ catch
    
    SecurityContextHolder.getContext().setAuthentication(auth);
    filterChain.doFilter(request, response);
}
```

### ✅ 2. Centralize Exception Handling

```java
// ✅ ĐÚNG - Một nơi xử lý tất cả 401 errors
@Component
public class CustomAuthenticationEntryPoint implements AuthenticationEntryPoint {
    public void commence(HttpServletRequest req, HttpServletResponse res, 
                        AuthenticationException auth) {
        // Format JSON response
        // Set HTTP 401
        // Log details
    }
}
```

### ✅ 3. Use Custom Exceptions

```java
// ✅ ĐÚNG - Meaningful exception names
throw new JwtSignatureInvalidException("Invalid signature");
throw new JwtExpiredException("Token expired");
throw new JwtMalformedException("Malformed token");
```

### ✅ 4. Separation of Concerns

```java
// ✅ ĐÚNG - Filter không biết về JSON response
JwtAuthenticationFilter
  ↓ (throw exception)
ExceptionTranslationFilter
  ↓ (delegate)
CustomAuthenticationEntryPoint
  ↓ (format response)
```

### ✅ 5. Configure in SecurityConfig

```java
// ✅ ĐÚNG - Centralized configuration
@Bean
public SecurityFilterChain securityFilterChain(HttpSecurity http) {
    http.exceptionHandling()
        .authenticationEntryPoint(authenticationEntryPoint)
        .accessDeniedHandler(accessDeniedHandler);
}
```

---

## 🔟 SUMMARY

| Aspect | TRƯỚC (❌) | SAU (✅) |
|--------|-----------|---------|
| **Exception Handling** | Không handle | Custom AuthenticationException |
| **HTTP Status** | 500 | 401 |
| **Response Format** | HTML error page | JSON error object |
| **Error Code** | Không có | Specific error codes |
| **Maintainability** | Khó | Dễ |
| **Scalability** | Cứng nhắc | Flexible |
| **SOLID Compliant** | ❌ | ✅ |
| **Spring Security Way** | ❌ | ✅ |

---

**Kết luận**: 
Áp dụng `AuthenticationEntryPoint + ExceptionTranslationFilter + Custom Exceptions`
là cách tiêu chuẩn của Spring Security để xử lý authentication errors một cách
tập trung, maintainable và scalable.
