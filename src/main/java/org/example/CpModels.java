package org.example;

import ilog.concert.IloConstraint;
import ilog.concert.IloException;
import ilog.concert.IloIntExpr;
import ilog.concert.IloIntVar;
import ilog.cp.IloCP;

/**
 * CP Optimizer models that enumerate, up to isomorphism, the bounded-degree graphs G(n, d):
 * the graphs on n vertices in which vertex i has at most deg[i] neighbors (Main passes the
 * same bound d for every vertex, n = deg.length).
 *
 * <p>Two encodings of a graph:
 * <ul>
 *   <li><b>Adjacency</b>: an n×n 0/1 matrix, {@code M[i][j] = 1} iff i and j are adjacent;
 *       row i sums to at most deg[i].</li>
 *   <li><b>Neighbors</b>: an n×D matrix (D = largest bound); row i holds 0 in the empty
 *       slots first, then the neighbors of vertex i as labels 1..n, strictly increasing
 *       ({@code 0 2 5}).</li>
 * </ul>
 *
 * <p>The file has three layers:
 * <ol>
 *   <li><b>Models</b>: one public method per configuration (one table column). Each one
 *       builds a base model, posts its constraints and solves.</li>
 *   <li><b>Base models</b>: the variables of a graph with the given bounds, and the
 *       constraints that make it a simple undirected graph.</li>
 *   <li><b>Constraints</b>: one method per symmetry-breaking or connectivity constraint.</li>
 * </ol>
 */
public class CpModels {

    // =========================================================================
    //  MODELS  (one per table column)
    // =========================================================================

    /** Adjacency matrix + OptLex. */
    public static Result optLexAdj(int[] deg, String title) throws IloException {
        IloCP cp = new IloCP();
        IloIntVar[][] M = buildAdjacencyModel(cp, deg);
        addOptLex(cp, M, deg);
        return solve(cp, M, false, title);
    }

    /** Adjacency matrix + OptRevLex, optionally connected graphs only. */
    public static Result optRevLexAdj(int[] deg, boolean connectivity, String title)
            throws IloException {
        IloCP cp = new IloCP();
        IloIntVar[][] M = buildAdjacencyModel(cp, deg);
        addOptRevLex(cp, M, deg);
        if (connectivity) addUpperOffDiagonal(cp, M);
        return solve(cp, M, false, title);
    }

    /**
     * Neighbor lists + OptRevLex posted directly on the lists ({@link #addOptRevLexNeiDir}),
     * optionally connected graphs only.
     */
    public static Result optRevLexNeiDir(int[] deg, boolean connectivity, String title)
            throws IloException {
        IloCP cp = new IloCP();
        IloIntVar[][] M = buildRevLexNeighborsModel(cp, deg);
        addOptRevLexNeiDir(cp, M, deg);
        if (connectivity) addLargestNeighborAbove(cp, M);
        return solve(cp, M, true, title);
    }

    // =========================================================================
    //  BASE MODELS
    // =========================================================================

    /** n×n 0/1 matrix: zero diagonal, row i sums to at most deg[i], symmetric. */
    private static IloIntVar[][] buildAdjacencyModel(IloCP cp, int[] deg) throws IloException {
        int n = deg.length;
        IloIntVar[][] M = new IloIntVar[n][];
        for (int i = 0; i < n; i++) {
            M[i] = cp.intVarArray(n, 0, 1);
            cp.add(cp.eq(M[i][i], 0));              // no self-loop
            cp.addLe(cp.sum(M[i]), deg[i]);         // degree
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                cp.add(cp.eq(M[i][j], M[j][i]));    // undirected
            }
        }
        return M;
    }

    /**
     * Neighbor rows, zeros first: in row i, slots 0..D-deg[i]-1 are created as 0, the last
     * deg[i] slots hold 0 or a neighbor. Between two consecutive slots of a row:
     * <pre>
     *   M[i][k] ≤ M[i][k+1]   if M[i][k+1] = 0     (so M[i][k] = 0 too: zeros first)
     *   M[i][k] < M[i][k+1]   otherwise            (neighbors strictly increasing)
     * </pre>
     * Bound 3: {@code 0 2 5}, {@code 2 4 6}, {@code 0 0 0}. Row i holds at most deg[i]
     * distinct neighbors: no degree count, no all-different.
     */
    private static IloIntVar[][] buildRevLexNeighborsModel(IloCP cp, int[] deg) throws IloException {
        int n = deg.length, D = maxDegree(deg);
        IloIntVar[][] M = new IloIntVar[n][D];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < D; k++) M[i][k] = (k >= D - deg[i]) ? slotVar(cp, n, i) : cp.intVar(0, 0);
            for (int k = 0; k + 1 < D; k++) {
                IloConstraint empty = cp.eq(M[i][k + 1], 0);
                cp.add(cp.ifThen(empty, cp.le(M[i][k], M[i][k + 1])));
                cp.add(cp.ifThen(cp.not(empty), cp.lt(M[i][k], M[i][k + 1])));
            }
        }
        addUndirected(cp, M);
        return M;
    }

    /** A slot of vertex i: 0 (empty) or a label of {1..n} other than i's own label i+1 (no self-loop). */
    private static IloIntVar slotVar(IloCP cp, int n, int i) throws IloException {
        int[] values = new int[n];
        for (int v = 0, k = 0; v <= n; v++) if (v != i + 1) values[k++] = v;
        return cp.intVar(values);
    }

    /** v is a neighbor of u iff u is a neighbor of v (each count is 0 or 1). */
    private static void addUndirected(IloCP cp, IloIntVar[][] M) throws IloException {
        int n = M.length;
        for (int u = 0; u < n; u++) {
            for (int v = u + 1; v < n; v++) {
                cp.add(cp.eq(cp.count(M[u], v + 1), cp.count(M[v], u + 1)));
            }
        }
    }

    /** Largest bound (at least 1, so that every row has a slot). */
    private static int maxDegree(int[] deg) {
        int D = 1;
        for (int d : deg) D = Math.max(D, d);
        return D;
    }

    // =========================================================================
    //  CONSTRAINTS: symmetry breaking
    //  Posted only for pairs i < j with deg[i] = deg[j]: only vertices of equal
    //  degree can be swapped, comparing other pairs would lose graphs.
    // =========================================================================

    /** Adjacency, OptLex: row i ≤lex row j, columns i and j removed, read left to right. */
    private static void addOptLex(IloCP cp, IloIntExpr[][] A, int[] deg) throws IloException {
        int n = deg.length;
        if (n < 3) return;   // nothing left once columns i and j are removed
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (deg[i] != deg[j]) continue;
                cp.add(cp.lexicographic(without(A[i], i, j), without(A[j], i, j)));
            }
        }
    }

    /** Adjacency, OptRevLex: as {@link #addOptLex}, rows read right to left. */
    private static void addOptRevLex(IloCP cp, IloIntExpr[][] A, int[] deg) throws IloException {
        int n = deg.length;
        if (n < 3) return;
        // all pairs i < j: the pairwise order is not transitive, consecutive rows are not enough
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (deg[i] != deg[j]) continue;
                cp.add(cp.lexicographic(reverse(without(A[i], i, j)), reverse(without(A[j], i, j))));
            }
        }
    }

    /**
     * Neighbors, OptRevLex: for every pair i &lt; j with deg[i] = deg[j], the label j+1 is
     * removed from row i and i+1 from row j when i and j are adjacent, and the rows are compared
     * from the last slot down to the first (largest neighbor first, the zeros last):
     * <pre>
     *   i, j adjacent:      reverse(M[i] without j+1)  ≤lex  reverse(M[j] without i+1)   (D-1 slots)
     *   i, j not adjacent:  reverse(M[i])              ≤lex  reverse(M[j])               (D slots)
     * </pre>
     * Reading a row {@code 0 2 5} as {@code 5 2 0} decides at the largest vertex that is a
     * neighbor of only one of i and j, and a row with fewer neighbors runs into its zeros first:
     * this is the Adj OptRevLex order on rows i and j without columns i and j.
     */
    private static void addOptRevLexNeiDir(IloCP cp, IloIntVar[][] M, int[] deg) throws IloException {
        int n = deg.length, D = M[0].length;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (deg[i] != deg[j] || deg[i] == 0) continue;
                IloConstraint adjacent = cp.eq(cp.count(M[i], j + 1), 1);
                cp.add(cp.ifThen(cp.not(adjacent), cp.lexicographic(reverse(M[i]), reverse(M[j]))));
                if (D > 1) {   // with one slot, removing the neighbor leaves nothing to compare
                    cp.add(cp.ifThen(adjacent, cp.lexicographic(reverse(dropLabel(cp, M[i], j + 1)),
                                                                reverse(dropLabel(cp, M[j], i + 1)))));
                }
            }
        }
    }

    /**
     * The row with the slot p holding {@code label} deleted: D-1 slots, no 0 added. Only used
     * when the label is in the row. The slots after p move one slot to the left:
     * <pre>
     *   out[k] = row[k+1] if k ≥ p, else row[k]                   (k = 0 .. D-2)
     *   [k ≥ p] = [row[0] = label] + ... + [row[k] = label]
     * </pre>
     * E.g. {@code 0 2 5} without 2 → {@code 0 5}.
     * The test "slot k is at or after the label" is a running count, which propagates better
     * than computing p as a number.
     */
    private static IloIntExpr[] dropLabel(IloCP cp, IloIntExpr[] row, int label) throws IloException {
        int D = row.length;
        IloIntExpr[] out = new IloIntExpr[D - 1];
        IloIntExpr atOrAfter = cp.constant(0);   // [k ≥ p]
        for (int k = 0; k < D - 1; k++) {
            atOrAfter = cp.sum(atOrAfter, cp.eq(row[k], label));
            out[k] = cp.sum(row[k], cp.prod(atOrAfter, cp.diff(row[k + 1], row[k])));
        }
        return out;
    }




    // =========================================================================
    //  CONSTRAINTS: connectivity (last row ignored)
    // =========================================================================

    /**
     * Upper off-diagonal: every vertex i &lt; n-1 has a neighbor v &gt; i.
     */
    private static void addUpperOffDiagonal(IloCP cp, IloIntExpr[][] A) throws IloException {
        int n = A.length;
        for (int i = 0; i < n - 1; i++) {
            IloIntExpr[] upper = new IloIntExpr[n - 1 - i];
            for (int v = i + 1; v < n; v++) upper[v - i - 1] = A[i][v];
            cp.add(cp.gt(cp.sum(upper), 0));
        }
    }

    /**
     * Nei ({@code 0 2 5}): the largest neighbor of vertex i, in the last slot D-1, is above i.
     * Posted for every row except the last: the Adj upper off-diagonal written on the lists.
     */
    private static void addLargestNeighborAbove(IloCP cp, IloIntVar[][] M) throws IloException {
        for (int i = 0; i < M.length - 1; i++) {
            cp.add(cp.gt(M[i][M[i].length - 1], i + 1));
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
