package com.chaturtrader.teleprompter;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits the script into words and follows the speaker: given the latest words heard,
 * finds where in the script they are and moves the reading position there.
 */
public class ScriptTracker {

    public static class Word {
        public final int start, end;
        public final String norm;
        Word(int s, int e, String n) { start = s; end = e; norm = n; }
    }

    public final List<Word> words = new ArrayList<>();
    /** index of the next word the speaker is expected to say */
    public int cur = 0;

    public void setText(String text) {
        words.clear();
        cur = 0;
        int n = text.length();
        int i = 0;
        while (i < n) {
            while (i < n && Character.isWhitespace(text.charAt(i))) i++;
            int s = i;
            while (i < n && !Character.isWhitespace(text.charAt(i))) i++;
            if (i > s) {
                String norm = normalize(text.substring(s, i));
                if (!norm.isEmpty()) words.add(new Word(s, i, norm));
            }
        }
    }

    public int size() { return words.size(); }

    public static String normalize(String w) {
        StringBuilder b = new StringBuilder(w.length());
        for (int k = 0; k < w.length(); k++) {
            char c = w.charAt(k);
            if (c >= '\u0966' && c <= '\u096F') c = (char) ('0' + (c - '\u0966')); // Devanagari digits
            if (c == '\u093C' || c == '\u200C' || c == '\u200D') continue;          // nukta, joiners
            if (c == '\u0901') c = '\u0902';                                        // chandrabindu -> anusvara
            int t = Character.getType(c);
            if (Character.isLetterOrDigit(c) || t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK) {
                b.append(Character.toLowerCase(c));
            }
        }
        return b.toString();
    }

    public static List<String> tokens(String heard) {
        List<String> out = new ArrayList<>();
        for (String p : heard.trim().split("\\s+")) {
            String n = normalize(p);
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }

    static boolean sim(String a, String b) {
        if (a.equals(b)) return true;
        int la = a.length(), lb = b.length();
        int min = Math.min(la, lb);
        if (min >= 4 && (a.startsWith(b) || b.startsWith(a))) return true;
        if (min < 3) return false;
        int d = lev(a, b, 3);
        if (min >= 7) return d <= 2;
        if (min >= 4) return d <= 1;
        return false;
    }

    static int lev(String a, String b, int cap) {
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > cap) return cap + 1;
        int[] prev = new int[lb + 1], cur = new int[lb + 1];
        for (int j = 0; j <= lb; j++) prev[j] = j;
        for (int i = 1; i <= la; i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= lb; j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
                rowMin = Math.min(rowMin, cur[j]);
            }
            if (rowMin > cap) return cap + 1;
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[lb];
    }

    /** score of the heard words ending exactly at script word p */
    private int score(List<String> h, int p) {
        int i = h.size() - 1, q = p, sc = 0, miss = 0;
        while (i >= 0 && q >= 0 && miss <= 2) {
            String hw = h.get(i), sw = words.get(q).norm;
            if (sim(hw, sw)) { sc++; i--; q--; }
            else if (i > 0 && sim(h.get(i - 1), sw)) { i--; miss++; }
            else if (q > 0 && sim(hw, words.get(q - 1).norm)) { q--; miss++; }
            else { i--; q--; miss++; }
        }
        return sc;
    }

    /**
     * Feed the latest recognised text. Returns true if the reading position moved.
     */
    public boolean onHeard(String heard) {
        if (words.isEmpty()) return false;
        List<String> all = tokens(heard);
        if (all.isEmpty()) return false;
        List<String> h = all.size() > 7 ? all.subList(all.size() - 7, all.size()) : all;
        String last = h.get(h.size() - 1);
        int n = words.size();
        int lo = Math.max(0, cur - 20), hi = Math.min(n - 1, cur + 35);
        int bestP = -1, bestS = 0, bestD = Integer.MAX_VALUE;
        for (int p = lo; p <= hi; p++) {
            if (!sim(last, words.get(p).norm)) continue;
            int s = score(h, p);
            int d = Math.abs(p - cur);
            if (p < cur - 1) d += 10; // prefer going forward
            if (s > bestS || (s == bestS && d < bestD)) { bestS = s; bestP = p; bestD = d; }
        }
        if (bestP < 0) return false;
        boolean ok;
        if (bestP >= cur - 1) {
            // forward: two words in a row, or one clear word just ahead
            ok = bestS >= 2 || (bestS >= 1 && bestP <= cur + 3 && last.length() >= 3) || (h.size() == 1 && bestP <= cur + 1);
        } else {
            // going back (speaker repeated a line): needs strong proof
            ok = bestS >= 3;
        }
        if (!ok) return false;
        int next = Math.min(n, bestP + 1);
        if (next == cur) return false;
        cur = next;
        return true;
    }

    /** word index whose text contains/follows char offset */
    public int wordAtOffset(int off) {
        for (int i = 0; i < words.size(); i++) if (words.get(i).end > off) return i;
        return Math.max(0, words.size() - 1);
    }
}
