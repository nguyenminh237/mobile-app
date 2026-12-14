package com.rinminh.backend_app.voice.service;

import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Resolves only explicit calendar dates and unambiguous relative days. No guessed month/day. */
public final class VietnameseDateResolver {
    private VietnameseDateResolver() { }
    public static String resolve(String transcript,LocalDate reference) {
        String text=TextNormalization.fold(transcript);
        Set<LocalDate> dates=new HashSet<>();
        var iso=Pattern.compile("(?<!\\d)(\\d{4})-(\\d{2})-(\\d{2})(?!\\d)").matcher(text);
        boolean explicit=false;
        try {
            while(iso.find()) {explicit=true;dates.add(LocalDate.of(Integer.parseInt(iso.group(1)),Integer.parseInt(iso.group(2)),Integer.parseInt(iso.group(3))));}
            var local=Pattern.compile("(?<!\\d)(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4})(?!\\d)").matcher(text);
            while(local.find()) {explicit=true;dates.add(LocalDate.of(Integer.parseInt(local.group(3)),Integer.parseInt(local.group(2)),Integer.parseInt(local.group(1))));}
        } catch(DateTimeException ex) {return null;}
        if(explicit) return dates.size()==1?dates.iterator().next().toString():null;
        if(text.matches(".*\\b(hom kia|ngay truoc hom qua)\\b.*")) return reference.minusDays(2).toString();
        if(text.matches(".*\\bhom qua\\b.*")) return reference.minusDays(1).toString();
        if(text.matches(".*\\b(ngay mai|hom sau|mai)\\b.*")) return reference.plusDays(1).toString();
        // A price following “cả ngày” is not a calendar day. Keep actual date tokens intact above.
        String calendarText=text.replaceAll("(?<![\\p{L}\\d])\\d+(?:[.,]\\d+)*\\s*(?:nghin|ngan|trieu|dong|vnd|k|tr)(?![\\p{L}\\d])"," PRICE ");
        if(calendarText.matches(".*\\b(tuan (truoc|sau)|thang (truoc|sau)|dau thang|cuoi thang|hom nao|ngay nao|chua nho.*ngay|khong nho.*ngay|thu (hai|ba|tu|nam|sau|bay)|ngay \\d+)\\b.*")) return null;
        return reference.toString();
    }
}
