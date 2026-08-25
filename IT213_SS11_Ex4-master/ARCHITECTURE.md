# Thuyết Minh Kiến Trúc: Prompt Registry với Caching & Fallback

## Tổng quan kiến trúc

Hệ thống quản lý prompt tập trung với 4 tầng xử lý:

```
┌─────────────────────────────────────────────────────────────┐
│                    Client Request                            │
└──────────────────────────┬──────────────────────────────────┘
                           │
                           ▼
┌─────────────────────────────────────────────────────────────┐
│              Tầng 4: Compile Variables                       │
│  - Thay thế placeholder {{variable}} bằng dữ liệu thực tế   │
│  - Regex pattern matching                                   │
└──────────────────────────┬──────────────────────────────────┘
                           │
                           ▼
┌─────────────────────────────────────────────────────────────┐
│              Tầng 2: In-Memory Cache (Caffeine)              │
│  - TTL: 60 giây                                             │
│  - Maximum size: 100 entries                                │
│  - Hit latency: ~0ms                                        │
└──────────────┬───────────────────────────────────────────────┘
               │
               ├─────────────┐
               │ Cache MISS  │
               ▼             │
┌───────────────────────────┐ │
│  Tầng 1: Remote Fetch     │ │
│  - Langfuse SDK call      │ │
│  - Label: "production"    │ │
│  - HTTP request           │ │
└───────────┬───────────────┘ │
            │                 │
            │ Exception       │
            ▼                 │
┌───────────────────────────┐ │
│  Tầng 3: Defensive        │ │
│  Fallback                 │ │
│  - Try-catch wrapper      │ │
│  - DEFAULT_FALLBACK_PROMPT│ │
└───────────┬───────────────┘ │
            │                 │
            └─────────────────┘
                           │
                           ▼
┌─────────────────────────────────────────────────────────────┐
│                    Compiled Prompt Response                   │
└─────────────────────────────────────────────────────────────┘
```

## Chi tiết từng tầng

### Tầng 1: Remote Fetch (Langfuse Prompt Registry)

**Mục đích:** Lấy prompt từ Langfuse Server theo tên và label

**Cơ chế hoạt động:**
- Gọi Langfuse Java SDK: `langfuseClient.getPrompt(promptName)`
- Sử dụng label "production" để lấy phiên bản production
- Thực hiện HTTP request tới Langfuse Server

**Ưu điểm:**
- Quản lý prompt tập trung, không cần redeploy khi thay đổi
- Version control cho prompt
- A/B testing và rollback dễ dàng

**Nhược điểm:**
- Latency cao (tùy vào network)
- Phụ thuộc vào availability của Langfuse Server

### Tầng 2: In-Memory Cache (Caffeine với TTL)

**Mục đích:** Giảm latency và giảm tải cho Langfuse Server

**Cấu hình Cache:**
```java
Caffeine.newBuilder()
    .maximumSize(100)           // Tối đa 100 prompt trong cache
    .expireAfterWrite(60s)      // TTL 60 giây
    .recordStats()               // Ghi thống kê hit/miss
```

**Cơ chế hoạt động:**
1. **Lần đầu gọi (Cache MISS):**
   - Kiểm tra cache → không tìm thấy
   - Gọi Tầng 1 (Remote Fetch)
   - Lưu kết quả vào cache với TTL 60s
   - Trả về prompt

2. **Các lần gọi tiếp theo trong 60s (Cache HIT):**
   - Kiểm tra cache → tìm thấy
   - Trả về prompt ngay lập tức
   - Latency ~0ms (không cần HTTP request)

3. **Sau 60s (Cache EXPIRED):**
   - Cache entry tự động xóa
   - Lần gọi tiếp theo sẽ MISS và fetch lại từ server

**Chiến lược Cache:**
- **Key:** `promptName` (tên prompt)
- **Value:** Compiled prompt string
- **Eviction Policy:** LRU khi vượt quá 100 entries
- **TTL:** 60 giây - cân bằng giữa freshness và performance

**Lợi ích:**
- Giảm latency từ ~50-200ms xuống ~0ms
- Giảm tải cho Langfuse Server (giảm 90-95% requests)
- Tăng throughput của hệ thống

### Tầng 3: Defensive Fallback

**Mục đích:** Đảm bảo hệ thống không bị sập khi Langfuse offline

**Cơ chế hoạt động:**
```java
try {
    // Tầng 1 & 2: Fetch từ Langfuse với cache
    String prompt = fetchFromLangfuse(promptName);
    return compileVariables(prompt, variables);
} catch (Exception e) {
    // Tầng 3: Fallback khi lỗi
    log.error("Langfuse connection error: {}", e.getMessage());
    return compileVariables(DEFAULT_FALLBACK_PROMPT, variables);
}
```

**Các trường hợp kích hoạt Fallback:**
1. Langfuse Server offline/down
2. Network timeout
3. Sai cấu hình host/public-key/secret-key
4. Langfuse SDK throw exception
5. Prompt không tìm thấy trên server

**DEFAULT_FALLBACK_PROMPT:**
```java
private static final String DEFAULT_FALLBACK_PROMPT = """
    You are a helpful banking assistant. Please help the user with their request.
    
    Current Balance: {{current_balance}}
    User Name: {{user_name}}
    Bank Policy: {{bank_policy}}
    
    Provide professional and secure banking assistance.
    """;
```

**Ưu điểm:**
- Hệ thống luôn available ngay cả khi Langfuse offline
- Không gây downtime cho ứng dụng
- Dễ dàng mở rộng với multiple fallback levels

### Tầng 4: Compile Variables

**Mục đích:** Thay thế placeholder bằng dữ liệu ngữ cảnh thực tế

**Cơ chế hoạt động:**
```java
Pattern: \{\{(\w+)\}\}

Input template:
    "Hello {{user_name}}, your balance is {{current_balance}}"

Variables:
    { "user_name": "John", "current_balance": "1000" }

Output:
    "Hello John, your balance is 1000"
```

**Regex Pattern:**
- `\{\{(\w+)\}\}`: Khớp các placeholder dạng `{{variable_name}}`
- Group 1: Tên biến (không bao gồm braces)

**Xử lý:**
1. Tìm tất cả placeholder trong template
2. Map với giá trị từ `Map<String, Object> variables`
3. Thay thế bằng giá trị thực tế
4. Nếu biến không tồn tại, giữ nguyên placeholder

## Luồng xử lý hoàn chỉnh

### Trường hợp 1: Langfuse Online + Cache MISS

```
1. Client gọi getPrompt("banking_transfer", variables)
2. Cache check → MISS (prompt chưa có trong cache)
3. Remote Fetch → Langfuse Server → HTTP request
4. Langfuse trả về prompt → latency ~50ms
5. Lưu vào cache với TTL 60s
6. Compile Variables → thay thế placeholder
7. Trả về compiled prompt
```

**Log output:**
```
INFO  Tầng 1 - Remote Fetch: Đang lấy prompt 'banking_transfer' từ Langfuse Server...
INFO  Tầng 1 - Remote Fetch: Lấy prompt 'banking_transfer' thành công trong 52ms
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
```

### Trường hợp 2: Langfuse Online + Cache HIT

```
1. Client gọi getPrompt("banking_transfer", variables)
2. Cache check → HIT (prompt còn trong TTL)
3. Trả về từ cache ngay lập tức → latency ~0ms
4. Compile Variables → thay thế placeholder
5. Trả về compiled prompt
```

**Log output:**
```
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
```
*(Không có log Remote Fetch vì cache hit)*

### Trường hợp 3: Langfuse Offline (Fallback)

```
1. Client gọi getPrompt("banking_transfer", variables)
2. Cache check → MISS hoặc EXPIRED
3. Remote Fetch → Langfuse Server → Connection timeout
4. Catch exception → kích hoạt Fallback
5. Sử dụng DEFAULT_FALLBACK_PROMPT
6. Compile Variables → thay thế placeholder
7. Trả về compiled prompt từ fallback
```

**Log output:**
```
INFO  Tầng 1 - Remote Fetch: Đang lấy prompt 'banking_transfer' từ Langfuse Server...
ERROR Tầng 3 - Defensive Fallback: Lỗi kết nối Langfuse Server: Connection refused
WARN  Tầng 3 - Defensive Fallback: Chuyển sang sử dụng DEFAULT_FALLBACK_PROMPT
INFO  Tầng 3 - Defensive Fallback: Sử dụng fallback prompt thành công
INFO  Tầng 4 - Compile Variables: Đã thay thế 3 biến trong prompt
```

## Metrics và Monitoring

**Cache Statistics (Caffeine):**
- `hitRate()`: Tỷ lệ cache hit (target > 90%)
- `hitCount()`: Số lần cache hit
- `missCount()`: Số lần cache miss
- `evictionCount()`: Số lần entry bị evict

**Performance Metrics:**
- Remote Fetch latency: ~50-200ms
- Cache HIT latency: ~0ms
- Cache MISS latency: ~50-200ms
- Fallback latency: ~1ms (không cần network)

## Trade-offs và Considerations

**Cache TTL 60s:**
- **Pros:** Cân bằng tốt giữa freshness và performance
- **Cons:** Có thể dùng prompt cũ trong 60s sau khi update trên Langfuse

**Fallback Prompt:**
- **Pros:** Đảm bảo availability
- **Cons:** Không có tính năng mới nhất từ Langfuse

**Maximum Size 100:**
- **Pros:** Giới hạn memory usage
- **Cons:** Nếu dùng >100 prompts khác nhau, cache sẽ evict thường xuyên

## Kết luận

Kiến trúc 4 tầng này cung cấp:
1. **Flexibility:** Prompt quản lý tập trung trên Langfuse
2. **Performance:** Cache giảm latency xuống ~0ms
3. **Reliability:** Fallback đảm bảo hệ thống luôn available
4. **Maintainability:** Code tách biệt, dễ test và debug
