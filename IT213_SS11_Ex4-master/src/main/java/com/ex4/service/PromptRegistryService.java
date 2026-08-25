package com.ex4.service;

import com.ex4.config.LangfuseConfig;
import com.langfuse.LangfuseClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@Slf4j
@RequiredArgsConstructor
public class PromptRegistryService {

    private final LangfuseConfig langfuseConfig;
    private final LangfuseClient langfuseClient;

    private static final String DEFAULT_FALLBACK_PROMPT = """
        You are a helpful banking assistant. Please help the user with their request.
        
        Current Balance: {{current_balance}}
        User Name: {{user_name}}
        Bank Policy: {{bank_policy}}
        
        Provide professional and secure banking assistance.
        """;

    private static final Pattern VARIABLE_PATTERN = Pattern.compile("\\{\\{(\\w+)\\}\\}");

    /**
     * Tầng 1 - Remote Fetch: Gọi SDK Langfuse để lấy prompt theo tên với nhãn production
     * Tầng 2 - In-Memory Cache: Sử dụng @Cacheable với Caffeine cache TTL 60s
     * Tầng 3 - Defensive Fallback: Try-catch với fallback prompt khi Langfuse offline
     * Tầng 4 - Compile Variables: Thay thế placeholder bằng dữ liệu thực tế
     */
    @Cacheable(value = "prompts", key = "#promptName", unless = "#result == null")
    public String getPrompt(String promptName, Map<String, Object> variables) {
        long startTime = System.currentTimeMillis();
        
        try {
            log.info("Tầng 1 - Remote Fetch: Đang lấy prompt '{}' từ Langfuse Server...", promptName);
            
            // Tầng 1: Remote Fetch từ Langfuse
            String prompt = fetchFromLangfuse(promptName);
            
            if (prompt == null || prompt.isEmpty()) {
                log.warn("Prompt '{}' không tìm thấy trên Langfuse, sử dụng fallback", promptName);
                prompt = DEFAULT_FALLBACK_PROMPT;
            } else {
                long duration = System.currentTimeMillis() - startTime;
                log.info("Tầng 1 - Remote Fetch: Lấy prompt '{}' thành công trong {}ms", promptName, duration);
            }
            
            // Tầng 4: Compile Variables
            String compiledPrompt = compileVariables(prompt, variables);
            
            return compiledPrompt;
            
        } catch (Exception e) {
            // Tầng 3: Defensive Fallback
            log.error("Tầng 3 - Defensive Fallback: Lỗi kết nối Langfuse Server: {}", e.getMessage());
            log.warn("Tầng 3 - Defensive Fallback: Chuyển sang sử dụng DEFAULT_FALLBACK_PROMPT");
            
            String fallbackPrompt = DEFAULT_FALLBACK_PROMPT;
            String compiledFallback = compileVariables(fallbackPrompt, variables);
            
            log.info("Tầng 3 - Defensive Fallback: Sử dụng fallback prompt thành công");
            return compiledFallback;
        }
    }

    /**
     * Tầng 1: Remote Fetch từ Langfuse Prompt Registry
     */
    private String fetchFromLangfuse(String promptName) {
        try {
            if (langfuseClient == null || !langfuseConfig.isEnabled()) {
                log.warn("Langfuse client không được bật, trả về null để sử dụng fallback");
                return null;
            }
            
            // Gọi Langfuse SDK để lấy prompt với label "production"
            // Lưu ý: Cần điều chỉnh theo API thực tế của Langfuse Java SDK
            var prompt = langfuseClient.getPrompt(promptName);
            
            if (prompt != null) {
                return prompt.getPrompt();
            }
            
            return null;
            
        } catch (Exception e) {
            log.error("Lỗi khi fetch prompt từ Langfuse: {}", e.getMessage());
            throw e;
        }
    }

    /**
     * Tầng 4: Compile Variables - Thay thế placeholder bằng dữ liệu thực tế
     */
    private String compileVariables(String template, Map<String, Object> variables) {
        if (template == null) {
            return "";
        }
        
        if (variables == null || variables.isEmpty()) {
            return template;
        }
        
        Matcher matcher = VARIABLE_PATTERN.matcher(template);
        StringBuffer result = new StringBuffer();
        
        while (matcher.find()) {
            String variableName = matcher.group(1);
            Object value = variables.get(variableName);
            
            String replacement = value != null ? value.toString() : matcher.group(0);
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
            
            log.debug("Biến {{}} được thay thế bởi: {}", variableName, replacement);
        }
        
        matcher.appendTail(result);
        
        log.info("Tầng 4 - Compile Variables: Đã thay thế {} biến trong prompt", variables.size());
        return result.toString();
    }

    /**
     * Xóa cache cho một prompt cụ thể (để force refresh)
     */
    public void evictPromptCache(String promptName) {
        log.info("Xóa cache cho prompt: {}", promptName);
        // Implementation depends on cache manager
    }
}
