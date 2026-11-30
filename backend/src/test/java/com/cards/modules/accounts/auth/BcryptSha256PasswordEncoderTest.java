package com.cards.modules.accounts.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BcryptSha256PasswordEncoderTest {
    private final BcryptSha256PasswordEncoder encoder = new BcryptSha256PasswordEncoder();

    @Test
    void verifiesPasslibV2ReferenceHash() {
        // Published Passlib example for the password "password".
        String hash = "$bcrypt-sha256$v=2,t=2b,r=12$n79VH.0Q2TMWmt3Oqt9uku$Kq4Noyk3094Y2QlB8NdRT8SvGiI4ft2";

        assertThat(encoder.matches("password", hash)).isTrue();
        assertThat(encoder.matches("wrong", hash)).isFalse();
    }
}
