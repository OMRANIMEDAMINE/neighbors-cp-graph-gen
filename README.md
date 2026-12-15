# neighbors-cp-graph-gen

Constraint programming models (IBM CP Optimizer) that enumerate, up to isomorphism, the
**bounded-degree graphs G(n, d)**: the simple undirected graphs on n vertices in which every
vertex has at most d neighbors. Two encodings of the same graph are compared:

| Model | Encoding | Symmetry breaking | Connectivity (optional) |
|---|---|---|---|
| **Adj** | n×n 0/1 matrix, each row sums to ≤ d | `optRevLexAdj` (OptRevLex) | upper off-diagonal |
| **Nei** | n×d neighbor lists, zeros first (`0 2 5`) | `optRevLexNeiDir` (OptRevLex on the lists) | largest neighbor above i |

## The Nei model

Row i holds d slots: 0 for the empty slots, first, then the neighbors of vertex i as labels
1..n, strictly increasing. A vertex with neighbors {2, 5} and d = 3 is `0 2 5`. Each slot's
domain is {0..n} without i+1 (no self-loop). Between consecutive slots:

```
M[i][k] ≤ M[i][k+1]   if M[i][k+1] = 0      (zeros first)
M[i][k] < M[i][k+1]   otherwise             (neighbors strictly increasing)
```

The graph is undirected through `count(row u, v+1) = count(row v, u+1)`.

**Symmetry breaking** (`addOptRevLexNeiDir`): for every pair i < j, remove j+1 from row i and
i+1 from row j when i and j are adjacent (`dropLabel` deletes the slot), then compare the rows
from the last slot down to the first:

```
i, j adjacent:      rev(row i without j+1)  ≤lex  rev(row j without i+1)   (d-1 slots)
i, j not adjacent:  rev(row i)              ≤lex  rev(row j)               (d slots)
```

Read reversed, `0 2 5` is `5 2 0`: the comparison decides at the largest vertex that is a
neighbor of only one of i and j, and a row with fewer neighbors reaches its zeros first. This is
the Adj OptRevLex order on rows i and j without columns i and j, posted for every pair.

**Experiment** (`optRevLexNeiDirOpt` → `addOptRevLexNeiDirOptimized`): the same Nei model with
OptRevLex posted slot by slot on the stored rows, with no `dropLabel`. Reading from the last slot,
x in row i and y in row j: if x = j+1 and y = i+1 the slot is skipped (both count as 0); if only
x = j+1, true; if only y = i+1, false; otherwise x = y skips the slot and x ≠ y decides x < y.
It returns the same graphs as `addOptRevLexNeiDir` (n ≤ 7) and is faster (G7_d4: 1.8 s
against 4.2 s).

**Connectivity** (`addLargestNeighborAbove`): for every vertex except the last, the last slot
(the largest neighbor) is above i: the Adj upper off-diagonal written on the lists.

## Status

Brute force check (2026-12-15), every G(n, d) with n ≤ 6, with and without connectivity:
neither model loses a graph. Symmetry breaking is not complete, so a graph can be returned more
than once:

| G(n,d) | iso classes | OptRevLexAdj | OptRevLexNeiDir | connected classes | AdjCon | NeiDirCon |
|---|---|---|---|---|---|---|
| G5_d4 | 34 | 43 | 43 | 21 | 28 | 28 |
| G6_d3 | 62 | 121 | 121 | 29 | 72 | 72 |
| G6_d5 | 156 | 276 | 276 | 112 | 216 | 216 |

Both models post OptRevLex on **all** pairs i < j (the pairwise order is not transitive:
comparing only consecutive rows i, i+1 keeps more duplicates, e.g. 46 instead of 43 on G5_d4).
Adj and Nei then return exactly the same labelled graphs, with and without connectivity
(checked on every G(n, d), n ≤ 7, d ≤ 4 for n = 7).

## Build and run

Requirements: Java 17 and IBM ILOG CPLEX Optimization Studio 22.1.1 (Community edition is
enough), installed in `/opt/ibm/ILOG/CPLEX_Studio_Community2211` (paths in `pom.xml`).

```bash
CPLEX=/opt/ibm/ILOG/CPLEX_Studio_Community2211
CP=$CPLEX/cplex/lib/cplex.jar:$CPLEX/opl/lib/oplall.jar
javac --release 17 -d target/classes -cp $CP src/main/java/org/example/*.java
java -Djava.library.path=$CPLEX/opl/bin/x86-64_linux -cp target/classes:$CP org.example.Main
```

`Main` runs every model on the default instances and prints one table row per instance:
solutions, time and peak memory per model. Arguments replace the default set, one `n,d` per
argument:

```bash
java ... org.example.Main 8,3 10,4
```

Switches at the top of `Main.java`:

- `CONNECTIVITY`: `false` runs OptRevLexAdj and OptRevLexNeiDir; `true` runs the connected
  variants OptRevLexAdjCon and OptRevLexNeiDirCon.
- `PRINT_SOLUTIONS`: print every graph found (matrix for Adj, `vertex: neighbors` for Nei).

## Code layout

- `CpModels.java`: the models (one public method per table column), the base models
  (`buildAdjacencyModel`, `buildNeighborsModel`) and one method per symmetry-breaking or
  connectivity constraint.
- `Main.java`: benchmark driver (instances `n,d`, table output). Every model takes only n and d.
- `Result.java`: solution count, time and peak memory of one run.
