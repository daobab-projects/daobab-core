package io.daobab.result.predicate;

import java.util.regex.Pattern;

/**
 * {@code LIKE} on the in-memory buffers: {@code %} matches any characters (none too, line breaks too), {@code _} one
 * character; the letters of US-ASCII compare case-insensitively, the other characters as they are. A null value - or
 * a null pattern - does not match.
 * <p>
 * A pattern of text and {@code %} only - {@code 'abc'}, {@code 'abc%'}, {@code '%abc'}, {@code '%abc%'},
 * {@code 'a%b%c'} - is matched by finding its pieces in the text, in order; only a pattern with {@code _} is matched
 * by a regular expression. Every pattern used to be a regular expression ({@code %} as {@code .*?}), a few times
 * slower than the pieces.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchLike implements WherePredicate<Object> {

    private final Object valueToCompare;
    /** The pieces between the {@code %}s, the letters in lower case; {@code null} for a pattern with {@code _}. */
    private final char[][] pieces;
    private final Pattern pattern;

    public MatchLike(Object valueToCompare) {
        this.valueToCompare = valueToCompare;
        if (valueToCompare == null) {
            pieces = null;
            pattern = null;
        } else if (valueToCompare.toString().indexOf('_') >= 0) {
            pieces = null;
            String regex = quotemeta(valueToCompare.toString()).replace("_", ".").replace("%", ".*?");
            pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        } else {
            String[] split = valueToCompare.toString().split("%", -1);
            pieces = new char[split.length][];
            for (int i = 0; i < split.length; i++) {
                pieces[i] = lowerCase(split[i]);
            }
            pattern = null;
        }
    }

    public boolean test(Object valueFromEntityField) {
        if (valueToCompare == null || valueFromEntityField == null) return false;
        String text = valueFromEntityField.toString();
        return pieces == null ? pattern.matcher(text).matches() : matchesPieces(text);
    }

    /**
     * Whether the text is the pieces with anything between them: the first piece at its start, the last one at its
     * end, each one in between at its first place after the piece before (a later place leaves the rest no more
     * room).
     */
    private boolean matchesPieces(String text) {
        char[] first = pieces[0];
        if (pieces.length == 1) {
            return text.length() == first.length && regionMatches(text, 0, first);
        }
        char[] last = pieces[pieces.length - 1];
        int end = text.length() - last.length;
        if (end < first.length || !regionMatches(text, 0, first) || !regionMatches(text, end, last)) {
            return false;
        }
        int from = first.length;
        for (int i = 1; i < pieces.length - 1; i++) {
            char[] piece = pieces[i];
            int at = indexOf(text, piece, from, end);
            if (at < 0) {
                return false;
            }
            from = at + piece.length;
        }
        return true;
    }

    /** The first place from {@code from} where the piece is in the text and ends by {@code end}, or -1. */
    private static int indexOf(String text, char[] piece, int from, int end) {
        for (int at = from; at + piece.length <= end; at++) {
            if (regionMatches(text, at, piece)) {
                return at;
            }
        }
        return -1;
    }

    private static boolean regionMatches(String text, int offset, char[] piece) {
        for (int i = 0; i < piece.length; i++) {
            if (lowerCase(text.charAt(offset + i)) != piece[i]) {
                return false;
            }
        }
        return true;
    }

    private static char[] lowerCase(String text) {
        char[] chars = text.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            chars[i] = lowerCase(chars[i]);
        }
        return chars;
    }

    /** The lower case of a US-ASCII letter, any other character as it is - as Pattern.CASE_INSENSITIVE has it. */
    private static char lowerCase(char c) {
        return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
    }

    private String quotemeta(String s) {
        int len = s.length();
        if (len == 0) {
            return "";
        }

        StringBuilder sb = new StringBuilder(len * 2);
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if ("[](){}.*+?$^|#\\".indexOf(c) != -1) {
                sb.append("\\");
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
