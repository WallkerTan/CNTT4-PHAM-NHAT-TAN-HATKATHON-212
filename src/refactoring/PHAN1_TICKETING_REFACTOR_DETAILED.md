PHẦN 1 - ĐỀ XUẤT CÔNG NGHỆ
BƯỚC 1: PHÂN TÍCH ẢNH HƯỞNG KIẾN TRÚC
Phân tích yêu cầu mới:

1. Dynamic Pricing (Giá động)

Module bị ảnh hưởng:

PricingEngine (mới) - Module tính giá

TicketingService - Phương thức calculatePrice() bị thay đổi

InventoryService - Cần biết số lượng ghế còn trống để điều chỉnh giá

DemandService (mới) - Theo dõi nhu cầu theo thời gian thực

Module giữ nguyên:

UserService - Không thay đổi

PaymentService - Không thay đổi

NotificationService - Không thay đổi

Công nghệ mới cần thêm:

Cần hệ thống xử lý sự kiện real-time để cập nhật giá

Cần caching layer để lưu giá hiện tại

2. Combo Family Discount (Giảm giá gia đình)

Module bị ảnh hưởng:

PromotionEngine - Thêm logic combo discount

TicketingService - Validation cho combo

RuleEngine (mới) - Quản lý business rules phức tạp

Module giữ nguyên:

UserService - Không thay đổi

ShowTimeService - Không thay đổi

TicketValidator - Không thay đổi

Công nghệ mới cần thêm:

Cần rule engine để quản lý nhiều loại discount

3. Real-time Seat Holding (Giữ ghế theo thời gian thực)

Module bị ảnh hưởng:

SeatLockService (mới) - Quản lý trạng thái khóa ghế

InventoryService - Cập nhật real-time availability

SessionManager - Quản lý session timeout

TicketingService - Thêm bước lock seat trước khi đặt

Module giữ nguyên:

SeatService - Không thay đổi

PaymentService - Không thay đổi

Công nghệ mới cần thêm:

Cần distributed lock mechanism

Cần event streaming cho real-time updates

Cần caching để lưu trạng thái lock tạm thời

BƯỚC 2: ĐỀ XUẤT CÔNG NGHỆ CỤ THỂ
1. Dynamic Pricing:

Công nghệ	Tại sao cần dùng	Giải pháp thay thế	Ảnh hưởng
Redis + Redis Streams	- Lưu cache giá hiện tại (TTL short)
- Pub/Sub để broadcast giá mới
- Xử lý real-time demand tracking	- Apache Kafka + Memcached (phức tạp hơn)
- Hazelcast (in-memory grid)	Trung bình - Cần thêm service mới nhưng không ảnh hưởng database core
Event Sourcing (CQRS)	- Track lịch sử thay đổi giá
- Audit trail cho pricing decisions	- Database logging table (chậm, không real-time)	Cao - Cần thay đổi cách lưu dữ liệu
Giải thích chi tiết: Dynamic Pricing cần tính toán dựa trên real-time demand (số ghế còn lại, thời gian đến suất chiếu, số lượng booking đang pending). Redis cung cấp sub-millisecond latency trong khi vẫn giữ được tính nhất quán cho việc cập nhật giá.

2. Combo Family Discount:

Công nghệ	Tại sao cần dùng	Giải pháp thay thế	Ảnh hưởng
Drools / Rule Engine	- Business rules phức tạp (tối thiểu 4 người, tối đa 6 ghế)
- Dễ dàng thêm/sửa rules
- Decouple logic khỏi code	- Hard-code if/else (khó maintain)
- Strategy Pattern (cần code thay đổi)	Thấp - Service mới, không ảnh hưởng module khác
Spring Cache + TTL	- Cache rules hiệu quả
- Rules không đổi thường xuyên	- In-memory Map (không scalable)	Thấp - Không ảnh hưởng database
Giải thích chi tiết: Combo Family Discount yêu cầu validation phức tạp: check số lượng thành viên, mối quan hệ (cùng hộ gia đình), áp dụng đồng thời với các discount khác. Drools cho phép viết rules dạng declarative, dễ dàng thay đổi mà không cần deploy lại code.

3. Real-time Seat Holding:

Công nghệ	Tại sao cần dùng	Giải pháp thay thế	Ảnh hưởng
Redisson (Redis Distributed Lock)	- Lock ghế với TTL (5-10 phút)
- Auto-expiry nếu user không thanh toán
- Distributed cho multi-instance deployment	- Database pessimistic lock (chậm)
- Zookeeper (overkill)	Cao - Thay đổi cách quản lý trạng thái ghế
WebSocket + STOMP	- Push real-time seat availability
- Notify khi ghế được release
- Multi-device sync	- Polling (không real-time, tốn resource)
- Server-Sent Events (one-way)	Trung bình - Thêm communication channel mới
Spring Scheduler	- Cleanup expired locks tự động
- Background job để release seat	- Cron job (không flexible)	Thấp - Service mới
Giải thích chi tiết: Seat Holding yêu cầu xử lý race condition (2 người cùng chọn 1 ghế). Redisson cung cấp distributed lock với watchdog mechanism tự động gia hạn lock, kết hợp TTL để auto-release nếu user không complete booking.

BƯỚC 3: BẢNG TỔNG HỢP
Yêu cầu mới	Module ảnh hưởng	Công nghệ đề xuất	Mức độ ảnh hưởng
Dynamic Pricing	- PricingEngine (mới)
- TicketingService
- InventoryService
- DemandService (mới)	- Redis + Redis Streams
- Event Sourcing (CQRS)
- Redis Cache	Trung bình - Cần thêm 2 service mới nhưng không thay đổi core database
Combo Family Discount	- PromotionEngine
- TicketingService
- RuleEngine (mới)	- Drools Rule Engine
- Spring Cache + TTL	Thấp - Service độc lập, không ảnh hưởng module khác
Real-time Seat Holding	- SeatLockService (mới)
- InventoryService
- SessionManager
- TicketingService	- Redisson (Distributed Lock)
- WebSocket + STOMP
- Spring Scheduler	Cao - Thay đổi cách quản lý trạng thái ghế, ảnh hưởng đến flow booking


TÓM TẮT KIẾN TRÚC
Các Module Bị Ảnh Hưởng:
TicketingService - Thay đổi flow chính: thêm lock seat, dynamic pricing, combo discount

InventoryService - Cần hỗ trợ real-time availability

PromotionEngine - Thêm logic combo family

Các Module Mới Cần Thêm:
SeatLockService - Distributed lock với Redis

PricingEngine - Dynamic pricing với cache

DemandService - Track real-time demand

RuleEngine - Business rules với Drools

WebSocketService - Real-time updates

CacheService - Caching layer

Các Module Giữ Nguyên:
UserService

PaymentService

ShowTimeService

TicketValidator

SeatService (phần core)

