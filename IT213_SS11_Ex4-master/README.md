# Bài 4: Quản Lý Prompt Tập Trung với Langfuse Prompt Registry Kèm Caching & Fallback

## Tổng quan

Hệ thống quản lý prompt tập trung với 4 tầng xử lý:
1. **Tầng 1 - Remote Fetch:** Lấy prompt từ Langfuse Server
2. **Tầng 2 - In-Memory Cache:** Caffeine cache với TTL 60s
3. **Tầng 3 - Defensive Fallback:** Fallback prompt khi Langfuse offline
4. **Tầng 4 - Compile Variables:** Thay thế placeholder bằng dữ liệu thực tế

## Cấu trúc dự án

```
src/main/java/com/ex4/
├── Ex4Application.java              # Main application class
├── PromptRegistryDemo.java          # Demo class để test
├── config/
│   ├── LangfuseConfig.java          # Bean cấu hình Langfuse
│   └── CacheConfig.java             # Bean cấu hình Caffeine cache
└── service/
    └── PromptRegistryService.java   # Service chính với 4 tầng
```

## Cài đặt dependencies

Dependencies đã được thêm vào `build.gradle`:
- `spring-boot-starter-cache`: Spring Cache abstraction
- `caffeine:3.1.8`: In-memory cache implementation
- `langfuse-java:0.1.5`: Langfuse Java SDK

## Cấu hình

### application.yml

```yaml
spring:
  cache:
    type: caffeine
    caffeine:
      spec: maximumSize=100,expireAfterWrite=60s

langfuse:
  host: http://localhost:3000
  public-key: pk-lf-xxxxxxxxxxxxxxxxxxxx
  secret-key: sk-lf-xxxxxxxxxxxxxxxxxxxx
  enabled: true
```

**Lưu ý:** Thay thế `public-key` và `secret-key` với credentials thực tế từ Langfuse.

## Chạy ứng dụng

### 1. Build project

```bash
./gradlew clean build
```

### 2. Chạy demo

```bash
./gradlew bootRun
```

Hoặc chạy class `PromptRegistryDemo` trực tiếp từ IDE.

## Test Cases

### Trường hợp 1: Langfuse Online

**Bước chuẩn bị:**
1. Đảm bảo Langfuse Server đang chạy (Docker: `docker run -p 3000:3000 langfuse/langfuse`)
2. Cấu hình đúng `host`, `public-key`, `secret-key` trong `application.yml`
3. Tạo prompt trên Langfuse với tên `banking_transfer_prompt`

**Kết quả mong đợi:**

```
========================================
DEMO: Prompt Registry với Cache & Fallback
========================================

--- TEST CASE 1: Lần gọi đầu tiên (Cache MISS) ---
INFO  Tầng 1 - Remote Fetch: Đang lấy prompt 'banking_transfer_prompt' từ Langfuse Server...
INFO  Tầng 1 - Remote Fetch: Lấy prompt 'banking_transfer_prompt' thành công trong 52ms
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
Duration: 55ms
Cache Stats - Hit Rate: 0.00%, Hits: 0, Misses: 1

--- TEST CASE 2: Lần gọi thứ 2 (Cache HIT) ---
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
Duration: 2ms
Cache Stats - Hit Rate: 50.00%, Hits: 1, Misses: 1

--- TEST CASE 3: Lần gọi thứ 3 (Cache HIT) ---
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
Duration: 1ms
Cache Stats - Hit Rate: 66.67%, Hits: 2, Misses: 1

--- TEST CASE 4: Cache EXPIRED (đợi 61s) ---
INFO  Tầng 1 - Remote Fetch: Đang lấy prompt 'banking_transfer_prompt' từ Langfuse Server...
INFO  Tầng 1 - Remote Fetch: Lấy prompt 'banking_transfer_prompt' thành công trong 48ms
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
Duration: 50ms
Cache Stats - Hit Rate: 60.00%, Hits: 3, Misses: 2
```

### Trường hợp 2: Langfuse Offline

**Bước chuẩn bị:**
1. Dừng Langfuse Docker container: `docker stop <container_id>`
2. Hoặc thay đổi `host` trong `application.yml` thành URL sai: `host: http://invalid-url:3000`

**Kết quả mong đợi:**

```
========================================
DEMO: Prompt Registry với Cache & Fallback
========================================

--- TEST CASE 1: Lần gọi đầu tiên (Cache MISS) ---
INFO  Tầng 1 - Remote Fetch: Đang lấy prompt 'banking_transfer_prompt' từ Langfuse Server...
ERROR Tầng 3 - Defensive Fallback: Lỗi kết nối Langfuse Server: Connection refused
WARN  Tầng 3 - Defensive Fallback: Chuyển sang sử dụng DEFAULT_FALLBACK_PROMPT
INFO  Tầng 3 - Defensive Fallback: Sử dụng fallback prompt thành công
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
Duration: 15ms

--- TEST CASE 2: Lần gọi thứ 2 (Cache HIT) ---
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
Duration: 1ms
Cache Stats - Hit Rate: 50.00%, Hits: 1, Misses: 1
```

**Quan sát:**
- Ứng dụng KHÔNG bị crash
- Fallback prompt được sử dụng
- Cache vẫn hoạt động bình thường
- Các lần gọi tiếp theo hit cache với latency ~0ms

## Sử dụng trong code

```java
@Service
@RequiredArgsConstructor
public class BankingService {
    
    private final PromptRegistryService promptRegistryService;
    
    public String generateTransferResponse(String userName, BigDecimal balance) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("user_name", userName);
        variables.put("current_balance", balance + " VND");
        variables.put("bank_policy", "Chuyển khoản nội bộ miễn phí");
        
        String prompt = promptRegistryService.getPrompt("banking_transfer_prompt", variables);
        
        // Gửi prompt tới LLM
        return llmService.generate(prompt);
    }
}
```

## Kiến trúc chi tiết

Xem file `ARCHITECTURE.md` để biết chi tiết về:
- Sơ đồ kiến trúc 4 tầng
- Cơ chế hoạt động của cache TTL
- Chiến lược defensive fallback
- Metrics và monitoring

## Tùy chỉnh

### Thay đổi TTL Cache

Trong `CacheConfig.java`:
```java
.expireAfterWrite(60, TimeUnit.SECONDS)  // Thay đổi giá trị này
```

Hoặc trong `application.yml`:
```yaml
spring:
  cache:
    caffeine:
      spec: maximumSize=100,expireAfterWrite=120s  # 120 giây
```

### Thay đổi Fallback Prompt

Trong `PromptRegistryService.java`:
```java
private static final String DEFAULT_FALLBACK_PROMPT = """
    Your custom fallback prompt here
    {{variable1}} {{variable2}}
    """;
```

## Troubleshooting

### Langfuse connection error

- Kiểm tra Langfuse Server đang chạy: `docker ps`
- Kiểm tra cấu hình `host`, `public-key`, `secret-key`
- Xem log chi tiết để xác định lỗi cụ thể

### Cache không hoạt động

- Kiểm tra `@EnableCaching` annotation trong `CacheConfig`
- Kiểm tra method có annotation `@Cacheable`
- Xem cache stats trong log

### Prompt không được compile

- Kiểm tra format placeholder: `{{variable_name}}`
- Kiểm tra variables map có chứa key tương ứng
- Bật debug log để xem chi tiết: `logging.level.com.ex4.service=DEBUG`
