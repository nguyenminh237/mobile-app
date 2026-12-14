package com.rinminh.backend_app.voice.service;

import java.text.Normalizer;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class VoiceTextRuleDisambiguationTest {
    @Test void paidTutorIsNotHypothetical() {
        assertThat(VoiceIntentGuard.unsupported("Học gia sư toán hết 960 nghìn, thanh toán ACB.")).isFalse();
        assertThat(VoiceIntentGuard.unsupported("Trả tiền gia sư 300k rồi.")).isFalse();
    }
    @Test void realHypotheticalIsStillUnsupportedWithoutQuestionMark() {
        assertThat(VoiceIntentGuard.unsupported("Giả sử mình trả học phí 300k")).isTrue();
        assertThat(VoiceIntentGuard.unsupported("Nếu học gia sư thì hết 300k")).isTrue();
    }
    @Test void decomposedAccentsKeepTutorAndHypotheticalDistinct() {
        assertThat(VoiceIntentGuard.unsupported(Normalizer.normalize("Học gia sư 300k rồi",Normalizer.Form.NFD))).isFalse();
        assertThat(VoiceIntentGuard.unsupported(Normalizer.normalize("Giả sử trả 300k",Normalizer.Form.NFD))).isTrue();
    }
    @Test void quotationKeywordNeuIsNotAccentFoldedIntoConditional() {
        assertThat(VoiceIntentGuard.unsupported("Nêu lại khoản mua sách đã trả 80k")).isFalse();
    }
    @Test void brakeRepairIsTransportNotMilk() {
        assertThat(VoiceCategoryResolver.resolve("sửa phanh xe","EXPENSE")).isEqualTo("TRANSPORT");
        assertThat(VoiceCategoryResolver.resolve("SỬA XE","EXPENSE")).isEqualTo("TRANSPORT");
    }
    @Test void ordinaryRepairDoesNotBecomeFood() {
        assertThat(VoiceCategoryResolver.resolve("sửa màn hình máy tính","EXPENSE")).isNull();
    }
    @Test void milkStillResolvesToFood() {
        assertThat(VoiceCategoryResolver.resolve("mua sữa tươi","EXPENSE")).isEqualTo("FOOD");
        assertThat(VoiceCategoryResolver.resolve(Normalizer.normalize("mua sữa chua",Normalizer.Form.NFD),"EXPENSE")).isEqualTo("FOOD");
    }
    @Test void ambiguousBareUnaccentedSuaDoesNotForceFood() {
        assertThat(VoiceCategoryResolver.resolve("sua phanh","EXPENSE")).isNull();
    }
    @Test void differentPurposesDoNotGetAnArbitrarySingleCategory() {
        assertThat(VoiceCategoryResolver.resolve("sửa xe và mua sữa","EXPENSE")).isNull();
    }
    @Test void repairRuleDoesNotApplyToIncomeOrChangeEducationPolicy() {
        assertThat(VoiceCategoryResolver.resolve("sửa xe","INCOME")).isNull();
        assertThat(VoiceCategoryResolver.resolve("trả tiền gia sư","EXPENSE")).isEqualTo("EDUCATION");
    }
}
