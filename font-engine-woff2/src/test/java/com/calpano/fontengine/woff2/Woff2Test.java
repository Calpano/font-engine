package com.calpano.fontengine.woff2;

import com.calpano.fontengine.Font;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class Woff2Test {

    private static final String FONTS = "../font-engine/src/test/resources/fonts/";

    /** All tables that WOFF2 can transform are, in this file. */
    @Test
    void isTheSameFont() throws IOException {
        AtomicInteger glyphs = new AtomicInteger();
        assertThat(ComparePairs.difference(ComparePairs.read(FONTS + "variable.woff2"),
                ComparePairs.read(FONTS + "variable.ttf"), glyphs)).isNull();
        assertThat(glyphs.get()).isGreaterThan(50);
    }

    @Test
    void refusesWhatIsBroken() throws IOException {
        byte[] good = Files.readAllBytes(Path.of(FONTS + "variable.woff2"));
        assertThrows(IllegalArgumentException.class, () -> Font.parse(good));
        assertThrows(IllegalArgumentException.class, () -> Woff2.parse(new byte[3]));
        Random random = new Random(1);
        for (int i = 0; i < 1500; i++) {
            byte[] bad = i % 3 == 0 ? Arrays.copyOf(good, random.nextInt(good.length)) : good.clone();
            for (int k = 0; k < 3 && bad.length > 0; k++) {
                bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            }
            try {
                Woff2.parse(bad).shape("AV fi").path(10);
            } catch (IllegalArgumentException expected) {
                assertThat(expected).hasMessageThat().isNotEmpty();
            }
        }
    }
}
