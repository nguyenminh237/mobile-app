package com.rinminh.backend_app.transaction.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.*;
import com.rinminh.backend_app.transaction.dto.request.*;
import com.rinminh.backend_app.transaction.dto.response.*;
import com.rinminh.backend_app.transaction.enums.TransactionType;
import com.rinminh.backend_app.transaction.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/transactions")
public class TransactionController {
    private final TransactionService transactions;
    private final TransactionQueryService queries;
    public TransactionController(TransactionService transactions, TransactionQueryService queries) {
        this.transactions = transactions; this.queries = queries;
    }

    @PostMapping
    public ResponseEntity<TransactionResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateTransactionRequest input,
            HttpServletRequest request) {
        RequestValues.query(request);
        if (java.util.Collections.list(request.getHeaders("Idempotency-Key")).size() != 1) throw ApiException.invalidRequest();
        return ResponseEntity.status(HttpStatus.CREATED).body(transactions.create(user.userId(), key, input));
    }

    @GetMapping
    public TransactionPageResponse list(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        RequestValues.query(request, "page", "size", "from", "to", "walletId", "type", "categoryCode", "q");
        long page = request.getParameter("page") == null ? 0 : RequestValues.nonNegative(request.getParameter("page"));
        long size = request.getParameter("size") == null ? 20 : RequestValues.nonNegative(request.getParameter("size"));
        if (page > Integer.MAX_VALUE || size < 1 || size > 100) throw ApiException.invalidRequest();
        LocalDate from = request.getParameter("from") == null ? null : DateValues.date(request.getParameter("from"));
        LocalDate to = request.getParameter("to") == null ? null : DateValues.date(request.getParameter("to"));
        if (from != null && to != null && from.isAfter(to)) throw ApiException.invalidRequest();
        Long wallet = request.getParameter("walletId") == null ? null : RequestValues.id(request.getParameter("walletId"));
        TransactionType type = null;
        if (request.getParameter("type") != null) {
            try { type = TransactionType.valueOf(request.getParameter("type")); }
            catch (IllegalArgumentException ex) { throw ApiException.invalidRequest(); }
        }
        String category = request.getParameter("categoryCode");
        if (category != null && (category.isEmpty() || category.codePointCount(0, category.length()) > 40)) throw ApiException.invalidRequest();
        String keyword = request.getParameter("q");
        if (keyword != null) {
            keyword = keyword.strip();
            if (keyword.codePointCount(0, keyword.length()) > 255) throw ApiException.invalidRequest();
            if (keyword.isEmpty()) keyword = null;
        }
        return queries.list(user.userId(), (int) page, (int) size, wallet, type, category, from, to, keyword);
    }

    @GetMapping("/{id}")
    public TransactionResponse detail(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id, HttpServletRequest request) {
        RequestValues.query(request);
        return queries.detail(user.userId(), RequestValues.id(id));
    }

    @PatchMapping("/{id}")
    public TransactionResponse update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
            @Valid @RequestBody UpdateTransactionRequest input, HttpServletRequest request) {
        RequestValues.query(request);
        return transactions.update(user.userId(), RequestValues.id(id), input);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
            @RequestBody(required = false) JsonNode body, HttpServletRequest request) {
        RequestValues.query(request, "version");
        if (body != null || request.getContentLengthLong() > 0) throw ApiException.invalidRequest();
        long version = RequestValues.nonNegative(request.getParameter("version"));
        transactions.delete(user.userId(), RequestValues.id(id), version);
        return ResponseEntity.noContent().build();
    }
}
