# neighbors-cp-graph-gen

Constraint programming models (IBM CP Optimizer) that enumerate, up to isomorphism, the
**d-regular graphs R(n, d)**: the simple undirected graphs on n vertices in which every vertex
has exactly d neighbors. Two encodings of the same graph are compared, both with the same
OptRevLex symmetry breaking and an optional connectivity constraint:

| Model | Encoding | Symmetry breaking | Connectivity (optional) |
|---|---|---|---|
| **OptRevLexAdj** | n×n 0/1 matrix, each row sums to d | `addOptRevLex` | `addUpperOffDiagonal` |
| **NeiDirOptAll** | n×d neighbor lists, strictly increasing (`2 5 7`) | `addOptRevLexNeiDirOptimizedAllCases` | `addLargestNeighborAbove` |

## The Adj model

`M[i][j] ∈ {0, 1}`, zero diagonal, symmetric, every row sums to d.

**Symmetry breaking** (`addOptRevLex`): for every pair i < j, rows i and j without columns i
and j, read from right to left: `rev(row i) ≤lex rev(row j)`. The first difference is at the
largest vertex that is a neighbor of exactly one of i and j, and it must belong to j.

**Connectivity** (`addUpperOffDiagonal`): every row except the last has a 1 right of the
diagonal.

## The Nei model

Row i holds the d neighbors of vertex i as labels 1..n, strictly increasing. Each slot's domain
is {1..n} without i+1 (no self-loop). The graph is undirected through
`count(row u, v+1) = count(row v, u+1)`.

**Symmetry breaking** (`addOptRevLexNeiDirOptimizedAllCases`): the same OptRevLex order as Adj,
written on the lists. For every pair i < j it enforces

```
i, j adjacent:      rev(row i without j+1)  ≤lex  rev(row j without i+1)   (d-1 slots)
i, j not adjacent:  rev(row i)              ≤lex  rev(row j)               (d slots)
```

without building the shortened rows. The two stored rows are read from the last slot down, in
one of two states: **aligned** (`M[i][k]` against `M[j][k]`) or **shifted**
(`M[i][k-1]` against `M[j][k]`, once row i has passed its label j+1). Row j meeting i+1 while
shifted realigns the rows. Per pair it posts 2d − 1 implications, and the states are Boolean
expressions (no new variables). See `addOptRevLexNeiDirOptimizedAllCases.html`.

**Connectivity** (`addLargestNeighborAbove`): for every vertex except the last, the last slot
(the largest neighbor) is above i: the Adj upper off-diagonal written on the lists.

## Status

Adj and Nei return exactly the same labelled graphs, with and without connectivity (checked on
R6_d2, R7_d2, R7_d4, R8_d2, R8_d3, R8_d4, R9_d2, R10_d3). Symmetry breaking is not complete,
so a graph can be returned more than once:

| R(n,d) | solutions | connected solutions | connected graphs (known) |
|---|---|---|---|
| R6_d3 | 2 | 2 | 2 |
| R8_d3 | 15 | 14 | 5 |
| R8_d4 | 13 | 13 | 6 |
| R10_d3 | 133 | 129 | 19 |

## Build and run

Requirements: Java 17 and IBM ILOG CPLEX Optimization Studio 22.1.1 (Community edition is
enough), installed in `/opt/ibm/ILOG/CPLEX_Studio_Community2211` (paths in `pom.xml`).

```bash
CPLEX=/opt/ibm/ILOG/CPLEX_Studio_Community2211
CP=$CPLEX/cplex/lib/cplex.jar:$CPLEX/opl/lib/oplall.jar
javac --release 17 -d target/classes -cp $CP src/main/java/org/example/*.java
java -Djava.library.path=$CPLEX/opl/bin/x86-64_linux -cp target/classes:$CP org.example.Main
```

`Main` runs both models on the default instances and prints one table row per instance:
solutions, time and peak memory per model. Arguments replace the default set, one `n,d` per
argument (n·d must be even, 1 ≤ d ≤ n−1):

```bash
java ... org.example.Main 8,3 10,4
```

Switches at the top of `Main.java`:

- `CONNECTIVITY`: `true` runs OptRevLexAdjCon and NeiDirOptAllCon (connected graphs only);
  `false` runs OptRevLexAdj and NeiDirOptAll.
- `PRINT_SOLUTIONS`: print every graph found (matrix for Adj, `vertex: neighbors` for Nei).

## Code layout

- `CpModels.java`: the two models (`optRevLexAdj`, `optRevLexNeiDirOptAll`), the base models
  (`buildAdjacencyModel`, `buildNeighborsModel`) and one method per symmetry-breaking or
  connectivity constraint.
- `Main.java`: benchmark driver (instances `n,d`, table output).
- `Result.java`: solution count, time and peak memory of one run.
