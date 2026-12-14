package com.rinminh.backend_app.transfer.controller;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.*;
import com.rinminh.backend_app.transfer.dto.request.CreateTransferRequest;
import com.rinminh.backend_app.transfer.dto.response.*;
import com.rinminh.backend_app.transfer.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/transfers")
public class TransferController {
    private final TransferService transfers;
    private final TransferQueryService queries;
    public TransferController(TransferService transfers, TransferQueryService queries) {
        this.transfers = transfers; this.queries = queries;
    }

    @PostMapping
    public ResponseEntity<TransferResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateTransferRequest input,
            HttpServletRequest request) {
        RequestValues.query(request);
        if (java.util.Collections.list(request.getHeaders("Idempotency-Key")).size() != 1) throw ApiException.invalidRequest();
        return ResponseEntity.status(HttpStatus.CREATED).body(transfers.create(user.userId(), key, input));
    }

    @GetMapping
    public TransferPageResponse list(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        return queries.list(user.userId(), LedgerQuery.parse(request));
    }
}
