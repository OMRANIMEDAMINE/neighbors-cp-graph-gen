package org.example;

import ilog.concert.IloException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Benchmark driver for bounded-degree graphs G(n, d): all graphs on n vertices in which every
 * vertex has degree at most d (every adjacency row sums to at most d). For each instance it
 * runs every model of {@link CpModels} listed in {@link #columns()} and prints one table row
 * (solutions, time, peak memory per model).
 *
 * <p>Usage: {@code Main [n,d ...]}, one instance per argument, e.g. {@code Main 8,3 10,4}.
 * Without arguments the {@link #DEFAULT_INSTANCES} are run.
 */
public class Main {

    // =========================================================================
    //  CONFIGURATION
    // =========================================================================

    /** One instance: G(n, d), the graphs on n vertices with every degree at most d. */
    private record Instance(int n, int d) {
        String name() { return "G" + n + "_d" + d; }
    }

    /** Instances run when no argument is given. */
    private static final Instance[] DEFAULT_INSTANCES = {
            new Instance(14, 2),new Instance(5, 3),
           //  new Instance(7, 2),  new Instance(7, 4),
            new Instance(8, 2), new Instance(8, 3), new Instance(8, 4), new Instance(8, 5),
            new Instance(10, 2),new Instance(10, 3),new Instance(10, 4),
            new Instance(12, 2),new Instance(12, 3),new Instance(12, 4),
            new Instance(14, 2),new Instance(14, 3),new Instance(14, 4)
            // heavy for Nei, not run: G7_d6, G8_d4, G10_d3 (Adj 6.5 s, Nei 98 s), G10_d4
    };

    /**
     * true = connected graphs only: OptRevLexAdj (upper off-diagonal) and OptRevLexNeiDir
     * (largest neighbor above i); false = all graphs.
     */
    private static final boolean CONNECTIVITY = true;

    /** true = print every graph found (slower, and included in the time). */
    private static final boolean PRINT_SOLUTIONS = false;

    /** A model of {@link CpModels}: solves G(n, d), printing under title if not null. */
    private interface Model {
        Result run(int n, int d, String title) throws IloException;
    }

    /** One table column: its header and the model it runs. */
    private record Column(String name, Model model) {}

    /**
     * The table columns. With CONNECTIVITY on, OptLexAdj is not run: the Adj connectivity
     * constraint is only valid with OptRevLex.
     */
    private static List<Column> columns() {
        if (CONNECTIVITY) {
            return List.of(
                    new Column("OptRevLexAdjCon",    (n, d, t) -> CpModels.optRevLexAdj(n, d, true, t)),
                    new Column("OptRevLexNeiDirCon", (n, d, t) -> CpModels.optRevLexNeiDir(n, d, true, t)),
                    new Column("NeiDirOptCon",       (n, d, t) -> CpModels.optRevLexNeiDirOpt(n, d, true, t)),
                    new Column("NeiDirOptAllCon",    (n, d, t) -> CpModels.optRevLexNeiDirOptAll(n, d, true, t)));
        }
        return List.of(
                // new Column("OptLexAdj",       CpModels::optLexAdj),
                new Column("OptRevLexAdj",    (n, d, t) -> CpModels.optRevLexAdj(n, d, false, t)),
                new Column("OptRevLexNeiDir", (n, d, t) -> CpModels.optRevLexNeiDir(n, d, false, t)),
                new Column("NeiDirOpt",       (n, d, t) -> CpModels.optRevLexNeiDirOpt(n, d, false, t)),
                new Column("NeiDirOptAll",    (n, d, t) -> CpModels.optRevLexNeiDirOptAll(n, d, false, t)));
    }

    private static final List<Column> COLUMNS = columns();

    private static final int W_COL = 20;   // width of a result column

    // =========================================================================
    //  RUN
    // =========================================================================

    public static void main(String[] args) throws IloException {
        Instance[] instances = args.length == 0 ? DEFAULT_INSTANCES : parse(args);
        int wName = Math.max(10, 2 + Arrays.stream(instances).mapToInt(g -> g.name().length()).max().orElse(0));

        System.out.println("Connectivity: " + (CONNECTIVITY ? "ON" : "OFF")
                + "   |   cell = solutions (time), then peak memory");
        printRow(wName, "G(n,d)", COLUMNS.stream().map(Column::name).toList());
        printRule(wName, '=');

        for (Instance g : instances) {
            String name = g.name();
            String error = check(g);
            if (error != null) {
                System.out.println(" " + name + " skipped: " + error);
                continue;
            }
            List<Result> results = new ArrayList<>();
            for (Column c : COLUMNS) {
                results.add(c.model().run(g.n(), g.d(), PRINT_SOLUTIONS ? name + " " + c.name() : null));
            }
            printRow(wName, name, results.stream()
                    .map(r -> String.format("%,d (%.2fs)", r.count(), r.timeMs() / 1000.0)).toList());
            printRow(wName, "  memory", results.stream().map(r -> memory(r.peakMemory())).toList());
            printRule(wName, '-');
        }
    }

    // =========================================================================
    //  INSTANCES
    // =========================================================================

    /** Each argument "n,d" is one instance. */
    private static Instance[] parse(String[] args) {
        return Arrays.stream(args).map(a -> {
            String[] p = a.split(",");
            if (p.length != 2) throw new IllegalArgumentException("an instance is n,d: " + a);
            return new Instance(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()));
        }).toArray(Instance[]::new);
    }

    /** Returns why the instance cannot be run, or null if it can. */
    private static String check(Instance g) {
        if (g.n() < 2) return "n must be at least 2";
        if (g.d() < 1 || g.d() >= g.n()) return "d must be in [1, n-1]";
        return null;
    }

    // =========================================================================
    //  TABLE
    // =========================================================================

    private static void printRow(int wName, String name, List<String> cells) {
        StringBuilder sb = new StringBuilder("|").append(pad(" " + name, wName)).append('|');
        for (String c : cells) sb.append(center(c, W_COL)).append('|');
        System.out.println(sb);
    }

    private static void printRule(int wName, char ch) {
        String c = String.valueOf(ch);
        System.out.println("+" + c.repeat(wName) + ("+" + c.repeat(W_COL)).repeat(COLUMNS.size()) + "+");
    }

    /** Bytes as KB / MB / GB. */
    private static String memory(long bytes) {
        if (bytes >= 1L << 30) return String.format("%.2f GB", bytes / (double) (1L << 30));
        if (bytes >= 1L << 20) return String.format("%.1f MB", bytes / (double) (1L << 20));
        return String.format("%.1f KB", bytes / 1024.0);
    }

    private static String pad(String s, int width) {
        return s.length() >= width ? s.substring(0, width) : s + " ".repeat(width - s.length());
    }

    private static String center(String s, int width) {
        if (s.length() >= width) return s.substring(0, width);
        int left = (width - s.length()) / 2;
        return " ".repeat(left) + s + " ".repeat(width - s.length() - left);
    }
}
