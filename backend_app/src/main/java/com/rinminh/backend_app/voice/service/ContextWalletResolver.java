package com.rinminh.backend_app.voice.service;

import com.rinminh.backend_app.voice.client.VoiceParserRequest.WalletOption;
import java.util.*;
import java.util.regex.Pattern;

/** Names are resolved in this request only; never a global bank-name -> ID dictionary. */
public final class ContextWalletResolver {
    private ContextWalletResolver() { }
    public record Match(int start,int end,Set<String> ids) { }
    public static List<Match> matches(String transcript,List<WalletOption> wallets) {
        String text=TextNormalization.fold(transcript);
        Map<String,Set<String>> names=new HashMap<>();
        for(var wallet:wallets)names.computeIfAbsent(TextNormalization.fold(wallet.name()),k->new HashSet<>()).add(wallet.id());
        List<Match> result=new ArrayList<>();
        for(String name:names.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed()).toList()) {
            if(name.isBlank())continue;
            var matcher=Pattern.compile("(?<![\\p{L}\\d])"+Pattern.quote(name)+"(?![\\p{L}\\d])").matcher(text);
            while(matcher.find()) {
                int start=matcher.start(),end=matcher.end();
                if(result.stream().noneMatch(m->start<m.end()&&end>m.start()))result.add(new Match(start,end,Set.copyOf(names.get(name))));
            }
        }
        result.sort(Comparator.comparingInt(Match::start));return result;
    }
    public static String transaction(String text,List<WalletOption> wallets) {
        return unique(matches(text,wallets));
    }
    public static String[] transfer(String transcript,List<WalletOption> wallets) {
        String text=TextNormalization.fold(transcript);
        var matches=matches(text,wallets);
        var direction=Pattern.compile("\\b(sang|qua|ve|vao|ra|den)\\b").matcher(text);
        int boundary=-1;while(direction.find())boundary=direction.start();
        if(boundary<0)return new String[]{null,null};
        final int split=boundary;
        return new String[]{unique(matches.stream().filter(m->m.end()<=split).toList()),
                            unique(matches.stream().filter(m->m.start()>split).toList())};
    }
    private static String unique(List<Match> matches) {
        Set<String> ids=new HashSet<>();
        for(var match:matches) {if(match.ids().size()!=1)return null;ids.addAll(match.ids());}
        return ids.size()==1?ids.iterator().next():null;
    }
    public static boolean explicitlyMentioned(String text,List<WalletOption> wallets) {
        return !matches(text,wallets).isEmpty() || TextNormalization.fold(text).matches(".*\\b(vi|tai khoan|the|tien mat)\\b.*");
    }
    public static String withoutWalletNames(String original,List<WalletOption> wallets) {
        String folded=TextNormalization.fold(original);
        StringBuilder value=new StringBuilder(folded);
        for(var match:matches(original,wallets))for(int i=match.start();i<match.end();i++)value.setCharAt(i,' ');
        return value.toString();
    }
}
