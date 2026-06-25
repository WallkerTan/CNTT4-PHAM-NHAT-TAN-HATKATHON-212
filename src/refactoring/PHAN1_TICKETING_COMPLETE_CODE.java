// ============================================================================
// PHẦN 1: TICKETING SYSTEM - REFACTORED CODE (SOLID + STRATEGY PATTERN)
// ============================================================================

// ============================================================================
// 1. DOMAIN MODELS
// ============================================================================

package com.cinema.ticketing.model;

import java.time.LocalDateTime;
import java.util.List;

public class User {
    private Long id;
    private String name;
    private String email;
    private int totalPoints;
    
    public User(Long id, String name) {
        this.id = id;
        this.name = name;
        this.totalPoints = 0;
    }
    
    public void addPoints(int points) {
        this.totalPoints += points;
    }
    
    // Getters
    public Long getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public int getTotalPoints() { return totalPoints; }
    public void setEmail(String email) { this.email = email; }
}

public class ShowTime {
    private Long id;
    private String movieName;
    private LocalDateTime startTime;
    private double basePrice; // Giá cơ bản cho 1 ghế
    
    public ShowTime(double basePrice) {
        this.basePrice = basePrice;
    }
    
    public double getBasePrice() { return basePrice; }
    public Long getId() { return id; }
    public String getMovieName() { return movieName; }
    public LocalDateTime getStartTime() { return startTime; }
}

public class Seat {
    private Long id;
    private String seatCode;  // "A1", "B5", etc.
    private String type;       // "NORMAL", "VIP", "SWEETBOX"
    private boolean booked;
    
    public Seat(String type) {
        this.type = type;
        this.booked = false;
    }
    
    public String getType() { return type; }
    public boolean isBooked() { return booked; }
    public void setBooked(boolean booked) { this.booked = booked; }
    public Long getId() { return id; }
    public String getSeatCode() { return seatCode; }
}

public class Ticket {
    private Long id;
    private User user;
    private ShowTime show;
    private List<Seat> seats;
    private double totalPrice;
    private LocalDateTime bookingTime;
    private int loyaltyPointsEarned;
    
    public Ticket(User user, ShowTime show, List<Seat> seats, double totalPrice) {
        this.user = user;
        this.show = show;
        this.seats = seats;
        this.totalPrice = totalPrice;
        this.bookingTime = LocalDateTime.now();
    }
    
    // Getters & Setters
    public Long getId() { return id; }
    public User getUser() { return user; }
    public ShowTime getShow() { return show; }
    public List<Seat> getSeats() { return seats; }
    public double getTotalPrice() { return totalPrice; }
    public LocalDateTime getBookingTime() { return bookingTime; }
    public int getLoyaltyPointsEarned() { return loyaltyPointsEarned; }
    public void setLoyaltyPointsEarned(int points) { this.loyaltyPointsEarned = points; }
}

// ============================================================================
// 2. STRATEGY INTERFACES
// ============================================================================

package com.cinema.ticketing.strategy;

import com.cinema.ticketing.model.Seat;
import com.cinema.ticketing.model.ShowTime;
import com.cinema.ticketing.model.User;
import com.cinema.ticketing.model.Ticket;

/**
 * Strategy để tính giá ghế
 * Open/Closed Principle: Dễ thêm loại ghế mới mà không sửa code
 */
public interface SeatPricingStrategy {
    double calculatePrice(ShowTime show, Seat seat);
}

/**
 * Strategy để áp dụng khuyến mại
 * Open/Closed Principle: Dễ thêm chương trình khuyến mại mới
 */
public interface DiscountStrategy {
    double applyDiscount(double basePrice, String discountCode);
    boolean supports(String discountCode);
}

/**
 * Strategy để tính tích điểm
 * Open/Closed Principle: Dễ thay đổi quy tắc tích điểm
 */
public interface LoyaltyPointsStrategy {
    int calculatePoints(double totalPrice, User user);
}

/**
 * Strategy để gửi thông báo
 * Open/Closed Principle: Dễ thêm channel thông báo mới (Email, SMS, Kafka, etc.)
 */
public interface NotificationStrategy {
    void notify(User user, Ticket ticket);
}

// ============================================================================
// 3. SEAT PRICING STRATEGY IMPLEMENTATIONS
// ============================================================================

package com.cinema.ticketing.strategy.pricing;

import com.cinema.ticketing.model.Seat;
import com.cinema.ticketing.model.ShowTime;
import com.cinema.ticketing.strategy.SeatPricingStrategy;
import java.util.HashMap;
import java.util.Map;

/**
 * Base class cho seat pricing strategy
 * Single Responsibility: Chỉ quản lý giá các loại ghế
 */
public abstract class BaseSeatPricingStrategy implements SeatPricingStrategy {
    protected Map<String, Double> priceMultipliers = new HashMap<>();
    
    protected BaseSeatPricingStrategy() {
        initializeMultipliers();
    }
    
    protected abstract void initializeMultipliers();
    
    @Override
    public double calculatePrice(ShowTime show, Seat seat) {
        Double multiplier = priceMultipliers.getOrDefault(seat.getType(), 1.0);
        return show.getBasePrice() * multiplier;
    }
}

/**
 * Giá tiêu chuẩn
 * NORMAL: 1x
 * VIP: 1.5x (giá cơ bản + 50%)
 * SWEETBOX: 2.5x (giá cơ bản + 150%)
 */
public class StandardSeatPricingStrategy extends BaseSeatPricingStrategy {
    @Override
    protected void initializeMultipliers() {
        priceMultipliers.put("NORMAL", 1.0);
        priceMultipliers.put("VIP", 1.5);
        priceMultipliers.put("SWEETBOX", 2.5);
    }
}

/**
 * Giá ngày lễ (tăng giá)
 */
public class HolidaySeatPricingStrategy extends BaseSeatPricingStrategy {
    @Override
    protected void initializeMultipliers() {
        priceMultipliers.put("NORMAL", 1.2);    // +20%
        priceMultipliers.put("VIP", 1.8);       // +80%
        priceMultipliers.put("SWEETBOX", 3.0);  // +200%
    }
}

/**
 * Giá giờ vàng (tăng giá cao)
 */
public class PrimeTimeSeatPricingStrategy extends BaseSeatPricingStrategy {
    @Override
    protected void initializeMultipliers() {
        priceMultipliers.put("NORMAL", 1.3);
        priceMultipliers.put("VIP", 2.0);
        priceMultipliers.put("SWEETBOX", 3.2);
    }
}

// ============================================================================
// 4. DISCOUNT STRATEGY IMPLEMENTATIONS
// ============================================================================

package com.cinema.ticketing.strategy.discount;

import com.cinema.ticketing.strategy.DiscountStrategy;
import java.util.ArrayList;
import java.util.List;

/**
 * Giảm giá theo phần trăm
 * Ví dụ: STUDENT = 10% off
 */
public class PercentageDiscountStrategy implements DiscountStrategy {
    private final String discountCode;
    private final double percentage;
    
    public PercentageDiscountStrategy(String code, double percent) {
        this.discountCode = code;
        this.percentage = percent;
    }
    
    @Override
    public double applyDiscount(double basePrice, String code) {
        return basePrice * (1 - percentage);
    }
    
    @Override
    public boolean supports(String code) {
        return discountCode.equals(code);
    }
}

/**
 * Giảm giá cố định
 * Ví dụ: FESTIVAL = 40.000 VND fixed discount
 */
public class FixedAmountDiscountStrategy implements DiscountStrategy {
    private final String discountCode;
    private final double discountAmount;
    
    public FixedAmountDiscountStrategy(String code, double amount) {
        this.discountCode = code;
        this.discountAmount = amount;
    }
    
    @Override
    public double applyDiscount(double basePrice, String code) {
        return Math.max(0, basePrice - discountAmount);
    }
    
    @Override
    public boolean supports(String code) {
        return discountCode.equals(code);
    }
}

/**
 * Giảm giá tối đa là X (nhỏ hơn phần trăm hoặc số tiền cố định)
 */
public class CappedDiscountStrategy implements DiscountStrategy {
    private final String discountCode;
    private final double percentage;
    private final double maxDiscount;
    
    public CappedDiscountStrategy(String code, double percent, double maxAmount) {
        this.discountCode = code;
        this.percentage = percent;
        this.maxDiscount = maxAmount;
    }
    
    @Override
    public double applyDiscount(double basePrice, String code) {
        double discount = basePrice * percentage;
        discount = Math.min(discount, maxDiscount);
        return basePrice - discount;
    }
    
    @Override
    public boolean supports(String code) {
        return discountCode.equals(code);
    }
}

/**
 * Manager quản lý nhiều discount strategies
 * Single Responsibility: Chỉ quản lý và áp dụng discount
 * Strategy Pattern: Dễ thêm discount mới
 */
public class DiscountManager {
    private final List<DiscountStrategy> strategies = new ArrayList<>();
    
    public void registerStrategy(DiscountStrategy strategy) {
        strategies.add(strategy);
    }
    
    public double applyDiscount(double basePrice, String discountCode) {
        if (discountCode == null || discountCode.trim().isEmpty()) {
            return basePrice;
        }
        
        return strategies.stream()
            .filter(s -> s.supports(discountCode))
            .findFirst()
            .map(s -> s.applyDiscount(basePrice, discountCode))
            .orElse(basePrice); // Nếu không tìm thấy strategy, trả lại giá gốc
    }
}

// ============================================================================
// 5. LOYALTY POINTS STRATEGY IMPLEMENTATIONS
// ============================================================================

package com.cinema.ticketing.strategy.loyalty;

import com.cinema.ticketing.model.User;
import com.cinema.ticketing.strategy.LoyaltyPointsStrategy;

/**
 * Tích điểm tiêu chuẩn
 * Cứ 10.000 VND = 1 điểm
 */
public class StandardLoyaltyPointsStrategy implements LoyaltyPointsStrategy {
    private static final int POINTS_PER_AMOUNT = 10000;
    
    @Override
    public int calculatePoints(double totalPrice, User user) {
        return (int) (totalPrice / POINTS_PER_AMOUNT);
    }
}

/**
 * Tích điểm cao (premium members)
 * Cứ 5.000 VND = 1 điểm (gấp đôi)
 */
public class PremiumLoyaltyPointsStrategy implements LoyaltyPointsStrategy {
    private static final int POINTS_PER_AMOUNT = 5000;
    
    @Override
    public int calculatePoints(double totalPrice, User user) {
        return (int) (totalPrice / POINTS_PER_AMOUNT);
    }
}

/**
 * Tích điểm theo tầng hạng (tiered)
 * Silver: 1 điểm / 10.000 VND (< 50.000 điểm)
 * Gold: 1 điểm / 7.500 VND (50.000 - 100.000 điểm)
 * Platinum: 1 điểm / 5.000 VND (> 100.000 điểm)
 */
public class TieredLoyaltyPointsStrategy implements LoyaltyPointsStrategy {
    @Override
    public int calculatePoints(double totalPrice, User user) {
        int userTier = calculateUserTier(user);
        
        return switch (userTier) {
            case 1 -> (int) (totalPrice / 10000);  // Silver
            case 2 -> (int) (totalPrice / 7500);   // Gold
            case 3 -> (int) (totalPrice / 5000);   // Platinum
            default -> (int) (totalPrice / 10000);
        };
    }
    
    private int calculateUserTier(User user) {
        int totalPoints = user.getTotalPoints();
        if (totalPoints > 100000) return 3;      // Platinum
        if (totalPoints > 50000) return 2;       // Gold
        return 1;                                 // Silver
    }
}

/**
 * Tích điểm không (cho testing hoặc promotional periods)
 */
public class NoLoyaltyPointsStrategy implements LoyaltyPointsStrategy {
    @Override
    public int calculatePoints(double totalPrice, User user) {
        return 0;
    }
}

// ============================================================================
// 6. NOTIFICATION STRATEGY IMPLEMENTATIONS
// ============================================================================

package com.cinema.ticketing.strategy.notification;

import com.cinema.ticketing.model.User;
import com.cinema.ticketing.model.Ticket;
import com.cinema.ticketing.strategy.NotificationStrategy;
import org.springframework.kafka.core.KafkaTemplate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Push Notification (truyền thống)
 */
public class PushNotificationStrategy implements NotificationStrategy {
    @Override
    public void notify(User user, Ticket ticket) {
        System.out.println(String.format(
            "[PUSH] 📱 Dear %s, your ticket booking is confirmed! Total: %.0f VND",
            user.getName(), ticket.getTotalPrice()
        ));
        // Thực tế: gọi FCM, OneSignal, Firebase Cloud Messaging, etc.
    }
}

/**
 * Email Notification
 */
public class EmailNotificationStrategy implements NotificationStrategy {
    private final EmailService emailService;
    
    public EmailNotificationStrategy(EmailService emailService) {
        this.emailService = emailService;
    }
    
    @Override
    public void notify(User user, Ticket ticket) {
        String subject = "🎬 Ticket Booking Confirmation";
        String body = buildEmailBody(user, ticket);
        
        emailService.send(user.getEmail(), subject, body);
        System.out.println(String.format(
            "[EMAIL] 📧 Confirmation email sent to %s", user.getEmail()
        ));
    }
    
    private String buildEmailBody(User user, Ticket ticket) {
        return String.format(
            "Dear %s,\n\n" +
            "Your ticket has been successfully booked.\n\n" +
            "Movie: %s\n" +
            "Time: %s\n" +
            "Total: %.0f VND\n" +
            "Loyalty Points: +%d\n\n" +
            "Thank you for your purchase!",
            user.getName(),
            ticket.getShow().getMovieName(),
            ticket.getShow().getStartTime(),
            ticket.getTotalPrice(),
            ticket.getLoyaltyPointsEarned()
        );
    }
}

/**
 * SMS Notification
 */
public class SmsNotificationStrategy implements NotificationStrategy {
    private final SmsService smsService;
    
    public SmsNotificationStrategy(SmsService smsService) {
        this.smsService = smsService;
    }
    
    @Override
    public void notify(User user, Ticket ticket) {
        String message = String.format(
            "Booking confirmed! Movie: %s, Total: %.0f VND. Code: %d",
            ticket.getShow().getMovieName(),
            ticket.getTotalPrice(),
            ticket.getId()
        );
        
        smsService.send(user.getPhoneNumber(), message);
        System.out.println(String.format("[SMS] 📱 SMS sent to %s", user.getPhoneNumber()));
    }
}

/**
 * Kafka Event Notification (Async event-driven)
 */
public class KafkaNotificationStrategy implements NotificationStrategy {
    private final KafkaTemplate<String, TicketBookedEvent> kafkaTemplate;
    
    public KafkaNotificationStrategy(KafkaTemplate<String, TicketBookedEvent> template) {
        this.kafkaTemplate = template;
    }
    
    @Override
    public void notify(User user, Ticket ticket) {
        TicketBookedEvent event = new TicketBookedEvent(
            ticket.getId(),
            user.getId(),
            ticket.getTotalPrice(),
            ticket.getLoyaltyPointsEarned(),
            LocalDateTime.now()
        );
        
        kafkaTemplate.send("ticket-events", ticket.getId().toString(), event);
        System.out.println(String.format(
            "[KAFKA] 📤 Event published for ticket %d", ticket.getId()
        ));
    }
    
    public static class TicketBookedEvent {
        private Long ticketId;
        private Long userId;
        private double totalPrice;
        private int loyaltyPoints;
        private LocalDateTime timestamp;
        
        public TicketBookedEvent(Long ticketId, Long userId, double price, int points, LocalDateTime ts) {
            this.ticketId = ticketId;
            this.userId = userId;
            this.totalPrice = price;
            this.loyaltyPoints = points;
            this.timestamp = ts;
        }
        
        // Getters
        public Long getTicketId() { return ticketId; }
        public Long getUserId() { return userId; }
        public double getTotalPrice() { return totalPrice; }
        public int getLoyaltyPoints() { return loyaltyPoints; }
        public LocalDateTime getTimestamp() { return timestamp; }
    }
}

/**
 * Composite Notification: Gửi đến nhiều channels cùng lúc
 * Example: Push + Email + Kafka
 */
public class CompositeNotificationStrategy implements NotificationStrategy {
    private final List<NotificationStrategy> strategies = new ArrayList<>();
    
    public void addStrategy(NotificationStrategy strategy) {
        strategies.add(strategy);
    }
    
    public void removeStrategy(NotificationStrategy strategy) {
        strategies.remove(strategy);
    }
    
    @Override
    public void notify(User user, Ticket ticket) {
        System.out.println("\n=== Sending notifications through all channels ===");
        strategies.forEach(s -> {
            try {
                s.notify(user, ticket);
            } catch (Exception e) {
                System.err.println("Error in notification: " + e.getMessage());
                // Log error, không crash toàn bộ notification
            }
        });
        System.out.println("=== All notifications sent ===\n");
    }
}

/**
 * Dummy notification service (cho testing/development)
 */
public class NoOpNotificationStrategy implements NotificationStrategy {
    @Override
    public void notify(User user, Ticket ticket) {
        System.out.println("[NO-OP] Notification suppressed");
    }
}

// Support services interfaces
public interface EmailService {
    void send(String email, String subject, String body);
}

public interface SmsService {
    void send(String phoneNumber, String message);
}

// ============================================================================
// 7. MAIN TICKETING SERVICE (Orchestrator)
// ============================================================================

package com.cinema.ticketing.service;

import com.cinema.ticketing.model.*;
import com.cinema.ticketing.strategy.*;
import com.cinema.ticketing.strategy.discount.DiscountManager;
import com.cinema.ticketing.repository.TicketRepository;
import java.util.List;

/**
 * TicketingService - Orchestrator
 * 
 * Single Responsibility: Điều phối quy trình đặt vé
 * Open/Closed: Dễ mở rộng bằng cách thêm strategy mới
 * Liskov Substitution: Tất cả strategies có thể substitute nhau
 * Interface Segregation: Phụ thuộc vào interface nhỏ, không phụ thuộc toàn bộ
 * Dependency Inversion: Phụ thuộc vào abstraction (interface), không phụ thuộc detail
 */
public class TicketingService {
    private final SeatPricingStrategy seatPricingStrategy;
    private final DiscountManager discountManager;
    private final LoyaltyPointsStrategy loyaltyPointsStrategy;
    private final NotificationStrategy notificationStrategy;
    private final TicketRepository ticketRepository;
    
    /**
     * Constructor Injection - Dependency Inversion Principle
     * Tất cả dependency được inject từ bên ngoài
     */
    public TicketingService(
            SeatPricingStrategy seatPricingStrategy,
            DiscountManager discountManager,
            LoyaltyPointsStrategy loyaltyPointsStrategy,
            NotificationStrategy notificationStrategy,
            TicketRepository ticketRepository) {
        this.seatPricingStrategy = seatPricingStrategy;
        this.discountManager = discountManager;
        this.loyaltyPointsStrategy = loyaltyPointsStrategy;
        this.notificationStrategy = notificationStrategy;
        this.ticketRepository = ticketRepository;
    }
    
    /**
     * Điều phối quy trình đặt vé
     * 
     * Flow:
     * 1. Validate input
     * 2. Tính giá cơ bản (delegate to SeatPricingStrategy)
     * 3. Áp dụng khuyến mại (delegate to DiscountManager)
     * 4. Tính tích điểm (delegate to LoyaltyPointsStrategy)
     * 5. Thêm điểm cho user
     * 6. Tạo Ticket object
     * 7. Lưu vào database
     * 8. Gửi thông báo (delegate to NotificationStrategy)
     * 9. Return ticket
     */
    public Ticket bookTicket(User user, ShowTime show, List<Seat> seats, String discountCode) {
        // Step 1: Validate
        validateBookingRequest(user, show, seats);
        
        // Step 2: Calculate base price
        // ✅ Delegate to strategy - dễ thay đổi quy tắc giá
        double basePrice = calculateBasePrice(show, seats);
        System.out.println(String.format("Base price: %.0f VND", basePrice));
        
        // Step 3: Apply discount
        // ✅ Delegate to DiscountManager - dễ thêm discount mới
        double finalPrice = discountManager.applyDiscount(basePrice, discountCode);
        if (discountCode != null) {
            double discount = basePrice - finalPrice;
            System.out.println(String.format(
                "Discount (%s): %.0f VND -> Final price: %.0f VND",
                discountCode, discount, finalPrice
            ));
        }
        
        // Step 4: Calculate loyalty points
        // ✅ Delegate to strategy - dễ thay đổi quy tắc tích điểm
        int loyaltyPoints = loyaltyPointsStrategy.calculatePoints(finalPrice, user);
        System.out.println(String.format("Loyalty points earned: %d", loyaltyPoints));
        
        // Step 5: Add points to user
        user.addPoints(loyaltyPoints);
        
        // Step 6: Create ticket
        Ticket ticket = new Ticket(user, show, seats, finalPrice);
        ticket.setLoyaltyPointsEarned(loyaltyPoints);
        
        // Step 7: Persist to database
        ticketRepository.save(ticket);
        System.out.println(String.format("Ticket saved with ID: %d", ticket.getId()));
        
        // Step 8: Send notification
        // ✅ Delegate to strategy - dễ thêm notification channel mới
        notificationStrategy.notify(user, ticket);
        
        // Step 9: Return ticket
        return ticket;
    }
    
    /**
     * Tính giá cơ bản cho tất cả ghế
     */
    private double calculateBasePrice(ShowTime show, List<Seat> seats) {
        return seats.stream()
            .mapToDouble(seat -> seatPricingStrategy.calculatePrice(show, seat))
            .sum();
    }
    
    /**
     * Validate input
     */
    private void validateBookingRequest(User user, ShowTime show, List<Seat> seats) {
        if (user == null) {
            throw new IllegalArgumentException("User cannot be null");
        }
        
        if (show == null) {
            throw new IllegalArgumentException("ShowTime cannot be null");
        }
        
        if (seats == null || seats.isEmpty()) {
            throw new IllegalArgumentException("At least one seat must be selected");
        }
        
        if (seats.stream().anyMatch(Seat::isBooked)) {
            throw new IllegalStateException("Some seats are already booked");
        }
    }
}

// ============================================================================
// 8. REPOSITORY INTERFACE
// ============================================================================

package com.cinema.ticketing.repository;

import com.cinema.ticketing.model.Ticket;

public interface TicketRepository {
    void save(Ticket ticket);
    Ticket findById(Long id);
}

// ============================================================================
// 9. SPRING CONFIGURATION (DEPENDENCY INJECTION)
// ============================================================================

package com.cinema.ticketing.config;

import com.cinema.ticketing.service.TicketingService;
import com.cinema.ticketing.strategy.*;
import com.cinema.ticketing.strategy.pricing.*;
import com.cinema.ticketing.strategy.discount.*;
import com.cinema.ticketing.strategy.loyalty.*;
import com.cinema.ticketing.strategy.notification.*;
import com.cinema.ticketing.repository.TicketRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Spring Configuration
 * 
 * Tất cả dependency được cấu hình ở đây
 * ✅ Dễ thay đổi implementation
 * ✅ Dễ thêm strategy mới
 * ✅ TicketingService không cần sửa đổi
 */
@Configuration
public class TicketingConfiguration {
    
    /**
     * Bean: Seat Pricing Strategy
     * 
     * Thay đổi giá chiến lược mà không cần sửa code
     * Có thể switch giữa:
     * - StandardSeatPricingStrategy
     * - HolidaySeatPricingStrategy
     * - PrimeTimeSeatPricingStrategy
     */
    @Bean
    public SeatPricingStrategy seatPricingStrategy() {
        // Chọn strategy dựa trên property hoặc current time
        // String strategy = environment.getProperty("ticketing.pricing.strategy");
        // if ("HOLIDAY".equals(strategy)) return new HolidaySeatPricingStrategy();
        
        return new StandardSeatPricingStrategy();
    }
    
    /**
     * Bean: Discount Manager
     * 
     * Quản lý tất cả discount strategies
     * ✅ Thêm discount mới mà không sửa TicketingService
     */
    @Bean
    public DiscountManager discountManager() {
        DiscountManager manager = new DiscountManager();
        
        // Register discount strategies
        // Standard discounts
        manager.registerStrategy(new PercentageDiscountStrategy("STUDENT", 0.10));    // 10% off
        manager.registerStrategy(new FixedAmountDiscountStrategy("FESTIVAL", 40000));  // 40k fixed
        manager.registerStrategy(new PercentageDiscountStrategy("SENIOR", 0.15));     // 15% off
        
        // New discount added without modifying TicketingService! ✅
        manager.registerStrategy(new PercentageDiscountStrategy("BLACK_FRIDAY", 0.25)); // 25% off
        manager.registerStrategy(new PercentageDiscountStrategy("CHRISTMAS", 0.20));    // 20% off
        manager.registerStrategy(new CappedDiscountStrategy("VIP_MEMBER", 0.15, 100000)); // 15% capped at 100k
        
        return manager;
    }
    
    /**
     * Bean: Loyalty Points Strategy
     * 
     * Thay đổi quy tắc tích điểm mà không cần sửa code
     * Có thể switch giữa:
     * - StandardLoyaltyPointsStrategy
     * - PremiumLoyaltyPointsStrategy
     * - TieredLoyaltyPointsStrategy
     */
    @Bean
    public LoyaltyPointsStrategy loyaltyPointsStrategy() {
        // Thử với tiered strategy
        return new TieredLoyaltyPointsStrategy();
        // return new StandardLoyaltyPointsStrategy();
        // return new PremiumLoyaltyPointsStrategy();
    }
    
    /**
     * Bean: Notification Strategy
     * 
     * Thay đổi notification channels mà không cần sửa code
     * ✅ Composite: Gửi đến nhiều channels cùng lúc
     * ✅ Có thể add/remove channel bất kỳ lúc nào
     */
    @Bean
    public NotificationStrategy notificationStrategy(
            EmailService emailService,
            KafkaTemplate<String, KafkaNotificationStrategy.TicketBookedEvent> kafkaTemplate) {
        
        CompositeNotificationStrategy composite = new CompositeNotificationStrategy();
        
        // Add notification channels
        composite.addStrategy(new PushNotificationStrategy());
        composite.addStrategy(new EmailNotificationStrategy(emailService));
        composite.addStrategy(new KafkaNotificationStrategy(kafkaTemplate));
        
        // Có thể thêm SMS strategy mà không sửa TicketingService ✅
        // composite.addStrategy(new SmsNotificationStrategy(smsService));
        
        return composite;
    }
    
    /**
     * Alternative: Single notification strategy (nếu không cần composite)
     */
    @Bean(name = "singleNotificationStrategy")
    public NotificationStrategy singleNotificationStrategy() {
        return new PushNotificationStrategy();
        // return new EmailNotificationStrategy(emailService);
        // return new NoOpNotificationStrategy();
    }
    
    /**
     * Bean: TicketingService
     * 
     * Spring tự động inject tất cả dependencies
     * No hard-coded dependencies!
     */
    @Bean
    public TicketingService ticketingService(
            SeatPricingStrategy seatPricingStrategy,
            DiscountManager discountManager,
            LoyaltyPointsStrategy loyaltyPointsStrategy,
            NotificationStrategy notificationStrategy,
            TicketRepository ticketRepository) {
        
        return new TicketingService(
            seatPricingStrategy,
            discountManager,
            loyaltyPointsStrategy,
            notificationStrategy,
            ticketRepository
        );
    }
}

// ============================================================================
// 10. EMAIL & SMS SERVICE IMPLEMENTATIONS
// ============================================================================

package com.cinema.ticketing.service;

public class EmailServiceImpl implements EmailService {
    @Override
    public void send(String email, String subject, String body) {
        System.out.println(String.format(
            "[EmailService] Sending email to %s\nSubject: %s\nBody: %s",
            email, subject, body
        ));
        // Thực tế: gọi SendGrid, AWS SES, SMTP, etc.
    }
}

public class SmsServiceImpl implements SmsService {
    @Override
    public void send(String phoneNumber, String message) {
        System.out.println(String.format(
            "[SmsService] Sending SMS to %s\nMessage: %s",
            phoneNumber, message
        ));
        // Thực tế: gọi Twilio, AWS SNS, etc.
    }
}
