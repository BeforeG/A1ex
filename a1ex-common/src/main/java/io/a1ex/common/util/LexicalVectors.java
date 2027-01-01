package io.a1ex.common.util;

import java.text.Normalizer;
import java.util.Locale;

public final class LexicalVectors {
    private LexicalVectors() {}

    public static float[] embed(String text) {
        var vector = new float[1024];
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        int prev = -1, older = -1;
        for (int i = 0; i < normalized.length();) {
            int cp = normalized.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetterOrDigit(cp)) {
                prev = older = -1;
                continue;
            }
            add(vector, cp, .25f);
            if (prev >= 0) add(vector, prev * 65537 + cp, 1);
            if (older >= 0) add(vector, (older * 131 + prev) * 131 + cp, 1);
            older = prev;
            prev = cp;
        }
        double norm = Math.sqrt(dot(vector, vector));
        if (norm > 0) for (int i = 0; i < vector.length; i++) vector[i] /= (float) norm;
        return vector;
    }

    private static void add(float[] vector, int hash, float weight) {
        hash *= 0x9e3779b9;
        hash ^= hash >>> 16;
        vector[hash & (vector.length - 1)] += hash < 0 ? -weight : weight;
    }

    public static double dot(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return 0;
        double sum = 0;
        for (int i = 0; i < a.length; i++) sum += a[i] * b[i];
        return sum;
    }
}
