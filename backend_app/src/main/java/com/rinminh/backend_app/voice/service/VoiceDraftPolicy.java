package com.rinminh.backend_app.voice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rinminh.backend_app.common.util.*;
import com.rinminh.backend_app.voice.client.*;
import com.rinminh.backend_app.voice.dto.response.*;
import com.rinminh.backend_app.voice.enums.*;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class VoiceDraftPolicy {
    private final ObjectMapper json;
    private final Validator validator;
    public VoiceDraftPolicy(ObjectMapper json, Validator validator) { this.json = json; this.validator = validator; }

    public VoiceDraft draft(String raw, VoiceParserRequest request) {
        ParsedVoice parsed;
        try {
            if (raw == null || raw.length() > 32768) throw new IllegalArgumentException();
            var tree = json.readTree(raw);
            if (tree == null || !tree.isObject() || !tree.has("unsupported") || !tree.get("unsupported").isBoolean()) throw new IllegalArgumentException();
            parsed = json.treeToValue(tree, ParsedVoice.class);
            if (parsed == null || !validator.validate(parsed).isEmpty()) throw new IllegalArgumentException();
        } catch (Exception ex) { throw VoiceParserGateway.providerError(); }
        var missing = new ArrayList<String>(); var warnings = new ArrayList<String>();
        DraftTransaction transaction = null; DraftTransfer transfer = null;
        switch (parsed.actionType()) {
            case UNKNOWN -> {
                if (parsed.transaction() != null || parsed.transfer() != null) throw VoiceParserGateway.providerError();
                missing.add("actionType");
            }
            case INCOME, EXPENSE -> {
                if (parsed.transaction() == null || parsed.transfer() != null) throw VoiceParserGateway.providerError();
                var t = parsed.transaction();
                String namedWallet=ContextWalletResolver.transaction(parsed.transcript(),request.wallets());
                boolean useHint=t.walletId()==null && !ContextWalletResolver.explicitlyMentioned(parsed.transcript(),request.wallets());
                String candidate=t.walletId()!=null?t.walletId():namedWallet!=null?namedWallet:useHint?request.walletHint():null;
                String wallet = wallet(candidate, request, warnings);
                String category = t.categoryCode();
                if (category != null && request.categories().stream().noneMatch(c -> c.code().equals(t.categoryCode()) && c.type().equals(parsed.actionType().name()))) {
                    category = null; warnings.add("Select a matching active category.");
                }
                String date = date(t.occurredOn(), request.referenceDate(), warnings);
                transaction = new DraftTransaction(wallet, t.amount(), category, date, t.note());
                missing(missing, "walletId", wallet); missing(missing, "amount", t.amount());
                missing(missing, "categoryCode", category); missing(missing, "occurredOn", date);
            }
            case TRANSFER -> {
                if (parsed.transfer() == null || parsed.transaction() != null) throw VoiceParserGateway.providerError();
                var t = parsed.transfer();
                String source = wallet(t.sourceWalletId(), request, warnings), destination = wallet(t.destinationWalletId(), request, warnings);
                if (source != null && source.equals(destination)) { destination = null; warnings.add("Select distinct transfer wallets."); }
                String date = date(t.occurredOn(), request.referenceDate(), warnings);
                transfer = new DraftTransfer(source, destination, t.amount(), date, t.note());
                missing(missing, "sourceWalletId", source); missing(missing, "destinationWalletId", destination);
                missing(missing, "amount", t.amount()); missing(missing, "occurredOn", date);
            }
        }
        DraftStatus status = parsed.unsupported() ? DraftStatus.UNSUPPORTED : missing.isEmpty() ? DraftStatus.READY : DraftStatus.NEEDS_INPUT;
        return new VoiceDraft(UUID.randomUUID().toString(), status, parsed.actionType(), parsed.transcript(), transaction, transfer,
                List.copyOf(missing), warnings.stream().distinct().toList());
    }
    private static void missing(List<String> fields, String name, Object value) { if (value == null) fields.add(name); }
    private static String wallet(String value, VoiceParserRequest request, List<String> warnings) {
        if (value == null) return null;
        try { RequestValues.id(value); } catch (RuntimeException ex) { throw VoiceParserGateway.providerError(); }
        if (request.wallets().stream().anyMatch(w -> w.id().equals(value))) return value;
        warnings.add("Select an active wallet from your account.");
        return null;
    }
    private static String date(String value, LocalDate today, List<String> warnings) {
        if (value == null) return null;
        LocalDate date;
        try { date = DateValues.date(value); } catch (RuntimeException ex) { throw VoiceParserGateway.providerError(); }
        if (date.isBefore(LocalDate.of(1900,1,1)) || date.isAfter(today)) {
            warnings.add("Select a valid transaction date."); return null;
        }
        return value;
    }
}
