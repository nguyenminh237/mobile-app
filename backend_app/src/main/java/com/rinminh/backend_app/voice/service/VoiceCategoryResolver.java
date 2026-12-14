package com.rinminh.backend_app.voice.service;

import java.util.*;

/** Confirmed purpose mappings only. Null can mean no clear rule; never default to OTHER. */
public final class VoiceCategoryResolver {
    private VoiceCategoryResolver() { }
    public static String resolve(String text,String action) {
        String literal=TextNormalization.literal(text);
        text=TextNormalization.fold(text);
        if(action.equals("INCOME")) {
            if(text.matches(".*\\b(hoan tien|hoan lai|hoan tra)\\b.*"))return "REFUND";
            if(text.matches(".*\\b(luong thang (13|muoi ba))\\b.*"))return null;
            if(text.matches(".*\\b(thuong)\\b.*"))return "BONUS";
            if(text.matches(".*\\b(luong|tien cong)\\b.*"))return "SALARY";
            if(text.matches(".*\\b((ba|me|bo|chi|chu) cho|qua (tang|sinh nhat)|hoc bong|lai tiet kiem|co tuc|ban .+ (duoc|thu))\\b.*"))return "OTHER_INCOME";
            return null;
        }
        if(!action.equals("EXPENSE"))return null;
        Map<String,String> expressions=Map.of(
            "FOOD","an sang|an trua|an toi|bua sang|bua trua|bua toi|ca phe|com|pho|bun|banh mi|rau|trung|do an|tra dao",
            "TRANSPORT","taxi|xe buyt|ve xe|do xang|gui xe|bao duong xe|phi cau duong",
            "SHOPPING","mua (?:ao|quan|giay|bal[oô]|quat|ban phim|dien thoai)|do gia dung",
            "BILLS","tien (?:dien|nuoc|mang|phong|thue)|phong tro|thue nha|cuoc dien thoai|phi chung cu",
            "HEALTH","thuoc|kham|vac xin|vaccine|tiem phong|xet nghiem|vien phi|dung cu y te",
            "EDUCATION","hoc phi|le phi thi|sach luyen thi|giao trinh|tai lieu on|khoa hoc|gia su|luyen toeic",
            "OTHER_EXPENSE","ung ho|cuu tro|tu thien|mung cuoi|phung dieu|mung tho|nop phat");
        Set<String> found=new LinkedHashSet<>();
        // sửa and sữa share a folded spelling; only the original word is evidence.
        if(literal.matches("(?U).*\\bsữa\\b.*"))found.add("FOOD");
        if(literal.matches("(?U).*\\bsửa (?:xe|(?:phanh|lốp|xích|săm) xe)\\b.*"))found.add("TRANSPORT");
        for(var entry:expressions.entrySet())if(text.matches(".*\\b(?:"+entry.getValue()+")\\b.*"))found.add(entry.getKey());
        return found.size()==1?found.iterator().next():null;
    }
    public static boolean explicitlyUnclear(String text) {
        return TextNormalization.fold(text).matches(".*\\b(chua nho.*(viec gi|muc dich|nguon)|chua ro.*(muc dich|nguon)|kiem tra lai.*nguon|nguon nao)\\b.*");
    }
}
