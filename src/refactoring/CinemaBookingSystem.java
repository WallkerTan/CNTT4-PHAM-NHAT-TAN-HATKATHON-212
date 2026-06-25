import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.*;
import org.redisson.api.*;
import org.springframework.stereotype.Service;
import org.springframework.cache.annotation.*;
import org.springframework.scheduling.annotation.*;

// ===================================================================
// MODULE 1: ENTITY CLASSES (GIỮ NGUYÊN)
// ===================================================================

class User {
    private String id;
    private String name;
    private int loyaltyPoints;

    public User(String id, String name) {
        this.id = id;
        this.name = name;
        this.loyaltyPoints = 0;
    }

    public void addPoints(int points) {
        this.loyaltyPoints += points;
    }

    public int getLoyaltyPoints() {
        return loyaltyPoints;
    }

    public String getId() {
        return id;
    }
}


class ShowTime {
    private String id;
    private double basePrice;

    public ShowTime(String id, double basePrice) {
        this.id = id;
        this.basePrice = basePrice;
    }

    public double getBasePrice() {
        return basePrice;
    }
}


class Seat {
    private String id;
    private String type; // VIP, SWEETBOX, NORMAL

    public Seat(String id, String type) {
        this.id = id;
        this.type = type;
    }

    public String getType() {
        return type;
    }

    public String getId() {
        return id;
    }
}


class Ticket {
    private User user;
    private ShowTime show;
    private List<Seat> seats;
    private double total;
    private String status; // CONFIRMED, PENDING, CANCELLED

    public Ticket(User user, ShowTime show, List<Seat> seats, double total) {
        this.user = user;
        this.show = show;
        this.seats = seats;
        this.total = total;
        this.status = "CONFIRMED";
    }

    @Override
    public String toString() {
        return "Ticket{" + "user=" + user.getId() + ", total=" + total + ", status='" + status
                + '\'' + ", seats=" + seats.size() + '}';
    }
}

// ===================================================================
// MODULE 2: SERVICE INTERFACES (GIỮ NGUYÊN)
// ===================================================================


interface NotificationService {
    void pushNotification(String userId, String message);
}

// ===================================================================
// MODULE 3: DEMAND SERVICE (MỚI - CHO DYNAMIC PRICING)
// ===================================================================


@Service
class DemandService {
    // Dùng Redis Streams để track real-time demand
    private Map<String, Integer> showTimeDemand = new ConcurrentHashMap<>();

    public void recordSelection(String showTimeId) {
        showTimeDemand.merge(showTimeId, 1, Integer::sum);
    }

    public int getDemand(String showTimeId) {
        return showTimeDemand.getOrDefault(showTimeId, 0);
    }

    public double calculateDemandMultiplier(String showTimeId) {
        int demand = getDemand(showTimeId);
        if (demand > 100)
            return 1.5; // High demand
        if (demand > 50)
            return 1.2;
        if (demand > 20)
            return 1.1;
        return 1.0;
    }
}

// ===================================================================
// MODULE 4: PRICING ENGINE (MỚI - CHO DYNAMIC PRICING)
// ===================================================================


@Service
class PricingEngine {
    private DemandService demandService;
    private InventoryService inventoryService;
    private CacheService cacheService;

    public PricingEngine(DemandService demandService, InventoryService inventoryService,
            CacheService cacheService) {
        this.demandService = demandService;
        this.inventoryService = inventoryService;
        this.cacheService = cacheService;
    }

    @Cacheable(value = "seatPrices", key = "#showTimeId + '_' + #seatId")
    public double calculateSeatPrice(ShowTime show, Seat seat) {
        // Dynamic pricing: base price + seat type premium + demand multiplier
        double base = show.getBasePrice();
        double typePremium = getTypePremium(seat);
        double demandMultiplier = demandService.calculateDemandMultiplier(show.getId());

        // Inventory factor: fewer seats = higher price
        int availableSeats = inventoryService.getAvailableSeatsCount(show.getId());
        double inventoryFactor = 1.0;
        if (availableSeats < 10)
            inventoryFactor = 1.3;
        else if (availableSeats < 20)
            inventoryFactor = 1.15;

        return (base + typePremium) * demandMultiplier * inventoryFactor;
    }

    private double getTypePremium(Seat seat) {
        if (seat.getType().equals("VIP"))
            return 20000;
        if (seat.getType().equals("SWEETBOX"))
            return 50000;
        return 0;
    }
}

// ===================================================================
// MODULE 5: INVENTORY SERVICE (BỊ ẢNH HƯỞNG - SEAT AVAILABILITY)
// ===================================================================


@Service
class InventoryService {
    // Giữ nguyên phần inventory management
    private Map<String, Integer> availableSeats = new ConcurrentHashMap<>();
    private Map<String, List<Seat>> showSeats = new HashMap<>();

    public InventoryService() {
        // Mock data
        for (int i = 1; i <= 30; i++) {
            String showId = "SHOW001";
            showSeats.computeIfAbsent(showId, k -> new ArrayList<>())
                    .add(new Seat("SEAT" + i, i <= 5 ? "VIP" : i <= 10 ? "SWEETBOX" : "NORMAL"));
            availableSeats.put(showId + "_SEAT" + i, 1);
        }
    }

    public int getAvailableSeatsCount(String showTimeId) {
        // Trả về số ghế còn trống cho show
        return (int) availableSeats.entrySet().stream()
                .filter(e -> e.getKey().startsWith(showTimeId)).filter(e -> e.getValue() > 0)
                .count();
    }

    public boolean isSeatAvailable(String showTimeId, String seatId) {
        String key = showTimeId + "_" + seatId;
        return availableSeats.getOrDefault(key, 0) > 0;
    }

    public boolean reserveSeat(String showTimeId, String seatId) {
        String key = showTimeId + "_" + seatId;
        if (availableSeats.getOrDefault(key, 0) <= 0)
            return false;
        availableSeats.put(key, 0); // Reserved
        return true;
    }

    public void releaseSeat(String showTimeId, String seatId) {
        String key = showTimeId + "_" + seatId;
        availableSeats.put(key, 1);
    }

    public List<Seat> getSeatsForShow(String showTimeId) {
        return showSeats.getOrDefault(showTimeId, new ArrayList<>());
    }
}

// ===================================================================
// MODULE 6: SEAT LOCK SERVICE (MỚI - CHO REAL-TIME SEAT HOLDING)
// ===================================================================


@Service
class SeatLockService {
    private RedissonClient redissonClient;
    private InventoryService inventoryService;
    private Map<String, String> lockOwners = new ConcurrentHashMap<>();
    private ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);

    public SeatLockService(RedissonClient redissonClient, InventoryService inventoryService) {
        this.redissonClient = redissonClient;
        this.inventoryService = inventoryService;
        // Schedule cleanup job mỗi 30 giây
        scheduler.scheduleAtFixedRate(this::cleanupExpiredLocks, 30, 30, TimeUnit.SECONDS);
    }

    public boolean lockSeats(String sessionId, String showTimeId, List<String> seatIds,
            int timeoutSeconds) {
        String lockKey = "SEAT_LOCK:" + showTimeId;

        try {
            RLock lock = redissonClient.getLock(lockKey);
            // Try to acquire lock with timeout
            boolean acquired = lock.tryLock(timeoutSeconds, timeoutSeconds, TimeUnit.SECONDS);

            if (acquired) {
                // Check and reserve each seat
                for (String seatId : seatIds) {
                    if (!inventoryService.isSeatAvailable(showTimeId, seatId)) {
                        lock.unlock();
                        return false;
                    }
                }

                // Reserve all seats
                for (String seatId : seatIds) {
                    inventoryService.reserveSeat(showTimeId, seatId);
                    String lockOwnerKey = showTimeId + ":" + seatId;
                    lockOwners.put(lockOwnerKey, sessionId);
                }

                // Auto release after timeout
                scheduler.schedule(() -> {
                    releaseSeats(sessionId, showTimeId, seatIds);
                }, timeoutSeconds, TimeUnit.SECONDS);

                return true;
            }
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public void releaseSeats(String sessionId, String showTimeId, List<String> seatIds) {
        String lockKey = "SEAT_LOCK:" + showTimeId;
        RLock lock = redissonClient.getLock(lockKey);

        try {
            if (lock.tryLock(5, 10, TimeUnit.SECONDS)) {
                try {
                    for (String seatId : seatIds) {
                        String lockOwnerKey = showTimeId + ":" + seatId;
                        if (lockOwners.containsKey(lockOwnerKey)
                                && lockOwners.get(lockOwnerKey).equals(sessionId)) {
                            inventoryService.releaseSeat(showTimeId, seatId);
                            lockOwners.remove(lockOwnerKey);
                        }
                    }
                } finally {
                    lock.unlock();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Scheduled(fixedDelay = 30000)
    private void cleanupExpiredLocks() {
        // Cleanup logic: nếu không thấy session active, release lock
        // Logic mở rộng thêm
        System.out.println("Cleaning up expired seat locks...");
    }
}

// ===================================================================
// MODULE 7: CACHE SERVICE (MỚI - CHO DYNAMIC PRICING CACHE)
// ===================================================================


@Service
class CacheService {
    private Map<String, Object> cache = new ConcurrentHashMap<>();
    private Map<String, Long> expiryTimes = new ConcurrentHashMap<>();

    @Cacheable(value = "seatPrices")
    public Double getCachedSeatPrice(String showTimeId, String seatId) {
        String key = showTimeId + "_" + seatId;
        Long expiry = expiryTimes.get(key);
        if (expiry == null || expiry < System.currentTimeMillis()) {
            return null; // Cache miss
        }
        return (Double) cache.get(key);
    }

    public void cacheSeatPrice(String showTimeId, String seatId, double price, long ttlMillis) {
        String key = showTimeId + "_" + seatId;
        cache.put(key, price);
        expiryTimes.put(key, System.currentTimeMillis() + ttlMillis);
    }
}

// ===================================================================
// MODULE 8: RULE ENGINE (MỚI - CHO COMBO FAMILY DISCOUNT)
// ===================================================================


@Service
class RuleEngine {
    // Sử dụng Drools trong thực tế
    // Giả lập rule validation

    public boolean isEligibleForFamilyCombo(List<User> familyMembers, List<Seat> seats) {
        // Rule 1: Tối thiểu 4 người
        if (familyMembers.size() < 4)
            return false;

        // Rule 2: Tối đa 6 ghế
        if (seats.size() > 6)
            return false;

        // Rule 3: Số ghế phải bằng số người
        if (familyMembers.size() != seats.size())
            return false;

        // Rule 4: Check cùng family (giả sử đã có logic)
        return true;
    }

    public double calculateFamilyDiscount(List<User> familyMembers, List<Seat> seats,
            double total) {
        if (!isEligibleForFamilyCombo(familyMembers, seats)) {
            return 0;
        }

        // Family discount: giảm 15% cho gia đình
        return total * 0.15;
    }
}

// ===================================================================
// MODULE 9: PROMOTION ENGINE (BỊ ẢNH HƯỞNG - THÊM COMBO LOGIC)
// ===================================================================


@Service
class PromotionEngine {
    private RuleEngine ruleEngine;

    public PromotionEngine(RuleEngine ruleEngine) {
        this.ruleEngine = ruleEngine;
    }

    public double applyDiscounts(String discountCode, double total, List<User> familyMembers,
            List<Seat> seats) {
        double discount = 0;

        if (discountCode != null) {
            // Legacy discounts (giữ nguyên)
            if (discountCode.equals("STUDENT")) {
                discount = total * 0.1;
            } else if (discountCode.equals("FESTIVAL")) {
                discount = 40000;
            }
            // NEW: Family Combo discount
            else if (discountCode.equals("FAMILY")) {
                discount = ruleEngine.calculateFamilyDiscount(familyMembers, seats, total);
            }
        }

        return Math.min(discount, total * 0.5); // Max 50%
    }
}

// ===================================================================
// MODULE 10: WEBSOCKET SERVICE (MỚI - CHO REAL-TIME UPDATES)
// ===================================================================


@Service
class WebSocketService {
    // Thực tế dùng STOMP/WebSocket
    // Giả lập push notification

    public void broadcastSeatUpdate(String showTimeId, String seatId, boolean available) {
        String message = String.format("Seat %s in show %s is now %s", seatId, showTimeId,
                available ? "AVAILABLE" : "LOCKED");
        System.out.println("WebSocket Broadcast: " + message);
        // Push tới tất cả client đang xem show này
    }
}

// ===================================================================
// MODULE 11: TICKETING SERVICE (BỊ ẢNH HƯỞNG LỚN NHẤT)
// ===================================================================


@Service
class TicketingService {
    private SeatLockService seatLockService;
    private PricingEngine pricingEngine;
    private PromotionEngine promotionEngine;
    private InventoryService inventoryService;
    private NotificationService notificationService;
    private DemandService demandService;
    private WebSocketService webSocketService;
    private CacheService cacheService;

    public TicketingService(SeatLockService seatLockService, PricingEngine pricingEngine,
            PromotionEngine promotionEngine, InventoryService inventoryService,
            NotificationService notificationService, DemandService demandService,
            WebSocketService webSocketService, CacheService cacheService) {
        this.seatLockService = seatLockService;
        this.pricingEngine = pricingEngine;
        this.promotionEngine = promotionEngine;
        this.inventoryService = inventoryService;
        this.notificationService = notificationService;
        this.demandService = demandService;
        this.webSocketService = webSocketService;
        this.cacheService = cacheService;
    }

    public Ticket bookTicket(User user, ShowTime show, List<Seat> seats, String discountCode,
            List<User> familyMembers) {

        // STEP 1: Check and lock seats (Real-time Seat Holding)
        List<String> seatIds = seats.stream().map(Seat::getId).toList();
        String sessionId = "SESSION_" + user.getId() + "_" + System.currentTimeMillis();

        boolean locked = seatLockService.lockSeats(sessionId, show.getId(), seatIds, 600);
        if (!locked) {
            throw new RuntimeException("Seats are no longer available!");
        }

        try {
            // STEP 2: Calculate price with Dynamic Pricing
            double total = 0;
            Map<String, Double> seatPrices = new HashMap<>();

            for (Seat seat : seats) {
                // Check cache first
                Double cachedPrice = cacheService.getCachedSeatPrice(show.getId(), seat.getId());
                double price;
                if (cachedPrice != null) {
                    price = cachedPrice;
                } else {
                    price = pricingEngine.calculateSeatPrice(show, seat);
                    cacheService.cacheSeatPrice(show.getId(), seat.getId(), price, 60000); // 1 min
                                                                                           // TTL
                }
                seatPrices.put(seat.getId(), price);
                total += price;
            }

            // STEP 3: Apply promotions (Combo Family Discount)
            double discount =
                    promotionEngine.applyDiscounts(discountCode, total, familyMembers, seats);
            total = total - discount;

            // STEP 4: Record demand for future dynamic pricing
            demandService.recordSelection(show.getId());

            // STEP 5: Create ticket
            Ticket ticket = new Ticket(user, show, seats, total);

            // STEP 6: Add loyalty points
            int loyaltyPoints = (int) (total / 10000);
            user.addPoints(loyaltyPoints);

            // STEP 7: Notify (legacy notification)
            notificationService.pushNotification(user.getId(), "Ticket booked successfully!");

            // STEP 8: Broadcast seat update via WebSocket
            for (Seat seat : seats) {
                webSocketService.broadcastSeatUpdate(show.getId(), seat.getId(), false);
            }

            // STEP 9: Release lock after successful booking
            seatLockService.releaseSeats(sessionId, show.getId(), seatIds);

            System.out.println("Booking completed: " + ticket);
            return ticket;

        } catch (Exception e) {
            // If anything fails, release the lock
            seatLockService.releaseSeats(sessionId, show.getId(), seatIds);
            throw new RuntimeException("Booking failed: " + e.getMessage(), e);
        }
    }
}

// ===================================================================
// MAIN APPLICATION (GIẢ LẬP TESTING)
// ===================================================================


public class CinemaBookingSystem {

    // Mock implementation của NotificationService
    static class ConsoleNotificationService implements NotificationService {
        @Override
        public void pushNotification(String userId, String message) {
            System.out.println("📱 Push to user " + userId + ": " + message);
        }
    }

    // Mock RedissonClient
    static class MockRedissonClient implements RedissonClient {
        private Map<String, RLock> locks = new ConcurrentHashMap<>();

        @Override
        public RLock getLock(String name) {
            return locks.computeIfAbsent(name, k -> new MockRLock());
        }
    }

    static class MockRLock implements RLock {
        private boolean locked = false;

        @Override
        public boolean tryLock(long waitTime, long leaseTime, TimeUnit unit)
                throws InterruptedException {
            if (locked)
                return false;
            locked = true;
            return true;
        }

        @Override
        public void unlock() {
            locked = false;
        }
    }

    public static void main(String[] args) {
        System.out.println("=== CINEMA BOOKING SYSTEM - ENHANCED VERSION ===\n");

        // Initialize all services
        InventoryService inventoryService = new InventoryService();
        DemandService demandService = new DemandService();
        CacheService cacheService = new CacheService();
        PricingEngine pricingEngine =
                new PricingEngine(demandService, inventoryService, cacheService);
        RuleEngine ruleEngine = new RuleEngine();
        PromotionEngine promotionEngine = new PromotionEngine(ruleEngine);
        MockRedissonClient redissonClient = new MockRedissonClient();
        SeatLockService seatLockService = new SeatLockService(redissonClient, inventoryService);
        NotificationService notificationService = new ConsoleNotificationService();
        WebSocketService webSocketService = new WebSocketService();

        TicketingService ticketingService = new TicketingService(seatLockService, pricingEngine,
                promotionEngine, inventoryService, notificationService, demandService,
                webSocketService, cacheService);

        // Test data
        User user = new User("U001", "Nguyen Van A");
        ShowTime show = new ShowTime("SHOW001", 100000);
        List<Seat> seats = Arrays.asList(inventoryService.getSeatsForShow("SHOW001").get(0),
                inventoryService.getSeatsForShow("SHOW001").get(1),
                inventoryService.getSeatsForShow("SHOW001").get(2),
                inventoryService.getSeatsForShow("SHOW001").get(3));

        // Family members (4 members)
        List<User> familyMembers = Arrays.asList(user, new User("U002", "Nguyen Van B"),
                new User("U003", "Nguyen Thi C"), new User("U004", "Nguyen Van D"));

        System.out.println("1️⃣ Booking with FAMILY discount combo...");
        Ticket ticket1 = ticketingService.bookTicket(user, show, seats, "FAMILY", familyMembers);
        System.out.println("✅ Ticket booked: " + ticket1);
        System.out.println("   Total: " + ticket1.total);
        System.out.println("   Loyalty points earned: " + user.getLoyaltyPoints());

        System.out.println("\n2️⃣ Booking with STUDENT discount...");
        User user2 = new User("U005", "Tran Van E");
        List<Seat> seat2 = Arrays.asList(inventoryService.getSeatsForShow("SHOW001").get(5),
                inventoryService.getSeatsForShow("SHOW001").get(6));
        Ticket ticket2 =
                ticketingService.bookTicket(user2, show, seat2, "STUDENT", Arrays.asList(user2));
        System.out.println("✅ Ticket booked: " + ticket2);
        System.out.println("   Total: " + ticket2.total);

        System.out.println("\n3️⃣ Testing seat locking - attempt to book locked seat...");
        User user3 = new User("U006", "Pham Van F");
        List<Seat> seat3 = Arrays.asList(inventoryService.getSeatsForShow("SHOW001").get(0) // This
                                                                                            // seat
                                                                                            // is
                                                                                            // now
                                                                                            // taken
        );

        try {
            Ticket ticket3 =
                    ticketingService.bookTicket(user3, show, seat3, "NONE", Arrays.asList(user3));
            System.out.println("❌ Should not reach here!");
        } catch (RuntimeException e) {
            System.out.println("✅ Seat locking works: " + e.getMessage());
        }

        System.out.println("\n4️⃣ Dynamic pricing demonstration:");
        System.out.println("   Demand for SHOW001: " + demandService.getDemand("SHOW001"));
        System.out.println(
                "   Demand multiplier: " + demandService.calculateDemandMultiplier("SHOW001"));
        System.out.println("   Price for VIP seat: "
                + pricingEngine.calculateSeatPrice(show, new Seat("SEAT11", "VIP")));
        System.out.println("   Price for NORMAL seat: "
                + pricingEngine.calculateSeatPrice(show, new Seat("SEAT12", "NORMAL")));

        System.out.println("\n✅ Demo completed successfully!");
        System.out.println("📊 Architecture Impact Summary:");
        System.out.println(
                "   - Dynamic Pricing: Module mới (PricingEngine, DemandService, CacheService)");
        System.out.println(
                "   - Combo Family Discount: Module mới (RuleEngine, PromotionEngine modified)");
        System.out.println(
                "   - Real-time Seat Holding: Module mới (SeatLockService, WebSocketService)");
        System.out.println("   - Mức độ ảnh hưởng: Cao (thay đổi flow booking core)");
    }
}

// ===================================================================
// INTERFACE REDISSON (GIẢ LẬP CHO COMPILE)
// ===================================================================


interface RedissonClient {
    RLock getLock(String name);
}


interface RLock {
    boolean tryLock(long waitTime, long leaseTime, TimeUnit unit) throws InterruptedException;

    void unlock();
}
