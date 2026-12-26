package com.calpano.fontengine.check;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Also writes the reports of the JVM, which {@code check.test.js} compares with those in JavaScript. */
class LanguageCheckTest {

    /** The same as in {@code check.test.js}. */
    private static final String LANGUAGES = "de\tAaÄäß ẞ€\nel\tΑαΩώ\nbg\tЖжЪъ№\nxx\t😀a";
    private static final String OPTIONAL = "ẞ№";

    private static String font(String name) throws IOException {
        return new String(Files.readAllBytes(Path.of("../font-engine/src/test/resources/fonts", name)), StandardCharsets.ISO_8859_1);
    }

    private static String dictionary() throws IOException {
        return new String(Files.readAllBytes(
                Path.of("../font-engine-woff2/src/main/resources/com/calpano/fontengine/woff2/brotli-dictionary.bin")), StandardCharsets.ISO_8859_1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"variable.ttf", "variable.woff", "variable.woff2", "postscript.otf", "postscript-variable.otf", "emoji.ttf",
            "emoji-sbix.ttf", "arabic.ttf"})
    void writesTheJvmOutput(String name) throws IOException {
        String report = LanguageCheck.of(LANGUAGES, OPTIONAL).report(font(name), dictionary());
        assertThat(report).contains("\"code\":\"xx\"");
        Files.writeString(Path.of("target", name + "-check-jvm.txt"), report);
    }

    @Test
    void lettersThatAreThereAreNotMissing() throws IOException {
        String report = LanguageCheck.of("en\tef", "").report(font("postscript.otf"), null);
        assertThat(report).contains("\"passes\":true,\"complete\":true,\"required\":2,\"lacking\":0,\"coverage\":100,\"empty\":\"\"");
    }

    @Test
    void optionalCharactersDoNotFail() throws IOException {
        String report = LanguageCheck.of("en\tef\uE123", "\uE123").report(font("postscript.otf"), null);
        assertThat(report).contains("\"passes\":true,\"complete\":false,\"required\":3,\"lacking\":1,\"coverage\":66.67");
        assertThat(report).contains("{\"code\":\"en\",\"missing\":\"\",\"optional\":\"\uE123\"}");
    }

    @Test
    void othersFailTheirLanguageOnly() throws IOException {
        String report = LanguageCheck.of("en\tef\nyy\te\uE123", "").report(font("postscript.otf"), null);
        assertThat(report).contains("\"passes\":false,\"complete\":false");
        assertThat(report).contains("{\"code\":\"en\",\"missing\":\"\",\"optional\":\"\"},{\"code\":\"yy\",\"missing\":\"\uE123\",\"optional\":\"\"}");
    }

    @Test
    void refusesWhatIsNoFont() throws IOException {
        LanguageCheck check = LanguageCheck.of("en\tef", "");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> check.report("nonsense", null));
        assertThat(LanguageCheck.message(e)).contains("no TTF, OTF or WOFF");
        String woff2 = font("variable.woff2");
        assertThat(LanguageCheck.needsDictionary(woff2)).isTrue();
        assertThrows(IllegalArgumentException.class, () -> check.report(woff2, null));
        assertThrows(IllegalArgumentException.class, () -> LanguageCheck.of("en", ""));
    }
}
