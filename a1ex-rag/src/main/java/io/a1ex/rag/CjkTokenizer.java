package io.a1ex.rag;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

public final class CjkTokenizer {
    private static final Pattern WORD = Pattern.compile("\\p{IsHan}+|[\\p{L}\\p{N}&&[^\\p{IsHan}]]+");

    private CjkTokenizer() {}

    public static List<String> terms(String text) {
        var result = new ArrayList<String>();
        var matcher = WORD.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String word = matcher.group();
            if (Character.UnicodeScript.of(word.codePointAt(0)) == Character.UnicodeScript.HAN) {
                int[] cps = word.codePoints().toArray();
                for (int i = 0; i < cps.length; i++) {
                    result.add(new String(cps, i, 1));
                    if (i > 0) result.add(new String(cps, i - 1, 2));
                }
            } else result.add(word);
        }
        return result;
    }

    public static String query(String text) {
        var terms = terms(text);
        return terms.stream().filter(t -> terms.size() == 1 || t.codePointCount(0, t.length()) > 1)
                .distinct().limit(64).map(t -> "\"" + t + "\"").collect(java.util.stream.Collectors.joining(" OR "));
    }
}
