package com.dianzhong.lunyi.compat.ae2.planner;

import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Exact arbitrary-precision linear algebra analyzer for general strongly connected
 * component (SCC) crafting cycles.
 * <p>
 * Given an SCC of {@code k} items produced by {@code m <= k} distinct patterns, with per-craft
 * production {@code produce[i][p]} and consumption {@code consume[i][p]} (net matrix
 * {@code M = produce - consume}), this class determines whether the SCC is strictly
 * net-amplifying (via Hawkins-Simon / M-matrix leading principal minor checks with exact
 * Bareiss fraction-free Gauss-Jordan elimination, plus exact rational fallback when internal
 * side-outputs create positive off-diagonals) and precomputes:
 * <ul>
 *   <li>Exact rational inverse {@code M_sq^{-1} = adj / det} with {@code adj >= 0, det > 0};</li>
 *   <li>Minimal integer macro-round vectors {@code macroU[r]} and their net production
 *       {@code macroNet[r]} for O(1) fast-forwarding of arbitrarily huge orders.</li>
 * </ul>
 */
final class CycleMatrix {
    private static final int MAX_SHARED_BINDING_COMBOS = 64;

    final int itemCount;            // k
    final int patternCount;         // m (<= k)
    final int[] patternOfItem;      // size k: item i -> pattern index p in [0, m)
    final int[][] itemsOfPattern;   // size m: pattern p -> list of items owned by p
    final int[] bindingRow;         // size m: pattern p -> binding item row in [0, k)
    final long[][] produce;         // [k][m]: amount of item i produced per craft of pattern p
    final long[][] consume;         // [k][m]: amount of item i consumed per craft of pattern p
    final boolean isZMatrix;        // true when produce[i][p] <= consume[i][p] for every non-owned (i, p)
    final BigInteger[][] adj;       // [m][m] non-negative adjugate of M_sq
    final BigInteger det;           // > 0 determinant of M_sq (reduced with adj)
    final BigInteger[][] macroU;    // [m][m] minimal positive macro-round craft counts per binding item r
    final BigInteger[][] macroNet;  // [m][k] net item change (M * macroU[r]) >= 0
    final int[] macroOrder;         // indices 0..m-1 sorted by smallest total crafts in macroU[r]

    private CycleMatrix(
            int itemCount,
            int patternCount,
            int[] patternOfItem,
            int[][] itemsOfPattern,
            int[] bindingRow,
            long[][] produce,
            long[][] consume,
            boolean isZMatrix,
            BigInteger[][] adj,
            BigInteger det,
            BigInteger[][] macroU,
            BigInteger[][] macroNet,
            int[] macroOrder
    ) {
        this.itemCount = itemCount;
        this.patternCount = patternCount;
        this.patternOfItem = patternOfItem;
        this.itemsOfPattern = itemsOfPattern;
        this.bindingRow = bindingRow;
        this.produce = produce;
        this.consume = consume;
        this.isZMatrix = isZMatrix;
        this.adj = adj;
        this.det = det;
        this.macroU = macroU;
        this.macroNet = macroNet;
        this.macroOrder = macroOrder;
    }

    /**
     * Analyze a candidate SCC. Returns a valid {@link CycleMatrix} if and only if the SCC is
     * strictly net-amplifying, or {@code null} if it is break-even, lossy, or invalid.
     */
    static @Nullable CycleMatrix analyze(
            int itemCount,
            int patternCount,
            int[] patternOfItem,
            long[][] produce,
            long[][] consume
    ) {
        if (itemCount < 2 || patternCount < 1 || patternCount > itemCount) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<Integer>[] ownedLists = new List[patternCount];
        for (int p = 0; p < patternCount; p++) {
            ownedLists[p] = new ArrayList<>();
        }
        for (int i = 0; i < itemCount; i++) {
            int p = patternOfItem[i];
            if (p < 0 || p >= patternCount) return null;
            ownedLists[p].add(i);
            // Every item must be net-produced by its owning pattern.
            if (produce[i][p] - consume[i][p] <= 0L) {
                return null;
            }
        }
        int[][] itemsOfPattern = new int[patternCount][];
        for (int p = 0; p < patternCount; p++) {
            if (ownedLists[p].isEmpty()) return null;
            itemsOfPattern[p] = ownedLists[p].stream().mapToInt(Integer::intValue).toArray();
        }

        if (patternCount == itemCount) {
            int[] binding = new int[patternCount];
            for (int p = 0; p < patternCount; p++) {
                binding[p] = itemsOfPattern[p][0];
            }
            return analyzeWithBinding(itemCount, patternCount, patternOfItem, itemsOfPattern, binding, produce, consume);
        }

        // Shared multi-output pattern(s) inside the SCC (m < k):
        // Search over binding item selections (one binding item per shared pattern).
        long totalCombos = 1L;
        for (int p = 0; p < patternCount; p++) {
            totalCombos *= itemsOfPattern[p].length;
            if (totalCombos > MAX_SHARED_BINDING_COMBOS) {
                return null;
            }
        }
        int[] binding = new int[patternCount];
        return searchSharedBinding(0, itemCount, patternCount, patternOfItem, itemsOfPattern, binding, produce, consume);
    }

    private static @Nullable CycleMatrix searchSharedBinding(
            int p,
            int itemCount,
            int patternCount,
            int[] patternOfItem,
            int[][] itemsOfPattern,
            int[] binding,
            long[][] produce,
            long[][] consume
    ) {
        if (p == patternCount) {
            return analyzeWithBinding(itemCount, patternCount, patternOfItem, itemsOfPattern,
                    binding.clone(), produce, consume);
        }
        for (int itemIdx : itemsOfPattern[p]) {
            binding[p] = itemIdx;
            CycleMatrix res = searchSharedBinding(p + 1, itemCount, patternCount, patternOfItem,
                    itemsOfPattern, binding, produce, consume);
            if (res != null) {
                return res;
            }
        }
        return null;
    }

    private static @Nullable CycleMatrix analyzeWithBinding(
            int itemCount,
            int patternCount,
            int[] patternOfItem,
            int[][] itemsOfPattern,
            int[] bindingRow,
            long[][] produce,
            long[][] consume
    ) {
        int m = patternCount;
        BigInteger[][] mat = new BigInteger[m][m];
        boolean zMatrixFull = true;

        for (int i = 0; i < itemCount; i++) {
            int owner = patternOfItem[i];
            for (int q = 0; q < m; q++) {
                if (q != owner && produce[i][q] > consume[i][q]) {
                    zMatrixFull = false;
                }
            }
        }

        boolean zMatrixSq = true;
        for (int r = 0; r < m; r++) {
            int itemIdx = bindingRow[r];
            for (int c = 0; c < m; c++) {
                long net = produce[itemIdx][c] - consume[itemIdx][c];
                mat[r][c] = BigInteger.valueOf(net);
                if (r != c && net > 0L) {
                    zMatrixSq = false;
                }
            }
            if (mat[r][r].signum() <= 0) {
                return null;
            }
        }

        InverseResult inv = zMatrixSq ? invertZMatrixBareiss(mat, m) : invertGeneralRational(mat, m);
        if (inv == null) {
            // Fallback: if internal side-outputs caused a negative entry in M^{-1} (e.g. over-produced
            // byproduct), test the consumption-only matrix D - B; if it is already an M-matrix,
            // internal side-outputs only help further and can be carried into surplus.
            if (!zMatrixSq) {
                BigInteger[][] pureMat = new BigInteger[m][m];
                for (int r = 0; r < m; r++) {
                    int itemIdx = bindingRow[r];
                    for (int c = 0; c < m; c++) {
                        long val = (r == c)
                                ? (produce[itemIdx][c] - consume[itemIdx][c])
                                : -consume[itemIdx][c];
                        pureMat[r][c] = BigInteger.valueOf(val);
                    }
                    if (pureMat[r][r].signum() <= 0) {
                        return null;
                    }
                }
                inv = invertZMatrixBareiss(pureMat, m);
                if (inv == null) {
                    return null;
                }
                // Build matrix with side-outputs zeroed in net check (still credited during simulation)
                return buildResult(itemCount, m, patternOfItem, itemsOfPattern, bindingRow,
                        produce, consume, false, inv.adj, inv.det);
            }
            return null;
        }

        return buildResult(itemCount, m, patternOfItem, itemsOfPattern, bindingRow,
                produce, consume, zMatrixFull, inv.adj, inv.det);
    }

    private static @Nullable CycleMatrix buildResult(
            int itemCount,
            int m,
            int[] patternOfItem,
            int[][] itemsOfPattern,
            int[] bindingRow,
            long[][] produce,
            long[][] consume,
            boolean isZMatrix,
            BigInteger[][] adj,
            BigInteger det
    ) {
        // Build reduced macro-round vectors macroU[r] from each column r of adj,
        // and verify non-negative net production on ALL k items (crucial when m < k or !isZMatrix).
        BigInteger[][] macroU = new BigInteger[m][m];
        BigInteger[][] macroNet = new BigInteger[m][itemCount];
        BigInteger[] macroWeight = new BigInteger[m];

        for (int r = 0; r < m; r++) {
            BigInteger g = det;
            for (int p = 0; p < m; p++) {
                g = g.gcd(adj[p][r]);
            }
            if (g.signum() <= 0) g = BigInteger.ONE;
            BigInteger weight = BigInteger.ZERO;
            for (int p = 0; p < m; p++) {
                macroU[r][p] = adj[p][r].divide(g);
                if (macroU[r][p].signum() < 0) {
                    return null;
                }
                weight = weight.add(macroU[r][p]);
            }
            if (weight.signum() <= 0) {
                return null;
            }
            macroWeight[r] = weight;

            boolean anyPositive = false;
            for (int i = 0; i < itemCount; i++) {
                BigInteger netI = BigInteger.ZERO;
                for (int p = 0; p < m; p++) {
                    if (macroU[r][p].signum() == 0) continue;
                    long diff = produce[i][p] - consume[i][p];
                    if (diff != 0L) {
                        netI = netI.add(macroU[r][p].multiply(BigInteger.valueOf(diff)));
                    }
                }
                if (netI.signum() < 0) {
                    return null;
                }
                if (netI.signum() > 0) {
                    anyPositive = true;
                }
                macroNet[r][i] = netI;
            }
            if (!anyPositive || macroNet[r][bindingRow[r]].signum() <= 0) {
                return null;
            }
        }

        Integer[] orderObj = new Integer[m];
        for (int r = 0; r < m; r++) orderObj[r] = r;
        Arrays.sort(orderObj, (a, b) -> {
            int cmp = macroWeight[a].compareTo(macroWeight[b]);
            return cmp != 0 ? cmp : Integer.compare(a, b);
        });
        int[] macroOrder = new int[m];
        for (int i = 0; i < m; i++) macroOrder[i] = orderObj[i];

        return new CycleMatrix(
                itemCount, m, patternOfItem, itemsOfPattern, bindingRow,
                produce, consume, isZMatrix, adj, det, macroU, macroNet, macroOrder
        );
    }

    private record InverseResult(BigInteger[][] adj, BigInteger det) {}

    /**
     * Exact fraction-free Bareiss Gauss-Jordan elimination without row pivoting.
     * <p>
     * By the Hawkins-Simon theorem, a Z-matrix {@code M} is a nonsingular M-matrix
     * (strictly net-amplifying, {@code M^{-1} >= 0}, {@code rho(D^{-1} B) < 1})
     * if and only if every leading principal minor (each Bareiss pivot) is strictly positive.
     */
    private static @Nullable InverseResult invertZMatrixBareiss(BigInteger[][] mat, int n) {
        BigInteger[][] aug = new BigInteger[n][2 * n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                aug[i][j] = mat[i][j];
                aug[i][n + j] = (i == j) ? BigInteger.ONE : BigInteger.ZERO;
            }
        }

        BigInteger prevPivot = BigInteger.ONE;
        for (int p = 0; p < n; p++) {
            BigInteger pivot = aug[p][p];
            if (pivot.signum() <= 0) {
                return null;
            }
            for (int i = 0; i < n; i++) {
                if (i == p) continue;
                BigInteger factor = aug[i][p];
                for (int j = 0; j < 2 * n; j++) {
                    if (j == p) continue;
                    BigInteger num = pivot.multiply(aug[i][j]).subtract(factor.multiply(aug[p][j]));
                    aug[i][j] = prevPivot.equals(BigInteger.ONE) ? num : num.divide(prevPivot);
                }
                aug[i][p] = BigInteger.ZERO;
            }
            prevPivot = pivot;
        }

        BigInteger det = prevPivot;
        if (det.signum() <= 0) {
            return null;
        }
        BigInteger[][] adj = new BigInteger[n][n];
        BigInteger g = det;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                BigInteger v = aug[i][n + j];
                if (v.signum() < 0) {
                    return null;
                }
                adj[i][j] = v;
                g = g.gcd(v);
            }
        }
        return reduceInverse(adj, det, g, n);
    }

    /**
     * Exact rational Gauss-Jordan inversion with partial pivoting for general matrices
     * (used when internal side-outputs inside the SCC produce positive off-diagonals).
     * Succeeds only if {@code M} is invertible and every entry of {@code M^{-1}} is {@code >= 0}.
     */
    private static @Nullable InverseResult invertGeneralRational(BigInteger[][] mat, int n) {
        BigInteger[][] num = new BigInteger[n][2 * n];
        BigInteger[][] den = new BigInteger[n][2 * n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                num[i][j] = mat[i][j];
                den[i][j] = BigInteger.ONE;
                num[i][n + j] = (i == j) ? BigInteger.ONE : BigInteger.ZERO;
                den[i][n + j] = BigInteger.ONE;
            }
        }

        for (int p = 0; p < n; p++) {
            int pivotRow = -1;
            for (int r = p; r < n; r++) {
                if (num[r][p].signum() != 0) {
                    pivotRow = r;
                    break;
                }
            }
            if (pivotRow < 0) {
                return null;
            }
            if (pivotRow != p) {
                BigInteger[] tmpN = num[p]; num[p] = num[pivotRow]; num[pivotRow] = tmpN;
                BigInteger[] tmpD = den[p]; den[p] = den[pivotRow]; den[pivotRow] = tmpD;
            }

            BigInteger pNum = num[p][p];
            BigInteger pDen = den[p][p];
            // Normalize pivot row: row[p] /= (pNum / pDen)
            for (int j = p; j < 2 * n; j++) {
                if (num[p][j].signum() == 0) continue;
                BigInteger rn = num[p][j].multiply(pDen);
                BigInteger rd = den[p][j].multiply(pNum);
                if (rd.signum() < 0) {
                    rn = rn.negate();
                    rd = rd.negate();
                }
                BigInteger g = rn.abs().gcd(rd);
                num[p][j] = rn.divide(g);
                den[p][j] = rd.divide(g);
            }

            // Eliminate column p from all other rows
            for (int i = 0; i < n; i++) {
                if (i == p || num[i][p].signum() == 0) continue;
                BigInteger fNum = num[i][p];
                BigInteger fDen = den[i][p];
                num[i][p] = BigInteger.ZERO;
                den[i][p] = BigInteger.ONE;
                for (int j = p + 1; j < 2 * n; j++) {
                    if (num[p][j].signum() == 0) continue;
                    // aug[i][j] -= (fNum/fDen) * (num[p][j]/den[p][j])
                    BigInteger subN = fNum.multiply(num[p][j]);
                    BigInteger subD = fDen.multiply(den[p][j]);
                    BigInteger rn = num[i][j].multiply(subD).subtract(subN.multiply(den[i][j]));
                    if (rn.signum() == 0) {
                        num[i][j] = BigInteger.ZERO;
                        den[i][j] = BigInteger.ONE;
                    } else {
                        BigInteger rd = den[i][j].multiply(subD);
                        if (rd.signum() < 0) {
                            rn = rn.negate();
                            rd = rd.negate();
                        }
                        BigInteger g = rn.abs().gcd(rd);
                        num[i][j] = rn.divide(g);
                        den[i][j] = rd.divide(g);
                    }
                }
            }
        }

        // Verify all inverse entries >= 0 and compute common denominator LCM
        BigInteger lcm = BigInteger.ONE;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (num[i][n + j].signum() < 0) {
                    return null;
                }
                BigInteger d = den[i][n + j];
                lcm = lcm.divide(lcm.gcd(d)).multiply(d);
            }
        }

        BigInteger[][] adj = new BigInteger[n][n];
        BigInteger g = lcm;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                BigInteger v = num[i][n + j].multiply(lcm.divide(den[i][n + j]));
                adj[i][j] = v;
                g = g.gcd(v);
            }
        }
        return reduceInverse(adj, lcm, g, n);
    }

    private static InverseResult reduceInverse(BigInteger[][] adj, BigInteger det, BigInteger g, int n) {
        if (g.compareTo(BigInteger.ONE) > 0) {
            det = det.divide(g);
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    adj[i][j] = adj[i][j].divide(g);
                }
            }
        }
        return new InverseResult(adj, det);
    }
}
