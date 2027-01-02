package com.example.aiapp.controller;

import com.example.aiapp.service.GuestWeeklyReportService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 未登录访客免费生成一次周报。不要求登录、邮箱、安全验证或验证码。
 */
@RestController
@RequestMapping("/experience/guest-weekly-reports")
public class GuestWeeklyReportController {

    private final GuestWeeklyReportService reports;

    public GuestWeeklyReportController(GuestWeeklyReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/quota")
    Map<String, Object> quota(@RequestParam(required = false) String visitorId) {
        return reports.quota(visitorId);
    }

    @PostMapping
    Map<String, Object> generate(@RequestBody(required = false) Map<String, Object> request) {
        return reports.generate(request);
    }
}
