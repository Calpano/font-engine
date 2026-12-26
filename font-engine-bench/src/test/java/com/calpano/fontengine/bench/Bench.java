package com.calpano.fontengine.bench;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Measures the workload in one process, for {@code tools/bench.py}: root folder, seconds to warm up, rounds, seconds of a sample,
 * seed. Writes a line for each sample: name, microseconds for doing it once, checksum. Does the same as {@code bench.js}.
 */
final class Bench {

    private record Case(String name, Workload workload) {
    }

    private Bench() {
    }

    public static void main(String[] args) throws IOException {
        double warm = Double.parseDouble(args[1]);
        int rounds = Integer.parseInt(args[2]);
        double seconds = Double.parseDouble(args[3]);
        List<Case> cases = new ArrayList<>();
        for (String line : Workload.cases().split("\n")) {
            String[] f = line.split("\t");
            cases.add(new Case(f[0], Workload.open(f[0], Files.readString(Path.of(args[0], f[1]), StandardCharsets.ISO_8859_1))));
        }
        for (int i = 0; i < 2; i++) {
            for (Case c : cases) {
                sample(c.workload, warm / 2);
            }
        }
        Random random = new Random(Long.parseLong(args[4]));
        for (int round = 0; round < rounds; round++) {
            Collections.shuffle(cases, random);
            for (Case c : cases) {
                System.out.println(c.name + "\t" + sample(c.workload, seconds) + "\t" + c.workload.run(3));
            }
        }
    }

    /** Runs for so long, in pieces of about 2 ms between looks at the clock. */
    private static double sample(Workload workload, double seconds) {
        long start = System.nanoTime();
        long end = start + (long) (seconds * 1e9);
        long now = start;
        long done = 0;
        int times = 1;
        while (now < end) {
            workload.run(times);
            done += times;
            now = System.nanoTime();
            times = (int) Math.max(1, Math.min(1_000_000, 2e6 * done / (now - start)));
        }
        return (now - start) / 1e3 / done;
    }
}
