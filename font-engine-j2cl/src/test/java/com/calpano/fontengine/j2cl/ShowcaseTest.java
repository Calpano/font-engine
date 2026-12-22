package com.calpano.fontengine.j2cl;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.google.common.truth.Truth.assertThat;

/** Writes the JVM's output, which {@code showcase.test.js} compares with the JavaScript's. */
class ShowcaseTest {

    @ParameterizedTest
    @ValueSource(strings = {"variable.ttf", "variable.woff", "variable.woff2", "postscript.otf", "postscript-variable.otf", "emoji.ttf", "paints.ttf",
            "emoji-sbix.ttf", "emoji-cbdt.ttf", "emoji-svg.ttf",
            "arabic.ttf", "hebrew.ttf", "devanagari.ttf", "malayalam.ttf", "khmer.ttf", "myanmar.ttf", "thai.ttf", "balinese.ttf", "hangul.ttf", "japanese.ttf",
            "apple.ttf", "apple-old.ttf"})
    void writesTheJvmOutput(String name) throws IOException {
        byte[] file = Files.readAllBytes(Path.of("../font-engine/src/test/resources/fonts", name));
        String output = Showcase.render(new String(file, StandardCharsets.ISO_8859_1), null);
        assertThat(output.length()).isGreaterThan(1000);
        Files.writeString(Path.of("target", name + "-jvm.txt"), output);
    }
}
