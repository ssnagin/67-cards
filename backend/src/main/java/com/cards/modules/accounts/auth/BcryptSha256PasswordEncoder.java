package com.cards.modules.accounts.auth;

import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.CharacterCodingException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * Passlib bcrypt_sha256 v2 uses the bcrypt salt for HMAC-SHA256 preprocessing.
 * The fixed-length result lets bcrypt process the entire password.
 */
public class BcryptSha256PasswordEncoder implements PasswordEncoder {
    private static final String FORMAT_PREFIX = "$bcrypt-sha256$v=2,t=2b,r=";
    private static final String BCRYPT_VERSION = "$2b";
    private static final int BCRYPT_HEADER_LENGTH = "$2b$00$".length();
    private static final int ROUNDS = 10;
    private static final Pattern HASH = Pattern.compile(
        Pattern.quote(FORMAT_PREFIX) + "([4-9]|[12][0-9]|3[01])\\$([./A-Za-z0-9]{22})\\$([./A-Za-z0-9]{31})");

    private final BCryptPasswordEncoder legacy = new BCryptPasswordEncoder();

    @Override
    public String encode(CharSequence rawPassword) {
        if (rawPassword == null) return null;
        String bcryptSalt = BCrypt.gensalt(BCRYPT_VERSION, ROUNDS);
        String salt = bcryptSalt.substring(BCRYPT_HEADER_LENGTH);
        String bcryptHash = BCrypt.hashpw(prehash(rawPassword, salt), bcryptSalt);
        return FORMAT_PREFIX + ROUNDS + "$" + salt + "$" + bcryptHash.substring(bcryptSalt.length());
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || rawPassword.length() == 0 || encodedPassword == null || encodedPassword.isEmpty()) return false;
        if (!encodedPassword.startsWith(FORMAT_PREFIX)) {
            // Legacy bcrypt verification may make an immutable copy inside Spring Security.
            return legacy.matches(rawPassword, encodedPassword);
        }

        var hash = HASH.matcher(encodedPassword);
        if (!hash.matches()) {
            return false;
        }

        String rounds = hash.group(1);
        if (rounds.length() == 1) {
            rounds = "0" + rounds;
        }
        String salt = hash.group(2);
        String bcryptHash = BCRYPT_VERSION + "$" + rounds + "$" + salt + hash.group(3);
        return BCrypt.checkpw(prehash(rawPassword, salt), bcryptHash);
    }

    private static String prehash(CharSequence password, String salt) {
        ByteBuffer encoded = null;
        byte[] digest = null;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(salt.getBytes(StandardCharsets.US_ASCII), "HmacSHA256"));
            // Encode directly from the mutable input and wipe the temporary UTF-8 bytes.
            encoded = StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
                .encode(CharBuffer.wrap(password));
            mac.update(encoded);
            digest = mac.doFinal();
            return Base64.getEncoder().encodeToString(digest);
        } catch (GeneralSecurityException | CharacterCodingException exception) {
            throw new IllegalStateException("Could not initialize HmacSHA256 for bcrypt", exception);
        } finally {
            if (encoded != null) { encoded.clear(); while (encoded.hasRemaining()) encoded.put((byte) 0); }
            if (digest != null) Arrays.fill(digest, (byte) 0);
        }
    }
}
