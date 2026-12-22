package com.calpano.fontengine.j2cl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Writes what the demo page gets on the JVM, which {@code showcase.test.js} compares with the JavaScript's. */
class DemoTest {

    /** All that the page asks of a font, in one text. */
    static String all(Demo demo) {
        int g = demo.glyphOf('g');
        return demo.info() + "\n" + demo.metrics("Hxgé", 48) + "\n" + demo.glyph(g, 120, true) + "\n" + demo.glyph(g, 40, false) + "\n"
                + demo.text("Tofu ffi", 32, "en", "smcp, -liga", false) + "\n" + demo.text("Tofu", 32, "", "", true) + "\n"
                + demo.withAxis("wght", 700).withAxis("wdth", 90).info() + "\n";
    }

    @ParameterizedTest
    @ValueSource(strings = {"variable.ttf", "variable.woff", "variable.woff2", "postscript.otf"})
    void writesTheJvmOutput(String name) throws IOException {
        byte[] file = Files.readAllBytes(Path.of("../font-engine/src/test/resources/fonts", name));
        String output = all(Demo.open(new String(file, StandardCharsets.ISO_8859_1), null));
        assertThat(output).contains("\"family\":\"");
        assertThat(output).contains("<path d=\"M");
        Files.writeString(Path.of("target", name + "-demo-jvm.txt"), output);
    }

    @Test
    void saysWhatTheFontIs() throws IOException {
        byte[] file = Files.readAllBytes(Path.of("../font-engine/src/test/resources/fonts/variable.woff"));
        Demo demo = Demo.open(new String(file, StandardCharsets.ISO_8859_1), null);
        assertThat(demo.info()).startsWith("{\"format\":\"WOFF\",\"copyright\":\"Copyright 2020 The Brygada 1918 Project Authors");
        assertThat(demo.info()).contains("\"capHeight\":670,\"xHeight\":460,");
        assertThat(demo.info()).contains("\"axes\":[{\"tag\":\"wght\",\"min\":400,\"default\":400,\"max\":700,\"value\":400}]");
        assertThat(demo.withAxis("wght", 650.5).info()).contains("\"value\":650.5}");
        assertThat(demo.text("ab", 10, null, null, false)).matches("\\{\"svg\":\"<svg .*</svg>\",\"width\":[0-9.]+,\"glyphs\":\\[\\[\\d+,0,.*\\]\\]}");
        assertThat(Demo.number(1.25)).isEqualTo("1.25");
        assertThat(Demo.number(2.004)).isEqualTo("2");
        assertThat(Demo.number(-12)).isEqualTo("-12");
        assertThat(Demo.scale(240.0 / 2816)).isEqualTo("0.0852273");
        assertThat(Demo.scale(-0.0001234)).isEqualTo("-0.0001234");
        assertThat(Demo.scale(2)).isEqualTo("2");
        assertThat(demo.glyph(demo.glyphOf('A'), 240, true)).contains("matrix(0.24 0 0 -0.24 ");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Demo.open("nonsense", null));
        assertThat(Demo.message(e)).isEqualTo(e.getMessage());
    }
}
