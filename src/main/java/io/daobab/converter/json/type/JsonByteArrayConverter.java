package io.daobab.converter.json.type;

import io.daobab.converter.json.JsonConverter;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

/**
 * JSON converter for a {@code byte[]}: written as a quoted Base64 string (RFC 4648) and decoded back on read.
 * Base64 is used because its alphabet ({@code A-Za-z0-9+/=}) contains no characters that need JSON escaping, so
 * the output is always valid JSON and round-trips through the entity/plate reader unchanged.
 * <p>
 * Before 1.8.3 a {@code byte[]} was written in the BAIS form (ASCII runs kept verbatim, binary runs base-64 encoded
 * after a {@code \b} marker), so JSON stored or sent by an earlier release is still read: a value carrying the
 * {@code \b} marker, or one that is not valid Base64, is decoded as BAIS. An ASCII-only BAIS value that happens to
 * be valid Base64 as well cannot be told apart and is read as Base64.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings("java:S1133")
public class JsonByteArrayConverter extends JsonConverter<byte[]> {

    // Encodes a byte array to a string with BAIS encoding, which
    // preserves runs of ASCII characters unchanged.
    //
    // For simplicity, this method's base-64 encoding always encodes groups of
    // three bytes if possible (as four characters). This decision may
    // unfortunately cut off the beginning of some ASCII runs.
    /**
     * @deprecated the BAIS text form of Daobab before 1.8.3, written unquoted and so not valid JSON; a {@code byte[]}
     * is written as quoted Base64 now. Kept so code compiled against an earlier release still links.
     */
    @Deprecated(since = "1.8.3", forRemoval = true)
    public static String convert(byte[] bytes) {
        return convert(bytes, true);
    }

    /**
     * @deprecated see {@link #convert(byte[])}
     */
    @Deprecated(since = "1.8.3", forRemoval = true)
    public static String convert(byte[] bytes, boolean allowControlChars) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int b;
        while (i < bytes.length) {
            b = get(bytes, i++);
            if (isAscii(b, allowControlChars))
                sb.append((char) b);
            else {
                sb.append('\b');
                // Do binary encoding in groups of 3 bytes
                for (; ; b = get(bytes, i++)) {
                    int accum = b;
                    if (i < bytes.length) {
                        b = get(bytes, i++);
                        accum = (accum << 8) | b;
                        if (i < bytes.length) {
                            b = get(bytes, i++);
                            accum = (accum << 8) | b;
                            sb.append(encodeBase64Digit(accum >> 18));
                            sb.append(encodeBase64Digit(accum >> 12));
                            sb.append(encodeBase64Digit(accum >> 6));
                            sb.append(encodeBase64Digit(accum));
                            if (i >= bytes.length)
                                break;
                        } else {
                            sb.append(encodeBase64Digit(accum >> 10));
                            sb.append(encodeBase64Digit(accum >> 4));
                            sb.append(encodeBase64Digit(accum << 2));
                            break;
                        }
                    } else {
                        sb.append(encodeBase64Digit(accum >> 2));
                        sb.append(encodeBase64Digit(accum << 4));
                        break;
                    }
                    if (isAscii(get(bytes, i), allowControlChars) &&
                            (i + 1 >= bytes.length || isAscii(get(bytes, i), allowControlChars)) &&
                            (i + 2 >= bytes.length || isAscii(get(bytes, i), allowControlChars))) {
                        sb.append('!'); // return to ASCII mode
                        break;
                    }
                }
            }
        }
        return sb.toString();
    }

    /**
     * Decodes a BAIS string - the form Daobab wrote a {@code byte[]} in before 1.8.3 - back to a byte array. Still
     * used to read such JSON (see {@link #fromJson(String)}).
     *
     * @deprecated a {@code byte[]} is written as quoted Base64 now
     */
    @Deprecated(since = "1.8.3", forRemoval = true)
    public static byte[] convert(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < b.length - 1; ++i) {
            if (b[i] == '\b') {
                int iOut = i++;

                for (; ; ) {
                    int cur;
                    if (i >= b.length || ((cur = get(b, i)) < 63 || cur > 126))
                        throw new RuntimeException("String cannot be interpreted as a BAIS array");
                    int digit = (cur - 64) & 63;
                    int zeros = 16 - 6; // number of 0 bits on right side of accum
                    int accum = digit << zeros;

                    while (++i < b.length) {
                        if ((cur = get(b, i)) < 63 || cur > 126)
                            break;
                        digit = (cur - 64) & 63;
                        zeros -= 6;
                        accum |= digit << zeros;
                        if (zeros <= 8) {
                            b[iOut++] = (byte) (accum >> 8);
                            accum <<= 8;
                            zeros += 8;
                        }
                    }

                    if ((accum & 0xFF00) != 0 || (i < b.length && b[i] != '!'))
                        throw new RuntimeException("String cannot be interpreted as BAIS array");
                    i++;

                    // Start taking bytes verbatim
                    while (i < b.length && b[i] != '\b')
                        b[iOut++] = b[i++];
                    if (i >= b.length)
                        return Arrays.copyOfRange(b, 0, iOut);
                    i++;
                }
            }
        }
        return b;
    }

    static int get(byte[] bytes, int i) {
        return ((int) bytes[i]) & 0xFF;
    }

    public static int decodeBase64Digit(char digit) {
        return digit >= 63 && digit <= 126 ? (digit - 64) & 63 : -1;
    }

    public static char encodeBase64Digit(int digit) {
        return (char) ((digit + 1 & 63) + 63);
    }

    static boolean isAscii(int b, boolean allowControlChars) {
        return b < 127 && (b >= 32 || (allowControlChars && b != '\b'));
    }

    @Override
    public void toJson(StringBuilder sb, byte[] obj) {
        sb.append(QUOTE).append(Base64.getEncoder().encodeToString(obj)).append(QUOTE);
    }

    @Override
    @SuppressWarnings("removal")
    public byte[] fromJson(String json) {
        if (json.indexOf('\b') >= 0) {
            return convert(json);
        }
        try {
            return Base64.getDecoder().decode(json);
        } catch (IllegalArgumentException notBase64) {
            //written by a release before 1.8.3
            return convert(json);
        }
    }
}
