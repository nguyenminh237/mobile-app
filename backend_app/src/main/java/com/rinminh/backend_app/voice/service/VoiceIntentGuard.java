package com.rinminh.backend_app.voice.service;

/** Conservative explicit unsupported cases; does not infer an executable transaction. */
public final class VoiceIntentGuard {
    private VoiceIntentGuard() { }
    public static boolean unsupported(String original) {
        String text=TextNormalization.fold(original);
        String literal=TextNormalization.literal(original);
        // Folding gia sư into gia su must not turn tuition into a giả sử condition.
        if(literal.matches("(?U).*\\b(giả sử|giả dụ|nếu)\\b.*"))return true;
        if(text.contains("?") || text.matches(".*\\b(dung (ghi|luu|them)|khong (ghi|luu|them)|cho ghi|huy giao dich|xoa giao dich|sua giao dich)\\b.*"))return true;
        if(text.matches(".*\\b(hoi so du|con bao nhieu|xem thong ke|tao vi|mo vi|nhac (minh|toi)|bao nhieu (tien|roi))\\b.*"))return true;
        boolean completed=text.matches(".*\\b(da|vua|roi|hom qua|hoi nay|luc nay)\\b.*");
        if(!completed && text.matches(".*\\b(mai|tuan sau|thang sau|du dinh|se|sap)\\b.*"))return true;
        String income="(?:nhan (?:luong|tien|thuong)|linh luong|thu tien)";
        String expense="(?:tra tien|mua|dong tien|chi tien)";
        return text.matches(".*\\b"+income+"\\b.+\\b(?:roi|va|xong|dong thoi)\\b.+\\b"+expense+"\\b.*")
            || text.matches(".*\\b"+expense+"\\b.+\\b(?:roi|va|xong|dong thoi)\\b.+\\b"+income+"\\b.*");
    }
}
