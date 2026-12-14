package com.rinminh.backend_app.voice.service;

import com.rinminh.backend_app.category.service.CategoryService;
import com.rinminh.backend_app.common.exception.ApiException;
import com.rinminh.backend_app.voice.client.VoiceParserRequest.*;
import com.rinminh.backend_app.wallet.service.WalletAccessService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class VoiceContextService {
    private final WalletAccessService wallets;
    private final CategoryService categories;
    public VoiceContextService(WalletAccessService wallets, CategoryService categories) { this.wallets = wallets; this.categories = categories; }
    public record Context(List<WalletOption> wallets, List<CategoryOption> categories) { }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Context snapshot(Long owner, Long hint) {
        if (hint != null && wallets.owned(owner, hint).getClosedAt() != null) throw new ApiException(HttpStatus.BAD_REQUEST,
                "INVALID_REQUEST", "Wallet hint must identify an active wallet.");
        return new Context(wallets.listActive(owner).stream().map(w -> new WalletOption(w.getId().toString(), w.getName())).toList(),
                categories.list(null).items().stream().map(c -> new CategoryOption(c.code(), c.type().name(), c.label())).toList());
    }
}
