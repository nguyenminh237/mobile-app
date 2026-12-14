package com.rinminh.backend_app.voice.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rinminh.backend_app.voice.service.*;
import jakarta.validation.Validation;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.*;

class RuleBasedTextDraftParserClientTest {
    private final ObjectMapper json=VoiceTestJson.mapper();
    private static final String RAW="""
        {"actionType":"EXPENSE","unsupported":false,"transaction":{"walletId":"81","amount":"999",
        "categoryCode":"SHOPPING","occurredOn":"2026-01-01","note":null},"transfer":null}
        """;
    @ParameterizedTest @CsvSource({
        "'Đã trả 12k','12000'", "'mua 1,4 triệu','1400000'", "'ba trăm nghìn','300000'",
        "'hai triệu rưỡi','2500000'", "'sáu triệu bốn','6400000'", "'một trăm linh bảy nghìn','107000'",
        "'hai chục','20000'", "'60k à không 80k','80000'", "'15.000 đồng','15000'", "'200 nghìn từ MB','200000'",
        "'ba mươi nghìn từ ngân hàng','30000'",
        "'Trả tiền phòng trọ tháng này hết 1 triệu 200','1200000'",
        "'Trả 1 triệu 200 nghìn bằng MB','1200000'",
        "'Trả 1 triệu 200 đồng','1000200'",
        "'hôm qua trả tiền điện hết 270000','270000'",
        "'Mình chuyển từ Vĩ BIDV sang MB hết 200000 rồi.','200000'",
        "'sáng nay ăn phở bằng tiền mặt hết 20k','20000'",
        "'hôm qua đi Grab hết 200000','200000'", "'hôm qua đi Grab hết 200.000.','200000'",
        "'tốn 2.100.000 rồi','2100000'"
    }) void moneyUnitsAndCorrections(String text,String value) {assertThat(VietnameseMoneyResolver.resolve(text)).isEqualTo(value);}
    @ParameterizedTest @CsvSource({"'không nhớ tiền'","'tám trăm'","'30k hoặc 50k'","'năm 2024 ngày 15/09/2024'","'chi -50k'",
        "'hết năm 2026'", "'hết 200000 lượt'", "'hết 200000 USD'", "'hết 200000 đến 270k'",
        "'hết 270000 hoặc 300000'", "'hết 270000.50'", "'hết 270000 và phí 35k'",
        "'hết 200.000,50'", "'hết 12.000 lượt'"})
    void ambiguousMoneyNotInvented(String text) {assertThat(VietnameseMoneyResolver.resolve(text)).isNull();}
    @ParameterizedTest @CsvSource({"'Hôm kia đi tàu','2026-02-28'","'Hôm qua đóng phí','2026-03-01'",
        "'ngày 27/02/2026','2026-02-27'","'vừa thanh toán','2026-03-02'"})
    void resolvesDaysUsingReferenceNotWallClock(String text,String value) {
        assertThat(VietnameseDateResolver.resolve(text,LocalDate.of(2026,3,2))).isEqualTo(value);
    }
    @ParameterizedTest @CsvSource({"'tuần trước'","'tháng trước chưa nhớ ngày'","'ngày 31/02/2026'"})
    void unclearDateStaysMissing(String text) {assertThat(VietnameseDateResolver.resolve(text,LocalDate.of(2026,3,2))).isNull();}
    @ParameterizedTest @CsvSource({"'Đừng thêm lần này'","'Ví còn bao nhiêu?'","'Nếu mua xe thì sao'","'Mai mình sẽ trả tiền'",
        "'Nhận lương 10 triệu rồi mua đồ 50k'"})
    void unsupportedNeverCallsDelegate(String text) throws Exception {
        var calls=new AtomicInteger();var parser=new RuleBasedTextDraftParserClient(json,r->{calls.incrementAndGet();return RAW;});
        var result=json.readTree(parser.parse(request(text)));
        assertThat(result.path("unsupported").asBoolean()).isTrue();assertThat(result.path("actionType").asText()).isEqualTo("UNKNOWN");
        assertThat(calls.get()).isZero();
    }
    @Test void supportedPastEventWithFutureBackgroundNotBlocked() {
        assertThat(VoiceIntentGuard.unsupported("Ngày mai cần đi xa nên hôm nay đã rút 800k từ ngân hàng về tiền mặt")).isFalse();
        assertThat(VoiceIntentGuard.unsupported("Không nhớ tiền nhưng đã trả bữa trưa")).isFalse();
    }
    @Test void deterministicFieldsUseTextAndContextNotModelGuesses() throws Exception {
        var parser=new RuleBasedTextDraftParserClient(json,r->RAW);
        var result=json.readTree(parser.parse(request("Hôm kia ăn sáng 70k bằng Tiền mặt")));
        assertThat(result.at("/transaction/amount").asText()).isEqualTo("70000");
        assertThat(result.at("/transaction/occurredOn").asText()).isEqualTo("2026-02-28");
        assertThat(result.at("/transaction/categoryCode").asText()).isEqualTo("FOOD");
        assertThat(result.at("/transaction/walletId").asText()).isEqualTo("81");
    }
    @Test void walletNamesAreNotCategoryEvidenceAndDuplicateNamesAreAmbiguous() {
        var wallets=List.of(new VoiceParserRequest.WalletOption("1","Tiền trọ"),new VoiceParserRequest.WalletOption("2","Quỹ"),new VoiceParserRequest.WalletOption("3","Quỹ"));
        assertThat(ContextWalletResolver.transaction("Thanh toán bằng Quỹ",wallets)).isNull();
        assertThat(VoiceCategoryResolver.resolve(ContextWalletResolver.withoutWalletNames("trả 30k bằng Tiền trọ",wallets),"EXPENSE")).isNull();
    }
    @Test void unknownExplicitWalletCannotBeReplacedByHint() throws Exception {
        var request=request("Mua áo 90k bằng ví Không Có");
        var parser=new RuleBasedTextDraftParserClient(json,r->RAW);
        var raw=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(parser.parse(request));raw.put("transcript",request.transcript());
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            var policy=new VoiceDraftPolicy(json,factory.getValidator());
            var draft=policy.draft(json.writeValueAsString(raw),new VoiceParserRequest(new byte[0],"audio/wav",request.referenceDate(),request.timezone(),"81",request.wallets(),request.categories()));
            assertThat(draft.transaction().walletId()).isNull();assertThat(draft.missingFields()).contains("walletId");
        }
    }
    @Test void malformedProviderOutputStillRejectedBeforeCorrection() {
        var parser=new RuleBasedTextDraftParserClient(json,r->RAW.replace("\"999\"","999"));
        assertThatThrownBy(()->parser.parse(request("Chi 70k"))).isInstanceOf(IllegalStateException.class);
    }
    @Test void paidTutorReachesDelegateAndEducationCategory() throws Exception {
        var calls=new AtomicInteger();var parser=new RuleBasedTextDraftParserClient(json,r->{calls.incrementAndGet();return RAW;});
        var req=new TextDraftParserRequest("Trả tiền gia sư 300k bằng MB rồi",LocalDate.of(2026,3,2),"Asia/Ho_Chi_Minh",null,
                List.of(new VoiceParserRequest.WalletOption("1","MB")),
                List.of(new VoiceParserRequest.CategoryOption("EDUCATION","EXPENSE","Học tập")));
        var result=json.readTree(parser.parse(req));
        assertThat(calls.get()).isEqualTo(1);assertThat(result.path("unsupported").asBoolean()).isFalse();
        assertThat(result.path("actionType").asText()).isEqualTo("EXPENSE");
        assertThat(result.at("/transaction/categoryCode").asText()).isEqualTo("EDUCATION");
    }
    @Test void brakeRepairDoesNotOverwriteCorrectTransportPredictionWithFood() throws Exception {
        var parser=new RuleBasedTextDraftParserClient(json,r->RAW.replace("SHOPPING","TRANSPORT"));
        var req=new TextDraftParserRequest("Sửa phanh xe 450k bằng MB rồi",LocalDate.of(2026,3,2),"Asia/Ho_Chi_Minh",null,
                List.of(new VoiceParserRequest.WalletOption("1","MB")),
                List.of(new VoiceParserRequest.CategoryOption("TRANSPORT","EXPENSE","Đi lại"),new VoiceParserRequest.CategoryOption("FOOD","EXPENSE","Ăn uống")));
        var result=json.readTree(parser.parse(req));
        assertThat(result.at("/transaction/categoryCode").asText()).isEqualTo("TRANSPORT");
        assertThat(result.at("/transaction/amount").asText()).isEqualTo("450000");
    }
    private TextDraftParserRequest request(String text) {
        return new TextDraftParserRequest(text,LocalDate.of(2026,3,2),"Asia/Ho_Chi_Minh","81",
            List.of(new VoiceParserRequest.WalletOption("81","Tiền mặt")),List.of(new VoiceParserRequest.CategoryOption("FOOD","EXPENSE","Ăn uống")));
    }
}
