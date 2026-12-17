package com.cards.modules.accounts.auth;

import org.junit.jupiter.api.Test;
import java.nio.CharBuffer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class BcryptSha256PasswordEncoderTest {
    private final BcryptSha256PasswordEncoder encoder = new BcryptSha256PasswordEncoder();

    @Test
    void verifiesPasslibV2ReferenceHash() {
        // Published Passlib example for the password "password".
        String hash = "$bcrypt-sha256$v=2,t=2b,r=12$n79VH.0Q2TMWmt3Oqt9uku$Kq4Noyk3094Y2QlB8NdRT8SvGiI4ft2";

        assertThat(encoder.matches("password", hash)).isTrue();
        assertThat(encoder.matches("wrong", hash)).isFalse();
        assertThat(encoder.matches(CharBuffer.wrap("password".toCharArray()), hash)).isTrue();
    }

    @Test
    void acceptsMutableUnicodeInputAndLegacyBcryptHashes() {
        char[] input = "Пароль123🔐".toCharArray();
        String hash = encoder.encode(CharBuffer.wrap(input));
        assertThat(encoder.matches(CharBuffer.wrap(input), hash)).isTrue();
        String oldHash = new BCryptPasswordEncoder().encode("old-password");
        assertThat(encoder.matches(CharBuffer.wrap("old-password".toCharArray()), oldHash)).isTrue();
    }

    @Test
    void currentFormatDoesNotConvertRawInputToString() {
        CharSequence secret = new CharSequence() {
            private final char[] chars = "secret123".toCharArray();
            public int length() { return chars.length; }
            public char charAt(int index) { return chars[index]; }
            public CharSequence subSequence(int start, int end) { return CharBuffer.wrap(chars, start, end - start); }
            @Override public String toString() { throw new AssertionError("Raw password converted to String"); }
        };
        String hash = encoder.encode(secret);
        assertThat(encoder.matches(secret, hash)).isTrue();
    }
}
