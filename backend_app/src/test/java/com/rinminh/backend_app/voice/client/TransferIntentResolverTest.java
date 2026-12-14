package com.rinminh.backend_app.voice.client;

import com.rinminh.backend_app.voice.service.*;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class TransferIntentResolverTest {
    private final List<VoiceParserRequest.WalletOption> wallets=List.of(
        new VoiceParserRequest.WalletOption("18","Tiền mặt"),new VoiceParserRequest.WalletOption("29","BIDV"),new VoiceParserRequest.WalletOption("30","MB"));
    @ParameterizedTest @ValueSource(strings={
        "Nộp 400k tiền mặt vào BIDV của mình rồi", "Chuyển từ MB của mình sang ví khác của mình, thiếu số tiền",
        "Rút 650k từ BIDV về tiền mặt", "Hai tài khoản đều của mình, chuyển từ MB sang BIDV 300k"
    }) void recognizesOwnMovementEvenWhenIncomplete(String text) {assertThat(TransferIntentResolver.ownWalletMovement(text,wallets)).isTrue();}
    @ParameterizedTest @ValueSource(strings={
        "Chuyển từ BIDV của mình cho mẹ 300k", "Chuyển tiền từ MB của mình vào tài khoản người bán",
        "Chuyển 400k cho bạn", "Trả tiền trọ bằng BIDV", "Nộp học phí 800k bằng tiền mặt",
        "Chuyển tiền từ ví MB của mình cho shop", "Từ MB của mình chuyển sang BIDV của mẹ"
    }) void externalRecipientIsNotAnOwnWalletTransfer(String text) {assertThat(TransferIntentResolver.ownWalletMovement(text,wallets)).isFalse();}
    @ParameterizedTest @ValueSource(strings={"Gửi xe cả ngày 45k", "Tiền trọ tính theo ngày 180 nghìn", "Vé xe theo ngày 35.000 đồng"})
    void priceAfterDayIsNotCalendar(String text) {assertThat(VietnameseDateResolver.resolve(text,LocalDate.of(2026,7,8))).isEqualTo("2026-07-08");}
    @Test void incompleteCalendarStillMissingAndExplicitDateNotMasked() {
        var reference=LocalDate.of(2026,7,8);
        assertThat(VietnameseDateResolver.resolve("Ngày 5 đã trả 180 nghìn, tháng nào không nhớ",reference)).isNull();
        assertThat(VietnameseDateResolver.resolve("Ngày 02/07/2026 trả 45k",reference)).isEqualTo("2026-07-02");
    }
    @Test void correctsIncomeOrUnknownWithoutInventingMissingDestination() throws Exception {
        var json=VoiceTestJson.mapper();
        String raw="{\"actionType\":\"UNKNOWN\",\"unsupported\":true,\"transaction\":null,\"transfer\":null}";
        var input=new TextDraftParserRequest("Chuyển 120k từ BIDV của mình sang ví khác của mình chưa đặt tên",LocalDate.of(2026,7,8),
            "Asia/Ho_Chi_Minh","30",wallets,List.of());
        var parser=new RuleBasedTextDraftParserClient(json,r->raw);
        var value=json.readTree(parser.parse(input));
        assertThat(value.path("actionType").asText()).isEqualTo("TRANSFER");
        assertThat(value.path("unsupported").asBoolean()).isFalse();
        assertThat(value.at("/transfer/sourceWalletId").asText()).isEqualTo("29");
        assertThat(value.at("/transfer/destinationWalletId").isNull()).isTrue();
        assertThat(value.path("transaction").isNull()).isTrue();
    }
    @Test void questionAndNegationWinOverOwnTransferRule() throws Exception {
        var json=VoiceTestJson.mapper();
        var parser=new RuleBasedTextDraftParserClient(json,r->{throw new AssertionError("Must not call provider");});
        var input=new TextDraftParserRequest("Đừng ghi lần chuyển từ BIDV sang MB của mình",LocalDate.of(2026,7,8),"Asia/Ho_Chi_Minh",null,wallets,List.of());
        assertThat(json.readTree(parser.parse(input)).path("unsupported").asBoolean()).isTrue();
    }
}
