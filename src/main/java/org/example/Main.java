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

    /** Instances {n, d} run when no argument is given: G(n, d), degree of each vertex ≤ d. */
    private static final int[][] DEFAULT_INSTANCES = {
            {7, 3},   // warm-up (JIT + CP Optimizer start-up; ignore this row)
            {7, 2}, {7, 3}, {7, 4},
            {8, 2}, {8, 3},
            {10, 2},
            // heavy for Nei, not run: {7, 6}, {8, 4}, {10, 3} (Adj 6.5 s, Nei 98 s), {10, 4}
    };

    /**
     * true = connected graphs only: OptRevLexAdj (upper off-diagonal) and OptRevLexNeiDir
     * (largest neighbor above i); false = all graphs.
     */
    private static final boolean CONNECTIVITY = false;

    /** true = print every graph found (slower, and included in the time). */
    private static final boolean PRINT_SOLUTIONS = false;

    /** A model of {@link CpModels}: solves one degree sequence, printing under title if not null. */
    private interface Model {
        Result run(int[] deg, String title) throws IloException;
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
                    new Column("OptRevLexAdjCon",    (d, t) -> CpModels.optRevLexAdj(d, true, t)),
                    new Column("OptRevLexNeiDirCon", (d, t) -> CpModels.optRevLexNeiDir(d, true, t)));
        }
        return List.of(
                // new Column("OptLexAdj",       CpModels::optLexAdj),
                new Column("OptRevLexAdj",    (d, t) -> CpModels.optRevLexAdj(d, false, t)),
                new Column("OptRevLexNeiDir", (d, t) -> CpModels.optRevLexNeiDir(d, false, t)));
    }

    private static final List<Column> COLUMNS = columns();

    private static final int W_COL = 20;   // width of a result column

    // =========================================================================
    //  RUN
    // =========================================================================

    public static void main(String[] args) throws IloException {
        int[][] instances = args.length == 0 ? DEFAULT_INSTANCES : parse(args);
        int wName = Math.max(10, 2 + Arrays.stream(instances).mapToInt(nd -> name(nd).length()).max().orElse(0));

        System.out.println("Connectivity: " + (CONNECTIVITY ? "ON" : "OFF")
                + "   |   cell = solutions (time), then peak memory");
        printRow(wName, "G(n,d)", COLUMNS.stream().map(Column::name).toList());
        printRule(wName, '=');

        for (int[] nd : instances) {
            String name = name(nd);
            String error = check(nd);
            if (error != null) {
                System.out.println(" " + name + " skipped: " + error);
                continue;
            }
            int[] deg = bounded(nd[0], nd[1]);
            List<Result> results = new ArrayList<>();
            for (Column c : COLUMNS) {
                results.add(c.model().run(deg, PRINT_SOLUTIONS ? name + " " + c.name() : null));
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

    /** The bound d for each of the n vertices: the Adj model posts row sum ≤ deg[i]. */
    private static int[] bounded(int n, int d) {
        int[] deg = new int[n];
        Arrays.fill(deg, d);
        return deg;
    }

    /** Each argument "n,d" is one instance. */
    private static int[][] parse(String[] args) {
        return Arrays.stream(args)
                .map(a -> Arrays.stream(a.split(",")).map(String::trim).mapToInt(Integer::parseInt).toArray())
                .toArray(int[][]::new);
    }

    /** "G8_d3". */
    private static String name(int[] nd) {
        return nd.length == 2 ? "G" + nd[0] + "_d" + nd[1] : Arrays.toString(nd);
    }

    /** Returns why the instance cannot be run, or null if it can. */
    private static String check(int[] nd) {
        if (nd.length != 2) return "an instance is n,d";
        if (nd[0] < 2) return "n must be at least 2";
        if (nd[1] < 0 || nd[1] >= nd[0]) return "d must be in [0, n-1]";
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
