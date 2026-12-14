package com.rinminh.backend_app.voice.service;

import com.rinminh.backend_app.voice.client.VoiceParserRequest.WalletOption;
import java.util.List;

/** Recognize clear movement of own money, including incomplete endpoints. Never infer from “chuyển” alone. */
public final class TransferIntentResolver {
    private TransferIntentResolver() { }
    public static boolean ownWalletMovement(String original,List<WalletOption> wallets) {
        String text=TextNormalization.fold(original);
        if(!text.matches(".*\\b(chuyen|rut|nap|nop|don|doi|dua)\\b.*")
                || !text.matches(".*\\b(tu|sang|vao|ve|ra|qua)\\b.*"))return false;
        // A bank name can also refer to someone else's account. Ownership of the source alone is insufficient.
        if(text.matches(".*\\b(cua (me|bo|ba|ban|nguoi|anh|chi|em)|cho (me|bo|ba|ban|nguoi|shop|cong ty)|chu tro|nguoi ban|cua hang)\\b.*"))return false;
        var mentioned=ContextWalletResolver.matches(original,wallets);
        boolean own=text.matches(".*\\b(cua minh|cua toi|dung ten minh|hai vi minh|ca hai vi.*minh|hai tai khoan.*minh)\\b.*");
        boolean walletReference=text.matches(".*\\b(vi|tai khoan|tien mat)\\b.*");
        if(own && !mentioned.isEmpty() && (mentioned.size()>=2||walletReference))return true;
        boolean cashBank=text.contains("tien mat") && mentioned.size()>=2
                && text.matches(".*\\b(rut|nap|nop)\\b.*");
        String purpose=ContextWalletResolver.withoutWalletNames(original,wallets);
        return cashBank && VoiceCategoryResolver.resolve(purpose,"EXPENSE")==null;
    }
}
