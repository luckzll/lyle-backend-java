package com.example.aiapp.controller;

import com.example.aiapp.experience.GuestWeeklyReportException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice(assignableTypes = GuestWeeklyReportController.class)
public class GuestWeeklyReportExceptionHandler {

    @ExceptionHandler(GuestWeeklyReportException.class)
    ResponseEntity<Map<String, Object>> handle(GuestWeeklyReportException exception) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", exception.code());
        body.put("message", exception.getMessage());
        body.put("loginRequired", exception.loginRequired());
        body.put("quotaConsumed", exception.quotaConsumed());
        body.put("succeeded", false);
        return ResponseEntity.status(exception.status()).body(body);
    }
}
