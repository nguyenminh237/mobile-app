package com.rinminh.backend_app.voice.service;

import java.math.*;
import java.util.*;
import java.util.regex.Pattern;
import com.rinminh.backend_app.voice.client.VoiceParserRequest.WalletOption;

/** Positive whole VND, conservative on missing/ranges. “số chục” means thousands by confirmed policy. */
public final class VietnameseMoneyResolver {
    private VietnameseMoneyResolver() { }
    private static final Map<String,Integer> DIGITS=Map.ofEntries(Map.entry("khong",0),Map.entry("mot",1),Map.entry("hai",2),
        Map.entry("ba",3),Map.entry("bon",4),Map.entry("tu",4),Map.entry("nam",5),Map.entry("lam",5),Map.entry("sau",6),
        Map.entry("bay",7),Map.entry("tam",8),Map.entry("chin",9));
    private static final String WORD="(?:khong|mot|hai|ba|bon|tu|nam|lam|sau|bay|tam|chin|muoi|chuc|tram|linh|le|nghin|ngan|trieu|ruoi|dong)";
    private static final Pattern NUMERIC=Pattern.compile("(?<![\\p{L}\\d])([0-9]+(?:[.,][0-9]+)*)\\s*(nghin|ngan|trieu|dong|vnd|k|tr)(?![\\p{L}\\d])");
    private static final Pattern SPOKEN=Pattern.compile("\\b"+WORD+"(?:\\s+"+WORD+"){0,15}\\b");
    private static final String AMOUNT_END =
        "(?=\\s*(?:$|[.!?,;](?!\\d))|\\s+(?:roi|nhe|nha|bang|qua|tu|vao|ve|tren|o|chan|va|source_preposition)\\b)";
    private static final Pattern MILLION_TAIL = Pattern.compile(
        "(?<![\\p{L}\\d.,])([0-9]+)\\s+trieu\\s+([0-9]{3})(?:\\s+(nghin|ngan|dong|vnd))?" + AMOUNT_END);
    // Bare digits need a price cue and a plausible end of the amount, not a date or quantity.
    private static final Pattern BARE_PRICE = Pattern.compile(
        "\\b(?:het|ton|gia|so tien)\\s+(?:la\\s+)?([0-9]{5,}|[0-9]{2,3}(?:\\.[0-9]{3})+|[0-9](?:\\.[0-9]{3}){2,})"
            + AMOUNT_END);
    private static final Pattern PRICE_RANGE = Pattern.compile(
        "\\b(?:het|ton|gia|so tien)\\s+(?:la\\s+)?(?:tu\\s+|source_preposition\\s+)?"
            + "[0-9]+(?:[.,][0-9]+)*(?:\\s*(?:k|nghin|ngan|dong|vnd|trieu|tr)\\b)?"
            + "\\s*(?:[-–—]|den\\b|toi\\b|hoac\\b)\\s*[0-9]");

    public static String resolve(String original) {
        String text=TextNormalization.fold(protectPreposition(original)).replaceAll("(?<!\\d)(?:\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{4})(?!\\d)"," ");
        var correction=Pattern.compile("\\b(?:a khong|sua lai|y la)\\b").matcher(text);
        int start=0;while(correction.find())start=correction.end();
        text=text.substring(start);
        if(text.matches(".*(?<![\\p{L}\\d])-\\s*\\d.*") || text.matches(".*\\bam\\s+\\d.*"))return null;
        if(PRICE_RANGE.matcher(text).find())return null;
        text = MILLION_TAIL.matcher(text).replaceAll(match -> {
            BigInteger million = new BigInteger(match.group(1)).multiply(BigInteger.valueOf(1_000_000));
            String unit = match.group(3);
            long tail = Long.parseLong(match.group(2));
            if (!"dong".equals(unit) && !"vnd".equals(unit)) tail *= 1000;
            return million.add(BigInteger.valueOf(tail)) + " dong";
        });
        Set<BigInteger> candidates=new HashSet<>();
        var numeric=NUMERIC.matcher(text);
        while(numeric.find()) {
            try {
                String token=numeric.group(1),unit=numeric.group(2);
                if(token.matches("\\d{1,3}(?:[.,]\\d{3})+"))token=token.replaceAll("[.,]","");
                else token=token.replace(',','.');
                long scale=switch(unit) {case "k","nghin","ngan"->1000;case "tr","trieu"->1000000;default->1;};
                candidates.add(new BigDecimal(token).multiply(BigDecimal.valueOf(scale)).toBigIntegerExact());
            } catch(ArithmeticException|NumberFormatException ex) {return null;}
        }
        var bare = BARE_PRICE.matcher(text);
        while (bare.find()) candidates.add(new BigInteger(bare.group(1).replace(".", "")));
        // Numeric amounts are already consumed; their unit must not join the following preposition “từ”.
        var spoken=SPOKEN.matcher(NUMERIC.matcher(text).replaceAll(" "));
        while(spoken.find()) {
            String phrase=spoken.group();
            if(!phrase.matches(".*\\b(nghin|ngan|trieu|dong|chuc)\\b.*"))continue;
            if(!phrase.matches(".*\\b(khong|mot|hai|ba|bon|tu|nam|lam|sau|bay|tam|chin|muoi|tram|chuc)\\b.*"))continue;
            try {candidates.add(spoken(phrase));}catch(IllegalArgumentException ex){return null;}
        }
        if(candidates.size()!=1)return null;
        BigInteger result=candidates.iterator().next();
        return result.signum()>0 && result.toString().length()<=15?result.toString():null;
    }
    public static String resolve(String original,List<WalletOption> wallets) {
        return resolve(ContextWalletResolver.withoutWalletNames(protectPreposition(original),wallets));
    }
    private static String protectPreposition(String text) {
        // “từ” (from) must not become the number word “tư” after removing accents.
        return text.replaceAll("(?iu)(?<![\\p{L}\\d])từ(?![\\p{L}\\d])"," SOURCE_PREPOSITION ");
    }

    private static BigInteger spoken(String phrase) {
        List<String> words=new ArrayList<>(List.of(phrase.split(" ")));
        if(words.getLast().equals("dong"))words.removeLast();
        long total=0;
        int million=words.indexOf("trieu");
        if(million>=0) {
            total=small(words.subList(0,million))*1000000;
            words=new ArrayList<>(words.subList(million+1,words.size()));
            if(words.equals(List.of("ruoi")))return BigInteger.valueOf(total+500000);
        }
        int thousand=words.indexOf("nghin");if(thousand<0)thousand=words.indexOf("ngan");
        if(thousand>=0) {
            total+=small(words.subList(0,thousand))*1000;
            var remainder=words.subList(thousand+1,words.size());
            if(remainder.equals(List.of("ruoi")))total+=500;
            else if(!remainder.isEmpty())total+=small(remainder);
        } else if(!words.isEmpty()) {
            long tail=small(words);
            if(million>=0)total+=tail*(tail<10?100000:1000);
            else if(words.contains("chuc"))total+=tail*1000;
            else total+=tail;
        }
        return BigInteger.valueOf(total);
    }
    private static long small(List<String> words) {
        if(words.isEmpty())throw new IllegalArgumentException();
        long total=0;Integer digit=null;
        for(String word:words) {
            if(DIGITS.containsKey(word)) {
                if(digit!=null)throw new IllegalArgumentException();
                digit=DIGITS.get(word);
            } else if(word.equals("tram")) {
                total+=(digit==null?1:digit)*100;digit=null;
            } else if(word.equals("muoi")||word.equals("chuc")) {
                total+=(digit==null?1:digit)*10;digit=null;
            } else if(!word.equals("linh")&&!word.equals("le"))throw new IllegalArgumentException();
        }
        return total+(digit==null?0:digit);
    }
}
