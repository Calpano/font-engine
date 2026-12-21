package com.calpano.fontengine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes smaller fonts, for {@code tools/conformance/subset.py}. Each line of the job file is an output file, a font, a file
 * with the text, and features separated by commas, or {@code *} for all; separated by tabs.
 */
final class SubsetFiles {

    private SubsetFiles() {
    }

    public static void main(String[] args) throws IOException {
        Files.readAllLines(Path.of(args[0])).parallelStream().forEach(job -> {
            String[] fields = job.split("\t", -1);
            try {
                Subsetter subsetter = Font.parse(Files.readAllBytes(Path.of(fields[1]))).subsetter()
                        .withText(Files.readString(Path.of(fields[2])));
                for (String tag : fields[3].split(",")) {
                    subsetter = tag.equals("*") ? subsetter.withAllFeatures() : tag.isEmpty() ? subsetter : subsetter.withFeature(tag);
                }
                Files.write(Path.of(fields[0]), subsetter.toBytes());
            } catch (IOException | RuntimeException e) {
                System.out.println("ERROR " + fields[1] + " " + e + " at " + e.getStackTrace()[0]);
            }
        });
    }
}
