# PHẦN 1: REFACTOR HỆ THỐNG ĐẶT VÉ THEO KIẾN TRÚC SOLID & STRATEGY PATTERN

---

## 1️⃣ PHÂN TÍCH CÁC VẤN ĐỀ THIẾT KẾ HIỆN TẠI

### 1.1 Các Vấn Đề Chính

#### ❌ **Vấn đề 1: Vi phạm Single Responsibility Principle (SRP)**

```
TicketingService chịu trách nhiệm cho:
- Tính toán giá vé (SeatPricing)
- Áp dụng khuyến mại (Discount)
- Tính tích điểm (LoyaltyPoints)
- Gửi thông báo (Notification)
- Điều phối quy trình đặt vé (Orchestration)
```

**Impact**: Nếu thay đổi 1 logic, có thể ảnh hưởng đến 5 hành động khác → Khó test, dễ bug.

#### ❌ **Vấn đề 2: Vi phạm Open/Closed Principle (OCP)**

```
Thêm loại ghế mới (PREMIUM)?
  → Sửa 6-7 dòng trong TicketingService
  
Thêm chương trình khuyến mại mới?
  → Sửa 4-5 dòng trong TicketingService
  
Đổi quy tắc tích điểm?
  → Sửa 3-4 dòng trong TicketingService
```

**Nguyên tắc OCP**: Mở rộng (Extension) mà không cần sửa (Modification)

#### ❌ **Vấn đề 3: Coupling cứng (Tight Coupling)**

- Logic giá vé hard-coded → Không thể đổi quy tắc
- Logic khuyến mại hard-coded → Không thể extend
- Logic thông báo hard-coded → Chỉ dùng System.out.println
- Không có Dependency Injection

#### ❌ **Vấn đề 4: Violates Interface Segregation Principle (ISP)**

```
TicketingService đang "implement" quá nhiều interface ngầm:
- IPricingCalculator
- IDiscountProcessor
- ILoyaltyPointsCalculator
- INotificationService
```

Không thể replace chỉ 1 phần → Phải replace toàn bộ.

#### ❌ **Vấn đề 5: Violates Dependency Inversion Principle (DIP)**

```
TicketingService phụ thuộc vào:
- String comparisons ("VIP", "STUDENT", etc.)
- Hard-coded constants (20000, 50000, 40000)
- System.out.println (High-level class phụ thuộc Low-level detail)
```

Không thể mock, không thể test unit test riêng lẻ.

---

## 2️⃣ KIẾN TRÚC TRƯỚC VÀ SAU REFACTOR

### 2.1 Kiến Trúc TRƯỚC (Monolithic)

```
┌─────────────────────────────────────────────┐
│         TicketingService                    │
│  (Chứa mọi logic, nặng nề, khó test)       │
├─────────────────────────────────────────────┤
│ - bookTicket()                              │
│   ├─ Tính giá (loop seats, if-else)       │
│   ├─ Áp khuyến mại (if-else)               │
│   ├─ Tính điểm (formula)                   │
│   ├─ Gửi notification (println)            │
│   └─ Tạo Ticket object                     │
└─────────────────────────────────────────────┘
```

**Vấn đề:**
- Cột dọc chứa quá nhiều trách nhiệm
- Khó test từng logic riêng
- Khó extend khi có yêu cầu mới
- High coupling, Low cohesion

---

### 2.2 Kiến Trúc SAU (SOLID + Strategy Pattern)

```
┌────────────────────────────────────────────────────────────────┐
│                    TicketingService (Orchestrator)             │
│            - Chỉ điều phối, không chứa logic                  │
└────────────────────────────────────────────────────────────────┘
                                ↓
     ┌──────────────┬──────────────┬──────────────┬──────────────┐
     ↓              ↓              ↓              ↓              ↓
┌─────────┐  ┌──────────┐  ┌────────────┐  ┌──────────┐  ┌─────────┐
│Seat Pricing│Discount  │Loyalty Points│Notification│ Ticket   │
│ Strategy  │ Strategy │   Strategy   │  Strategy  │ Creator  │
└─────────┘  └──────────┘  └────────────┘  └──────────┘  └─────────┘
  ├─ VIP    ├─ STUDENT  ├─ Default     ├─ Push      ├─ build()
  ├─ SWEET  ├─ FESTIVAL ├─ Premium     ├─ Email     └─ validate()
  └─ NORMAL ├─ BLACK_FRI└─ Silver       ├─ Kafka
             └─ Custom    └─ Gold        └─ SMS
             
┌──────────────────────────────────────────────────────────────┐
│                    Spring DI Container                        │
│  (Quản lý dependency injection, không hard-code)             │
└──────────────────────────────────────────────────────────────┘
```

**Lợi ích:**
- Mỗi class có 1 trách nhiệm rõ ràng
- Thêm feature mới mà không sửa TicketingService
- Dễ test unit test từng strategy riêng
- Dễ mock dependencies
- Dễ swap implementation

---

## 3️⃣ INTERFACE DEFINITIONS

Tất cả strategy đều implement interface:

```java
// 1. Seat Pricing Strategy
public interface SeatPricingStrategy {
    double calculatePrice(ShowTime show, Seat seat);
}

// 2. Discount Strategy
public interface DiscountStrategy {
    double applyDiscount(double basePrice, String discountCode);
    boolean supports(String discountCode);
}

// 3. Loyalty Points Strategy
public interface LoyaltyPointsStrategy {
    int calculatePoints(double totalPrice, User user);
}

// 4. Notification Strategy
public interface NotificationStrategy {
    void notify(User user, Ticket ticket);
}

// 5. Ticket Creator (Builder pattern)
public interface TicketCreator {
    Ticket createTicket(User user, ShowTime show, List<Seat> seats, double totalPrice);
}
```

---

## 4️⃣ IMPLEMENTATION CHI TIẾT

### 4.1 Seat Pricing Strategy Implementation

```java
// Base class với cấu hình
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

// Standard Implementation
public class StandardSeatPricingStrategy extends BaseSeatPricingStrategy {
    @Override
    protected void initializeMultipliers() {
        priceMultipliers.put("NORMAL", 1.0);
        priceMultipliers.put("VIP", 1.5);      // +50%
        priceMultipliers.put("SWEETBOX", 2.5); // +150%
    }
}

// Future: Holiday Pricing
public class HolidaySeatPricingStrategy extends BaseSeatPricingStrategy {
    @Override
    protected void initializeMultipliers() {
        priceMultipliers.put("NORMAL", 1.2);
        priceMultipliers.put("VIP", 1.8);
        priceMultipliers.put("SWEETBOX", 3.0);
    }
}
```

### 4.2 Discount Strategy Implementation

```java
public interface DiscountStrategy {
    double applyDiscount(double basePrice, String discountCode);
    boolean supports(String discountCode);
}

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

// Manager để quản lý multiple discount strategies
public class DiscountManager {
    private final List<DiscountStrategy> strategies;
    
    public DiscountManager() {
        this.strategies = new ArrayList<>();
    }
    
    public void registerStrategy(DiscountStrategy strategy) {
        strategies.add(strategy);
    }
    
    public double applyDiscount(double basePrice, String discountCode) {
        if (discountCode == null) return basePrice;
        
        return strategies.stream()
            .filter(s -> s.supports(discountCode))
            .findFirst()
            .map(s -> s.applyDiscount(basePrice, discountCode))
            .orElse(basePrice);
    }
}
```

### 4.3 Loyalty Points Strategy Implementation

```java
public interface LoyaltyPointsStrategy {
    int calculatePoints(double totalPrice, User user);
}

public class StandardLoyaltyPointsStrategy implements LoyaltyPointsStrategy {
    private static final int POINTS_PER_AMOUNT = 10000; // 1 điểm = 10k
    
    @Override
    public int calculatePoints(double totalPrice, User user) {
        return (int) (totalPrice / POINTS_PER_AMOUNT);
    }
}

public class PremiumLoyaltyPointsStrategy implements LoyaltyPointsStrategy {
    private static final int POINTS_PER_AMOUNT = 5000; // 1 điểm = 5k (gấp đôi)
    
    @Override
    public int calculatePoints(double totalPrice, User user) {
        return (int) (totalPrice / POINTS_PER_AMOUNT);
    }
}

public class TieredLoyaltyPointsStrategy implements LoyaltyPointsStrategy {
    @Override
    public int calculatePoints(double totalPrice, User user) {
        int tierLevel = calculateUserTier(user);
        
        return switch (tierLevel) {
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
```

### 4.4 Notification Strategy Implementation

```java
public interface NotificationStrategy {
    void notify(User user, Ticket ticket);
}

public class PushNotificationStrategy implements NotificationStrategy {
    @Override
    public void notify(User user, Ticket ticket) {
        System.out.println("📱 Push notification to device: Ticket booked!");
        // Thực tế: gọi FCM, OneSignal, etc.
    }
}

public class EmailNotificationStrategy implements NotificationStrategy {
    private final EmailService emailService;
    
    public EmailNotificationStrategy(EmailService emailService) {
        this.emailService = emailService;
    }
    
    @Override
    public void notify(User user, Ticket ticket) {
        String subject = "Ticket Booking Confirmation";
        String body = String.format(
            "Dear %s,\nYour ticket has been booked.\nTotal: %.0f VND",
            user.getName(), ticket.getTotalPrice()
        );
        emailService.send(user.getEmail(), subject, body);
    }
}

public class KafkaNotificationStrategy implements NotificationStrategy {
    private final KafkaTemplate<String, TicketBookedEvent> kafkaTemplate;
    
    public KafkaNotificationStrategy(KafkaTemplate<String, TicketBookedEvent> template) {
        this.kafkaTemplate = template;
    }
    
    @Override
    public void notify(User user, Ticket ticket) {
        TicketBookedEvent event = new TicketBookedEvent(user.getId(), ticket.getId());
        kafkaTemplate.send("ticket-events", event);
    }
}

public class CompositeNotificationStrategy implements NotificationStrategy {
    private final List<NotificationStrategy> strategies = new ArrayList<>();
    
    public void addStrategy(NotificationStrategy strategy) {
        strategies.add(strategy);
    }
    
    @Override
    public void notify(User user, Ticket ticket) {
        strategies.forEach(s -> s.notify(user, ticket));
    }
}
```

### 4.5 TicketingService (Orchestrator Pattern)

```java
@Service
public class TicketingService {
    private final SeatPricingStrategy seatPricingStrategy;
    private final DiscountManager discountManager;
    private final LoyaltyPointsStrategy loyaltyPointsStrategy;
    private final NotificationStrategy notificationStrategy;
    private final TicketRepository ticketRepository;
    
    // Constructor Injection (Dependency Inversion)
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
     * Logic được chia tách thành các strategy
     */
    public Ticket bookTicket(User user, ShowTime show, List<Seat> seats, String discountCode) {
        // Step 1: Validate input
        validateBookingRequest(user, show, seats);
        
        // Step 2: Calculate base price (delegate to strategy)
        double basePrice = calculateBasePrice(show, seats);
        
        // Step 3: Apply discount (delegate to strategy)
        double finalPrice = discountManager.applyDiscount(basePrice, discountCode);
        
        // Step 4: Calculate loyalty points (delegate to strategy)
        int loyaltyPoints = loyaltyPointsStrategy.calculatePoints(finalPrice, user);
        
        // Step 5: Add points to user
        user.addPoints(loyaltyPoints);
        
        // Step 6: Create ticket
        Ticket ticket = new Ticket(user, show, seats, finalPrice);
        ticket.setLoyaltyPointsEarned(loyaltyPoints);
        
        // Step 7: Persist
        ticketRepository.save(ticket);
        
        // Step 8: Send notification (delegate to strategy)
        notificationStrategy.notify(user, ticket);
        
        return ticket;
    }
    
    private double calculateBasePrice(ShowTime show, List<Seat> seats) {
        return seats.stream()
            .mapToDouble(seat -> seatPricingStrategy.calculatePrice(show, seat))
            .sum();
    }
    
    private void validateBookingRequest(User user, ShowTime show, List<Seat> seats) {
        if (user == null || show == null || seats == null || seats.isEmpty()) {
            throw new IllegalArgumentException("Invalid booking request");
        }
        
        if (seats.stream().anyMatch(Seat::isBooked)) {
            throw new IllegalStateException("Some seats are already booked");
        }
    }
}
```

---

## 5️⃣ SPRING CONFIGURATION & DEPENDENCY INJECTION

```java
@Configuration
public class TicketingConfiguration {
    
    /**
     * Cấu hình Seat Pricing Strategy
     * Dễ thay đổi implementation mà không cần sửa code
     */
    @Bean
    public SeatPricingStrategy seatPricingStrategy() {
        // Chọn strategy dựa trên property hoặc logic
        return new StandardSeatPricingStrategy();
        // return new HolidaySeatPricingStrategy(); // Dễ thay đổi
    }
    
    /**
     * Cấu hình Discount Manager với các strategy
     * Thêm strategy mới mà không sửa service
     */
    @Bean
    public DiscountManager discountManager() {
        DiscountManager manager = new DiscountManager();
        
        // Register các discount strategies
        manager.registerStrategy(new PercentageDiscountStrategy("STUDENT", 0.1));  // 10% off
        manager.registerStrategy(new FixedAmountDiscountStrategy("FESTIVAL", 40000)); // 40k fixed
        manager.registerStrategy(new PercentageDiscountStrategy("BLACK_FRIDAY", 0.25)); // 25% off (dễ thêm)
        
        return manager;
    }
    
    /**
     * Cấu hình Loyalty Points Strategy
     */
    @Bean
    public LoyaltyPointsStrategy loyaltyPointsStrategy() {
        return new StandardLoyaltyPointsStrategy();
        // return new TieredLoyaltyPointsStrategy(); // Dễ thay đổi
    }
    
    /**
     * Cấu hình Notification Strategy
     * Có thể composite nhiều notification channels
     */
    @Bean
    public NotificationStrategy notificationStrategy(
            EmailService emailService,
            KafkaTemplate<String, TicketBookedEvent> kafkaTemplate) {
        
        CompositeNotificationStrategy composite = new CompositeNotificationStrategy();
        composite.addStrategy(new PushNotificationStrategy());
        composite.addStrategy(new EmailNotificationStrategy(emailService));
        composite.addStrategy(new KafkaNotificationStrategy(kafkaTemplate));
        
        return composite;
    }
    
    /**
     * Cấu hình TicketingService
     * Spring tự động inject tất cả dependencies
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
```

---

## 6️⃣ CHỨNG MINH TÍNH MỞ RỘNG

### ✅ Scenario 1: Thêm chương trình khuyến mại BLACK_FRIDAY

**TRƯỚC**: Sửa TicketingService

```java
// ❌ Phải sửa hàm bookTicket
if (discountCode.equals("BLACK_FRIDAY")) {
    total = total * 0.75; // 25% discount
}
```

**SAU**: Chỉ cần cấu hình

```java
// ✅ Chỉ cấu hình trong TicketingConfiguration
@Bean
public DiscountManager discountManager() {
    DiscountManager manager = new DiscountManager();
    manager.registerStrategy(new PercentageDiscountStrategy("BLACK_FRIDAY", 0.25));
    return manager;
}
// TicketingService không cần thay đổi!
```

### ✅ Scenario 2: Đổi Push Notification sang Email + Kafka

**TRƯỚC**: Sửa TicketingService

```java
// ❌ Phải sửa trong bookTicket method
System.out.println("Push notification..."); // Xóa
emailService.send(...);  // Thêm
kafkaTemplate.send(...); // Thêm
```

**SAU**: Chỉ cần cấu hình

```java
// ✅ Chỉ cấu hình trong TicketingConfiguration
@Bean
public NotificationStrategy notificationStrategy(...) {
    CompositeNotificationStrategy composite = new CompositeNotificationStrategy();
    composite.addStrategy(new EmailNotificationStrategy(emailService));
    composite.addStrategy(new KafkaNotificationStrategy(kafkaTemplate));
    return composite;
}
// TicketingService không cần thay đổi!
```

### ✅ Scenario 3: Thay đổi quy tắc tích điểm

**TRƯỚC**: Sửa TicketingService

```java
// ❌ Phải sửa công thức
int loyaltyPoints = (int) (total / 5000); // Từ 10000 → 5000
```

**SAU**: Chỉ cần swap strategy

```java
// ✅ Chỉ thay đổi bean configuration
@Bean
public LoyaltyPointsStrategy loyaltyPointsStrategy() {
    return new TieredLoyaltyPointsStrategy(); // Thay từ StandardLoyaltyPointsStrategy
}
// TicketingService không cần thay đổi!
```

---

## 7️⃣ UNIT TEST EXAMPLES

```java
public class TicketingServiceTest {
    
    private TicketingService ticketingService;
    private SeatPricingStrategy mockPricingStrategy;
    private DiscountManager mockDiscountManager;
    private LoyaltyPointsStrategy mockLoyaltyStrategy;
    private NotificationStrategy mockNotificationStrategy;
    private TicketRepository mockTicketRepository;
    
    @Before
    public void setUp() {
        // Mock tất cả dependencies
        mockPricingStrategy = mock(SeatPricingStrategy.class);
        mockDiscountManager = mock(DiscountManager.class);
        mockLoyaltyStrategy = mock(LoyaltyPointsStrategy.class);
        mockNotificationStrategy = mock(NotificationStrategy.class);
        mockTicketRepository = mock(TicketRepository.class);
        
        ticketingService = new TicketingService(
            mockPricingStrategy,
            mockDiscountManager,
            mockLoyaltyStrategy,
            mockNotificationStrategy,
            mockTicketRepository
        );
    }
    
    @Test
    public void testBookTicket_CorrectPriceCalculation() {
        // Arrange
        User user = new User(1L, "John");
        ShowTime show = new ShowTime(100000); // 100k base price
        List<Seat> seats = Arrays.asList(
            new Seat("NORMAL"),
            new Seat("VIP")
        );
        
        when(mockPricingStrategy.calculatePrice(show, seats.get(0))).thenReturn(100000.0);
        when(mockPricingStrategy.calculatePrice(show, seats.get(1))).thenReturn(150000.0);
        when(mockDiscountManager.applyDiscount(250000.0, null)).thenReturn(250000.0);
        when(mockLoyaltyStrategy.calculatePoints(250000.0, user)).thenReturn(25);
        
        // Act
        Ticket ticket = ticketingService.bookTicket(user, show, seats, null);
        
        // Assert
        assertEquals(250000.0, ticket.getTotalPrice(), 0.01);
        assertEquals(25, ticket.getLoyaltyPointsEarned());
        
        // Verify notification was called
        verify(mockNotificationStrategy, times(1)).notify(user, ticket);
    }
    
    @Test
    public void testBookTicket_DiscountApplied() {
        // Arrange
        User user = new User(1L, "John");
        ShowTime show = new ShowTime(100000);
        List<Seat> seats = Arrays.asList(new Seat("NORMAL"));
        
        when(mockPricingStrategy.calculatePrice(show, seats.get(0))).thenReturn(100000.0);
        when(mockDiscountManager.applyDiscount(100000.0, "STUDENT")).thenReturn(90000.0); // 10% off
        when(mockLoyaltyStrategy.calculatePoints(90000.0, user)).thenReturn(9);
        
        // Act
        Ticket ticket = ticketingService.bookTicket(user, show, seats, "STUDENT");
        
        // Assert
        assertEquals(90000.0, ticket.getTotalPrice(), 0.01);
        verify(mockDiscountManager).applyDiscount(100000.0, "STUDENT");
    }
    
    @Test
    public void testPricingStrategy_CanBeMocked() {
        // ✅ Dễ test từng strategy riêng
        SeatPricingStrategy strategy = new StandardSeatPricingStrategy();
        
        ShowTime show = new ShowTime(100000);
        Seat vipSeat = new Seat("VIP");
        
        double price = strategy.calculatePrice(show, vipSeat);
        assertEquals(150000.0, price, 0.01); // 100000 * 1.5
    }
}
```

---

## 8️⃣ SO SÁNH TRƯỚC VÀ SAU

| Khía cạnh | TRƯỚC | SAU |
|-----------|-------|-----|
| **Số dòng trong TicketingService** | 30-40 dòng | 50 dòng (nhưng chỉ điều phối) |
| **Thêm discount mới** | Sửa TicketingService | Chỉ cấu hình |
| **Thêm loại notification** | Sửa TicketingService | Chỉ cấu hình |
| **Thay đổi quy tắc tích điểm** | Sửa TicketingService | Chỉ cấu hình |
| **Unit test** | Khó, phải test toàn bộ | Dễ, test từng strategy |
| **Coupling** | Tight (hard-code) | Loose (interface-based) |
| **OCP tuân thủ** | ❌ Phải sửa code | ✅ Chỉ cấu hình |
| **SRP tuân thủ** | ❌ Quá nhiều trách nhiệm | ✅ Mỗi class 1 trách nhiệm |
| **DIP tuân thủ** | ❌ Phụ thuộc detail | ✅ Phụ thuộc abstraction |

---

## 9️⃣ SOLID PRINCIPLES ĐƯỢC CẢI THIỆN

### **S - Single Responsibility Principle** ✅
- **Trước**: TicketingService chứa: pricing, discount, loyalty, notification
- **Sau**: Mỗi strategy có 1 trách nhiệm:
  - `SeatPricingStrategy` → Tính giá ghế
  - `DiscountStrategy` → Áp khuyến mại
  - `LoyaltyPointsStrategy` → Tính điểm
  - `NotificationStrategy` → Gửi thông báo
  - `TicketingService` → Điều phối

### **O - Open/Closed Principle** ✅
- **Trước**: Mở rộng = Sửa code
- **Sau**: Mở rộng = Thêm class implementation mới
  ```java
  // Thêm discount mới mà không sửa code
  public class ChristmasDiscountStrategy implements DiscountStrategy { ... }
  ```

### **L - Liskov Substitution Principle** ✅
- **Sau**: Tất cả strategy có thể substitute nhau
  ```java
  DiscountStrategy s1 = new PercentageDiscountStrategy(...);
  DiscountStrategy s2 = new FixedAmountDiscountStrategy(...);
  // Cả hai hoạt động như nhau từ perspective của DiscountManager
  ```

### **I - Interface Segregation Principle** ✅
- **Trước**: TicketingService "implement" nhiều interface ngầm
- **Sau**: Tách thành nhiều interface nhỏ
  ```java
  public interface SeatPricingStrategy { }
  public interface DiscountStrategy { }
  public interface LoyaltyPointsStrategy { }
  public interface NotificationStrategy { }
  ```

### **D - Dependency Inversion Principle** ✅
- **Trước**: TicketingService → Hard-code, String comparisons, System.out
- **Sau**: TicketingService → Interface abstractions (DI)
  ```java
  public TicketingService(
      SeatPricingStrategy strategy,
      DiscountManager manager,
      // ... interface abstractions
  )
  ```

---

## 🔟 KẾT LUẬN

Sau khi refactor theo SOLID + Strategy Pattern:

1. ✅ **Mở rộng dễ dàng**: Thêm feature mà không sửa TicketingService
2. ✅ **Dễ test**: Mock từng dependency
3. ✅ **Dễ maintain**: Code rõ ràng, trách nhiệm được chia tách
4. ✅ **Flexible**: Có thể swap implementation bất kỳ lúc nào
5. ✅ **Scalable**: Khi project lớn, dễ mở rộng
6. ✅ **SOLID compliant**: Tuân thủ tất cả 5 nguyên tắc

Áp dụng design pattern không chỉ là viết code tốt hơn, mà là xây dựng
hệ thống có khả năng thích ứng với thay đổi yêu cầu trong tương lai.
