package org.example;

import ilog.concert.IloConstraint;
import ilog.concert.IloException;
import ilog.concert.IloIntExpr;
import ilog.concert.IloIntVar;
import ilog.cp.IloCP;

/**
 * CP Optimizer models that enumerate, up to isomorphism, the d-regular graphs R(n, d): the
 * simple undirected graphs on n vertices in which every vertex has exactly d neighbors.
 *
 * <p>Two encodings of a graph:
 * <ul>
 *   <li><b>Adjacency</b>: an n×n 0/1 matrix, {@code M[i][j] = 1} iff i and j are adjacent;
 *       every row sums to d.</li>
 *   <li><b>Neighbors</b>: an n×d matrix; row i holds the d neighbors of vertex i as labels
 *       1..n, strictly increasing ({@code 2 5 7}).</li>
 * </ul>
 *
 * <p>The file has three layers:
 * <ol>
 *   <li><b>Models</b>: one public method per configuration (one table column). Each one
 *       builds a base model, posts its constraints and solves.</li>
 *   <li><b>Base models</b>: the variables of a graph of R(n, d), and the constraints that make
 *       it a simple undirected d-regular graph.</li>
 *   <li><b>Constraints</b>: one method per symmetry-breaking or connectivity constraint.</li>
 * </ol>
 * Every vertex has the same degree d, so any two vertices can swap labels: the symmetry
 * breaking compares every pair of rows i &lt; j.
 */
public class CpModels {

    // =========================================================================
    //  MODELS  (one per table column)
    // =========================================================================

    /** Adjacency matrix + OptRevLex, optionally connected graphs only. */
    public static Result optRevLexAdj(int n, int d, boolean connectivity, String title)
            throws IloException {
        IloCP cp = new IloCP();
        IloIntVar[][] M = buildAdjacencyModel(cp, n, d);
        addOptRevLex(cp, M);
        if (connectivity) addUpperOffDiagonal(cp, M);
        return solve(cp, M, false, title);
    }

    /**
     * Neighbor lists + OptRevLex read slot by slot on the stored rows
     * ({@link #addOptRevLexNeiDirOptimizedAllCases}), optionally connected graphs only.
     */
    public static Result optRevLexNeiDirOptAll(int n, int d, boolean connectivity, String title)
            throws IloException {
        IloCP cp = new IloCP();
        IloIntVar[][] M = buildNeighborsModel(cp, n, d);
        addOptRevLexNeiDirOptimizedAllCases(cp, M);
        if (connectivity) addLargestNeighborAbove(cp, M);
        return solve(cp, M, true, title);
    }

    // =========================================================================
    //  BASE MODELS
    // =========================================================================

    /** n×n 0/1 matrix: zero diagonal, every row sums to d, symmetric. */
    private static IloIntVar[][] buildAdjacencyModel(IloCP cp, int n, int d) throws IloException {
        IloIntVar[][] M = new IloIntVar[n][];
        for (int i = 0; i < n; i++) {
            M[i] = cp.intVarArray(n, 0, 1);
            cp.add(cp.eq(M[i][i], 0));              // no self-loop
            cp.addEq(cp.sum(M[i]), d);              // exactly d neighbors
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                cp.add(cp.eq(M[i][j], M[j][i]));    // undirected
            }
        }
        return M;
    }

    /**
     * n×d neighbor rows. Slot k of row i is a label of {1..n} other than i+1 (no self-loop),
     * and the slots are strictly increasing: {@code M[i][k] < M[i][k+1]}. So a row holds d
     * distinct neighbors, e.g. d = 3: {@code 2 4 6}: no degree count, no all-different.
     */
    private static IloIntVar[][] buildNeighborsModel(IloCP cp, int n, int d) throws IloException {
        IloIntVar[][] M = new IloIntVar[n][d];
        for (int i = 0; i < n; i++) {
            int[] values = new int[n - 1];   // {1..n} without i+1
            for (int v = 1, k = 0; v <= n; v++) if (v != i + 1) values[k++] = v;
            for (int k = 0; k < d; k++) M[i][k] = cp.intVar(values);
            for (int k = 0; k + 1 < d; k++) cp.add(cp.lt(M[i][k], M[i][k + 1]));
        }
        // undirected: v is a neighbor of u iff u is a neighbor of v (each count is 0 or 1)
        for (int u = 0; u < n; u++) {
            for (int v = u + 1; v < n; v++) {
                cp.add(cp.eq(cp.count(M[u], v + 1), cp.count(M[v], u + 1)));
            }
        }
        return M;
    }

    // =========================================================================
    //  CONSTRAINTS: symmetry breaking (every pair i < j: the pairwise order is
    //  not transitive, comparing consecutive rows only keeps more duplicates)
    // =========================================================================

    /** Adjacency, OptRevLex: row i ≤lex row j, columns i and j removed, read right to left. */
    private static void addOptRevLex(IloCP cp, IloIntExpr[][] A) throws IloException {
        int n = A.length;
        if (n < 3) return;   // nothing left once columns i and j are removed
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                cp.add(cp.lexicographic(reverse(without(A[i], i, j)), reverse(without(A[j], i, j))));
            }
        }
    }

    /**
     * Neighbors, OptRevLex read slot by slot on the stored rows, without building shortened
     * rows. For every pair i &lt; j it enforces the Adj OptRevLex order on rows i and j:
     * <pre>
     *   i, j adjacent:      reverse(M[i] without j+1)  ≤lex  reverse(M[j] without i+1)   (d-1 slots)
     *   i, j not adjacent:  reverse(M[i])              ≤lex  reverse(M[j])               (d slots)
     * </pre>
     * The rows are read from the last slot down to the first, x in row i and y in row j. Two
     * reading states:
     * <pre>
     *   aligned   x = M[i][k] against y = M[j][k]
     *   shifted   x' = M[i][k-1] against y = M[j][k]   (row i already passed its label j+1)
     * </pre>
     * Aligned, the first slot that is not skipped decides:
     * <pre>
     *   x = j+1 and y = i+1   i and j in the same slot: both dropped, skip the slot
     *   x = j+1 only          drop x from row i: go on SHIFTED at the same slot k
     *   y = i+1 only          i comes first: false (exact, see below)
     *   otherwise             x = y: skip the slot;  x ≠ y: true iff x &lt; y
     * </pre>
     * Shifted, at slot k:
     * <pre>
     *   y = i+1               drop y from row j too: go on ALIGNED at slot k-1
     *   otherwise             x' = y: go on shifted at k-1;  x' ≠ y: true iff x' &lt; y
     * </pre>
     * As constraints per slot k, with "slot k reached aligned / shifted" as premises:
     * <pre>
     *   aligned(k)  ⇒  x = j+1  or  (y ≠ i+1 and x ≤ y)
     *   shifted(k)  =  shifted-from-above(k)  or  (aligned(k) and x = j+1 and y ≠ i+1)
     *   shifted(k)  ⇒  y = i+1  or  x' ≤ y                                  (k ≥ 1)
     *   aligned(k-1) = (aligned(k) and ((x = j+1 and y = i+1) or x = y))  or  (shifted(k) and y = i+1)
     *   shifted-from-above(k-1) = shifted(k) and x' = y
     * </pre>
     * Example: i=3, j=6 (labels), row 3 = {@code 2 5 6 9 10}, row 6 = {@code 1 3 5 9 10}:
     * without 6 and 3 they are {@code 2 5 9 10} and {@code 1 5 9 10}, and 2 &gt; 1 makes it
     * false. Read in place: 10 = 10, 9 = 9, x = 6 shifts, 5 = 5, y = 3 realigns at slot 0,
     * 2 &gt; 1: false.
     *
     * <p>Why "y = i+1 only" is false at once: the slots above are equal, and row j never holds
     * j+1, so row i holds j+1 below slot k: x &gt; j+1 &gt; i+1 = y &gt; every slot below y.
     * x = y never involves the labels: row i never holds i+1 and row j never holds j+1. When i
     * and j are not adjacent the labels are absent, the shifted state is never reached, and
     * this is the plain lexicographic order. Checked against the shortened-row order on every
     * pair of rows for n ≤ 8, d ≤ 4.
     */
    private static void addOptRevLexNeiDirOptimizedAllCases(IloCP cp, IloIntVar[][] M) throws IloException {
        int n = M.length, d = M[0].length;

        // Every pair of vertices i < j (0-based indices; their labels in the rows are i+1, j+1).
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                // Slot k reached in the aligned state (every slot above skipped).
                // Before the first slot nothing has been read yet: null stands for "true".
                IloConstraint aligned = null;
                // Slot k reached in the shifted state from the slot above. null stands for "false".
                IloConstraint shiftedFromAbove = null;

                // Read both rows from the last slot (largest neighbor) down to slot 0.
                for (int k = d - 1; k >= 0; k--) {
                    IloIntVar x = M[i][k];                  // slot k of row i
                    IloIntVar y = M[j][k];                  // slot k of row j

                    IloConstraint xj = cp.eq(x, j + 1);     // row i holds j here
                    IloConstraint yi = cp.eq(y, i + 1);     // row j holds i here

                    // ---- aligned: x against y ----
                    //   xj                  drop x, the shifted state below decides
                    //   not yi and x ≤ y    x < y → true;  x = y → skipped
                    // Anything else (yi without xj, or x > y) is false.
                    IloConstraint ok = cp.or(xj, cp.and(cp.not(yi), cp.le(x, y)));
                    cp.add(aligned == null ? ok : cp.ifThen(aligned, ok));

                    // Nothing below slot 0: row i has no slot k-1 and the comparison ends.
                    if (k == 0) break;

                    // ---- shifted: x' = M[i][k-1] against y ----
                    // Entered here when the aligned slot k drops j+1 from row i alone.
                    IloConstraint enter = cp.and(xj, cp.not(yi));
                    if (aligned != null) enter = cp.and(aligned, enter);
                    IloConstraint shifted = (shiftedFromAbove == null) ? enter : cp.or(shiftedFromAbove, enter);

                    IloIntVar xs = M[i][k - 1];
                    //   yi        drop y too: aligned again at slot k-1
                    //   xs ≤ y    xs < y → true;  xs = y → still shifted at slot k-1
                    cp.add(cp.ifThen(shifted, cp.or(yi, cp.le(xs, y))));

                    // ---- states for slot k-1 ----
                    //   aligned:  aligned and skipped (both labels side by side, or x = y),
                    //             or shifted and row j drops its label i+1 here
                    //   shifted:  shifted and xs = y
                    IloConstraint skipped = cp.or(cp.and(xj, yi), cp.eq(x, y));
                    IloConstraint stayAligned = (aligned == null) ? skipped : cp.and(aligned, skipped);
                    aligned = cp.or(stayAligned, cp.and(shifted, yi));
                    shiftedFromAbove = cp.and(shifted, cp.eq(xs, y));
                }
            }
        }
    }

    // =========================================================================
    //  CONSTRAINTS: connectivity (last row ignored)
    // =========================================================================

    /** Adjacency, upper off-diagonal: every vertex i &lt; n-1 has a neighbor v &gt; i. */
    private static void addUpperOffDiagonal(IloCP cp, IloIntExpr[][] A) throws IloException {
        int n = A.length;
        for (int i = 0; i < n - 1; i++) {
            IloIntExpr[] upper = new IloIntExpr[n - 1 - i];
            for (int v = i + 1; v < n; v++) upper[v - i - 1] = A[i][v];
            cp.add(cp.gt(cp.sum(upper), 0));
        }
    }

    /**
     * Neighbors: the largest neighbor of vertex i, in the last slot d-1, is above i. The Adj
     * upper off-diagonal written on the lists.
     */
    private static void addLargestNeighborAbove(IloCP cp, IloIntVar[][] M) throws IloException {
        int d = M[0].length;
        for (int i = 0; i < M.length - 1; i++) {
            cp.add(cp.gt(M[i][d - 1], i + 1));
        }
    }

    // =========================================================================
    //  SOLVING
    // =========================================================================

    /** Enumerates all solutions (printing them if title != null), then frees the solver. */
    private static Result solve(IloCP cp, IloIntVar[][] M, boolean neighbors, String title)
            throws IloException {
        cp.setParameter(IloCP.IntParam.LogVerbosity,          IloCP.ParameterValues.Quiet);
        cp.setParameter(IloCP.IntParam.SearchType,            IloCP.ParameterValues.DepthFirst);
        cp.setParameter(IloCP.IntParam.DefaultInferenceLevel, IloCP.ParameterValues.Low);
        cp.setParameter(IloCP.IntParam.MemoryDisplay,         0);

        if (title != null) System.out.println("\n##### " + title + " #####");
        long start = System.currentTimeMillis();
        int count = 0;
        cp.startNewSearch();
        while (cp.next()) {
            count++;
            if (title != null) printSolution(cp, M, neighbors, count);
        }
        cp.endSearch();
        Result result = new Result(count, System.currentTimeMillis() - start,
                cp.getInfo(IloCP.IntInfo.PeakMemoryUsage));
        cp.end();   // free the native solver: all runs share one JVM
        return result;
    }

    /** Prints the 0/1 matrix, or one line "vertex: neighbors" per vertex. */
    private static void printSolution(IloCP cp, IloIntVar[][] M, boolean neighbors, int index)
            throws IloException {
        StringBuilder sb = new StringBuilder("Solution ").append(index).append('\n');
        for (int i = 0; i < M.length; i++) {
            if (neighbors) sb.append(String.format("%3d:", i + 1));
            for (IloIntVar x : M[i]) sb.append(' ').append((int) cp.getValue(x));
            sb.append('\n');
        }
        System.out.println(sb);
    }

    // =========================================================================
    //  HELPERS
    // =========================================================================

    /** The row without the entries at positions i and j. */
    private static IloIntExpr[] without(IloIntExpr[] row, int i, int j) {
        IloIntExpr[] out = new IloIntExpr[row.length - 2];
        int k = 0;
        for (int p = 0; p < row.length; p++) {
            if (p != i && p != j) out[k++] = row[p];
        }
        return out;
    }

    /** The array in reverse order, so that lexicographic order reads it right to left. */
    private static IloIntExpr[] reverse(IloIntExpr[] a) {
        IloIntExpr[] r = new IloIntExpr[a.length];
        for (int k = 0; k < a.length; k++) r[k] = a[a.length - 1 - k];
        return r;
    }
}
