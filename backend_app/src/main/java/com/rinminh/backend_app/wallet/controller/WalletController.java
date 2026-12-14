package com.rinminh.backend_app.wallet.controller;

import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.common.security.AuthenticatedUser;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.wallet.dto.request.*;
import com.rinminh.backend_app.wallet.dto.response.*;
import com.rinminh.backend_app.wallet.service.WalletService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/wallets")
public class WalletController {
    private final WalletService wallets;
    public WalletController(WalletService wallets) { this.wallets = wallets; }

    @PostMapping
    public ResponseEntity<WalletResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateWalletRequest input, HttpServletRequest request) {
        RequestValues.query(request);
        if (java.util.Collections.list(request.getHeaders("Idempotency-Key")).size() != 1) throw ApiException.invalidRequest();
        return ResponseEntity.status(HttpStatus.CREATED).body(wallets.create(user.userId(), key, input));
    }

    @GetMapping
    public WalletListResponse list(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        RequestValues.query(request, "includeClosed");
        String closed = request.getParameter("includeClosed");
        if (closed != null && !closed.equals("true") && !closed.equals("false")) throw ApiException.invalidRequest();
        return wallets.list(user.userId(), "true".equals(closed));
    }

    @GetMapping("/{id}")
    public WalletResponse detail(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id, HttpServletRequest request) {
        RequestValues.query(request);
        return wallets.detail(user.userId(), RequestValues.id(id));
    }

    @PatchMapping("/{id}")
    public WalletResponse rename(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
            @Valid @RequestBody UpdateWalletRequest input, HttpServletRequest request) {
        RequestValues.query(request);
        return wallets.rename(user.userId(), RequestValues.id(id), input);
    }

    @PostMapping("/{id}/close")
    public WalletResponse close(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String id,
            @Valid @RequestBody CloseWalletRequest input, HttpServletRequest request) {
        RequestValues.query(request);
        return wallets.close(user.userId(), RequestValues.id(id), input);
    }
}
