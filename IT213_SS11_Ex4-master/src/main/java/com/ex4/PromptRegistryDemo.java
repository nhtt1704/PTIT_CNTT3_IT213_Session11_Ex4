package com.ex4;

import com.ex4.service.PromptRegistryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;

import java.util.HashMap;
import java.util.Map;

@SpringBootApplication
@Slf4j
@RequiredArgsConstructor
public class PromptRegistryDemo {

    private final PromptRegistryService promptRegistryService;
    private final CacheManager cacheManager;

    public static void main(String[] args) {
        SpringApplication.run(PromptRegistryDemo.class, args);
    }

    @Bean
    public CommandLineRunner demo() {
        return args -> {
            log.info("========================================");
            log.info("DEMO: Prompt Registry với Cache & Fallback");
            log.info("========================================");

            // Chuẩn bị variables mẫu
            Map<String, Object> variables = new HashMap<>();
            variables.put("current_balance", "15,000,000 VND");
            variables.put("user_name", "Nguyen Van A");
            variables.put("bank_policy", "Chuyển khoản nội bộ miễn phí, chuyển khoản khác ngân hàng 5,000 VND");

            // Test Case 1: Lần gọi đầu tiên (Cache MISS)
            log.info("\n--- TEST CASE 1: Lần gọi đầu tiên (Cache MISS) ---");
            long start1 = System.currentTimeMillis();
            String prompt1 = promptRegistryService.getPrompt("banking_transfer_prompt", variables);
            long duration1 = System.currentTimeMillis() - start1;
            log.info("Duration: {}ms", duration1);
            log.info("Prompt result: {}", prompt1);
            logCacheStats();

            // Test Case 2: Lần gọi thứ 2 (Cache HIT)
            log.info("\n--- TEST CASE 2: Lần gọi thứ 2 (Cache HIT) ---");
            Thread.sleep(1000); // Đợi 1 giây
            long start2 = System.currentTimeMillis();
            String prompt2 = promptRegistryService.getPrompt("banking_transfer_prompt", variables);
            long duration2 = System.currentTimeMillis() - start2;
            log.info("Duration: {}ms", duration2);
            log.info("Prompt result: {}", prompt2);
            logCacheStats();

            // Test Case 3: Lần gọi thứ 3 (Cache HIT)
            log.info("\n--- TEST CASE 3: Lần gọi thứ 3 (Cache HIT) ---");
            Thread.sleep(1000);
            long start3 = System.currentTimeMillis();
            String prompt3 = promptRegistryService.getPrompt("banking_transfer_prompt", variables);
            long duration3 = System.currentTimeMillis() - start3;
            log.info("Duration: {}ms", duration3);
            log.info("Prompt result: {}", prompt3);
            logCacheStats();

            // Test Case 4: Cache EXPIRED sau 60s
            log.info("\n--- TEST CASE 4: Cache EXPIRED (đợi 61s) ---");
            log.info("Đợi 61 giây để cache expire...");
            Thread.sleep(61000);
            long start4 = System.currentTimeMillis();
            String prompt4 = promptRegistryService.getPrompt("banking_transfer_prompt", variables);
            long duration4 = System.currentTimeMillis() - start4;
            log.info("Duration: {}ms", duration4);
            log.info("Prompt result: {}", prompt4);
            logCacheStats();

            // Test Case 5: Prompt khác nhau
            log.info("\n--- TEST CASE 5: Prompt khác nhau ---");
            Map<String, Object> loanVariables = new HashMap<>();
            loanVariables.put("interest_rate", "8.5%/năm");
            loanVariables.put("loan_term", "12 tháng");
            loanVariables.put("user_name", "Tran Thi B");

            long start5 = System.currentTimeMillis();
            String prompt5 = promptRegistryService.getPrompt("loan_inquiry_prompt", loanVariables);
            long duration5 = System.currentTimeMillis() - start5;
            log.info("Duration: {}ms", duration5);
            log.info("Prompt result: {}", prompt5);
            logCacheStats();

            log.info("\n========================================");
            log.info("DEMO HOÀN TẤT");
            log.info("========================================");
            log.info("\nHƯỚNG DẪN TEST LANGFUSE OFFLINE:");
            log.info("1. Dừng Langfuse Docker container hoặc thay đổi host trong application.yml thành URL sai");
            log.info("2. Run lại ứng dụng");
            log.info("3. Quan sát log sẽ thấy Fallback được kích hoạt");
            log.info("4. Ứng dụng vẫn hoạt động bình thường với DEFAULT_FALLBACK_PROMPT");
        };
    }

    private void logCacheStats() {
        var cache = cacheManager.getCache("prompts");
        if (cache != null) {
            var nativeCache = cache.getNativeCache();
            if (nativeCache instanceof com.github.benmanes.caffeine.cache.Cache) {
                var caffeineCache = (com.github.benmanes.caffeine.cache<?, ?>) nativeCache;
                var stats = caffeineCache.stats();
                log.info("Cache Stats - Hit Rate: {:.2f}%, Hits: {}, Misses: {}", 
                    stats.hitRate() * 100, stats.hitCount(), stats.missCount());
            }
        }
    }
}
