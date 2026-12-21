package com.calpano.fontengine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs Unicode's own test of the bidirectional algorithm: the argument is its file {@code BidiCharacterTest.txt}. */
final class BidiFile {

    private BidiFile() {
    }

    public static void main(String[] args) throws IOException {
        int count = 0;
        int wrong = 0;
        for (String line : Files.readAllLines(Path.of(args[0]))) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            count++;
            String problem = check(line);
            if (problem != null && wrong++ < 10) {
                System.out.println(line + " -> " + problem);
            }
        }
        System.out.println(count + " tests, " + wrong + " wrong");
        System.exit(wrong == 0 ? 0 : 1);
    }

    /** What is wrong, or null. Fields: characters, direction (2 is by the text), level of the whole, levels, order. */
    static String check(String line) {
        String[] fields = line.split(";");
        String[] codes = fields[0].split(" ");
        int[] characters = new int[codes.length];
        for (int i = 0; i < codes.length; i++) {
            characters[i] = Integer.parseInt(codes[i], 16);
        }
        int base = Integer.parseInt(fields[1]);
        int[] levels = Bidi.levels(characters, base == 2 ? -1 : base);
        String[] wanted = fields[3].split(" ");
        List<int[]> pieces = new ArrayList<>();
        for (int i = 0; i < levels.length; i++) {
            if (!wanted[i].equals("x")) {
                if (levels[i] != Integer.parseInt(wanted[i])) {
                    return "level " + levels[i] + " at " + i;
                }
                pieces.add(new int[]{levels[i], i});
            }
        }
        List<String> order = new ArrayList<>();
        for (int[] piece : Bidi.ordered(pieces)) {
            order.add("" + piece[1]);
        }
        String all = String.join(" ", order);
        return all.equals(fields.length > 4 ? fields[4] : "") ? null : "order " + all;
    }
}
