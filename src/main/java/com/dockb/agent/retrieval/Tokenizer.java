package com.dockb.agent.retrieval;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class Tokenizer {

    private static final Set<String> STOPWORDS = Set.of(
            "的", "了", "是", "在", "和", "有", "我", "你", "他", "她", "它", "这", "那",
            "吗", "呢", "吧", "啊", "么", "什么", "怎么", "如何", "哪些", "哪个", "请问",
            "一下", "一个", "我们", "你们", "他们", "以及", "或者", "如果", "因为", "所以",
            "可以", "需要", "是否", "多少", "今天", "现在",
            "a", "an", "the", "is", "are", "was", "were", "be", "to", "of", "in", "on",
            "for", "and", "or", "what", "how", "who", "when", "where", "why", "please"
    );

    public List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();
        StringBuilder latin = new StringBuilder();
        List<Character> cjkRun = new ArrayList<>();

        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (isLatinOrDigit(ch)) {
                flushCjk(cjkRun, tokens);
                latin.append(ch);
            } else if (isCjk(ch)) {
                flushLatin(latin, tokens);
                cjkRun.add(ch);
            } else {
                flushLatin(latin, tokens);
                flushCjk(cjkRun, tokens);
            }
        }
        flushLatin(latin, tokens);
        flushCjk(cjkRun, tokens);
        return tokens;
    }

    public List<String> contentTokens(String text) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String token : tokenize(text)) {
            if (!STOPWORDS.contains(token) && token.length() > 1) {
                unique.add(token);
            }
        }
        if (unique.isEmpty()) {
            for (String token : tokenize(text)) {
                if (!STOPWORDS.contains(token)) {
                    unique.add(token);
                }
            }
        }
        return new ArrayList<>(unique);
    }

    public boolean isStopword(String token) {
        return STOPWORDS.contains(token);
    }

    private void flushLatin(StringBuilder latin, List<String> tokens) {
        if (!latin.isEmpty()) {
            tokens.add(latin.toString());
            latin.setLength(0);
        }
    }

    private void flushCjk(List<Character> cjkRun, List<String> tokens) {
        if (cjkRun.isEmpty()) {
            return;
        }
        for (int i = 0; i < cjkRun.size(); i++) {
            tokens.add(String.valueOf(cjkRun.get(i)));
            if (i + 1 < cjkRun.size()) {
                tokens.add("" + cjkRun.get(i) + cjkRun.get(i + 1));
            }
        }
        cjkRun.clear();
    }

    private boolean isLatinOrDigit(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
    }

    private boolean isCjk(char ch) {
        return ch >= 0x4E00 && ch <= 0x9FFF;
    }
}
