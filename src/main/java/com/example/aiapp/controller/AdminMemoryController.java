package com.example.aiapp.controller;

import com.example.aiapp.infrastructure.client.AiServiceClient;
import com.example.aiapp.service.AdminUserService;
import com.example.aiapp.service.AuditLogService;
import com.example.aiapp.utils.CurrentUserUtils;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.Map;

@RestController
public class AdminMemoryController {
    private final AdminUserService users;
    private final AiServiceClient ai;
    private final AuditLogService audit;

    public AdminMemoryController(AdminUserService users, AiServiceClient ai, AuditLogService audit) {
        this.users = users;
        this.ai = ai;
        this.audit = audit;
    }

    @GetMapping("/admin/memory/slot-catalog")
    public Map<String, Object> slotCatalog() {
        return ai.getJson("/ai/memory/slot-catalog");
    }

    @PostMapping("/admin/memory/slot-catalog/publish")
    public Map<String, Object> publishSlotCatalog(@RequestBody Map<String, Object> request) {
        Map<String, Object> result = ai.postJson("/ai/admin/memory/slot-catalog/publish", request);
        audit.record(CurrentUserUtils.currentUserId(), "ADMIN_MEMORY_SLOT_CATALOG_PUBLISH",
                "MEMORY_SLOT_CATALOG", String.valueOf(result.get("revision")));
        return result;
    }

    @GetMapping({"/admin/users/{userId}/memory/{section:facts|writes|recalls}",
            "/admin/memory/{section:facts|writes|recalls}"})
    public Map<String, Object> list(
            @PathVariable(required = false) Long userId,
            @PathVariable String section,
            @RequestParam(defaultValue = "1") @Min(1) @Max(10000) int page,
            @RequestParam(defaultValue = "") @Size(max = 254) String q,
            @RequestParam(defaultValue = "") @Pattern(regexp = "[a-zA-Z0-9_.-]{0,128}") String path,
            @RequestParam(defaultValue = "") @Pattern(regexp = "[a-z_]{0,24}") String status,
            @RequestParam(defaultValue = "") @Pattern(regexp = "[a-zA-Z0-9_-]{0,64}") String factId) {
        String target = userId == null ? null : users.detail(userId).id();
        Map<String, Object> result = ai.getAdminMemory(target, section, page, q, path, status, factId);
        audit.record(CurrentUserUtils.currentUserId(), "ADMIN_MEMORY_VIEW_" + section.toUpperCase(Locale.ROOT),
                target == null ? "USERS" : "USER", target == null ? "ALL" : target);
        return result;
    }
}
