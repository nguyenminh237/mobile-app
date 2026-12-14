package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rinminh.backend_app.common.util.DateValues;
import com.rinminh.backend_app.common.util.RequestValues;
import com.rinminh.backend_app.voice.service.*;
import java.util.*;
import static com.rinminh.backend_app.voice.client.GroqHttpTransport.failure;

/** Conservative deterministic fields around the semantic parser. No writes, dataset IDs or gold lookup. */
public final class RuleBasedTextDraftParserClient implements TextDraftParserClient {
    private final ObjectMapper json;
    private final TextDraftParserClient delegate;
    public RuleBasedTextDraftParserClient(ObjectMapper json,TextDraftParserClient delegate) {
        this.json=Objects.requireNonNull(json);this.delegate=Objects.requireNonNull(delegate);
    }
    @Override public String parse(TextDraftParserRequest request) throws Exception {
        String text=request.transcript();
        if(text==null || text.codePointCount(0,text.length())>4000)throw failure();
        if(VoiceIntentGuard.unsupported(text))return unknown();
        String raw=delegate.parse(request);
        return refine(request,raw);
    }
    public String refine(TextDraftParserRequest request,String raw) throws Exception {
        if(VoiceIntentGuard.unsupported(request.transcript()))return unknown();
        ObjectNode value=validate(raw);
        String action=value.path("actionType").asText();
        if(TransferIntentResolver.ownWalletMovement(request.transcript(),request.wallets())) {
            var previous=value.path(action.equals("TRANSFER")?"transfer":"transaction");
            ObjectNode transfer=value.path("transfer") instanceof ObjectNode node?node:json.createObjectNode();
            if(!transfer.has("note"))transfer.set("note",previous.has("note")?previous.get("note"):json.nullNode());
            for(String field:List.of("sourceWalletId","destinationWalletId","amount","occurredOn"))
                if(!transfer.has(field))transfer.putNull(field);
            value.put("actionType","TRANSFER");value.put("unsupported",false);value.putNull("transaction");value.set("transfer",transfer);
            action="TRANSFER";
        }
        if(action.equals("UNKNOWN"))return json.writeValueAsString(value);
        ObjectNode payload=(ObjectNode)value.get(action.equals("TRANSFER")?"transfer":"transaction");
        String text=request.transcript();
        payload.put("amount",VietnameseMoneyResolver.resolve(text,request.wallets()));
        payload.put("occurredOn",VietnameseDateResolver.resolve(text,request.referenceDate()));
        if(action.equals("TRANSFER")) {
            String[] endpoints=ContextWalletResolver.transfer(text,request.wallets());
            payload.put("sourceWalletId",endpoints[0]);payload.put("destinationWalletId",endpoints[1]);
        } else {
            payload.put("walletId",ContextWalletResolver.transaction(text,request.wallets()));
            String purpose=ContextWalletResolver.withoutWalletNames(text,request.wallets());
            String resolved=VoiceCategoryResolver.resolve(purpose,action);
            if(VoiceCategoryResolver.explicitlyUnclear(purpose))payload.putNull("categoryCode");
            else if(resolved!=null) {
                String categoryType=action;
                boolean active=request.categories().stream().anyMatch(c->c.code().equals(resolved)&&c.type().equals(categoryType));
                payload.put("categoryCode",active?resolved:null);
            }
        }
        return json.writeValueAsString(value);
    }
    private String unknown() throws Exception {
        var value=json.createObjectNode();value.put("actionType","UNKNOWN");value.put("unsupported",true);
        value.putNull("transaction");value.putNull("transfer");return json.writeValueAsString(value);
    }
    private ObjectNode validate(String raw) throws Exception {
        if(raw==null || raw.length()>32768)throw failure();
        var tree=json.readTree(raw);
        if(!(tree instanceof ObjectNode root) || root.size()!=4 || !root.has("transaction") || !root.has("transfer")
                || !root.has("actionType") || !root.path("actionType").isTextual() || !root.path("unsupported").isBoolean())throw failure();
        String action=root.path("actionType").asText();
        if(!Set.of("EXPENSE","INCOME","TRANSFER","UNKNOWN").contains(action))throw failure();
        if(action.equals("UNKNOWN")) {
            if(!root.path("transaction").isNull() || !root.path("transfer").isNull())throw failure();return root;
        }
        if(root.path("unsupported").asBoolean())throw failure();
        String field=action.equals("TRANSFER")?"transfer":"transaction",other=action.equals("TRANSFER")?"transaction":"transfer";
        var node=root.get(field);
        Set<String> fields=action.equals("TRANSFER")?Set.of("sourceWalletId","destinationWalletId","amount","occurredOn","note")
                :Set.of("walletId","amount","categoryCode","occurredOn","note");
        if(!root.path(other).isNull() || !(node instanceof ObjectNode payload) || payload.size()!=5)throw failure();
        for(String name:fields) {
            var value=payload.get(name);
            if(value==null || (!value.isNull()&&!value.isTextual()))throw failure();
            if(value.isNull())continue;
            String text=value.asText();
            if(name.equals("amount")&&!text.matches("[1-9][0-9]{0,14}"))throw failure();
            if(name.endsWith("WalletId")||name.equals("walletId"))RequestValues.id(text);
            if(name.equals("occurredOn"))DateValues.date(text);
            if(name.equals("categoryCode")&&(text.isEmpty()||text.codePointCount(0,text.length())>40))throw failure();
            if(name.equals("note")&&text.codePointCount(0,text.length())>255)throw failure();
        }
        return root;
    }
}
