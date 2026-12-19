package io.daobab.result.predicate;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LIKE matched by the pieces of its pattern gives what the regular expression it was matched by gave.
 */
class TestMatchLike {

    /** The former matching: the pattern as a regular expression. */
    private static boolean byRegex(String like, String text) {
        StringBuilder regex = new StringBuilder();
        for (char c : like.toCharArray()) {
            if ("[](){}.*+?$^|#\\".indexOf(c) != -1) regex.append('\\');
            regex.append(c);
        }
        Pattern pattern = Pattern.compile(regex.toString().replace("_", ".").replace("%", ".*?"), Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        return pattern.matcher(text).matches();
    }

    @Test
    void theUsualPatterns() {
        assertTrue(new MatchLike("%love%").test("ACADEMY LOVE STORY"));
        assertTrue(new MatchLike("ACA%").test("academy dinosaur"));
        assertTrue(new MatchLike("%saur").test("ACADEMY DINOSAUR"));
        assertTrue(new MatchLike("a%d%r").test("ACADEMY DINOSAUR"));
        assertTrue(new MatchLike("%").test(""));
        assertTrue(new MatchLike("abc").test("ABC"));
        assertFalse(new MatchLike("abc").test("ABCD"));
        assertFalse(new MatchLike("ab%ba").test("aba"));
        assertTrue(new MatchLike("ab%ba").test("abba"));
        assertTrue(new MatchLike("%a\nb%").test("x A\nB y"));
        //not a letter of US-ASCII: as it is
        assertFalse(new MatchLike("%ą%").test("Ą"));
        assertTrue(new MatchLike("%Ą%").test("ŻĄ"));
        assertTrue(new MatchLike("A_C").test("abc"));
        assertTrue(new MatchLike("%.*%").test("a.*b"));
        assertFalse(new MatchLike("%.*%").test("ab"));
        assertFalse(new MatchLike(null).test("a"));
        assertFalse(new MatchLike("%").test(null));
        assertTrue(new MatchLike("%1%").test(10));
    }

    @Test
    void randomPatternsMatchAsTheRegularExpressionDid() {
        Random random = new Random(7);
        String patternChars = "aAbB%%.\nż";
        String textChars = "aAbB.\nżŻ";
        for (int round = 0; round < 200_000; round++) {
            String like = randomText(random, patternChars, 6);
            String text = randomText(random, textChars, 8);
            assertEquals(byRegex(like, text), new MatchLike(like).test(text), () -> "'" + like + "' on '" + text + "'");
        }
    }

    private static String randomText(Random random, String chars, int maxLength) {
        StringBuilder text = new StringBuilder();
        int length = random.nextInt(maxLength + 1);
        for (int i = 0; i < length; i++) {
            text.append(chars.charAt(random.nextInt(chars.length())));
        }
        return text.toString();
    }
}
